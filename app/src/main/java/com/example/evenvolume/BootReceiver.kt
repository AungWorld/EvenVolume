package com.example.evenvolume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Restarts the foreground service after the TV boots or after the app is updated.
 * The service itself decides which processing mode (global or per-app) to use.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val prefs = Prefs(context)
                if (!prefs.enabled) {
                    Log.i("EvenVolume", "Boot: processing is switched off in settings; not starting")
                    return
                }
                try {
                    VolumeService.start(context)
                    Log.i("EvenVolume", "Boot: foreground service start requested")
                } catch (t: Throwable) {
                    Log.w("EvenVolume", "Boot: could not start the foreground service", t)
                }
            }
        }
    }
}
