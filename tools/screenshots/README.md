# Screenshots with a pretend controller

`fake-controller.js` acts like an Onefinity controller with made-up data: a job about 40% done on a walnut tray,
all axes homed, a file list, job history and maintenance. It serves the live state feed (`ws://host/websocket`) and
the `/api` requests the apps make. Every command the apps send is ignored, so nothing can move, and no machine is
needed. The data matches the firmware repo's screenshots.

Needs Node (no npm packages). From the repo root:

```powershell
node tools\screenshots\fake-controller.js 8080
```

Leave it running, then in a second terminal render the Windows app:

```powershell
.\gradlew.bat -p desktop snapshot "-PsnapArgs=docs\screenshots 1920 1080 1 Toolpath,Toolpath+Files,Toolpath+Settings,Toolpath+History" "-Psnaphost=127.0.0.1:8080"
```

- `-Psnaphost` connects to the pretend controller with default settings. Your saved settings are never read or
  saved, and the screen still shows `onefinity.local`.
- Each shot is a left panel (`Toolpath`, `Tapo`, `ControllerCam`), optionally with `+Files`, `+Settings` or
  `+History` opened over it. Files are written as `snapshot-<shot>-<w>x<h>@<density>.png`; rename them to the names
  the README uses (`windows-dashboard.png`, `windows-files.png`, ...).
- The camera panels show no video here (there's no camera).

## Android

Debug builds include x86_64 so they run on an emulator (release builds stay arm64-only). The README shots used an
Android 14 `google_apis` x86_64 image on a Pixel 7 emulator, in dark mode:

```powershell
sdkmanager "system-images/android-34/google_apis/x86_64"
avdmanager create avd -n OnefinityShots -k "system-images;android-34;google_apis;x86_64" -d pixel_7
emulator -avd OnefinityShots
.\gradlew.bat assembleDebug
adb -s emulator-5554 install -r app\build\outputs\apk\debug\app-debug.apk
adb -s emulator-5554 shell cmd uimode night yes
```

- In the app's Settings set the controller address to `10.0.2.2:8080` (the emulator's name for this PC) and Save.
  Don't take a Settings screenshot: it would show that address.
- A tidy status bar: `adb shell settings put global sysui_demo_allowed 1`, then
  `adb shell am broadcast -a com.android.systemui.demo -e command enter` and the `clock`, `battery`, `network` and
  `notifications` demo commands.
- Capture with `adb -s emulator-5554 shell screencap -p /sdcard/s.png` and `adb pull /sdcard/s.png`. Always pass
  `-s emulator-5554` so a phone plugged in at the same time is never touched.
- Tapo and the controller camera show no video here.
