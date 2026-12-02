package org.jellyfin.mobile.sessionbrowser

import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.RepeatMode
import timber.log.Timber
import java.util.UUID

/**
 * Tells the server what plays in the car: the start, the position every few seconds and the end of each item. So an
 * audiobook goes on in the TV or the phone where it was left in the car, and the songs count as heard.
 */
class PlaybackReporter(private val api: ApiClient, private val player: Player) : Player.Listener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private var current: UUID? = null
    private var lastPosition = 0L
    private var lastDuration = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (player.isPlaying) progress()
            main.postDelayed(this, PROGRESS_MS)
        }
    }

    fun attach() {
        player.addListener(this)
        main.postDelayed(ticker, PROGRESS_MS)
    }

    fun release() {
        main.removeCallbacks(ticker)
        player.removeListener(this)
        stop(finished = false)
    }

    private fun itemId(item: MediaItem?): UUID? = item?.mediaId
        ?.let { runCatching { Json.decodeFromString<LibraryMediaId>(it) }.getOrNull() }
        ?.let { (it as? LibraryMediaId.Item)?.itemId }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        // Leaving an item (skipped, or its end): where it really was, not where the last report saw it
        if (oldPosition.mediaItemIndex != newPosition.mediaItemIndex) lastPosition = oldPosition.positionMs
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        // The previous one ended (or was skipped) where it was last seen
        stop(finished = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        start(itemId(mediaItem))
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (current == null && isPlaying) start(itemId(player.currentMediaItem)) else progress()
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) stop(finished = true)
    }

    private fun start(id: UUID?) {
        current = id ?: return
        lastPosition = player.currentPosition
        val position = lastPosition
        val paused = !player.playWhenReady
        scope.launch {
            runCatching {
                api.playStateApi.reportPlaybackStart(
                    PlaybackStartInfo(
                        itemId = id,
                        positionTicks = position * TICKS_PER_MS,
                        isPaused = paused,
                        isMuted = false,
                        canSeek = true,
                        playMethod = PlayMethod.DIRECT_PLAY,
                        repeatMode = RepeatMode.REPEAT_NONE,
                        playbackOrder = PlaybackOrder.DEFAULT,
                    ),
                )
            }.onFailure { Timber.w(it, "Android Auto: start not reported") }
        }
    }

    private fun progress() {
        val id = current ?: return
        if (player.playbackState == Player.STATE_ENDED) return
        lastPosition = player.currentPosition
        if (player.duration > 0) lastDuration = player.duration
        val position = lastPosition
        val paused = !player.playWhenReady
        scope.launch {
            runCatching {
                api.playStateApi.reportPlaybackProgress(
                    PlaybackProgressInfo(
                        itemId = id,
                        positionTicks = position * TICKS_PER_MS,
                        isPaused = paused,
                        isMuted = false,
                        canSeek = true,
                        playMethod = PlayMethod.DIRECT_PLAY,
                        repeatMode = RepeatMode.REPEAT_NONE,
                        playbackOrder = PlaybackOrder.DEFAULT,
                    ),
                )
            }.onFailure { Timber.w(it, "Android Auto: progress not reported") }
        }
    }

    private fun stop(finished: Boolean) {
        val id = current ?: return
        current = null
        val position = if (finished && lastDuration > 0) lastDuration else lastPosition
        scope.launch {
            runCatching {
                api.playStateApi.reportPlaybackStopped(
                    PlaybackStopInfo(itemId = id, positionTicks = position * TICKS_PER_MS, failed = false),
                )
            }.onFailure { Timber.w(it, "Android Auto: stop not reported") }
        }
    }

    companion object {
        private const val PROGRESS_MS = 10_000L
        private const val TICKS_PER_MS = 10_000L
    }
}
