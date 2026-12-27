package com.example.evenvolume

/**
 * The three listening levels shown on screen.
 *
 * Each level is the same compressor + limiter chain, tuned more strongly as you go from
 * Light to Night. The bundled numbers are a starting point chosen for built-in flat-panel
 * TV speakers (like the 2 x 8 W speakers on a Philips 7100 series Google TV): the bass is
 * trimmed a little more and the speech lift / makeup gain are kept gentle so small drivers
 * do not sound thin, shouty or strained. Adjust them here if you want a different feel,
 * then rebuild the app.
 *
 * Signal path inside Android's DynamicsProcessing effect:
 *
 *   input gain -> pre-EQ (gentle bass cut + speech lift) -> 3-band compressor -> limiter
 *
 * Compressor settings:
 *   thresholdDb  Level (dBFS) above which loud sounds are turned down.
 *   ratio        How hard sounds above the threshold are compressed (3.0 means 3:1).
 *   makeupDb     Gain added after compression. This is what lifts quiet dialogue.
 *   attackMs     How quickly loud sounds are turned down.
 *   releaseMs    How quickly the sound returns to normal after a loud moment.
 *
 * Limiter settings:
 *   limiterThresholdDb  Hard ceiling for sudden peaks.
 *   limiterRatio        How hard peaks above the ceiling are squashed (20.0 means 20:1).
 */
data class PresetSettings(
    val inputGainDb: Float,
    val speechLiftDb: Float,
    val bassCutDb: Float,
    val thresholdDb: Float,
    val ratio: Float,
    val makeupDb: Float,
    val attackMs: Float,
    val releaseMs: Float,
    val limiterThresholdDb: Float,
    val limiterRatio: Float,
    val limiterAttackMs: Float,
    val limiterReleaseMs: Float
)

enum class VolumePreset(
    val key: String,
    val title: String,
    val shortDescription: String,
    val detail: String,
    val settings: PresetSettings
) {
    LIGHT(
        key = "light",
        title = "Light",
        shortDescription = "Gentle smoothing",
        detail = "Turns down the loudest moments a little and gives quiet speech a small lift.",
        settings = PresetSettings(
            inputGainDb = 0f,
            speechLiftDb = 0.8f,
            bassCutDb = -1.5f,
            thresholdDb = -22.0f,
            ratio = 2.0f,
            makeupDb = 6.0f,
            attackMs = 30f,
            releaseMs = 400f,
            limiterThresholdDb = -1.0f,
            limiterRatio = 12.0f,
            limiterAttackMs = 2.0f,
            limiterReleaseMs = 90f
        )
    ),
    MEDIUM(
        key = "medium",
        title = "Medium",
        shortDescription = "Balanced",
        detail = "A good everyday setting: loud scenes come down and quiet dialogue comes up.",
        settings = PresetSettings(
            inputGainDb = 0f,
            speechLiftDb = 1.5f,
            bassCutDb = -3.0f,
            thresholdDb = -28.0f,
            ratio = 3.0f,
            makeupDb = 10.5f,
            attackMs = 25f,
            releaseMs = 330f,
            limiterThresholdDb = -1.5f,
            limiterRatio = 16.0f,
            limiterAttackMs = 1.5f,
            limiterReleaseMs = 80f
        )
    ),
    NIGHT(
        key = "night",
        title = "Night",
        shortDescription = "Strongest calm",
        detail = "Evens out the widest range: explosions and music are held back and whispers are lifted the most.",
        settings = PresetSettings(
            inputGainDb = 0f,
            speechLiftDb = 2.2f,
            bassCutDb = -4.5f,
            thresholdDb = -34.0f,
            ratio = 4.5f,
            makeupDb = 15.0f,
            attackMs = 22f,
            releaseMs = 280f,
            limiterThresholdDb = -2.0f,
            limiterRatio = 20.0f,
            limiterAttackMs = 1.0f,
            limiterReleaseMs = 70f
        )
    );

    companion object {
        fun fromKey(key: String?): VolumePreset =
            entries.firstOrNull { it.key == key } ?: MEDIUM
    }
}
