package org.jellyfin.mobile.tvhome

import android.content.Intent
import android.net.Uri
import java.net.URLEncoder
import java.util.UUID

/**
 * The links of the programs on the TV home screen: jellyfincosmic://play/{id}, jellyfincosmic://details/{id} and
 * jellyfincosmic://home (the channel). MainActivity keeps the last one opened until the web takes it
 * (NativeInterface.takePendingLink), since at a cold start the web is not loaded yet.
 */
object TvLinks {
    const val SCHEME = "jellyfincosmic"
    private const val PLAY = "play"
    private const val DETAILS = "details"
    private const val HOME = "home"

    @Volatile
    private var pending: String? = null

    fun play(id: UUID): Uri = Uri.parse("$SCHEME://$PLAY/$id")

    fun details(id: UUID): Uri = Uri.parse("$SCHEME://$DETAILS/$id")

    fun home(): Uri = Uri.parse("$SCHEME://$HOME")

    /**
     * An intent with one of these links: kept for the web as "play/<id>" or "details/<id>". A voice request of the
     * Assistant ("play ... on Jellyfin Cosmic", MEDIA_PLAY_FROM_SEARCH) is kept as "search/<kind>/<words>". Returns
     * whether it was one of them.
     */
    fun receive(intent: Intent?): Boolean {
        if (intent?.action == MEDIA_PLAY_FROM_SEARCH) {
            pending = voiceLink(intent.getStringExtra(SEARCH_QUERY), intent.getStringExtra(MEDIA_FOCUS))
            return true
        }
        val uri = intent?.data ?: return false
        if (uri.scheme != SCHEME) return false
        val action = uri.host
        val id = uri.pathSegments.firstOrNull()?.takeIf { it.matches(ID_PATTERN) }
        pending = when {
            (action == PLAY || action == DETAILS) && id != null -> "$action/$id"
            else -> null
        }
        return true
    }

    /** The link waiting for the web (once). */
    fun take(): String? = pending.also { pending = null }

    /**
     * A voice request as a link for the web: "search/<kind>/<words>", the words URL encoded, the kind from what the
     * Assistant understood was asked for (an artist, an album, a song, a genre, a playlist) or "any". Without words
     * ("play something on Jellyfin Cosmic"): "search/<kind>/".
     */
    fun voiceLink(query: String?, focus: String?): String {
        val kind = FOCUS_KINDS[focus] ?: "any"
        val words = query?.trim().orEmpty()
        return "$SEARCH/$kind/" + URLEncoder.encode(words, Charsets.UTF_8.name()).replace("+", "%20")
    }

    private const val SEARCH = "search"
    // The values of MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH, SearchManager.QUERY and MediaStore.EXTRA_MEDIA_FOCUS
    private const val MEDIA_PLAY_FROM_SEARCH = "android.media.action.MEDIA_PLAY_FROM_SEARCH"
    private const val SEARCH_QUERY = "query"
    private const val MEDIA_FOCUS = "android.intent.extra.focus"

    /** What the Assistant says was asked for (the content types of MediaStore), as the kinds of the web. */
    private val FOCUS_KINDS = mapOf(
        "vnd.android.cursor.item/artist" to "artist",
        "vnd.android.cursor.item/album" to "album",
        "vnd.android.cursor.item/audio" to "song",
        "vnd.android.cursor.item/genre" to "genre",
        "vnd.android.cursor.item/playlist" to "playlist",
    )

    private val ID_PATTERN = Regex("^[0-9a-fA-F-]{32,36}$")
}
