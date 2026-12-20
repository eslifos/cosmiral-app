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
    /** Held until it ends: a MediaPlayer nobody references is collected (and silenced) mid-sound. */
    private var current: MediaPlayer? = null

    /** Set when the app opens on a TV: the sound waits for the animated mark (see [playIfArmed]). */
    private var armed = false

    fun arm() {
        armed = true
    }

    /** Plays the sound if the app opened and it has not played yet (the first frame of the animated mark). */
    fun playIfArmed(context: Context) {
        if (!armed) return
        armed = false
        play(context)
    }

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
        current?.release()
        current = player
        player.setOnCompletionListener { finish(it) }
        player.setOnErrorListener { mp, _, _ ->
            finish(mp)
            true
        }
        player.start()
    }

    private fun finish(player: MediaPlayer) {
        player.release()
        if (current === player) current = null
    }
}
