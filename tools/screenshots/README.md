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

Android screenshots need an emulator with Android 12 or newer, and a debug build that includes x86_64 (the app is
built for arm64 phones only). Point the app at `10.0.2.2:8080` from the emulator.
