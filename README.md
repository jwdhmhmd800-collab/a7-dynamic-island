# A7 Dynamic Island

A native Kotlin Android app (minSdk 29, targetSdk 34) with a dark, animated
Dynamic Island overlay, live battery status, notification previews, media
playback information, and shortcuts to Settings and the launcher.

## Build

```sh
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The
GitHub Actions workflow builds this APK on pushes to `main` and manual runs, then
publishes it as the `a7-dynamic-island-debug-apk` artifact.

## Use

Install and open the app, allow its display-over-other-apps permission, and tap
**Start Dynamic Island**. Notification previews are optional; enable notification
access in Android Settings to show active and incoming notifications with their
app icon, tap action, and media playback details. Notification content stays
on-device.

Tap the compact island to expand its battery card. Incoming notifications open
the notification banner. Swipe up to minimize; swipe down or sideways to dismiss.
Use the onboarding slider to adjust its top offset. The foreground notification
can also be used to return to the app.

The overlay permission is granted by Android in system settings; the app does
not attempt to enable it programmatically.
