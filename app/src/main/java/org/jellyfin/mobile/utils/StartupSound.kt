package org.jellyfin.mobile.utils

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.content.getSystemService
import org.jellyfin.mobile.R
import timber.log.Timber

/**
 * The Cosmiral sound when the app opens. A phone only plays it with the ringer on (not on silent or vibrate);
 * a TV always does. It can be turned off in the settings.
 */
object StartupSound {
    fun play(context: Context) {
        val audioManager = context.getSystemService<AudioManager>() ?: return
        if (!context.isTelevision() && audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val player = try {
            MediaPlayer.create(context.applicationContext, R.raw.cosmiral_inicio, attributes, audioManager.generateAudioSessionId())
        } catch (e: IllegalStateException) {
            Timber.w(e, "Startup sound unavailable")
            null
        } ?: return
        player.setOnCompletionListener { it.release() }
        player.setOnErrorListener { mp, _, _ ->
            mp.release()
            true
        }
        player.start()
    }
}
