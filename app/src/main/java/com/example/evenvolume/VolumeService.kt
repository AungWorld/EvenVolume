package com.example.evenvolume

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Foreground service that owns the audio effects.
 *
 * Strategy:
 *  1. Try DynamicsProcessing on audio session 0 (the shared/global output mix). This covers
 *     every app on TVs that allow it.
 *  2. If the TV refuses that, switch to per-app mode and listen for the standard Android
 *     OPEN_AUDIO_EFFECT_CONTROL_SESSION / CLOSE_AUDIO_EFFECT_CONTROL_SESSION broadcasts.
 *     Each announced session gets its own DynamicsProcessing effect.
 *
 * The screen binds to this service to read the active mode and to change On/Off and preset.
 */
class VolumeService : Service() {

    enum class Method {
        /** One effect on audio session 0: applies to all apps using the TV's mixer. */
        GLOBAL,

        /** One effect per announced app audio session, used when session 0 is refused. */
        PER_APP
    }

    data class ServiceState(
        val enabled: Boolean,
        val preset: VolumePreset,
        val supported: Boolean,
        val method: Method?,
        val activeSessions: Int,
        val activeApps: List<String>,
        val failedAnnouncements: Int,
        val fatalTitle: String?,
        val fatalMessage: String?,
        val outputLabel: String,
        val outputDigital: Boolean,
        val outputMissing: Boolean
    )

    private class SessionEntry(
        var effect: DynamicsProcessing,
        var appLabel: String
    )

    inner class LocalBinder : Binder() {
        fun getState(): ServiceState = currentState()

        fun addListener(listener: (ServiceState) -> Unit) {
            listeners.add(listener)
            listener(currentState())
        }

        fun removeListener(listener: (ServiceState) -> Unit) {
            listeners.remove(listener)
        }

        fun setEnabled(enabled: Boolean) = this@VolumeService.setEnabled(enabled)

        fun setPreset(preset: VolumePreset) = this@VolumeService.setPreset(preset)
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<(ServiceState) -> Unit>()

    private lateinit var prefs: Prefs
    private lateinit var audioManager: AudioManager

    private var enabled = true
    private var selectedPreset = VolumePreset.MEDIUM

    private var supported = false
    private var method: Method? = null
    private var fatalTitle: String? = null
    private var fatalMessage: String? = null
    private var failedAnnouncements = 0
    private var lastFailedSessionId = 0
    private var lastFailedAt = 0L

    private var globalEffect: DynamicsProcessing? = null
    private val sessions = LinkedHashMap<Int, SessionEntry>()
    private var sessionReceiver: BroadcastReceiver? = null

    private var outputInfo = AudioOutputInfo("Checking…", digital = false, noOutput = false)

    private var destroyed = false
    private var lastRecoveryRequest = 0L

    override fun onCreate() {
        super.onCreate()
        instance = this

        prefs = Prefs(this)
        enabled = prefs.enabled
        selectedPreset = prefs.preset
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        outputInfo = AudioOutputMonitor.read(this)

        createNotificationChannel()
        startForegroundCompat(buildNotification())

        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        setupProcessing()
        flushPendingSessionIntents()
        mainHandler.postDelayed(watchdogRunnable, WATCHDOG_INTERVAL_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SET_ENABLED -> setEnabled(
                intent.getBooleanExtra(EXTRA_ENABLED, enabled)
            )
            ACTION_SET_PRESET -> setPreset(
                VolumePreset.fromKey(intent.getStringExtra(EXTRA_PRESET))
            )
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        destroyed = true
        mainHandler.removeCallbacksAndMessages(null)
        try {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Throwable) {
            // Ignore: we are shutting down.
        }
        clearEffects()
        listeners.clear()
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------
    // Mode selection: global output first, per-app sessions as the fallback
    // ---------------------------------------------------------------------------------------

    private fun setupProcessing() {
        clearEffects()
        supported = false
        method = null
        fatalTitle = null
        fatalMessage = null
        failedAnnouncements = 0

        // DynamicsProcessing was introduced in Android 9 (API 28). Stop before touching it
        // on Android 8.x so the app can show a friendly message instead of crashing.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            fatalTitle = getString(R.string.unsupported_android_title)
            fatalMessage = getString(
                R.string.unsupported_android_message,
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT
            )
            publish()
            return
        }

        val effectListed = DspEngine.isAvailable()

        // 1) Preferred: the global output mix, audio session 0.
        val global = DspEngine.create(0, selectedPreset, enabled)
        if (global != null) {
            globalEffect = global
            watchGlobalControl(global)
            method = Method.GLOBAL
            supported = true
            Log.i(TAG, "Active method: GLOBAL (audio session 0)")
            publish()
            return
        }

        // If the effect does not exist at all, per-app mode cannot work either.
        if (!effectListed) {
            fatalTitle = getString(R.string.unsupported_effect_title)
            fatalMessage = getString(R.string.unsupported_effect_message)
            publish()
            return
        }

        // 2) Fallback: listen for apps announcing their own audio sessions.
        if (registerSessionReceiver()) {
            method = Method.PER_APP
            supported = true
            Log.i(TAG, "Active method: PER_APP (waiting for session announcements)")
        } else {
            fatalTitle = getString(R.string.unsupported_blocked_title)
            fatalMessage = getString(R.string.unsupported_blocked_message)
            Log.w(TAG, "Active method: none (both global and per-app modes unavailable)")
        }
        publish()
    }

    private fun registerSessionReceiver(): Boolean {
        if (sessionReceiver != null) return true

        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent != null) handleSessionBroadcast(intent)
            }
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                registerReceiver(receiver, filter)
            }
            sessionReceiver = receiver
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Could not register the audio session receiver", t)
            false
        }
    }

    private fun unregisterSessionReceiver() {
        val receiver = sessionReceiver ?: return
        sessionReceiver = null
        try {
            unregisterReceiver(receiver)
        } catch (_: Throwable) {
            // Already unregistered.
        }
    }

    // ---------------------------------------------------------------------------------------
    // Per-app fallback
    // ---------------------------------------------------------------------------------------

    /** Called by the context-registered receiver and by SessionAnnounceReceiver. */
    private fun handleSessionBroadcast(intent: Intent) {
        if (method != Method.PER_APP) return
        when (intent.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> onSessionOpened(intent)
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> onSessionClosed(intent)
        }
    }

    private fun onSessionOpened(intent: Intent) {
        val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
        if (sessionId <= 0) {
            Log.w(TAG, "Ignoring session announcement with invalid id $sessionId")
            return
        }

        val requestedPackage = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME)
            ?.trim()
            .orEmpty()
        if (requestedPackage == packageName) return

        val label = appLabelFor(requestedPackage)

        // Both the dynamic receiver and the manifest receiver can see the same explicit
        // broadcast. Treat a repeated OPEN for an already-tracked session as a no-op.
        val existing = sessions[sessionId]
        if (existing != null) {
            if (existing.appLabel != label) {
                existing.appLabel = label
                publish()
            }
            return
        }

        if (sessions.size >= MAX_SESSIONS) {
            val oldest = sessions.keys.firstOrNull() ?: return
            removeSession(oldest)
        }

        val effect = DspEngine.create(sessionId, selectedPreset, enabled)
        if (effect == null) {
            // The dynamic receiver and the manifest receiver can both deliver the same
            // broadcast; count a failed announcement only once.
            val now = SystemClock.elapsedRealtime()
            if (lastFailedSessionId != sessionId || now - lastFailedAt > 1_000L) {
                lastFailedSessionId = sessionId
                lastFailedAt = now
                failedAnnouncements++
                Log.w(TAG, "Could not attach to $label (session $sessionId)")
                publish()
            }
            return
        }

        sessions[sessionId] = SessionEntry(effect, label)
        lastFailedSessionId = 0
        lastFailedAt = 0L
        watchSessionControl(sessionId, effect)
        failedAnnouncements = 0
        Log.i(TAG, "Attached per-app effect to $label (session $sessionId)")
        publish()
    }

    private fun onSessionClosed(intent: Intent) {
        val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
        if (sessionId <= 0) return
        if (removeSession(sessionId)) {
            Log.i(TAG, "Closed per-app effect for session $sessionId")
            publish()
        }
    }

    private fun watchSessionControl(sessionId: Int, effect: DynamicsProcessing) {
        try {
            effect.setControlStatusListener { _, hasControl ->
                if (!hasControl) {
                    mainHandler.post {
                        val current = sessions[sessionId]
                        if (current != null && current.effect === effect) {
                            Log.w(TAG, "Lost control of per-app session $sessionId")
                            removeSession(sessionId)
                            failedAnnouncements++
                            publish()
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not watch control state for session $sessionId", t)
        }
    }

    private fun removeSession(sessionId: Int): Boolean {
        val entry = sessions.remove(sessionId) ?: return false
        DspEngine.release(entry.effect)
        return true
    }

    private fun appLabelFor(packageName: String): String {
        if (packageName.isBlank()) return "Unknown app"
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString().ifBlank { packageName }.take(48)
        } catch (_: Throwable) {
            packageName.take(48)
        }
    }

    // ---------------------------------------------------------------------------------------
    // Applying On/Off and presets
    // ---------------------------------------------------------------------------------------

    private fun setEnabled(value: Boolean) {
        if (!supported) {
            publish()
            return
        }
        if (enabled == value) return
        enabled = value
        prefs.enabled = value
        applyCurrentSettings()
        publish()
    }

    private fun setPreset(preset: VolumePreset) {
        if (!supported) {
            publish()
            return
        }
        if (selectedPreset == preset) return
        selectedPreset = preset
        prefs.preset = preset
        applyCurrentSettings()
        publish()
    }

    private fun applyCurrentSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return

        if (method == Method.GLOBAL) {
            val effect = globalEffect
            if (effect != null && !DspEngine.apply(effect, selectedPreset, enabled)) {
                Log.w(TAG, "Could not update the global effect; will re-attach")
                scheduleRecovery()
            }
        }

        for ((sessionId, entry) in sessions.entries.toList()) {
            if (!DspEngine.apply(entry.effect, selectedPreset, enabled)) {
                Log.w(TAG, "Could not update session $sessionId; dropping it")
                removeSession(sessionId)
                failedAnnouncements++
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Watchdog and recovery
    // ---------------------------------------------------------------------------------------

    private val recoverRunnable = Runnable {
        if (destroyed || !supported || method != Method.GLOBAL) return@Runnable
        Log.i(TAG, "Re-attaching global effect")
        setupProcessing()
    }

    private fun scheduleRecovery() {
        if (destroyed) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRecoveryRequest < 1_000L) return
        lastRecoveryRequest = now
        mainHandler.removeCallbacks(recoverRunnable)
        mainHandler.postDelayed(recoverRunnable, 750L)
    }

    private fun watchGlobalControl(effect: DynamicsProcessing) {
        try {
            effect.setControlStatusListener { _, hasControl ->
                if (!hasControl) {
                    mainHandler.post {
                        if (globalEffect === effect) scheduleRecovery()
                    }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Could not watch global effect control state", t)
        }
    }

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            try {
                watchdogTick()
            } finally {
                if (!destroyed) mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private fun watchdogTick() {
        if (!supported || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        when (method) {
            Method.GLOBAL -> {
                val effect = globalEffect
                if (effect == null || !DspEngine.hasControl(effect)) {
                    Log.w(TAG, "Watchdog: global effect missing or lost control")
                    scheduleRecovery()
                }
            }
            Method.PER_APP -> auditSessions()
            null -> Unit
        }
    }

    private fun auditSessions() {
        if (sessions.isEmpty()) return
        var changed = false

        for ((sessionId, entry) in sessions.entries.map { it.key to it.value }) {
            if (DspEngine.hasControl(entry.effect)) continue

            Log.w(TAG, "Watchdog: session $sessionId lost control; trying to re-attach")
            val replacement = DspEngine.create(sessionId, selectedPreset, enabled)
            if (replacement != null) {
                DspEngine.release(entry.effect)
                entry.effect = replacement
                watchSessionControl(sessionId, replacement)
            } else {
                removeSession(sessionId)
                failedAnnouncements++
            }
            changed = true
        }

        if (changed) publish()
    }

    private fun clearEffects() {
        unregisterSessionReceiver()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            globalEffect = null
            sessions.clear()
            return
        }

        globalEffect?.let { DspEngine.release(it) }
        globalEffect = null

        sessions.values.forEach { DspEngine.release(it.effect) }
        sessions.clear()
    }

    private fun flushPendingSessionIntents() {
        val queued = synchronized(pendingSessionIntents) {
            val copy = pendingSessionIntents.toList()
            pendingSessionIntents.clear()
            copy
        }
        queued.forEach { handleSessionBroadcast(it) }
    }

    // ---------------------------------------------------------------------------------------
    // Audio output monitoring (for unsupported-output messages)
    // ---------------------------------------------------------------------------------------

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputInfo()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshOutputInfo()
        }
    }

    private fun refreshOutputInfo() {
        val info = AudioOutputMonitor.read(this)
        if (info != outputInfo) {
            outputInfo = info
            publish()
        }
    }

    // ---------------------------------------------------------------------------------------
    // State, listeners and notification
    // ---------------------------------------------------------------------------------------

    private fun currentState(): ServiceState {
        val apps = sessions.values.map { it.appLabel }.distinct()
        return ServiceState(
            enabled = enabled,
            preset = selectedPreset,
            supported = supported,
            method = method,
            activeSessions = sessions.size,
            activeApps = apps,
            failedAnnouncements = failedAnnouncements,
            fatalTitle = fatalTitle,
            fatalMessage = fatalMessage,
            outputLabel = outputInfo.label,
            outputDigital = outputInfo.digital,
            outputMissing = outputInfo.noOutput
        )
    }

    private fun publish() {
        if (destroyed) return
        val state = currentState()
        for (listener in listeners.toList()) {
            try {
                listener(state)
            } catch (t: Throwable) {
                Log.w(TAG, "A screen listener failed", t)
            }
        }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification(state))
        } catch (t: Throwable) {
            Log.w(TAG, "Could not update notification", t)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun notificationSummary(state: ServiceState): Pair<String, String> {
        val title = when {
            !state.supported && state.fatalTitle != null -> "EvenVolume · not supported"
            !state.supported -> "EvenVolume · starting…"
            state.enabled -> "EvenVolume is on · ${state.preset.title}"
            else -> "EvenVolume is off"
        }
        val text = when {
            !state.supported -> state.fatalTitle ?: getString(R.string.notification_starting)
            state.method == Method.GLOBAL ->
                if (state.enabled) "Global output · all apps" else "Paused · global output"
            state.method == Method.PER_APP -> when {
                !state.enabled -> "Paused · per-app mode"
                state.activeSessions > 0 -> "Per-app mode · ${state.activeSessions} active"
                else -> "Per-app mode · waiting for an app"
            }
            else -> getString(R.string.app_name)
        }
        return title to text
    }

    private fun buildNotification(state: ServiceState = currentState()): Notification {
        val (title, text) = notificationSummary(state)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_evenvolume)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val TAG = "EvenVolume"
        private const val CHANNEL_ID = "evenvolume_status"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_SESSIONS = 12
        private const val WATCHDOG_INTERVAL_MS = 15_000L

        const val ACTION_SET_ENABLED = "com.example.evenvolume.action.SET_ENABLED"
        const val ACTION_SET_PRESET = "com.example.evenvolume.action.SET_PRESET"
        const val EXTRA_ENABLED = "enabled"
        const val EXTRA_PRESET = "preset"

        @Volatile
        private var instance: VolumeService? = null

        /** Announcements that arrived while the service was not running yet. */
        private val pendingSessionIntents = ArrayDeque<Intent>()

        /** Starts (or keeps) the foreground service running. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, VolumeService::class.java))
        }

        fun isRunning(): Boolean = instance != null

        /**
         * Used by the manifest-declared SessionAnnounceReceiver. If the service is not
         * running yet, the announcement is remembered and replayed once processing is set up.
         */
        fun dispatchSessionBroadcast(intent: Intent) {
            val service = instance
            if (service != null) {
                service.handleSessionBroadcast(intent)
            } else {
                synchronized(pendingSessionIntents) {
                    if (pendingSessionIntents.size >= 16) pendingSessionIntents.removeFirst()
                    pendingSessionIntents.addLast(Intent(intent))
                }
            }
        }
    }
}
