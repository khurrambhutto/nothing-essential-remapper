<p align="center"><img src="docs/assets/logo.svg" alt="" width="92" height="92"></p>

# Nothing Essential

Assign a different shortcut to a single press, double press or long press of the Essential key. Use the flashlight, open the camera, launch an app or leave a gesture unassigned. The app is free, open source and independent of Nothing.

**Tested only on the CMF Phone 2 Pro (A001) running Android 16.** Android 12 or later is required to install. Other devices and firmware versions are unverified.

[Download the signed APK](https://github.com/khurrambhutto/nothing-essential-remapper/releases/download/v0.7.0/Nothing-Essential-v0.7.0.apk) · [Setup guide](https://khurrambhutto.github.io/nothing-essential-remapper/#setup) · [Release notes and checksum](https://github.com/khurrambhutto/nothing-essential-remapper/releases/tag/v0.7.0)

## Before installing

Setup can disable **Essential Space** and **Essential Recorder** for your Android user. This stops stock note capture and its animation. **Restore the stock apps before uninstalling.** Removing the remapper alone leaves them disabled.

The public APK has its own signing key. If you have a developer build, Android may reject the update. You can keep the developer build. To switch, restore the stock apps first, note your assignments, then uninstall the developer build and install the release. Uninstalling clears local settings and the pairing key.

## Set up on the phone

1. Install the APK. Open **Nothing Essential**, turn on **Remap key** and review the apps that will be disabled.
2. Choose **Use wireless pairing**. Allow the temporary notification and join a trusted Wi-Fi network. If Developer options are hidden, find **Build number** in About phone and tap it seven times.
3. Tap **Start setup**. In Developer options, enable **Wireless debugging** and open **Pair device with pairing code**. Keep the dialog open. Pull down the notification shade, expand **Essential key setup**, tap **Enter code** and submit the six digits there. Keep the code private.
4. Return to the app. Once both stock apps are disabled, you can turn off Wireless debugging and Developer options. Enable **Essential button detector** in Accessibility. If asked, start the key test and press the physical key within 15 seconds.
5. Confirm **Turn on**. Tap each gesture to assign an action. All three start at **Do nothing**.

A single press waits 300 ms for a second press. A hold triggers at 600 ms. Actions pause when the screen is off or locked. On the tested phone, the flashlight worked after swiping the app out of Recents with no ongoing notification. Android force-stop prevents recovery until you interact with the app.

## Stop or restore

Turn off **Remap key** to stop immediately and switch off a flashlight the app turned on. Cancelling the restore prompt keeps the stock apps disabled and preserves your shortcuts.

Choose **Restore Essential key** to bring back both stock apps, including any disabled before installation. Enable Wireless debugging again and follow the prompts. A saved pairing can reconnect automatically. Check that both apps are enabled before uninstalling.

[Pairing, Accessibility and recovery help](https://khurrambhutto.github.io/nothing-essential-remapper/#help) · [Device test results and manual recovery commands](docs/DEVICE-TEST.md)

## Permissions and privacy

- **Accessibility** filters hardware key events. The service cannot read screen contents. It consumes only the confirmed key while armed and unlocked.
- **Wireless pairing** grants powerful debugging access. The app uses network discovery and connects to this phone at `127.0.0.1`. Package changes are limited to Essential Space and Essential Recorder. The pairing code is transient. Android Keystore holds the private key.
- **Notifications** let you enter the code during setup. The temporary service ends on completion, cancellation or timeout. To revoke pairing, forget **NothingEssential** in Wireless debugging. Restore the stock apps separately.
- **App visibility** lets you search launcher activities. Assignments stay on the device. The flashlight and camera shortcut require no camera or storage permission.

## Build and verify

Use JDK 17 and Android SDK platform 37. The release build below is unsigned.

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug :app:assembleRelease
```

For hardware verification, select the intended physical phone. Replace SERIAL with its identifier. Install the debug APK only on a device without a conflicting signing key.

```sh
adb devices -l
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
python3 scripts/check-device-state.py --serial SERIAL
```

[Hardware test protocol](docs/DEVICE-TEST.md) · [Android API research](docs/RESEARCH.md) · [Report a problem](https://github.com/khurrambhutto/nothing-essential-remapper/issues/new)

## License

Original code and logo are [GPL-3.0-only](LICENSE). The app uses [LibADB Android](https://github.com/MuntashirAkon/libadb-android/tree/3.1.1), [Conscrypt](https://github.com/google/conscrypt), [SPAKE2](https://github.com/MuntashirAkon/spake2-java) and AndroidX. Third-party dependencies and reference material retain their respective licenses. The website includes [Taste](docs/assets/LICENSE-taste.txt), [IBM Plex Sans](docs/assets/fonts/LICENSE-sans.txt) and [IBM Plex Mono](docs/assets/fonts/LICENSE-mono.txt).
