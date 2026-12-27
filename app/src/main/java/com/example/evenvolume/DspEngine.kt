package com.example.evenvolume

import android.annotation.TargetApi
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.DynamicsProcessing.Config
import android.media.audiofx.DynamicsProcessing.Eq
import android.media.audiofx.DynamicsProcessing.EqBand
import android.media.audiofx.DynamicsProcessing.Limiter
import android.media.audiofx.DynamicsProcessing.Mbc
import android.media.audiofx.DynamicsProcessing.MbcBand
import android.os.Build
import android.util.Log

/**
 * All direct contact with Android's DynamicsProcessing effect (API 28+) lives in this file.
 *
 * VolumeService only calls into this object when the device is running Android 9 or newer.
 * That keeps older Android 8 TVs from ever loading the API-28 class. The @TargetApi marker
 * tells Android Lint that every caller has already checked the platform version.
 */
@TargetApi(Build.VERSION_CODES.P)
object DspEngine {

    private const val TAG = "EvenVolume"
    private const val PRIORITY = Int.MAX_VALUE
    private const val CHANNEL_COUNT = 2
    private const val LINK_GROUP = 0
    private const val KNEE_WIDTH_DB = 6f
    private const val NOISE_GATE_DB = -90f

    private val PRE_EQ_CUTOFFS = floatArrayOf(100f, 250f, 1000f, 4000f, 8000f, 20000f)
    private val MBC_CUTOFFS = floatArrayOf(200f, 4000f, 20000f)

    /** True if the platform reports Android's DynamicsProcessing effect. */
    fun isAvailable(): Boolean {
        return try {
            AudioEffect.queryEffects()?.any {
                it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING
            } == true
        } catch (t: Throwable) {
            Log.w(TAG, "Could not query audio effects", t)
            false
        }
    }

    /**
     * Creates and enables (or deliberately disables) a DynamicsProcessing effect on one
     * audio session. Session 0 means the global output mix; any other value is another
     * app's announced audio session. Returns null if the TV refuses the attachment.
     */
    fun create(
        audioSessionId: Int,
        preset: VolumePreset,
        enabled: Boolean
    ): DynamicsProcessing? {
        var effect: DynamicsProcessing? = null
        return try {
            effect = DynamicsProcessing(PRIORITY, audioSessionId, buildConfig(preset))
            if (effect.channelCount <= 0 || !effect.hasControl()) {
                Log.w(TAG, "DynamicsProcessing has no control for session $audioSessionId")
                release(effect)
                null
            } else if (!apply(effect, preset, enabled)) {
                Log.w(TAG, "DynamicsProcessing could not be configured for session $audioSessionId")
                release(effect)
                null
            } else {
                Log.i(
                    TAG,
                    "Attached DynamicsProcessing to session $audioSessionId " +
                        "(preset=${preset.key}, enabled=$enabled)"
                )
                effect
            }
        } catch (t: Throwable) {
            // The most common "failure" is an app closing an audio session while we attach
            // to it, so log a one-line reason instead of a full stack trace.
            Log.w(TAG, "DynamicsProcessing attachment failed for session $audioSessionId: $t")
            release(effect)
            null
        }
    }

    /**
     * Applies the chosen preset and on/off state to an existing effect without recreating it,
     * so changing levels takes effect immediately without interrupting playback.
     */
    fun apply(effect: DynamicsProcessing, preset: VolumePreset, enabled: Boolean): Boolean {
        return try {
            if (!effect.hasControl()) return false

            effect.setInputGainAllChannelsTo(preset.settings.inputGainDb)
            effect.setPreEqAllChannelsTo(buildPreEq(preset))
            effect.setMbcAllChannelsTo(buildMbc(preset))
            effect.setLimiterAllChannelsTo(buildLimiter(preset))

            val status = effect.setEnabled(enabled)
            if (status != AudioEffect.SUCCESS) {
                Log.w(TAG, "setEnabled($enabled) returned error $status for preset ${preset.key}")
                false
            } else {
                true
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not apply preset ${preset.key}: $t")
            false
        }
    }

    fun hasControl(effect: DynamicsProcessing): Boolean {
        return try {
            effect.hasControl()
        } catch (_: Throwable) {
            false
        }
    }

    fun release(effect: DynamicsProcessing?) {
        if (effect == null) return
        try {
            effect.setControlStatusListener(null)
        } catch (_: Throwable) {
            // The effect may already be gone.
        }
        try {
            effect.setEnabled(false)
        } catch (_: Throwable) {
            // Ignore: we are tearing it down anyway.
        }
        try {
            effect.release()
        } catch (_: Throwable) {
            // Ignore: we are tearing it down anyway.
        }
    }

    private fun buildConfig(preset: VolumePreset): Config {
        return Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNEL_COUNT,
            true, PRE_EQ_CUTOFFS.size,  // pre-EQ in use: bass cut + gentle speech lift
            true, MBC_CUTOFFS.size,     // 3-band compressor
            false, 0,                   // no post-EQ
            true                        // limiter in use
        )
            .setPreferredFrameDuration(10f)
            .setInputGainAllChannelsTo(preset.settings.inputGainDb)
            .setPreEqAllChannelsTo(buildPreEq(preset))
            .setMbcAllChannelsTo(buildMbc(preset))
            .setLimiterAllChannelsTo(buildLimiter(preset))
            .build()
    }

    private fun buildPreEq(preset: VolumePreset): Eq {
        val s = preset.settings
        val eq = Eq(true, true, PRE_EQ_CUTOFFS.size)
        // Low bass is cut a little (it booms and travels through walls); speech frequencies
        // around 1-4 kHz get a small lift so quiet dialogue stays intelligible.
        // Small TV speakers cannot reproduce deep bass anyway; trimming it a little more
        // keeps the small cabinets from sounding boomy and frees headroom for speech.
        // The 1-4 kHz lift is kept gentle: larger values can sound harsh on tiny drivers.
        val gains = floatArrayOf(
            s.bassCutDb,
            s.bassCutDb * 0.3f,
            s.speechLiftDb * 0.3f,
            s.speechLiftDb,
            s.speechLiftDb * 0.4f,
            0f
        )
        for (i in PRE_EQ_CUTOFFS.indices) {
            eq.setBand(i, EqBand(true, PRE_EQ_CUTOFFS[i], gains[i]))
        }
        return eq
    }

    private fun buildMbc(preset: VolumePreset): Mbc {
        val s = preset.settings
        val mbc = Mbc(true, true, MBC_CUTOFFS.size)

        // Low band (<200 Hz): squeeze a little more so booms and explosions are tamed,
        // but add less makeup gain so the bass does not become boomy.
        mbc.setBand(
            0,
            MbcBand(
                true,
                MBC_CUTOFFS[0],
                s.attackMs * 1.4f,
                s.releaseMs * 1.15f,
                (s.ratio * 0.8f).coerceAtLeast(1.1f),
                s.thresholdDb - 2f,
                KNEE_WIDTH_DB,
                NOISE_GATE_DB,
                1f,
                0f,
                s.makeupDb * 0.45f
            )
        )

        // Mid band (200 Hz - 4 kHz): dialogue and most of what we hear on TV.
        mbc.setBand(
            1,
            MbcBand(
                true,
                MBC_CUTOFFS[1],
                s.attackMs,
                s.releaseMs,
                s.ratio,
                s.thresholdDb,
                KNEE_WIDTH_DB,
                NOISE_GATE_DB,
                1f,
                0f,
                s.makeupDb
            )
        )

        // High band (>4 kHz): slightly lighter handling so hiss and sibilance are not exaggerated.
        mbc.setBand(
            2,
            MbcBand(
                true,
                MBC_CUTOFFS[2],
                s.attackMs * 0.6f,
                s.releaseMs * 0.8f,
                (s.ratio * 0.9f).coerceAtLeast(1.1f),
                s.thresholdDb + 1f,
                KNEE_WIDTH_DB,
                NOISE_GATE_DB,
                1f,
                0f,
                s.makeupDb * 0.8f
            )
        )
        return mbc
    }

    private fun buildLimiter(preset: VolumePreset): Limiter {
        val s = preset.settings
        // Same link group on every channel so left and right are limited together and the
        // stereo image does not wander when one side has a sudden peak.
        return Limiter(
            true,
            true,
            LINK_GROUP,
            s.limiterAttackMs,
            s.limiterReleaseMs,
            s.limiterRatio,
            s.limiterThresholdDb,
            0f
        )
    }
}
