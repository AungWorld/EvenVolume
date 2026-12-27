package com.example.evenvolume

import android.content.Context

/** Small wrapper around SharedPreferences. Settings never leave the TV. */
class Prefs(context: Context) {

    private val preferences = context.applicationContext
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean(KEY_ENABLED, true)
        set(value) = preferences.edit().putBoolean(KEY_ENABLED, value).apply()

    var preset: VolumePreset
        get() = VolumePreset.fromKey(preferences.getString(KEY_PRESET, null))
        set(value) = preferences.edit().putString(KEY_PRESET, value.key).apply()

    companion object {
        private const val FILE_NAME = "evenvolume_settings"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_PRESET = "preset"
    }
}
