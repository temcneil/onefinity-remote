# Onefinity Remote

Monitor and control a Onefinity CNC (Buildbotics-based controller, firmware 1.6.6) from an Android phone or a Windows PC on the same network.

- **Android** (`app/`): Monitor, Control and Files tabs, landscape layouts, 3D toolpath preview, Tapo camera view.
- **Windows** (`desktop/`): one-screen dashboard for 1920×1080, optional keyboard jogging (off by default), full screen for touchscreens.
- **Shared** (`shared/`): controller client, machine state, toolpath loading, tool names, axis status, accent colours.

Both apps show the controller camera and a Tapo C120 camera, jog with step or shuttle modes, probe Z, home and zero axes, load and preview files, and start, pause and stop jobs. Anything that moves the machine asks for confirmation first, and the E-stop has a confirm dialog.

Installers are on the [Releases](../../releases) page.

## Building

Android (needs Android Studio's JDK and the Android SDK; set `sdk.dir` in `local.properties`):

```powershell
.\gradlew.bat assembleDebug
```

Windows (downloads a JDK 21 toolchain; needs VLC installed at `C:\Program Files\VideoLAN\VLC`, which is bundled into the installer):

```powershell
.\gradlew.bat -p desktop packageMsi
```

## Versions

Bump `versionName` / `versionCode` in `app/build.gradle.kts` (code = major×10000 + minor×100 + patch) and `appVersion` in `desktop/build.gradle.kts` for every release. Each app shows its version in Settings → About.

## Settings and secrets

The controller and camera addresses are entered in each app's Settings. The camera password is never stored in source: the phone encrypts it with the Android Keystore and the Windows app with Windows DPAPI.
