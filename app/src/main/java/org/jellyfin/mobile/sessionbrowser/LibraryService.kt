package org.jellyfin.mobile.sessionbrowser

import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import kotlinx.coroutines.runBlocking
import org.jellyfin.mobile.app.ApiClientController
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject

class LibraryService : MediaLibraryService() {
    private val apiClientController: ApiClientController by inject()
    private val apiClient: ApiClient by inject()

    private val playerAudioAttributes = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .build()

    private val exoPlayer: ExoPlayer by lazy {
        ExoPlayer.Builder(this)
            // The buttons of the audiobooks in the car: back 15 s, forward 30 s
            .setSeekBackIncrementMs(SEEK_BACK_MS)
            .setSeekForwardIncrementMs(SEEK_FORWARD_MS)
            .build()
            .apply {
                setAudioAttributes(playerAudioAttributes, true)
                setHandleAudioBecomingNoisy(true)
            }
    }

    private val carControls by lazy { CarControls(this, apiClient) }
    private val reporter by lazy { PlaybackReporter(apiClient, exoPlayer) }

    private val mediaLibrarySession: MediaLibrarySession by lazy {
        MediaLibrarySession.Builder(this, exoPlayer, callback)
            .build()
            .also { session ->
                carControls.attach(session)
                reporter.attach()
            }
    }

    private val callback: MediaLibrarySession.Callback by lazy {
        SessionBrowserCallback(this, apiClient, carControls)
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo,
    ): MediaLibrarySession = mediaLibrarySession

    override fun onCreate() {
        super.onCreate()

        runBlocking { apiClientController.loadSavedServerUser() }
    }

    override fun onDestroy() {
        reporter.release()
        carControls.release()
        exoPlayer.release()
        mediaLibrarySession.release()

        super.onDestroy()
    }

    companion object {
        private const val SEEK_BACK_MS = 15_000L
        private const val SEEK_FORWARD_MS = 30_000L
    }
}
