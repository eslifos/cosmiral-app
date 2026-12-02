package org.jellyfin.mobile.player.overlay

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import android.view.accessibility.CaptioningManager
import androidx.core.content.getSystemService
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import org.jellyfin.mobile.player.tv.SubtitleSize
import kotlinx.serialization.json.Json
import org.jellyfin.mobile.R
import org.jellyfin.mobile.app.AppPreferences
import org.jellyfin.mobile.player.deviceprofile.DeviceProfileBuilder
import org.jellyfin.mobile.player.tv.AudioOutput
import org.jellyfin.sdk.model.api.DeviceProfile
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

/**
 * The video of the web player, decoded by the TV itself: ExoPlayer draws the picture on a surface under the web page,
 * and the web shows its own player screen (details, controls, tracks, the remote) over it, with the page transparent.
 * Nothing is converted: the server sends the file as it is, in every format the TV decodes (HEVC, HDR, Dolby Vision),
 * and the audio goes out as the TV setting says (also directly over HDMI).
 *
 * The web drives it through `window.NativeVideo` (the methods below) and hears from it through
 * `window.__cosmicNativeVideo(event)`: its state (position, duration, paused, waiting), its end and its errors.
 */
class OverlayVideo(
    private val context: Context,
    private val playerView: PlayerView,
    private val webView: WebView,
    private val appPreferences: AppPreferences,
    private val profileBuilder: DeviceProfileBuilder,
    private val dataSourceFactory: DataSource.Factory,
    private val assHandler: AssHandler,
) : Player.Listener {
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null

    /** The tracks the web asked for, applied once the player knows the tracks of the file. */
    private var wantedAudio: TrackRef? = null
    private var wantedSubtitle: TrackRef? = null
    private var tracksKnown = false

    private val ticker = object : Runnable {
        override fun run() {
            sendState()
            if (player != null) main.postDelayed(this, TICK_MS)
        }
    }

    init {
        playerView.useController = false
        playerView.isFocusable = false
        playerView.isFocusableInTouchMode = false
        playerView.setShutterBackgroundColor(Color.BLACK)
        playerView.setKeepContentOnPlayerReset(false)
        playerView.subtitleView?.addView(AssSubtitleView(context, assHandler))
    }

    /** A track of the file: an embedded one by its place among the streams, or an external subtitle by its id. */
    private data class TrackRef(val position: Int, val positionOfType: Int, val externalId: String?)

    // region Bridge (the calls come on a thread of the WebView: everything goes to the main thread)

    /** The formats the TV plays as they are, for the server (Jellyfin's DeviceProfile, as JSON). */
    @JavascriptInterface
    fun getDeviceProfile(): String = Json.encodeToString(DeviceProfile.serializer(), profileBuilder.getOverlayDeviceProfile())

    @JavascriptInterface
    fun play(json: String) {
        val request = runCatching { JSONObject(json) }.getOrNull() ?: return
        main.post { start(request) }
    }

    @JavascriptInterface
    fun pause() = onMain { playWhenReady = false }

    @JavascriptInterface
    fun resume() = onMain {
        if (playbackState == Player.STATE_ENDED) seekTo(0)
        playWhenReady = true
    }

    @JavascriptInterface
    fun seek(ms: Long) = onMain { seekTo(ms.coerceAtLeast(0)) }

    @JavascriptInterface
    fun setSpeed(speed: Float) = onMain { setPlaybackSpeed(speed.coerceIn(MIN_SPEED, MAX_SPEED)) }

    @JavascriptInterface
    fun setVolume(percent: Int) = onMain { volume = percent.coerceIn(0, 100) / 100f }

    /** "auto" (the whole picture), "cover" (fills the screen, cutting the edges) or "fill" (stretched). */
    @JavascriptInterface
    fun setAspectRatio(mode: String) {
        main.post {
            playerView.resizeMode = when (mode) {
                "cover" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                "fill" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        }
    }

    /** The audio track: {position, positionOfType} of the stream among the embedded ones. */
    @JavascriptInterface
    fun setAudioTrack(json: String) {
        val ref = trackRef(json)
        main.post {
            wantedAudio = ref
            applyTracks()
        }
    }

    /** The subtitle: {position, positionOfType} for an embedded one, {externalId} for an external one, "" for none. */
    @JavascriptInterface
    fun setSubtitleTrack(json: String) {
        val ref = trackRef(json)
        main.post {
            wantedSubtitle = ref
            applyTracks()
        }
    }

    /** The video ends here (the web leaves its player): the picture goes away and the decoder is freed. */
    @JavascriptInterface
    fun stop() {
        main.post { release() }
    }

    // endregion

    private fun onMain(action: ExoPlayer.() -> Unit) {
        main.post {
            player?.action()
            sendState()
        }
    }

    private fun trackRef(json: String): TrackRef? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val externalId = obj.optString("externalId").takeIf { it.isNotEmpty() }
        if (externalId == null && !obj.has("position")) return null
        return TrackRef(obj.optInt("position", -1), obj.optInt("positionOfType", -1), externalId)
    }

    private fun start(request: JSONObject) {
        val url = request.optString("url").takeIf { it.isNotEmpty() } ?: return
        val exo = player ?: createPlayer().also { player = it }

        wantedAudio = request.optJSONObject("audio")?.let { trackRef(it.toString()) }
        wantedSubtitle = request.optJSONObject("subtitle")?.let { trackRef(it.toString()) }
        tracksKnown = false

        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(if (request.optBoolean("hls")) MimeTypes.APPLICATION_M3U8 else null)
            .setSubtitleConfigurations(externalSubtitles(request.optJSONArray("externalSubtitles")))
            .build()

        // Until the tracks are known, no subtitle (the one asked for comes on in applyTracks)
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        exo.setMediaItem(item, request.optLong("startMs", 0).coerceAtLeast(0))
        exo.prepare()
        exo.playWhenReady = true

        styleSubtitles()
        show(true)
        main.removeCallbacks(ticker)
        main.post(ticker)
        Timber.i("Overlay video: playing %s", url.substringBefore('?'))
    }

    /**
     * The subtitles in white letters with a black outline and nothing behind them (the system's style puts them on a
     * black box that hides the picture), at the size of the settings (the one of the web player too).
     */
    private fun styleSubtitles() {
        playerView.subtitleView?.apply {
            setStyle(
                CaptionStyleCompat(
                    Color.WHITE,
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                    Color.BLACK,
                    null,
                ),
            )
            val systemScale = context.getSystemService<CaptioningManager>()?.fontScale ?: 1f
            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * systemScale * SubtitleSize.scale(appPreferences.subtitleSize))
        }
    }

    private fun externalSubtitles(list: JSONArray?): List<MediaItem.SubtitleConfiguration> {
        if (list == null) return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val sub = list.optJSONObject(i) ?: return@mapNotNull null
            val url = sub.optString("url").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MediaItem.SubtitleConfiguration.Builder(url.toUri())
                .setId(EXTERNAL_PREFIX + sub.optString("id"))
                .setMimeType(sub.optString("mimeType").takeIf { it.isNotEmpty() })
                .setLanguage(sub.optString("language").takeIf { it.isNotEmpty() })
                .setLabel(sub.optString("label").takeIf { it.isNotEmpty() })
                .build()
        }
    }

    private fun createPlayer(): ExoPlayer {
        // The audio output setting of the TV: automatic, always decoded, or directly over HDMI
        val audioCapabilities = AudioOutput.capabilities(context, appPreferences.audioOutput)
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? =
                when (audioCapabilities) {
                    null -> super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams)
                    else -> DefaultAudioSink.Builder(context)
                        .setAudioCapabilities(audioCapabilities)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build()
                }
        }.apply {
            setEnableDecoderFallback(true)
            // The FFmpeg audio decoders (DTS, TrueHD...) when the TV has none of its own
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        }
        // SSA/ASS subtitles (anime, signs) drawn by libass as they were made: their place, size, colors and angle
        val assParsers = AssSubtitleParserFactory(assHandler)
        val extractors = DefaultExtractorsFactory().withAssMkvSupport(assParsers, assHandler)
        val sources = DefaultMediaSourceFactory(dataSourceFactory, extractors).setSubtitleParserFactory(assParsers)
        return ExoPlayer.Builder(context, AssRenderersFactory(assHandler, renderers))
            .setMediaSourceFactory(sources)
            .setUsePlatformDiagnostics(false)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                addListener(this@OverlayVideo)
                assHandler.init(this)
                playerView.player = this
            }
    }

    /** The picture under the page: the page's own background goes transparent meanwhile. */
    private fun show(visible: Boolean) {
        playerView.isVisible = visible
        playerView.keepScreenOn = visible
        webView.setBackgroundColor(if (visible) Color.TRANSPARENT else ContextCompat.getColor(context, R.color.theme_background))
    }

    private fun release() {
        main.removeCallbacks(ticker)
        player?.run {
            removeListener(this@OverlayVideo)
            release()
        }
        player = null
        playerView.player = null
        wantedAudio = null
        wantedSubtitle = null
        tracksKnown = false
        show(false)
    }

    /** The app goes to the background: the video pauses (the web hears it with the state). */
    fun onPause() {
        player?.playWhenReady = false
        sendState()
    }

    fun onDestroy() = release()

    // region Tracks

    override fun onTracksChanged(tracks: Tracks) {
        if (tracks.groups.isEmpty()) return
        if (!tracksKnown) {
            tracksKnown = true
            applyTracks()
        }
    }

    private fun applyTracks() {
        val exo = player ?: return
        if (!tracksKnown) return
        val params = exo.trackSelectionParameters.buildUpon()

        wantedAudio?.let { ref -> findGroup(exo.currentTracks, ref, C.TRACK_TYPE_AUDIO) }?.let { group ->
            params.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
        }

        val subtitle = wantedSubtitle?.let { ref -> findGroup(exo.currentTracks, ref, C.TRACK_TYPE_TEXT) }
        if (subtitle == null) {
            params.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(subtitle.mediaTrackGroup, 0))
        }
        exo.trackSelectionParameters = params.build()
        Timber.i(
            "Overlay video: tracks audio=%s subtitle=%s",
            wantedAudio?.let { ref -> findGroup(exo.currentTracks, ref, C.TRACK_TYPE_AUDIO)?.getTrackFormat(0)?.let { "${it.id}/${it.language}" } },
            subtitle?.getTrackFormat(0)?.let { "${it.id}/${it.language}" },
        )
    }

    /**
     * The group of a track: an external subtitle by the id it was given; an embedded track by its place among the
     * embedded streams (the file's tracks, ordered by their number), or else by its place among those of its type.
     */
    private fun findGroup(tracks: Tracks, ref: TrackRef, type: Int): Tracks.Group? {
        val groups = tracks.groups
        if (ref.externalId != null) {
            return groups.firstOrNull { group ->
                group.type == type && group.getTrackFormat(0).id?.endsWith(EXTERNAL_PREFIX + ref.externalId) == true
            }
        }
        val embedded = groups.filterNot { it.getTrackFormat(0).id?.contains(EXTERNAL_PREFIX) == true }
        val byNumber = embedded.sortedBy { group ->
            val id = group.getTrackFormat(0).id
            id?.toIntOrNull()?.let { "%05d".format(it) } ?: id
        }
        byNumber.getOrNull(ref.position)?.takeIf { it.type == type }?.let { return it }
        return embedded.filter { it.type == type }.getOrNull(ref.positionOfType)
    }

    // endregion

    // region Events to the web

    override fun onIsPlayingChanged(isPlaying: Boolean) = sendState()

    override fun onPlaybackStateChanged(playbackState: Int) {
        sendState()
        if (playbackState == Player.STATE_ENDED) send(JSONObject().put("type", "ended"))
    }

    override fun onPlayerError(error: PlaybackException) {
        Timber.e(error, "Overlay video: playback failed")
        send(JSONObject().put("type", "error").put("code", error.errorCodeName).put("message", error.message ?: ""))
    }

    private fun sendState() {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        send(
            JSONObject()
                .put("type", "state")
                .put("position", exo.currentPosition)
                .put("duration", duration)
                .put("buffered", exo.bufferedPosition)
                .put("paused", !exo.playWhenReady)
                .put("waiting", exo.playbackState == Player.STATE_BUFFERING)
                .put("playing", exo.isPlaying),
        )
    }

    private fun send(event: JSONObject) {
        webView.evaluateJavascript("window.__cosmicNativeVideo&&window.__cosmicNativeVideo($event)", null)
    }

    // endregion

    companion object {
        private const val TICK_MS = 250L
        private const val MIN_SPEED = 0.25f
        private const val MAX_SPEED = 4f

        /** The id given to the external subtitles (the player puts its own prefix before it). */
        private const val EXTERNAL_PREFIX = "cosmic-ext-"
    }
}
