package com.example.evenvolume

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/**
 * The single remote-friendly screen.
 *
 * It is deliberately built from plain framework widgets (no AndroidX) so the APK stays small
 * and has no third-party dependencies. It binds to [VolumeService] for state and sends user
 * actions (On/Off + preset) through the service binder.
 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private var binder: VolumeService.LocalBinder? = null
    private var bound = false
    private var lastState: VolumeService.ServiceState? = null

    private lateinit var statusPill: TextView
    private lateinit var toggleCard: View
    private lateinit var toggleValue: TextView
    private lateinit var toggleHint: TextView
    private lateinit var methodTitle: TextView
    private lateinit var methodDetail: TextView
    private lateinit var banner: TextView

    private class PresetViews(
        val card: View,
        val badge: TextView,
        val preset: VolumePreset
    )

    private data class Pill(val text: String, val background: Int, val colorRes: Int)

    private val presetViews = mutableListOf<PresetViews>()

    private val stateListener: (VolumeService.ServiceState) -> Unit = { render(it) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val local = service as? VolumeService.LocalBinder ?: return
            binder = local
            bound = true
            local.addListener(stateListener)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bound = false
            binder = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the screen awake while the user is adjusting settings with the remote.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        bindViews()
        requestNotificationPermissionIfNeeded()
    }

    private fun bindViews() {
        statusPill = findViewById(R.id.statusPill)
        toggleCard = findViewById(R.id.toggleCard)
        toggleValue = findViewById(R.id.toggleValue)
        toggleHint = findViewById(R.id.toggleHint)
        methodTitle = findViewById(R.id.methodTitle)
        methodDetail = findViewById(R.id.methodDetail)
        banner = findViewById(R.id.banner)

        presetViews += PresetViews(
            findViewById(R.id.presetLightCard),
            findViewById(R.id.presetLightBadge),
            VolumePreset.LIGHT
        )
        presetViews += PresetViews(
            findViewById(R.id.presetMediumCard),
            findViewById(R.id.presetMediumBadge),
            VolumePreset.MEDIUM
        )
        presetViews += PresetViews(
            findViewById(R.id.presetNightCard),
            findViewById(R.id.presetNightBadge),
            VolumePreset.NIGHT
        )

        toggleCard.setOnClickListener { toggleProcessing() }
        for (entry in presetViews) {
            entry.card.setOnClickListener { selectPreset(entry.preset) }
        }

        // Show something sensible for the split second before the service binder arrives.
        render(placeholderState())
    }

    private fun placeholderState(): VolumeService.ServiceState {
        val output = AudioOutputMonitor.read(this)
        return VolumeService.ServiceState(
            enabled = prefs.enabled,
            preset = prefs.preset,
            supported = false,
            method = null,
            activeSessions = 0,
            activeApps = emptyList(),
            failedAnnouncements = 0,
            fatalTitle = null,
            fatalMessage = null,
            outputLabel = output.label,
            outputDigital = output.digital,
            outputMissing = output.noOutput
        )
    }

    // ---------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------

    private fun toggleProcessing() {
        val current = lastState ?: placeholderState()
        if (!current.supported) return
        val target = !current.enabled
        val localBinder = binder
        if (localBinder != null) {
            localBinder.setEnabled(target)
        } else {
            // Service is not bound yet: persist the choice; the service reads it on start.
            prefs.enabled = target
            render(placeholderState())
        }
    }

    private fun selectPreset(preset: VolumePreset) {
        val current = lastState ?: placeholderState()
        if (!current.supported) return
        val localBinder = binder
        if (localBinder != null) {
            localBinder.setPreset(preset)
        } else {
            prefs.preset = preset
            render(placeholderState())
        }
    }

    // ---------------------------------------------------------------------------------------
    // Rendering
    // ---------------------------------------------------------------------------------------

    private fun render(state: VolumeService.ServiceState) {
        lastState = state

        // --- On/Off card -------------------------------------------------------------------
        toggleCard.isEnabled = state.supported
        toggleCard.isSelected = state.supported && state.enabled
        toggleCard.alpha = if (state.supported) 1f else 0.45f
        toggleValue.text = when {
            !state.supported -> "—"
            state.enabled -> getString(R.string.toggle_on)
            else -> getString(R.string.toggle_off)
        }
        toggleHint.text = when {
            !state.supported -> getString(R.string.toggle_unavailable)
            state.enabled -> getString(R.string.toggle_hint_on)
            else -> getString(R.string.toggle_hint_off)
        }
        toggleCard.contentDescription = getString(
            R.string.toggle_content_description,
            toggleValue.text,
            toggleHint.text
        )

        // --- Preset cards ------------------------------------------------------------------
        for (entry in presetViews) {
            val chosen = state.preset == entry.preset
            val active = state.supported && chosen
            entry.card.isEnabled = state.supported
            entry.card.isSelected = active
            entry.card.alpha = if (state.supported) 1f else 0.45f
            entry.badge.visibility = if (active) View.VISIBLE else View.INVISIBLE
            entry.card.contentDescription = getString(
                R.string.preset_content_description,
                entry.preset.title,
                entry.preset.shortDescription
            )
        }

        // --- Status pill -------------------------------------------------------------------
        val pill: Pill = when {
            state.supported && state.method == VolumeService.Method.GLOBAL && state.enabled ->
                Pill(
                    getString(R.string.status_global),
                    R.drawable.bg_pill_global,
                    R.color.ev_ok
                )
            state.supported && state.method == VolumeService.Method.PER_APP && state.enabled ->
                Pill(
                    getString(R.string.status_per_app),
                    R.drawable.bg_pill_fallback,
                    R.color.ev_accent
                )
            state.supported && !state.enabled ->
                Pill(
                    getString(R.string.status_paused),
                    R.drawable.bg_pill_paused,
                    R.color.ev_text_secondary
                )
            state.fatalTitle != null ->
                Pill(
                    getString(R.string.status_not_supported),
                    R.drawable.bg_pill_error,
                    R.color.ev_error
                )
            else ->
                Pill(
                    getString(R.string.status_starting),
                    R.drawable.bg_pill_paused,
                    R.color.ev_text_secondary
                )
        }
        statusPill.text = pill.text
        statusPill.setBackgroundResource(pill.background)
        statusPill.setTextColor(getColor(pill.colorRes))

        // --- "How it's working" card -------------------------------------------------------
        when {
            state.fatalTitle != null -> {
                methodTitle.text = state.fatalTitle
                methodTitle.setTextColor(getColor(R.color.ev_warn))
                methodDetail.text = state.fatalMessage.orEmpty()
            }
            !state.supported -> {
                methodTitle.text = getString(R.string.method_starting_title)
                methodTitle.setTextColor(getColor(R.color.ev_text))
                methodDetail.text = getString(R.string.method_starting_detail)
            }
            state.method == VolumeService.Method.GLOBAL -> {
                methodTitle.text = getString(R.string.method_global_title)
                methodTitle.setTextColor(getColor(R.color.ev_text))
                methodDetail.text = if (state.enabled) {
                    getString(R.string.method_global_detail)
                } else {
                    getString(R.string.method_global_detail_paused)
                }
            }
            state.method == VolumeService.Method.PER_APP -> {
                if (state.activeSessions > 0) {
                    val apps = state.activeApps.ifEmpty {
                        listOf(getString(R.string.unknown_app))
                    }.joinToString(", ")
                    methodTitle.text = getString(
                        R.string.method_per_app_active_title,
                        state.activeSessions
                    )
                    methodTitle.setTextColor(getColor(R.color.ev_text))
                    methodDetail.text = getString(R.string.method_per_app_active_detail, apps)
                } else {
                    methodTitle.text = getString(R.string.method_per_app_waiting_title)
                    methodTitle.setTextColor(getColor(R.color.ev_text))
                    val base = getString(R.string.method_per_app_waiting_detail)
                    methodDetail.text = if (state.failedAnnouncements > 0) {
                        base + " " + getString(
                            R.string.method_per_app_failures,
                            state.failedAnnouncements
                        )
                    } else {
                        base
                    }
                }
            }
            else -> {
                methodTitle.text = getString(R.string.method_starting_title)
                methodTitle.setTextColor(getColor(R.color.ev_text))
                methodDetail.text = getString(R.string.method_starting_detail)
            }
        }

        // --- Output warning banner ---------------------------------------------------------
        val warning: String? = when {
            !state.supported -> null
            state.outputMissing -> getString(R.string.output_missing_message)
            state.outputDigital -> getString(R.string.output_digital_message, state.outputLabel)
            else -> null
        }
        if (warning == null) {
            banner.visibility = View.GONE
        } else {
            banner.text = warning
            banner.visibility = View.VISIBLE
        }
    }

    // ---------------------------------------------------------------------------------------
    // Service lifecycle + permissions
    // ---------------------------------------------------------------------------------------

    override fun onStart() {
        super.onStart()
        try {
            VolumeService.start(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not start VolumeService", t)
        }
        val intent = Intent(this, VolumeService::class.java)
        try {
            bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (t: Throwable) {
            Log.w(TAG, "Could not bind VolumeService", t)
        }
    }

    override fun onStop() {
        if (bound) {
            binder?.removeListener(stateListener)
            try {
                unbindService(connection)
            } catch (_: Throwable) {
                // Already unbound.
            }
        }
        bound = false
        binder = null
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) return
        try {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        } catch (t: Throwable) {
            // A TV without a permission dialog can still run the service; only the
            // notification will be hidden.
            Log.w(TAG, "Could not request notification permission", t)
        }
    }

    companion object {
        private const val TAG = "EvenVolume"
        private const val REQUEST_NOTIFICATIONS = 1001
    }
}
