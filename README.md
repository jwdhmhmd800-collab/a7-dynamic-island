# A7 Dynamic Island

A small Android overlay app with a dark, tap-to-expand island, live battery status,
and shortcuts to Settings and the launcher.

## Build

```sh
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The
GitHub Actions workflow builds this APK on pushes to `main` and manual runs, then
publishes it as the `a7-dynamic-island-debug-apk` artifact.

## Use

Install and open the app, allow its display-over-other-apps permission, and tap
**Start Dynamic Island**. Tap the compact island to expand it. **Minimize**
collapses it, and **Dismiss** stops the overlay service. The foreground
notification can also be used to return to the app.

The overlay permission is granted by Android in system settings; the app does
not attempt to enable it programmatically.
