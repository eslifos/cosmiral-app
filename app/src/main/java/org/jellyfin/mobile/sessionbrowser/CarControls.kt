package org.jellyfin.mobile.sessionbrowser

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jellyfin.mobile.R
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import timber.log.Timber
import java.util.Locale
import java.util.UUID

/**
 * The buttons of the player in the car, besides play and pause. An audiobook: back 15 s, forward 30 s and the reading
 * speed. A song: the previous and next ones (the car's own) and "Like", which adds it to the favorites.
 */
class CarControls(private val context: Context, private val api: ApiClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: MediaSession? = null
    private var favorite = false
    private var speedIndex = 0

    /** The commands the car may send (added to those of every session). */
    val commands = listOf(BACK, FORWARD, SPEED, LIKE)

    fun attach(session: MediaSession) {
        this.session = session
        session.player.addListener(
            object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = refresh(mediaItem)
            },
        )
        refresh(session.player.currentMediaItem)
    }

    fun release() {
        session = null
    }

    /** A button of the car was pressed. */
    fun onCommand(player: Player, command: SessionCommand): SessionResult {
        when (command.customAction) {
            BACK.customAction -> player.seekBack()
            FORWARD.customAction -> player.seekForward()
            SPEED.customAction -> {
                speedIndex = (speedIndex + 1) % SPEEDS.size
                player.setPlaybackSpeed(SPEEDS[speedIndex])
                refresh(player.currentMediaItem)
            }
            LIKE.customAction -> toggleFavorite(player.currentMediaItem)
            else -> return SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED)
        }
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }

    private fun isBook(item: MediaItem?) = item?.mediaMetadata?.mediaType == MediaMetadata.MEDIA_TYPE_AUDIO_BOOK

    private fun itemId(item: MediaItem?): UUID? = item?.mediaId
        ?.let { runCatching { Json.decodeFromString<LibraryMediaId>(it) }.getOrNull() }
        ?.let { (it as? LibraryMediaId.Item)?.itemId }

    private fun refresh(item: MediaItem?) {
        val session = session ?: return
        if (isBook(item)) {
            favorite = false
            session.setMediaButtonPreferences(
                listOf(
                    button(CommandButton.ICON_SKIP_BACK_15, BACK, R.string.media_service_car_back, CommandButton.SLOT_BACK),
                    button(CommandButton.ICON_SKIP_FORWARD_30, FORWARD, R.string.media_service_car_forward, CommandButton.SLOT_FORWARD),
                    CommandButton.Builder(CommandButton.ICON_PLAYBACK_SPEED)
                        .setSessionCommand(SPEED)
                        .setDisplayName(context.getString(R.string.media_service_car_speed, speedLabel()))
                        .setSlots(CommandButton.SLOT_OVERFLOW)
                        .build(),
                ),
            )
        } else {
            // A song keeps the normal speed (the reading speed is for books)
            if (session.player.playbackParameters.speed != 1f) session.player.setPlaybackSpeed(1f)
            speedIndex = 0
            session.setMediaButtonPreferences(listOf(likeButton()))
            val id = itemId(item) ?: return
            scope.launch {
                favorite = runCatching {
                    withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content.userData?.isFavorite == true }
                }.getOrDefault(false)
                if (itemId(this@CarControls.session?.player?.currentMediaItem) == id) {
                    this@CarControls.session?.setMediaButtonPreferences(listOf(likeButton()))
                }
            }
        }
    }

    private fun toggleFavorite(item: MediaItem?) {
        val id = itemId(item) ?: return
        val wanted = !favorite
        favorite = wanted
        session?.setMediaButtonPreferences(listOf(likeButton()))
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (wanted) api.userLibraryApi.markFavoriteItem(itemId = id) else api.userLibraryApi.unmarkFavoriteItem(itemId = id)
                }
            } catch (e: Exception) {
                Timber.w(e, "Android Auto: favorite not saved")
                favorite = !wanted
                session?.setMediaButtonPreferences(listOf(likeButton()))
            }
        }
    }

    private fun likeButton() = CommandButton.Builder(if (favorite) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
        .setSessionCommand(LIKE)
        .setDisplayName(context.getString(if (favorite) R.string.media_service_car_unlike else R.string.media_service_car_like))
        .setSlots(CommandButton.SLOT_OVERFLOW)
        .build()

    private fun button(icon: Int, command: SessionCommand, name: Int, slot: Int) = CommandButton.Builder(icon)
        .setSessionCommand(command)
        .setDisplayName(context.getString(name))
        .setSlots(slot, CommandButton.SLOT_OVERFLOW)
        .build()

    private fun speedLabel() = String.format(Locale.getDefault(), "%sx", SPEEDS[speedIndex].toString().removeSuffix(".0"))

    companion object {
        private val SPEEDS = listOf(1f, 1.25f, 1.5f, 1.75f, 2f, 0.75f)
        val BACK = SessionCommand("org.jellyfin.cosmic.car.BACK", Bundle.EMPTY)
        val FORWARD = SessionCommand("org.jellyfin.cosmic.car.FORWARD", Bundle.EMPTY)
        val SPEED = SessionCommand("org.jellyfin.cosmic.car.SPEED", Bundle.EMPTY)
        val LIKE = SessionCommand("org.jellyfin.cosmic.car.LIKE", Bundle.EMPTY)
    }
}
