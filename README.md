# AuraLock

[Download APK](https://github.com/zzeygarnik/AuraLock/releases/latest) · Android 14+ · [Читать по-русски](README.ru.md)

Mainly for Google Pixel. No tests on other devices yet.

Play a song and its cover becomes your lock screen. AuraLock picks the background colors from the artwork and puts the track title and seek bar above the fingerprint reader. Playback buttons sit below it, leaving the middle free for your thumb.

Pause and the cover stays. End the playback session and your photo comes back.

<p align="center">
  <img src="docs/screenshots/playing.jpg" width="36%" alt="Criminal playing on a red lock screen with matching clock">
  &nbsp;
  <img src="docs/screenshots/paused.jpg" width="36%" alt="Drugs = Magic paused with purple artwork colors and the fingerprint reader between the controls">
</p>

AuraLock draws the wallpaper and player. The clock, status bar and fingerprint prompt belong to the phone’s existing setup.

## Set it up

1. Install the APK and open AuraLock. Enable **Notification Access** so it can find the current track and its artwork.
2. Tap **Choose photo** to pick the wallpaper you want between sessions.
3. Open **Preview live wallpaper** and apply AuraLock to the lock screen. Some phones only offer both screens together.
4. For playback controls, enable **AuraLock player overlay** in Android’s accessibility settings. You can skip this if you only want the wallpaper.
5. Start a track in your usual player and lock the phone.

**If the buttons sit too close to the sensor**, open **Визуальный редактор** (layout editor). Tap **Скрин** to load a screenshot of your lock screen as a guide. Adjust its opacity, then move and resize the cover, track info and buttons independently. Tap **Готово** when done.

## What depends on your player

AuraLock uses the media session your player shares with Android. Open **Live Media Debug** to see what the app received.

- **Music note instead of a cover?** No artwork is available yet. If it arrives later, the wallpaper updates while the phone is locked.
- **No seek bar?** AuraLock hides the timeline when the player reports no duration. Seeking also depends on the player.
- **Cover still there after pausing?** A paused session can stay active. Stop playback or close the session in your player to bring back your photo.

## Optional clock settings

On the tested Pixel, AuraLock can keep the system clock small so it clears the cover and tint it to match the artwork. Only this feature needs ADB. The following command grants permission to change secure system settings and enables adaptive clock behavior by default.

```sh
adb shell pm grant com.auralock android.permission.WRITE_SECURE_SETTINGS
```

When the session ends, AuraLock restores the previous color unless you changed it yourself. **It always re-enables the large clock layout**, even if you previously chose small. Android blocks the app from reading that preference.

Before uninstalling or revoking access, turn off **Adaptive lock screen clock** in AuraLock so it can restore the settings. To revoke access, run

```sh
adb shell pm revoke com.auralock android.permission.WRITE_SECURE_SETTINGS
```

## Privacy and compatibility

AuraLock works offline. It has no Internet permission, uses no Google Play services and copies only the images you select through Android’s photo picker into private app storage. The accessibility service listens for System UI events to hide the controls during unlock. It cannot retrieve window content.

Tested with a debug build on a Pixel 11 running Android 17. Clock settings and unlock behavior can vary across Android builds. GrapheneOS testing is still pending. Parts of the interface are in Russian.

## Build

Use JDK 17 and Android SDK 36. The Gradle wrapper is included.

```sh
./gradlew assembleDebug
```

On Windows, run `.\gradlew.bat assembleDebug`. The output is `app/build/outputs/apk/debug/app-debug.apk`. Debug builds and release APKs use different signing keys and cannot update each other.
