package org.jellyfin.mobile.webapp

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.core.os.LocaleListCompat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * A copy of the web client kept on the phone, so the app opens without connection to the server (to watch the
 * downloads, which live in the IndexedDB of the server's origin): the web view of the app has no service worker.
 *  - files with a hash in their name never change: the kept copy first;
 *  - index.html and other files: the network first, the kept copy when the server is out of reach;
 *  - the start address of the server ("/", which sends to "web/"): out of reach, a page that goes to the kept copy;
 *  - the API is never kept (only GET requests for files of the web folder, without credentials).
 * Online, the app also keeps the files the web lists in shell-manifest.json (the start, the downloads page and its
 * player, the translations of the phone), so the downloads open even if their page was never visited.
 */
class WebCache(context: Context, private val serverUrl: String) {
    private val directory = File(context.noBackupFilesDir, "web-cache/${hash(serverUrl)}")
    private val serverUri = Uri.parse(serverUrl.trimEnd('/') + "/")
    private val webPath = "${serverUri.path ?: "/"}$WEB_FOLDER"
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (request.method != "GET" || !sameOrigin(url) || hasCredentials(request)) return null
        val path = url.path.orEmpty()
        return when {
            request.isForMainFrame && path == serverUri.path -> startPage()
            !path.startsWith(webPath) || path.endsWith(SERVICE_WORKER) -> null
            request.isForMainFrame || STATIC_FILE.matches(path) -> webFile(request)
            else -> null
        }
    }

    /** Keeps the files of shell-manifest.json not kept yet, and lets go of the ones unused for long. */
    fun keepShell() {
        try {
            val manifestText = String(fetch("${serverUri}$WEB_FOLDER$MANIFEST_FILE").body)
            val manifest = Json.parseToJsonElement(manifestText).jsonObject
            val translations = manifest["translations"]?.jsonObject
            val files = manifest["shell"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content } +
                deviceLanguages().mapNotNull { translations?.get(it)?.jsonPrimitive?.content }
            for (file in files.toSet()) {
                val url = "${serverUri}$WEB_FOLDER${file.substringBefore('?')}"
                if (kept(url).exists()) continue
                store(url, fetch(url))
            }
            trim()
        } catch (e: IOException) {
            Timber.i(e, "Web files not kept for offline use")
        } catch (e: IllegalArgumentException) {
            Timber.e(e, "Unreadable %s", MANIFEST_FILE)
        }
    }

    /** "/" is answered by the server with a redirect, which a web view cannot be given: online it goes on as usual. */
    private fun startPage(): WebResourceResponse? {
        if (!kept("$serverUri$WEB_FOLDER").exists()) return null
        return try {
            httpClient.newCall(Request.Builder().url(serverUri.toString()).head().build()).execute().use { response ->
                // A proxy in front of a stopped server answers 502 or 503
                if (response.code >= HTTP_SERVER_ERROR) throw IOException("HTTP ${response.code}")
            }
            null
        } catch (e: IOException) {
            Timber.i(e, "Server out of reach: opening the kept web client")
            WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(OFFLINE_START.toByteArray()))
        }
    }

    private fun webFile(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url.buildUpon().clearQuery().fragment(null).build().toString()
        val file = kept(url)
        if (HASHED_NAME.containsMatchIn(request.url.path.orEmpty()) && file.exists()) return read(file)
        return try {
            val copy = fetch(request.url.toString(), request.requestHeaders)
            if (copy.status >= HTTP_SERVER_ERROR && file.exists()) return read(file)
            store(url, copy)
            // A web view cannot be given a redirect: it asks again itself
            if (copy.status in REDIRECTS) null else copy.toResponse()
        } catch (e: IOException) {
            Timber.d(e, "Offline: %s from the kept copy", url)
            if (file.exists()) read(file) else null
        }
    }

    private fun fetch(url: String, headers: Map<String, String> = emptyMap()): Copy {
        val builder = Request.Builder().url(url)
        for ((name, value) in headers) {
            if (name.lowercase(Locale.ROOT) in FORWARDED_HEADERS) builder.header(name, value)
        }
        httpClient.newCall(builder.build()).execute().use { response ->
            val body = response.body?.bytes() ?: ByteArray(0)
            if (!response.isSuccessful && url.endsWith(MANIFEST_FILE)) throw IOException("HTTP ${response.code}")
            return Copy(response.code, response.message, response.header("Content-Type") ?: "", body)
        }
    }

    private fun store(url: String, copy: Copy) {
        if (copy.status != HTTP_OK) return
        try {
            directory.mkdirs()
            val file = kept(url)
            val temporary = File(directory, "${file.name}.${Thread.currentThread().id}.tmp")
            DataOutputStream(temporary.outputStream().buffered()).use { out ->
                out.writeUTF(copy.contentType)
                out.write(copy.body)
            }
            if (!temporary.renameTo(file)) temporary.delete()
        } catch (e: IOException) {
            Timber.w(e, "Could not keep %s", url)
        }
    }

    private fun read(file: File): WebResourceResponse? = try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val contentType = input.readUTF()
            file.setLastModified(System.currentTimeMillis())
            Copy(HTTP_OK, "OK", contentType, input.readBytes()).toResponse()
        }
    } catch (e: IOException) {
        Timber.w(e, "Unreadable kept copy %s", file.name)
        null
    }

    /** Files not used for a month go (old builds of the web). */
    private fun trim() {
        val limit = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(KEEP_DAYS)
        directory.listFiles()?.filter { it.lastModified() < limit }?.forEach(File::delete)
    }

    private fun kept(url: String) = File(directory, hash(url))

    private fun sameOrigin(url: Uri) = url.scheme == serverUri.scheme && url.authority == serverUri.authority

    private fun hasCredentials(request: WebResourceRequest) =
        request.requestHeaders.keys.any { it.lowercase(Locale.ROOT) in CREDENTIAL_HEADERS } ||
            request.url.queryParameterNames.any { it.lowercase(Locale.ROOT) == "api_key" }

    /** English always (the web falls back to it) and the languages of the phone: "es-MX" → es-mx, es. */
    private fun deviceLanguages(): Set<String> {
        val locales = LocaleListCompat.getDefault()
        val languages = mutableSetOf(FALLBACK_LANGUAGE)
        for (index in 0 until locales.size()) {
            val code = locales[index]?.toLanguageTag()?.lowercase(Locale.ROOT) ?: continue
            languages += code
            languages += code.substringBefore('-')
        }
        return languages
    }

    private class Copy(val status: Int, val reason: String, val contentType: String, val body: ByteArray) {
        fun toResponse(): WebResourceResponse {
            val mimeType = contentType.substringBefore(';').trim().ifEmpty { "application/octet-stream" }
            val charset = Regex("charset=([^;]+)", RegexOption.IGNORE_CASE).find(contentType)?.groupValues?.get(1)
            return WebResourceResponse(
                mimeType,
                charset,
                status,
                reason.ifEmpty { if (status == HTTP_OK) "OK" else "Error" },
                mapOf("Cache-Control" to "no-cache"),
                ByteArrayInputStream(body),
            )
        }
    }

    private companion object {
        const val WEB_FOLDER = "web/"
        const val MANIFEST_FILE = "shell-manifest.json"
        const val SERVICE_WORKER = "serviceworker.js"
        const val FALLBACK_LANGUAGE = "en-us"
        const val HTTP_OK = 200
        const val HTTP_SERVER_ERROR = 500
        const val CONNECT_TIMEOUT_SECONDS = 4L
        const val READ_TIMEOUT_SECONDS = 20L
        const val KEEP_DAYS = 30L
        val REDIRECTS = 300..399

        /** A content hash in the file name: "name.0a1b2c3d4e5f6a7b8c9d.chunk.js". */
        val HASHED_NAME = Regex("""\.[0-9a-f]{16,}\.[a-z0-9.]+$""")

        /** The files of the web (never the API: the server answers its endpoints without these extensions). */
        val STATIC_FILE = Regex(
            """.*\.(js|css|html|json|webmanifest|woff2?|ttf|eot|otf|png|jpe?g|gif|svg|ico|wasm)$""",
            RegexOption.IGNORE_CASE,
        )
        val FORWARDED_HEADERS = setOf("user-agent", "accept", "accept-language")
        val CREDENTIAL_HEADERS = setOf("authorization", "x-emby-authorization", "x-emby-token", "x-mediabrowser-token")

        /** Keeps what follows the "#" (the page the app was asked to open). */
        const val OFFLINE_START = "<!DOCTYPE html><meta charset=\"utf-8\">" +
            "<script>location.replace('web/' + location.hash);</script>"

        fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
