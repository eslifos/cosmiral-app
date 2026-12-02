package org.jellyfin.mobile.sessionbrowser

import android.content.Context
import android.widget.Toast
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.model.api.ClientCapabilitiesDto
import org.jellyfin.sdk.model.api.GeneralCommand
import org.jellyfin.sdk.model.api.GeneralCommandMessage
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaystateCommand
import org.jellyfin.sdk.model.api.PlaystateMessage
import org.jellyfin.sdk.model.api.PlaystateRequest
import timber.log.Timber

/**
 * The orders of the server for the player of the phone (the car, the controls of the notification and of the lock
 * screen): stop, pause, next, previous, seek, and the messages of the dashboard.
 *
 * This player is a device of its own on the server (see ApiClientController.createPlayerApiClient), with its own live
 * connection. Before, it shared the session of the web inside the app: "stop" from the dashboard went to the web,
 * which had nothing playing, and the music went on.
 */
class PlayerRemote(private val context: Context, private val api: ApiClient, private val player: Player) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun attach() {
        if (api.accessToken == null) return
        api.webSocket.subscribe(PlaystateMessage::class)
            .onEach { message -> message.data?.let(::onPlaystate) }
            .launchIn(scope)
        api.webSocket.subscribe(GeneralCommandMessage::class)
            .onEach { message -> message.data?.let(::onGeneralCommand) }
            .launchIn(scope)
        scope.launch(Dispatchers.IO) {
            runCatching {
                api.sessionApi.postFullCapabilities(
                    data = ClientCapabilitiesDto(
                        playableMediaTypes = listOf(MediaType.AUDIO),
                        supportedCommands = listOf(GeneralCommandType.DISPLAY_MESSAGE),
                        supportsMediaControl = true,
                        supportsPersistentIdentifier = true,
                    ),
                )
            }.onFailure { Timber.w(it, "Phone player: capabilities not sent") }
        }
    }

    fun release() {
        scope.cancel()
    }

    private fun onPlaystate(request: PlaystateRequest) {
        Timber.d("Phone player: %s", request.command)
        when (request.command) {
            PlaystateCommand.STOP -> {
                // Stopped from afar: the queue goes too, as when a player is closed (the reporter tells the server)
                player.stop()
                player.clearMediaItems()
            }
            PlaystateCommand.PAUSE -> player.pause()
            PlaystateCommand.UNPAUSE -> player.play()
            PlaystateCommand.PLAY_PAUSE -> if (player.isPlaying) player.pause() else player.play()
            PlaystateCommand.NEXT_TRACK -> player.seekToNextMediaItem()
            PlaystateCommand.PREVIOUS_TRACK -> player.seekToPrevious()
            PlaystateCommand.SEEK -> request.seekPositionTicks?.let { player.seekTo(it / TICKS_PER_MS) }
            PlaystateCommand.REWIND -> player.seekBack()
            PlaystateCommand.FAST_FORWARD -> player.seekForward()
        }
    }

    /** A message of the dashboard or of another device: shown for a moment over whatever is on the screen. */
    private fun onGeneralCommand(command: GeneralCommand) {
        if (command.name != GeneralCommandType.DISPLAY_MESSAGE) return
        val text = listOfNotNull(command.arguments["Header"], command.arguments["Text"])
            .filter { it.isNotBlank() }
            .joinToString(": ")
        if (text.isNotEmpty()) Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TICKS_PER_MS = 10_000L
    }
}
