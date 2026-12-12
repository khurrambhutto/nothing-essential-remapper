// SPDX-License-Identifier: GPL-3.0-only
package org.nothingessential.detector

import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.provider.Settings
import android.os.Looper
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** Host JVM tests of the real monitor, Handler deadlines, and lifecycle boundaries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
class CaptureMonitorLifecycleTest {
    private var unlocked = true
    private var filtering = false
    private var toggles = 0
    private val launches = mutableListOf<ButtonAction>()
    private var lightOn = false
    private var unlockChecks = 0
    private var flashlightAvailable = true
    private lateinit var settings: SavedControlSettings

    @Before fun connectAndArm() {
        settings = SavedControlSettings(RuntimeEnvironment.getApplication())
        settings.saveBackgroundEnabled(false)
        settings.save(GestureType.DOUBLE_PRESS, ButtonAction.Torch)
        CaptureMonitor.configure(settings)
        CaptureMonitor.stop()
        CaptureMonitor.disconnected()
        CaptureMonitor.clear()
        connect()
        CaptureMonitor.setForeground(true)
        CaptureMonitor.setActionsEnabled(true)
        CaptureMonitor.setBackgroundEnabled(true)
        assertTrue(filtering)
    }

    private fun connect() {
        CaptureMonitor.connected(
            setFiltering = { filtering = it }, unlocked = { unlockChecks++; unlocked },
            toggle = { toggles++; lightOn = !lightOn }, cleanup = { lightOn = false },
            flashlightAvailable = { flashlightAvailable },
            open = { launches += it; null },
        )
    }

    @After fun cleanup() {
        CaptureMonitor.stop()
        CaptureMonitor.disconnected()
        CaptureMonitor.clear()
        CaptureMonitor.setForeground(false)
    }

    private fun waitMs(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun edge(edge: KeyEdge) = CaptureMonitor.observe(0, 250, "KEYCODE_UNKNOWN", edge, 0, false, false, false)
    private fun click() { edge(KeyEdge.DOWN); waitMs(80); edge(KeyEdge.UP) }
    private fun doubleClick() { click(); waitMs(100); click() }
    private fun lock() { unlocked = false; CaptureMonitor.refreshEnvironment() }
    private fun unlock() { unlocked = true; CaptureMonitor.refreshEnvironment() }

    @Test fun `background works after activity pause and beyond diagnostic timeout without raw logs`() {
        CaptureMonitor.setForeground(false)
        waitMs(16_000)
        doubleClick()
        assertEquals(1, toggles)
        assertTrue(lightOn)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        assertTrue(CaptureMonitor.state.value.observations.isEmpty())
    }

    @Test fun `lock turns light off but retains armed mode and resumes after unlock`() {
        CaptureMonitor.setForeground(false)
        doubleClick()
        assertTrue(lightOn)
        lock()
        assertFalse(lightOn)
        assertTrue(filtering)
        assertFalse(CaptureMonitor.mayInterceptButton)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        doubleClick()
        assertEquals(1, toggles)
        unlock()
        assertTrue(filtering)
        doubleClick()
        assertEquals(2, toggles)
        assertTrue(lightOn)
    }

    @Test fun `pending single before lock never combines with a press after unlock`() {
        click()
        lock()
        waitMs(1_000)
        unlock()
        click()
        waitMs(301)
        assertEquals(0, toggles)
        assertEquals(listOf(GestureType.SINGLE_PRESS), CaptureMonitor.state.value.gestures.map { it.type })
    }

    @Test fun `holding across lock does not emit a stale long or release click`() {
        edge(KeyEdge.DOWN)
        waitMs(599)
        lock()
        waitMs(1_000)
        unlock()
        edge(KeyEdge.UP)
        waitMs(1_000)
        assertTrue(CaptureMonitor.state.value.gestures.isEmpty())
        assertEquals(0, toggles)
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `master switch disarms mode and it does not resume on unlock`() {
        CaptureMonitor.setForeground(false)
        doubleClick()
        CaptureMonitor.stop()
        assertFalse(lightOn)
        assertFalse(filtering)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        lock(); unlock(); doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `enabled background control resumes on service reconnection`() {
        doubleClick()
        CaptureMonitor.disconnected()
        assertFalse(lightOn)
        CaptureMonitor.setForeground(false)
        connect()
        assertTrue(CaptureMonitor.state.value.actionsEnabled)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        assertTrue(filtering)
        doubleClick()
        assertEquals(2, toggles)
    }

    @Test fun `foreground capture still stops and cleans up on leaving without background mode`() {
        CaptureMonitor.setBackgroundEnabled(false)
        CaptureMonitor.setActionsEnabled(true)
        CaptureMonitor.start()
        doubleClick()
        assertTrue(lightOn)
        CaptureMonitor.setForeground(false)
        assertFalse(lightOn)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        assertFalse(CaptureMonitor.state.value.isCapturing)
        assertFalse(filtering)
    }

    @Test fun `locked and unarmed starts cannot arm background mode`() {
        CaptureMonitor.stop()
        lock()
        CaptureMonitor.setBackgroundEnabled(true)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        unlock()
        CaptureMonitor.setBackgroundEnabled(true)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
    }

    @Test fun `late unlock after screen on resumes without a later user present broadcast`() {
        CaptureMonitor.setForeground(false)
        lock()
        CaptureMonitor.onScreenWake() // SCREEN_ON arrives while keyguard still reports locked.
        waitMs(120)
        unlocked = true // Actual OS state changes, but no later broadcast is delivered.
        waitMs(3_000)
        assertTrue("Background mode must not stay stuck paused after a wake transition", CaptureMonitor.state.value.unlocked)
        assertTrue(filtering)
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `wake checks remain bounded and never enable actions while still locked`() {
        CaptureMonitor.setForeground(false)
        lock()
        CaptureMonitor.onScreenWake()
        waitMs(3_100)
        val checksAfterTransition = unlockChecks
        assertFalse(CaptureMonitor.state.value.unlocked)
        assertTrue(filtering)
        assertFalse(CaptureMonitor.mayInterceptButton)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        waitMs(60_000)
        assertEquals(checksAfterTransition, unlockChecks)
        assertEquals(0, toggles)
    }

    @Test fun `Stop cancels scheduled wake recovery and does not silently rearm`() {
        lock()
        CaptureMonitor.onScreenWake()
        CaptureMonitor.setActionsEnabled(false)
        val checksAfterStop = unlockChecks
        unlocked = true
        waitMs(4_000)
        assertEquals(checksAfterStop, unlockChecks)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        assertFalse(filtering)
        assertEquals(0, toggles)
    }

    @Test fun `screen sleep cancels an earlier wake transition`() {
        lock()
        CaptureMonitor.onScreenWake()
        CaptureMonitor.onScreenSleep()
        val checksAfterSleep = unlockChecks
        waitMs(4_000)
        assertEquals(checksAfterSleep, unlockChecks)
        assertTrue(filtering)
        assertFalse(CaptureMonitor.mayInterceptButton)
    }

    @Test fun `foreground wake restores ready state without rearming disabled actions`() {
        CaptureMonitor.setActionsEnabled(false)
        CaptureMonitor.setForeground(false)
        lock()
        CaptureMonitor.setForeground(true)
        waitMs(120)
        unlocked = true
        waitMs(3_000)
        assertTrue(CaptureMonitor.state.value.unlocked)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        assertFalse(filtering)
    }

    @Test fun `restoration from a new settings instance works without an activity and waits for unlock`() {
        doubleClick()
        CaptureMonitor.disconnected()
        CaptureMonitor.setForeground(false)
        unlocked = false
        CaptureMonitor.configure(SavedControlSettings(RuntimeEnvironment.getApplication()))
        connect()
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        assertFalse(CaptureMonitor.state.value.isCapturing)
        assertTrue(filtering)
        assertFalse(CaptureMonitor.mayInterceptButton)
        assertFalse(lightOn)
        doubleClick()
        assertEquals(1, toggles)
        unlock()
        doubleClick()
        assertEquals(2, toggles)
    }

    @Test fun `Stop survives disconnect and restart even when delivered without a service`() {
        CaptureMonitor.disconnected()
        CaptureMonitor.setForeground(false)
        CaptureMonitor.stop()
        assertFalse(SavedControlSettings(RuntimeEnvironment.getApplication()).backgroundEnabled)
        connect()
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        doubleClick()
        assertEquals(0, toggles)
    }

    @Test fun `no saved opt in means reconnect stays disabled`() {
        CaptureMonitor.stop()
        CaptureMonitor.disconnected()
        connect()
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        assertFalse(filtering)
    }

    @Test fun `flashlight startup and temporary unavailability preserve saved control`() {
        CaptureMonitor.disconnected()
        CaptureMonitor.setForeground(false)
        flashlightAvailable = false
        connect()
        assertTrue(settings.backgroundEnabled)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        assertTrue(CaptureMonitor.mayInterceptButton)
        doubleClick()
        assertEquals(0, toggles)
        flashlightAvailable = true
        CaptureMonitor.refreshEnvironment()
        doubleClick()
        assertEquals(1, toggles)
        assertTrue(CaptureMonitor.mayInterceptButton)
    }

    @Test fun `capture expiration never disables saved background control`() {
        CaptureMonitor.start()
        waitMs(16_000)
        assertFalse(CaptureMonitor.state.value.isCapturing)
        assertTrue(settings.backgroundEnabled)
        assertTrue(CaptureMonitor.state.value.backgroundEnabled)
        CaptureMonitor.setForeground(false)
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `failed settings write cannot enable background control`() {
        CaptureMonitor.stop()
        CaptureMonitor.setActionsEnabled(true)
        CaptureMonitor.configure(object : ControlSettings {
            override val backgroundEnabled = false
            override fun saveBackgroundEnabled(enabled: Boolean) = false
        })
        CaptureMonitor.setBackgroundEnabled(true)
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
        assertTrue(CaptureMonitor.state.value.controlError != null)
        CaptureMonitor.configure(settings)
    }

    @Test fun `service interruption clears pending input without forgetting background mode`() {
        click()
        CaptureMonitor.interrupted()
        assertTrue(settings.backgroundEnabled)
        assertTrue(filtering)
        click()
        waitMs(301)
        assertEquals(0, toggles)
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `leaving activity before service reconnect cannot erase saved opt in`() {
        CaptureMonitor.disconnected()
        CaptureMonitor.setForeground(false)
        assertTrue(settings.backgroundEnabled)
        connect()
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `Stop button keeps control off after reconnect`() {
        doubleClick()
        CaptureMonitor.stop()
        assertFalse(settings.backgroundEnabled)
        assertFalse(lightOn)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        CaptureMonitor.disconnected()
        connect()
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `presses across flashlight unavailability cannot complete a stale double`() {
        click()
        flashlightAvailable = false
        CaptureMonitor.refreshEnvironment()
        click()
        flashlightAvailable = true
        CaptureMonitor.refreshEnvironment()
        click()
        waitMs(301)
        assertEquals(0, toggles)
        doubleClick()
        assertEquals(1, toggles)
    }

    @Test fun `first physical double after late unlock recovers when unlock broadcast is missed`() {
        CaptureMonitor.setForeground(false)
        lock()
        CaptureMonitor.onScreenWake()
        waitMs(4_000)
        unlocked = true // Unlock happens after all wake retries, with no USER_PRESENT broadcast.
        // The Android service only receives this input if key filtering remains requested.
        if (filtering) doubleClick()
        assertEquals(1, toggles)
        assertTrue(CaptureMonitor.state.value.unlocked)
    }

    @Test fun `restore stops owned light and saves off before opening Essential Space settings`() {
        doubleClick()
        assertTrue(lightOn)
        var opened = false
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) {
                assertFalse(lightOn)
                assertFalse(settings.backgroundEnabled)
                assertFalse(CaptureMonitor.state.value.actionsEnabled)
                assertFalse(CaptureMonitor.state.value.backgroundEnabled)
                assertFalse(filtering)
                assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
                assertEquals("package:com.nothing.ntessentialspace", intent.dataString)
                opened = true
            }
        }
        assertEquals(null, EssentialApp.Space.openSettings(context, restore = true))
        assertTrue(opened)
        CaptureMonitor.disconnected()
        connect()
        assertFalse(CaptureMonitor.state.value.backgroundEnabled)
    }

    @Test fun `missing settings screen gives manual restore instructions and stays stopped`() {
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
        }
        val error = EssentialApp.Space.openSettings(context, restore = true)
        assertTrue(error?.contains("Essential Space") == true)
        assertTrue(error?.contains("Enable") == true)
        assertFalse(settings.backgroundEnabled)
        assertFalse(filtering)
    }

    @Test fun `restore does not open settings if saving Stop fails`() {
        var opened = false
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) { opened = true }
        }
        CaptureMonitor.configure(object : ControlSettings {
            override val backgroundEnabled = true
            override fun saveBackgroundEnabled(enabled: Boolean) = false
        })
        val error = EssentialApp.Space.openSettings(context, restore = true)
        assertFalse(opened)
        assertTrue(error?.contains("save") == true)
        assertFalse(CaptureMonitor.state.value.actionsEnabled)
        CaptureMonitor.configure(settings)
    }

    private val app = ButtonAction.App(android.content.ComponentName("example.app", "example.app.Main"))

    @Test fun `fresh install has no actions and does not reuse legacy opt in`() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("button_control", 0).edit().clear().putBoolean("background_enabled", true).commit()
        val fresh = SavedControlSettings(context)
        assertFalse(fresh.backgroundEnabled)
        assertTrue(fresh.mappings().values.all { it == ButtonAction.None })
        assertEquals(ButtonAction.None, ButtonAction.decode("corrupt"))
    }

    @Test fun `saved single double and long actions dispatch independently without activity`() {
        CaptureMonitor.assign(GestureType.SINGLE_PRESS, ButtonAction.Torch)
        CaptureMonitor.assign(GestureType.DOUBLE_PRESS, app)
        CaptureMonitor.assign(GestureType.LONG_PRESS, ButtonAction.Camera)
        CaptureMonitor.setForeground(false)
        CaptureMonitor.disconnected()
        CaptureMonitor.configure(SavedControlSettings(RuntimeEnvironment.getApplication()))
        connect()
        click()
        waitMs(301)
        assertEquals(1, toggles)
        doubleClick()
        edge(KeyEdge.DOWN)
        waitMs(700)
        edge(KeyEdge.UP)
        waitMs(301)
        assertEquals(listOf(app, ButtonAction.Camera), launches)
        assertEquals(1, toggles)
    }

    @Test fun `unassigned presses stay intercepted while an unavailable torch cannot block other actions`() {
        flashlightAvailable = false
        CaptureMonitor.assign(GestureType.SINGLE_PRESS, app)
        CaptureMonitor.assign(GestureType.LONG_PRESS, ButtonAction.Camera)
        doubleClick()
        assertTrue(CaptureMonitor.mayInterceptButton)
        assertEquals(0, toggles)
        click()
        waitMs(301)
        edge(KeyEdge.DOWN)
        waitMs(610)
        edge(KeyEdge.UP)
        assertEquals(listOf(app, ButtonAction.Camera), launches)
        CaptureMonitor.assign(GestureType.SINGLE_PRESS, ButtonAction.None)
        click()
        waitMs(301)
        assertEquals(2, launches.size)
    }

    @Test fun `reassignment lock and Stop cancel pending launches`() {
        CaptureMonitor.assign(GestureType.SINGLE_PRESS, app)
        click()
        CaptureMonitor.assign(GestureType.SINGLE_PRESS, ButtonAction.Camera)
        waitMs(310)
        click()
        unlocked = false
        waitMs(310)
        unlock()
        click()
        CaptureMonitor.stop()
        waitMs(310)
        assertTrue(launches.isEmpty())
        assertEquals(ButtonAction.Camera, settings.mappings()[GestureType.SINGLE_PRESS])
    }

    @Test fun `launch intents are restricted to the selected launcher or the camera`() {
        val context = RuntimeEnvironment.getApplication()
        assertEquals(null, context.openTarget(app))
        val intent = shadowOf(context).nextStartedActivity
        assertEquals(app.component, intent.component)
        assertTrue(intent.hasCategory(Intent.CATEGORY_LAUNCHER))
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(null, context.openTarget(ButtonAction.Camera))
        assertEquals(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, shadowOf(context).nextStartedActivity.action)
    }

    @Test fun `only confirmed phone model skips key verification`() {
        assertTrue(knownButton("Nothing", "A001"))
        assertFalse(knownButton("Nothing", "other"))
        assertFalse(knownButton("other", "A001"))
    }

    @Test fun `recorder app info requires saved Stop and leaves mappings intact`() {
        doubleClick()
        val context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun startActivity(intent: Intent) {
                assertFalse(lightOn)
                assertFalse(settings.backgroundEnabled)
                assertEquals("package:com.nothing.ntessentialrecorder", intent.dataString)
                assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
            }
        }
        assertEquals(null, EssentialApp.Recorder.openSettings(context, restore = true))
        assertEquals(ButtonAction.Torch, settings.mappings()[GestureType.DOUBLE_PRESS])
        assertFalse(CaptureMonitor.mayInterceptButton)
    }

    @Test fun `blocked pairing notifications do not disable remapping or restore a stopped session`() {
        val context = RuntimeEnvironment.getApplication()
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(PairingService.allowed(context))
        CaptureMonitor.setForeground(false)
        CaptureMonitor.disconnected()
        connect()
        doubleClick()
        assertTrue(lightOn)
        assertTrue(manager.activeNotifications.isEmpty())
        CaptureMonitor.stop()
        assertFalse(lightOn)
        CaptureMonitor.disconnected()
        connect()
        assertFalse(CaptureMonitor.mayInterceptButton)
    }
}
