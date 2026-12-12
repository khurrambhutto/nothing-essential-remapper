// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DetectorState(
    val serviceConnected: Boolean = false,
    val isCapturing: Boolean = false,
    val observations: List<KeyObservation> = emptyList(),
    val gestures: List<GestureObservation> = emptyList(),
    val actionsEnabled: Boolean = false,
    val backgroundEnabled: Boolean = false,
    val unlocked: Boolean = false,
    val flashlightAvailable: Boolean = false,
    val mappings: Map<GestureType, ButtonAction> = emptyMap(),
    val actionError: String? = null,
    val controlError: String? = null,
)

/** Main-thread runtime shared by the activity and system-bound accessibility service. */
object CaptureMonitor {
    private val handler = Handler(Looper.getMainLooper())
    private val session = CaptureSession(SystemClock::uptimeMillis)
    private val recognizer = GestureRecognizer(SystemClock::uptimeMillis)
    private val mutableState = MutableStateFlow(DetectorState())
    val state = mutableState.asStateFlow()
    private var foreground = false
    private var startedAt = 0L
    private var gestures: List<GestureObservation> = emptyList()
    private var launch: ((ButtonAction) -> String?)? = null
    private var toggleFlashlight: (() -> Unit)? = null
    private var stopFlashlight: (() -> Unit)? = null
    private var setKeyFiltering: ((Boolean) -> Unit)? = null
    private var checkUnlocked: (() -> Boolean)? = null
    private var flashlightReady: (() -> Boolean)? = null
    private var settings: ControlSettings? = null
    private val wakeChecks = mutableListOf<Runnable>()
    private val timeout = Runnable { stopCapture() }
    private val gestureTick = Runnable {
        refreshEnvironment()
        if (policy.canRecognize) {
            recordGestures(recognizer.advance())
            publish()
            scheduleGestureTick()
        } else recognizer.cancel()
    }

    private val policy: MonitoringPolicy
        get() = mutableState.value.let {
            MonitoringPolicy(foreground, it.unlocked, session.isCapturing, it.backgroundEnabled, it.actionsEnabled)
        }
    val mayInterceptButton: Boolean get() = policy.canAct

    fun configure(settings: ControlSettings) {
        this.settings = settings
        if (settings is SavedControlSettings) {
            mutableState.value = mutableState.value.copy(mappings = settings.mappings())
        }
    }

    fun assign(gesture: GestureType, action: ButtonAction) {
        val store = settings as? SavedControlSettings ?: return
        if (!store.save(gesture, action)) {
            mutableState.value = mutableState.value.copy(controlError = "Could not save action. Try again.")
            return
        }
        handler.removeCallbacks(gestureTick)
        recognizer.cancel()
        val updated = mutableState.value.mappings + (gesture to action)
        if (ButtonAction.Torch !in updated.values) stopFlashlight?.invoke()
        mutableState.value = mutableState.value.copy(mappings = updated, actionError = null, controlError = null)
    }

    fun connected(
        setFiltering: (Boolean) -> Unit,
        unlocked: () -> Boolean,
        toggle: () -> Unit,
        cleanup: () -> Unit,
        flashlightAvailable: () -> Boolean,
        open: (ButtonAction) -> String? = { null },
    ) {
        launch = open
        setKeyFiltering = setFiltering
        checkUnlocked = unlocked
        toggleFlashlight = toggle
        stopFlashlight = cleanup
        flashlightReady = flashlightAvailable
        val restore = settings?.backgroundEnabled == true
        startedAt = SystemClock.uptimeMillis()
        mutableState.value = mutableState.value.copy(
            serviceConnected = true, actionsEnabled = restore, backgroundEnabled = restore,
        )
        refreshEnvironment()
        if (!mutableState.value.unlocked) onScreenWake()
    }

    fun disconnected() {
        resetMonitoring()
        mutableState.value = mutableState.value.copy(actionsEnabled = false)
        launch = null
        setKeyFiltering = null
        toggleFlashlight = null
        stopFlashlight = null
        checkUnlocked = null
        flashlightReady = null
        mutableState.value = mutableState.value.copy(serviceConnected = false, unlocked = false, flashlightAvailable = false)
    }

    fun refreshEnvironment() {
        val unlocked = checkUnlocked?.invoke() == true
        val available = flashlightReady?.invoke() == true
        if (available != mutableState.value.flashlightAvailable &&
            mutableState.value.mappings.values.all { it == ButtonAction.None || it == ButtonAction.Torch }) {
            handler.removeCallbacks(gestureTick)
            recognizer.cancel()
        }
        if (!unlocked && mutableState.value.unlocked) {
            handler.removeCallbacks(timeout)
            handler.removeCallbacks(gestureTick)
            recognizer.cancel()
            session.clear()
            stopFlashlight?.invoke()
        }
        mutableState.value = mutableState.value.copy(unlocked = unlocked, flashlightAvailable = available)
        if (unlocked || (!mutableState.value.backgroundEnabled && !foreground)) cancelWakeChecks()
        publish()
    }

    /** Entry point for a SCREEN_ON transition, separate from ordinary state checks. */
    fun onScreenWake() {
        cancelWakeChecks()
        refreshEnvironment()
        if ((!mutableState.value.backgroundEnabled && !foreground) || mutableState.value.unlocked) return
        // SCREEN_ON can precede keyguard dismissal without a later USER_PRESENT event.
        // A bounded transition check avoids permanently paused mode and idle polling.
        for (delay in listOf(100L, 300L, 750L, 1_500L, 3_000L)) {
            val check = Runnable { refreshEnvironment() }
            wakeChecks += check
            handler.postDelayed(check, delay)
        }
    }

    fun onScreenSleep() {
        cancelWakeChecks()
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(gestureTick)
        recognizer.cancel()
        session.clear()
        stopFlashlight?.invoke()
        mutableState.value = mutableState.value.copy(unlocked = false)
        publish()
    }

    private fun cancelWakeChecks() {
        wakeChecks.forEach { handler.removeCallbacks(it) }
        wakeChecks.clear()
    }

    fun setForeground(value: Boolean) {
        foreground = value
        refreshEnvironment()
        if (value && !mutableState.value.unlocked) onScreenWake()
        if (!value && !mutableState.value.backgroundEnabled) {
            resetMonitoring()
            mutableState.value = mutableState.value.copy(actionsEnabled = false)
            publish()
        } else if (!value) {
            // Leave only the confirmed-key background listener, not raw diagnostics.
            handler.removeCallbacks(timeout)
            session.clear()
            publish()
        }
    }

    fun setActionsEnabled(enabled: Boolean) {
        stop()
        mutableState.value = mutableState.value.copy(
            actionsEnabled = enabled && foreground && mutableState.value.unlocked && toggleFlashlight != null,
        )
        publish()
    }

    fun setBackgroundEnabled(enabled: Boolean) {
        val eligible = foreground && mutableState.value.serviceConnected && mutableState.value.actionsEnabled &&
            checkUnlocked?.invoke() == true
        if (!enabled) {
            stop()
            return
        }
        if (eligible && saveBackground(true)) {
            resetMonitoring()
            startedAt = SystemClock.uptimeMillis()
            gestures = emptyList()
            session.clear()
            mutableState.value = mutableState.value.copy(backgroundEnabled = true)
            publish()
        }
    }

    fun start() {
        refreshEnvironment()
        if (!foreground || !mutableState.value.serviceConnected || !mutableState.value.unlocked) return
        stopCapture()
        gestures = emptyList()
        startedAt = SystemClock.uptimeMillis()
        session.start()
        publish()
        handler.postDelayed(timeout, 15_000L)
    }

    /** Stops either mode; the user may explicitly start a new one. */
    fun stop() {
        saveBackground(false)
        resetMonitoring()
        mutableState.value = mutableState.value.copy(actionsEnabled = false)
        publish()
    }

    private fun saveBackground(enabled: Boolean): Boolean {
        val saved = settings?.saveBackgroundEnabled(enabled) == true
        mutableState.value = mutableState.value.copy(
            controlError = if (saved) null else "Could not save button control. Open the app and try again.",
        )
        return saved
    }

    /** Temporary service loss never changes the saved opt-in. */
    private fun resetMonitoring() {
        cancelWakeChecks()
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(gestureTick)
        recognizer.cancel()
        session.clear()
        mutableState.value = mutableState.value.copy(backgroundEnabled = false, actionError = null)
        stopFlashlight?.invoke()
        publish()
    }

    private fun stopCapture() {
        handler.removeCallbacks(timeout)
        handler.removeCallbacks(gestureTick)
        recognizer.cancel()
        session.clear()
        if (!mutableState.value.backgroundEnabled) stopFlashlight?.invoke()
        publish()
    }

    fun interrupted() {
        stopCapture()
        stopFlashlight?.invoke()
        refreshEnvironment()
    }

    fun clear() {
        stopCapture()
        session.clear()
        gestures = emptyList()
        publish()
    }

    fun observe(
        keyCode: Int, scanCode: Int, keyName: String, edge: KeyEdge, repeatCount: Int,
        isTypingKey: Boolean, isVirtual: Boolean, isExcludedKey: Boolean, isCanceled: Boolean = false,
    ) {
        refreshEnvironment()
        if (!policy.canRecognize || isTypingKey || isVirtual || isExcludedKey) return
        if (policy.canRecordRaw) {
            session.observe(keyCode, scanCode, keyName, edge, repeatCount, false, false, false)
        }
        if (CmfTestKey.matches(keyCode, scanCode)) {
            if (isCanceled) recognizer.cancel()
            else recordGestures(recognizer.onEdge(edge, repeatCount))
            scheduleGestureTick()
        }
        publish()
    }

    private fun recordGestures(types: List<GestureType>) {
        for (type in types) {
            gestures = (listOf(GestureObservation(type, SystemClock.uptimeMillis() - startedAt)) + gestures).take(16)
            // Recheck lock state at execution, including delayed single/long callbacks.
            if (!mayInterceptButton || checkUnlocked?.invoke() != true) continue
            val error = when (val action = mutableState.value.mappings[type] ?: ButtonAction.None) {
                ButtonAction.None -> null
                ButtonAction.Torch -> if (flashlightReady?.invoke() == true) {
                    toggleFlashlight?.invoke()
                    null
                } else "Flashlight unavailable. Close the camera and retry."
                else -> launch?.invoke(action)
            }
            mutableState.value = mutableState.value.copy(actionError = error)
        }
    }

    private fun scheduleGestureTick() {
        handler.removeCallbacks(gestureTick)
        recognizer.nextDeadlineMs?.let {
            handler.postDelayed(gestureTick, (it - SystemClock.uptimeMillis()).coerceAtLeast(1L))
        }
    }

    private fun publish() {
        mutableState.value = mutableState.value.copy(
            isCapturing = session.isCapturing, observations = session.observations, gestures = gestures,
        )
        // Keep receiving the confirmed key while background mode is armed. If an unlock
        // broadcast is missed, the next DOWN rechecks the real device state. Locked input
        // still passes through without recognition, raw recording, or action execution.
        setKeyFiltering?.invoke(policy.canRecognize || mutableState.value.backgroundEnabled)
    }
}
