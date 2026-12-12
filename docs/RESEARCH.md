# Button detection research

Checked on 2026-10-23. The purpose of this prototype is to verify delivery of key events on the user's physical CMF Phone 2 Pro before implementing remapping.

## Official Android contracts

- [AccessibilityService.onKeyEvent](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#onKeyEvent(android.view.KeyEvent)): receives copies of key events before applications. Returning `false` passes them through; returning `true` consumes them. Android warns against inconsistent DOWN / UP filtering. This prototype always returns `false` and copies only primitive metadata into its own model.
- [AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo#FLAG_REQUEST_FILTER_KEY_EVENTS): requests delivery; requires `canRequestFilterKeyEvents` in service metadata. Capability alone does not request delivery. This prototype turns the flag on only during an active foreground capture.
- [AOSP AccessibilityServiceInfo source](https://android.googlesource.com/platform/frameworks/base/+/master/core/java/android/accessibilityservice/AccessibilityServiceInfo.java): key-filter delivery is not guaranteed when another service owns filtering. This is a troubleshooting possibility, not a reason to disable a user's accessibility tools automatically.
- [Accessibility service guide/API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService): window-content retrieval is a separate capability. It is disabled here; no accessibility window-event types are requested.
- [Google Play AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491?hl=en): general-purpose utilities must not falsely claim to be disability accessibility tools. The service uses `isAccessibilityTool=false` and includes a separate in-app disclosure before opening settings. Store submission is outside this prototype.

## Toolchain

- [AGP 9.4 compatibility](https://developer.android.com/build/releases/agp-9-4-0-release-notes): supports up to API 37 and requires Gradle 9.6.0 or newer and JDK 17. This project pins AGP 9.4.1 and Gradle 9.7.1. Compile SDK 37 satisfies the Compose libraries' AAR metadata; target SDK remains 36 and minimum SDK remains 31.
- [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin): AGP 9 enables Kotlin support directly, so the project does not apply `org.jetbrains.kotlin.android`.
- [Compose compiler setup](https://developer.android.com/develop/ui/compose/compiler): use the Compose compiler Gradle plugin and align its version with Kotlin. Both plugins resolve in the root plugin classpath.
- [Compose BOM mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping): the stable 2026.09.00 BOM coordinates Compose libraries, including Material 3 1.4.0.
- [Official Gradle distribution checksum](https://services.gradle.org/distributions/gradle-9.7.1-bin.zip.sha256): pinned in wrapper properties.

## CMF / Nothing evidence and limits

[A community author's Essential-key guide](https://github.com/z3phydev/How-to-remap-or-disable-the-Essential-Key) describes using another key mapper after disabling two Nothing packages. This is a user-authored procedure, not an official compatibility guarantee. It does not prove the key code or service behavior on the user's OS version. It was consulted as evidence of the system-interception problem; no source code was copied from it.

The [reference video's developer](https://www.youtube.com/watch?v=YhY94x3HL7o) also describes disabling Essential Space before remapping. We are intentionally leaving packages alone for the first hardware test.

Do not guess a vendor key code from the video or another model. Report observed codes and verify that they correspond to deliberate Essential-button presses. A missing callback is inconclusive until accessibility connection, filtering contention, app foreground status, stock-system interception, and input-device classification have been checked.

The prototype's capture privacy filter excludes virtual devices and printing keys. This can cause false negatives if the OS synthesizes the Essential key through a virtual device or maps it as a printing key. Confirm input behavior on the physical device before changing that boundary.

## Physical observation and gesture prototype

On 2026-10-23, the connected Nothing A001 running Android 16 displayed three DOWN / UP pairs with key code `0` (`KEYCODE_UNKNOWN`) and scan code `250` after the user's test. Version 0.2.0 uses that pair as an explicit CMF test profile. Other key codes still appear in raw capture but do not enter gesture recognition. This observation does not establish the mapping on other devices or firmware versions.

[Android ViewConfiguration](https://developer.android.com/reference/android/view/ViewConfiguration) exposes system timing preferences, including long-press and multi-press timeouts. This diagnostic version deliberately uses labeled, fixed thresholds of 300 ms for the second press after release and 600 ms for a hold, so its unit tests and physical test procedure agree. These are prototype choices, not claims about Android's defaults. A future user-facing mapper should consider adjustable timings and user accessibility preferences.

A pending single is reserved when the second press starts. It resolves as a double on the second short release, or a single plus a long if the second press is held. Long recognition uses a scheduled callback and does not depend on the hardware sending repeats. Canceled input and capture cancellation reset the recognizer. All key events continue to pass through to Android unchanged.

### Physical gesture checks on 2026-10-23

The user performed each gesture in a separate capture on the connected CMF A001, Android 16, using version 0.2.0. ADB screenshots of the detector showed the following relative times in milliseconds. All events used key code 0 and scan code 250.

| Test | Raw events | Recognized result | Assessment |
| --- | --- | --- | --- |
| Single | DOWN 725, UP 865 | Single at 1166 | 140 ms hold; recognition 301 ms after release, matching the 300 ms window with callback scheduling. |
| Double | DOWN 1061, UP 1176, DOWN 1259, UP 1357 | Double at 1357 | 83 ms between first release and second press; one double with no extra single in the captured result. |
| Long | DOWN 873, UP 2429 | Long at 1473 | Recognition exactly 600 ms after DOWN; 1556 ms total hold; release added no extra gesture. No repeat events were needed. |

These are successful examples in foreground capture mode, not a reliability benchmark. Background/lock-screen behavior, OS updates, and system-package state compatibility are not established by these checks. The development workflow did not disable any Nothing packages.

## Version 0.3.0 torch and event-consumption experiment

[CameraManager.setTorchMode](https://developer.android.com/reference/android/hardware/camera2/CameraManager#setTorchMode(java.lang.String,boolean)) controls a flash without opening the camera. Flash availability and actual on/off state are reported through [TorchCallback](https://developer.android.com/reference/android/hardware/camera2/CameraManager.TorchCallback). Camera resources can be busy or unavailable, and the API gives no exclusive ownership. The app registers/unregisters the callback with activity visibility, selects a rear flash-capable camera, requests Camera permission explicitly, and reports failures without assuming the requested state was applied.

Actions require an enabled switch, foreground activity, and an unexpired capture. A recognized double press makes one toggle request if the torch is ready; single and long presses make none. Stop/exit disables pending gestures and attempts to turn off a light last enabled by this app. The switch resets on leaving the activity and is not stored.

The [onKeyEvent contract](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#onKeyEvent(android.view.KeyEvent)) requires consistent DOWN/UP consumption. A separate tested gate fixes each CMF key pair's decision on its initial DOWN and tracks device identity. If capture ends mid-hold, only the already consumed pair drains through repeats and UP; no background actions run. The gate does not consume unrelated keys or orphan releases. This replaces the earlier prototype's unconditional pass-through only when actions are enabled.

Whether consuming the test key suppresses Essential Space must be checked on the phone. No Nothing system packages are disabled by this implementation or installation workflow.

## Version 0.4.0 background design and correction

The earlier prototype requested Camera permission as a precaution; that was unnecessary for the torch-only implementation. The [public CameraManager contract](https://developer.android.com/reference/android/hardware/camera2/CameraManager#setTorchMode(java.lang.String,boolean)) describes torch control without opening a camera, and [AOSP CameraService.setTorchMode](https://android.googlesource.com/platform/frameworks/av/+/refs/heads/main/services/camera/libcameraservice/CameraService.cpp) handles public-camera torch mode without the camera-opening permission flow. Version 0.4.0 removes Camera permission, its runtime request, and the claim that Android requires it for this action. OEM restrictions are handled as failures, not bypassed.

The existing Android-bound accessibility service owns an application-context torch controller. Background mode is explicitly enabled and memory-only. It uses no extra camera foreground service, boot receiver, wake lock, or polling. The OS can still stop the process; reconnection does not silently rearm the mode.

[Notification permission](https://developer.android.com/develop/ui/views/notifications/notification-permission) applies to ordinary notifications on Android 13+. Background mode requires permission and an enabled notification channel, with a Stop action using an immutable PendingIntent to a non-exported receiver. Notification dismissal also disables mode when the OS allows it. Status updates depend on mode/lock changes, not every key press. Permission revocation is checked before processing events.

[KeyguardManager.isKeyguardLocked](https://developer.android.com/reference/android/app/KeyguardManager#isKeyguardLocked()) describes whether keyguard is showing; `isDeviceLocked` alone would miss swipe-only keyguards. This prototype requires an interactive screen and both keyguard/device unlocked. A non-exported screen-state receiver clears recognition and releases an app-enabled light on lock/screen-off. Checks also run before input recognition and delayed gesture execution, so lock exclusion does not rely solely on broadcasts. Background mode pauses on lock and resumes on unlock; no lock-screen action is implemented.

Raw diagnostic history remains restricted to a foreground capture. Background mode only recognizes key code 0 / scan code 250 and keeps up to 16 gesture results. Pure policy tests cover locked exclusion, disabled actions, raw-history boundaries, and explicit background operation. A physical background toggle, notification Stop, and lock/pause/resume test remain necessary after installation.

## Version 0.4.1 wake transition fix

A physical screen-off/wake cycle exposed stale paused state after the OS had become unlocked. The deterministic reproduction is `:app:testDebugUnitTest --tests '*CaptureMonitorLifecycleTest.late unlock*'`: call the actual SCREEN_ON entry point while locked, let the OS state change without a later broadcast, then verify resume and a fresh double press. It failed twice before the fix. Service state checks and the retained armed switch ruled against lost notification permission or a disconnected service; the missing follow-up check was the cause reproduced by the test.

SCREEN_ON now starts at most five Handler checks within three seconds, stopping early on confirmed unlock, Stop, or screen-off. USER_PRESENT and ordinary state checks remain authoritative; a still-locked device never becomes actionable merely because a retry ran. The foreground wake path also recovers readiness without rearming disabled actions. This is bounded transition recovery, not continuous background polling. Real authentication must still be completed by the user.

Robolectric 4.16.1 is a test-only dependency; its [paused-looper support](https://robolectric.org/javadoc/4.16/org/robolectric/shadows/ShadowPausedLooper.html) lets host tests exercise the real Handler deadlines and uptime clock without an emulator. The regression, lifecycle suite, and physical CLI sequence passed after the fix. See DEVICE-TEST.md for the exact observations and limits.

## Version 0.5.0 persistent background control

This section supersedes the earlier reset-off behavior. The user requested recovery after closing the app, process death, and reboot. Only the background-control opt-in is saved in private SharedPreferences. It defaults off; no diagnostic events, gestures, flashlight state, or pending press is persisted. The existing manifest disables backup.

The [AccessibilityService lifecycle](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService) remains system-managed. Recovery runs in onServiceConnected, without a boot receiver, foreground service, restart alarm, battery exemption, or new permission. A saved opt-in restores actions and background monitoring after notification readiness is checked; screen and keyguard checks still pause actions until unlocked. The service can reconnect before torch callbacks report readiness, so temporary torch unavailability must not erase the saved opt-in. It pauses action execution and updates the notification instead.

Explicit Stop writes disabled before returning and clears runtime control and any app-owned light. Activity departure and service teardown clear temporary state without changing the saved opt-in. The notification receiver also writes Stop when delivered into a fresh process before service binding. Missing notification permission clears the saved opt-in, so granting permission later cannot silently rearm control.

[SharedPreferences.Editor.commit](https://developer.android.com/reference/android/content/SharedPreferences.Editor#commit()) synchronously reports whether the settings write succeeded. This implementation uses a single boolean write at user control changes, including Stop, and reports save failures in the activity. It does not write on each key event.

[Android stopped-state rules](https://developer.android.com/about/versions/15/behavior-changes-all#stopped-state) prevent automatic recovery after force-stop until user interaction removes that state. Swiping a task away, process death, and force-stop must be tested and reported as different events. A host reconnect test proves app restoration logic, not that Nothing OS will rebind the service after every interruption.

A second host regression reproduced a late-unlock gap: wake retries expire at three seconds; if unlock occurs later without USER_PRESENT, disabling key filtering while paused prevents even the next Essential press from checking the device state. The final implementation keeps filtering requested for an explicitly armed background mode. Every key callback rechecks the device state; locked events pass through without recognition, raw retention, or action execution, except for the matching tail of an already consumed key pair. This changes listener readiness, not permission to execute lock-screen actions. The regression models Android delivery by withholding input whenever filtering is disabled, and failed before the fix.

## Version 0.5.1 Essential Space restoration entry point

[Settings.ACTION_APPLICATION_DETAILS_SETTINGS](https://developer.android.com/reference/android/provider/Settings#ACTION_APPLICATION_DETAILS_SETTINGS) opens one package's app-info screen using a package URI. The connected A001 shows an Enable control for the disabled `com.nothing.ntessentialspace` package. The app uses this supported user-facing path rather than requesting privileged package-control permissions or executing shell commands.

Restore first persists Stop and clears runtime control and any app-owned flashlight. Only then does it open the app-info screen. The confirmation explicitly tells the user to tap Enable in Android; opening settings is not reported as successful package restoration. A save failure blocks navigation, and missing/restricted settings screens provide manual instructions. The developer restore command in DEVICE-TEST.md remains available for returning the experimental package flag to its exact original default state; Android's Enable control may instead set an explicitly enabled state.

## 0.6.0 remapping

Android's [scoped package visibility](https://developer.android.com/training/package-visibility/declaring) permits a launcher intent query and a named Essential Space package query. Store the selected launcher component locally. Start it with a launcher intent and a new task from the accessibility service. The [still camera action](https://developer.android.com/reference/android/provider/MediaStore#INTENT_ACTION_STILL_IMAGE_CAMERA) opens camera UI without requesting an image result. An accepted launch request alone does not prove the target became visible.

The CMF profile accepts only internal, nonvirtual key 0 / scan 250. Unverified models require a deliberate matching gesture first. Notification readiness and lock checks apply to every action. Torch availability affects only the torch action. Stopping preserves assignments, and a fresh opt-in prevents the old detector from silently changing behavior after an update.

## 0.6.1 dual-package setup

[AOSP PackageManagerService](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/PackageManagerService.java) restricts enabled-state changes outside the caller’s packages. The remapper has no privileged package-management permission. Use Android app details and verify the resulting state. [PackageManagerShellCommand](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/pm/PackageManagerShellCommand.java) translates the current-user argument for enabled-state commands. The optional instructions are for the owner on a trusted computer. The app never executes them. The two known packages are explicitly queried. Do not infer additional package names from overlays or other apps.

## 0.7.0 phone-only setup

[Android wireless debugging](https://developer.android.com/tools/adb#wireless) advertises separate pairing and connection services. The setup service uses [LibADB Android 3.1.1](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1) for discovery, pairing and transport and Conscrypt for TLS. Its mDNS listener filters to device addresses. LocalAdb hard-codes IPv4 loopback for both connections and accepts only the two stock package names from the enum. The library uses ADB pairing rather than Web PKI. Lint flags its permissive TLS trust manager. Do not pass arbitrary hosts or arbitrary commands into this path.

The non-exported pairing service is a short foreground service with a two-minute deadline. A session-specific explicit mutable PendingIntent accepts the notification reply only while a local pairing service is advertised. The notification permission is no longer an eligibility condition for the accessibility service. The user-requested silent mode supersedes the earlier ongoing notification requirement. The in-app switch remains the Stop control.
