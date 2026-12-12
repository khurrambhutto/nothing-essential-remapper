# CMF Phone 2 Pro test configuration

## Essential Space experiment, 2026-10-23

After the flashlight briefly illuminated and stock Essential Space appeared during the v0.3.0 test, the user explicitly authorized temporarily disabling Essential Space.

Verified current Android user: `0`. Before the change, `com.nothing.ntessentialspace` was installed, enabled in its default state (`enabled=0`), version 2.2.0.

Executed:

```sh
adb -s SERIAL shell pm disable-user --user 0 com.nothing.ntessentialspace
```

Android reported `disabled-user`. The package was not uninstalled and its data was not cleared. The recorder and overlay packages were left unchanged.

## Foreground flashlight retest

After that change, the user reported that the flashlight experiment worked correctly. ADB screenshots confirmed the detector remained on screen, Service connected, Enable actions on, Camera permission granted, flashlight status off at inspection, and further key code 0 / scan code 250 events retained in the capture. The disabled-package listing still contained Essential Space. The user's report confirms the physical light behavior; a screenshot alone does not measure the emitted light or prove every on/off transition.

This passes the current foreground flashlight experiment on this phone with Essential Space disabled. It does not establish background, lock-screen, reboot, long-term reliability, or behavior with stock Essential Space enabled.

## Version 0.4.0 background test procedure

Version 0.4.0 installed on A001 after 35 host unit tests passed. The Android-bound accessibility service is running. Notification permission is initially denied, background control is off by default, and Camera permission is no longer declared. Essential Space remains disabled; the recorder package has not been changed by this workflow.

Physical check protocol:

1. Unlock, open the detector, allow status notifications, then enable actions and **Use in other apps**.
2. Confirm the ongoing notification appears. Press Home, use another app, and double press the Essential button to toggle on, then off. Wait beyond 15 seconds and repeat to check independence from diagnostic capture.
3. Use the notification's **Stop** action. Check the light is off, the notification is removed, and further presses do not trigger this app's actions.
4. Reenable background mode, then turn off/lock the screen. Verify no button action runs and any app-enabled light turns off. Unlock and verify a fresh double press works, without any stale gesture from before lock.
5. Confirm ordinary keys and the Camera app remain usable; camera resource conflicts should show an unavailable status rather than crash or retry continuously.

### Background test result

On 2026-10-23, the user reported that background control worked. ADB screenshots confirmed notification permission granted, Service connected, and eight retained double presses at 1420, 4919, 5709, 6887, 13033, 13985, 15187, and 16024 ms relative to monitoring start. Results beyond 15000 ms demonstrate recognition continuing past the diagnostic capture limit. The flashlight was reported off at inspection, with both control switches off. The user's report is the evidence for physical light behavior while using other apps; screenshots inspect the retained results rather than independently recording that whole interaction.

The unlocked background toggle test is user-confirmed. The inspection does not establish which Stop control was used. Dedicated notification Stop, lock/pause/resume, camera-conflict, reboot, and long-term service survival checks remain pending. No lock-screen flashlight action is implemented or claimed.

To restore the original package state on the same phone and Android user:

```sh
adb -s SERIAL shell pm default-state --user 0 com.nothing.ntessentialspace
```

Replace `SERIAL` with this phone's identifier from `adb devices -l`. `default-state` restores the original default state rather than forcing a new explicitly enabled state. Verify with:

```sh
adb -s SERIAL shell dumpsys package com.nothing.ntessentialspace
```

Look for `User 0` with `enabled=0`. The detector app does not perform this package change or restoration itself.

## Version 0.4.1 pause/resume and Stop checks

On 2026-10-23, a screen-off/wake test on v0.4.0 exposed a stale paused state: Android reported the current device unlocked while the app still displayed paused. A deterministic host regression reproduced the missing follow-up state check twice before the fix. SCREEN_ON may precede keyguard dismissal without another USER_PRESENT notification reaching the monitor. Version 0.4.1 performs a bounded series of checks at 100, 300, 750, 1500, and 3000 ms after wake. It never assumes unlock, and cancels checks on Stop, screen-off, or confirmed unlock. Foreground readiness after wake uses the same recovery boundary.

All 49 host tests passed before installation. New lifecycle tests execute the real CaptureMonitor and Handler deadlines under Robolectric, with fake lock/notification/torch callbacks. They cover pausing with a light on, resuming after unlock, clearing pending short/long presses, late unlock, bounded retries, Stop, notification revocation, service reconnect, and foreground cleanup. No emulator is used.

The physical CMF check used:

```sh
python3 scripts/check-device-state.py --serial SERIAL --wake-cycle
```

Observed sequence on v0.4.1:

- Active: actions/background enabled, monitor/device unlocked, no diagnostic capture, gesture count 6.
- Screen off: actions/background still armed, monitor/device locked or noninteractive, flashlight reported off, gesture count unchanged at 6.
- Wake: monitor/device unlocked again, actions/background still armed, gesture count still 6. The command returned PASS without reopening the app to recover.

The light was off at the start of that particular cycle, so physical cleanup of an illuminated light is not established by that cycle; the corresponding host lifecycle test does start with the light on.

The user then tapped the notification's Stop action. `--expect stopped` confirmed actions false, background false, flashlight false, diagnostic capture false, service still connected. Android's active notification records no longer contained the app's status notification. This verifies the delivered Stop action as well as the host receiver test.

Avoid `uiautomator dump` during these checks: attaching UI automation interrupted the accessibility service in this session and disarmed background mode. The app's inherited service dump reports only its own boolean runtime state and gesture count, without reading other apps' content. Use the read-only diagnostic script and screenshots instead.

## Version 0.5.0 recovery checks, 2026-10-23

The recovery reconnect regression failed on v0.4.1 before implementation. Version 0.5.0 passed 61 host tests and assembled successfully. Tests cover a new settings instance restoring enabled control without an activity, locked restoration, Stop delivered before service binding, explicit Stop surviving reconnect, notification revocation, temporary flashlight unavailability, activity departure before reconnect, interrupted gestures, capture expiration, and failed settings writes. These exercise app recovery logic; they do not prove an OEM will reconnect a dead service.

The connected A001 rejected an in-place update because its installed signing key differed from this host's debug key. The user explicitly approved replacing the installed detector. The old app was uninstalled and v0.5.0 installed; its permissions were reset by that replacement. Accessibility and notifications were then enabled for the new installation. No Nothing system package was changed.

With both control switches enabled, the diagnostic script reported actions/background/saved-background enabled, device and monitor unlocked, flashlight available and off, and no active capture. The detector's card was swiped upward out of Recents. An activity-recents inspection no longer listed its package, while the script still reported active control and its accessibility service remained connected. This proves the task-removal state boundary on this phone; physical button/torch behavior is recorded separately below when confirmed.

The first device attempt was not a physical flashlight pass: the user reported intermittent operation and failure after closing/reopening the phone. At subsequent inspection, Android reported no enabled or bound accessibility services. The detector shortcut was enabled while its service toggle was off. This establishes the disabled permission state, not who or what disabled it. The shortcut was turned off for the remaining checks and the service enabled through Android settings. No app code attempts to grant itself accessibility access.

A controlled SIGKILL under the detector app UID changed its PID from 17554 to 17614. Android logged a scheduled accessibility-service restart, and the diagnostic script then reported active control, saved opt-in true, flashlight available/off, and capture false without reopening the activity. This is one successful process-death recovery, not a general uptime guarantee.

The sleep/wake sequence verified paused control and flashlight off while actually locked. It did not auto-unlock the phone; the script correctly failed its active-state deadline while both device and monitor remained locked. After the user unlocked normally, the script reported active again without launching the detector. The flashlight was off before sleep, so this does not establish cleanup of an illuminated light.

The user deferred the full reboot test. Reboot recovery remains unverified on this phone.

After the late-unlock listener fix was installed with an in-place update, the script reported active control without launching the activity. The user confirmed physical flashlight on/off both with the app closed and after normal lock/unlock. Inspection then showed eight retained gestures, saved background enabled, no diagnostic capture, service connected, device/monitor unlocked, and flashlight off. This user report supplies the physical light evidence; the script alone reports runtime state.

The notification Stop action was tapped through the actual notification UI. The script verified actions/background/saved-background all false, flashlight off, capture false, and service still connected. A second controlled process kill was used to verify that this saved Stop survived reconnection. No full phone reboot was performed.

The stopped-process recovery changed PID 18988 to 20050; the script still reported actions/background/saved-background false and flashlight off after reconnection. After this test, both switches were explicitly enabled again and Home pressed. The final script check reported active control, saved opt-in true, flashlight off, and no diagnostic capture. The detector was left enabled for the user.

## Version 0.5.1 Restore Essential Space button, 2026-10-23

64 host tests and the debug build passed. The restore workflow tests run the real monitor with saved settings and an owned light: control and the light are off before the package-specific app-info intent is sent; saved Stop survives reconnect. Missing settings screens show manual instructions, and failed Stop persistence prevents navigation.

Version 0.5.1 was installed on the connected A001 without clearing data. The Restore Essential Space button is visible below Background. Opening the confirmation and tapping Cancel left actions/background/saved-background enabled. Confirming Open settings changed all three to false, with flashlight off and capture false, then opened Essential Space app info with Enable visible. This verifies the in-app handoff. The light was already off during this device check; owned-light cleanup is covered by the host workflow test.

The Enable control was not tapped during this test. Essential Space remained disabled and no system package was changed. The phone was left on its Essential Space app-info screen, ready for the user's Enable action. That Android action is required to complete restoration; opening the screen alone does not restore stock button behavior.

## Version 0.6.0 remapper, 2026-12-12

The in-place debug update installed on A001 running Android 16. The first screen showed Remap key off and three Do nothing assignments. The launcher search found Calculator and the activity displayed the selected name. Clearing the assignment returned it to Do nothing. The app-info shortcut opened the correct Essential Space screen with Disable available.

For this test only the user authorized temporarily disabling Essential Space, then restoring its exact original state. Before the test, user 0 had Essential Space 2.2.4 installed with enabled=0. The same disable-user and default-state commands documented above apply. No other system package is part of the test.

With Essential Space temporarily disabled, the toggle armed background control with no assignments. Single press was then assigned Flashlight, double press Calculator, and long press Camera. The state script showed the accessibility service connected, saved control enabled, interactive and unlocked, capture off, and later two recognized gestures. Gesture count does not establish the visible effects. Wireless debugging disconnected before task removal could be confirmed.

After reconnecting to the same handset, the test restored only Essential Space via the documented default-state command. Android confirmed enabled=0 and the installed package was in the enabled list. The remapper automatically stopped when Essential Space returned. The script confirmed actions, background control, saved control, capture and flashlight all off, with three gestures counted. This verifies the package change stop path. It does not verify each physical action, removal from Recents, notification Stop or the lock cycle for this build.

## Essential Recorder isolation test, 2026-12-12

With Essential Space already disabled by the user, the yellow frame and Add a note UI appeared alongside remapped actions. Android reported com.nothing.ntessentialrecorder/.FocusActivity. The user authorized a temporary disable of Essential Recorder alone. On A001 user 0 the recorder was version 16.0.61, installed with enabled=0 (default). No component overrides or data were changed manually.

After selecting the phone with adb devices -l, the test command and exact restoration command are respectively

```sh
adb -s SERIAL shell pm disable-user --user 0 com.nothing.ntessentialrecorder
adb -s SERIAL shell pm default-state --user 0 com.nothing.ntessentialrecorder
```

Verify the restored user 0 entry shows enabled=0 with adb -s SERIAL shell dumpsys package com.nothing.ntessentialrecorder. Leave the user's Essential Space setting unchanged.

Android confirmed disabled-user for Essential Recorder. During the retest the service remained armed and the retained gesture count went from 12 to its cap of 16. Android showed the selected launcher app and Camera resuming. The temporary screen sample showed no yellow capture frame or Add a note overlay, and the user confirmed the animation stopped. There was no new Essential Recorder FocusActivity launch in the sampled event log. Temporary test frames were deleted. This result is specific to the A001 firmware tested with both packages disabled. Disabling the recorder also prevents its stock capture workflow.

After the temporary test, default-state restored Essential Recorder to enabled=0. Essential Space remained disabled and the remapper stayed active. The overlay may return with the recorder enabled.

## 0.6.1 setup and restore, 2026-12-12

On the A001 the Essential Recorder app-info page had a greyed-out Disable control. The 0.6.1 in-place update retained the three assignments. With Space disabled and Recorder enabled it stopped the previous opt-in and prompted for Recorder. The computer option displayed the package-specific disable command. The user authorized a temporary Recorder-only test. User 0 was current. The displayed disable-user command, scoped to the selected device, advanced setup to Turn on without reopening the activity. The state script confirmed active. Switching off showed the Space restoration prompt and the script confirmed stopped. After Cancel and rearming, restoring Recorder via default-state returned enabled=0 and automatically stopped runtime and saved control. Space stayed disabled throughout. These commands used --user current, equivalent here to --user 0.

The host suite covers both package orders, missing packages, partial restoration, the settings intents and saved Stop. The second settings step after actually enabling Space was not run on the phone because Space was to remain unchanged.

## 0.7.0 local pairing and silent remapping, 2026-12-12

Before the test, A001 user 0 had Space disabled by the user (enabled=3) and Recorder at default (enabled=0). The user authorized setup and restoration tests. To recreate that starting state using the selected phone serial use the Space disable-user command and Recorder default-state command above. Neither command is needed for normal use.

The first two-minute discovery session timed out with no code submitted. The temporary notification ended and package states were unchanged. The second attempt discovered the local pairing dialog and accepted a notification reply. The app disabled Recorder. Both packages were then disabled, the remapper was active and the flashlight changed on and off as gestures accumulated. Android showed no app notification and only the accessibility service remained.

Restore Essential key with the saved pairing enabled both packages and stopped saved and runtime control. Repeating setup without another code disabled both and Turn on restored active control without a notification. Assignments survived. ADB disconnected during the Recents check. A screenshot of the Recents card alone does not establish task removal.

### 0.7.0 task removal retest

After ADB reconnected to the same A001, the remapper card was swiped away from Recents. Android reported zero remapper task entries and zero MainActivity records. Other tasks still referenced the remapper as their caller, so a package substring count alone is misleading. With the activity closed and the phone unlocked, the state script reported gesture count 0 and light off, then 1 and light on, then 2 and light off. The accessibility service stayed connected, saved and runtime control stayed on, diagnostic capture was off and there was no ongoing app notification. This verifies two real presses after task removal using Android torch state. It does not test force-stop.
