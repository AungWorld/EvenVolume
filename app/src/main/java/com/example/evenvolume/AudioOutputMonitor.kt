package com.example.evenvolume

import android.content.Context
import android.media.AudioManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.os.Build

/**
 * What we can learn about the current sound output.
 *
 * Android does not tell normal apps whether a TV or soundbar is decoding Dolby/DTS itself
 * (passthrough). Encoded passthrough audio never reaches Android's mixer, so no audio effect
 * can process it. We can, however, detect digital outputs and warn about that possibility.
 */
data class AudioOutputInfo(
    val label: String,
    val digital: Boolean,
    val noOutput: Boolean
)

object AudioOutputMonitor {

    fun read(context: Context): AudioOutputInfo {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return AudioOutputInfo("Unknown", digital = false, noOutput = true)

        val sinks: List<AudioDeviceInfo> = try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.isSink }
        } catch (_: Throwable) {
            emptyList()
        }

        if (sinks.isEmpty()) {
            return AudioOutputInfo("None found", digital = false, noOutput = true)
        }

        // Android 13+ can tell us which output media is actually routed to.
        val active: AudioDeviceInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            try {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
                audioManager.getAudioDevicesForAttributes(attributes).firstOrNull { it.isSink }
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }

        if (active != null) {
            val described = describe(active.type)
            return AudioOutputInfo(described.first, described.second, noOutput = false)
        }

        // Older Android versions do not expose the active media route. Describe everything
        // that is connected and warn if any of it is a digital output.
        val descriptions = sinks.map { describe(it.type) }.distinctBy { it.first }
        val label = descriptions.joinToString(" / ") { it.first }.take(64)
        return AudioOutputInfo(label, descriptions.any { it.second }, noOutput = false)
    }

    /** Returns "human readable name" to "is a digital output that may carry passthrough audio". */
    private fun describe(type: Int): Pair<String, Boolean> = when (type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "TV speakers" to false
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece" to false
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphones" to false
        AudioDeviceInfo.TYPE_LINE_ANALOG -> "Analog audio out" to false
        AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Optical/coaxial digital output" to true
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth audio" to false
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE headset" to false
        AudioDeviceInfo.TYPE_BLE_SPEAKER -> "Bluetooth LE speaker" to false
        AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE broadcast" to false
        AudioDeviceInfo.TYPE_HDMI -> "HDMI output" to true
        AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC (soundbar/receiver)" to true
        AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI eARC (soundbar/receiver)" to true
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY,
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB audio" to false
        AudioDeviceInfo.TYPE_DOCK -> "Dock audio" to false
        AudioDeviceInfo.TYPE_AUX_LINE -> "Aux audio out" to false
        AudioDeviceInfo.TYPE_FM -> "FM output" to false
        AudioDeviceInfo.TYPE_IP -> "Network audio output" to true
        AudioDeviceInfo.TYPE_BUS -> "System audio bus" to false
        else -> "Audio output" to false
    }
}
