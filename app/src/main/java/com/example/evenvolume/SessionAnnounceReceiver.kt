package com.example.evenvolume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.util.Log

/**
 * Manifest-declared receiver for the standard Android audio-effect session broadcasts.
 *
 * Media players send OPEN_AUDIO_EFFECT_CONTROL_SESSION / CLOSE_AUDIO_EFFECT_CONTROL_SESSION
 * (sometimes explicitly addressed to control apps like this one). The running service also
 * registers the same filter dynamically while in per-app fallback mode, so announcements are
 * never missed while the service is alive.
 */
class SessionAnnounceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION &&
            action != AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION
        ) {
            return
        }

        if (!Prefs(context).enabled) return

        if (!VolumeService.isRunning()) {
            try {
                VolumeService.start(context)
            } catch (t: Throwable) {
                Log.w("EvenVolume", "Could not start the service for a session announcement", t)
                return
            }
        }
        VolumeService.dispatchSessionBroadcast(intent)
    }
}
