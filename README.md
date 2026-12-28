# Onefinity Remote (Android and Windows)

Monitor and control a **Onefinity X35 / Woodworker** CNC (the Raspberry Pi based Buildbotics-style controller)
from an Android phone or a Windows PC on the same network. Works with Onefinity's stock firmware 1.6.6 and with
the community firmware at [onefinity-firmware](https://github.com/temcneil/onefinity-firmware).
Not for the newer Masso-based Onefinity controllers.

**Download the apps:** the latest APK (Android) and MSI (Windows) are on the
[Releases page](https://github.com/temcneil/onefinity-remote/releases) of this repo.

## Screenshots

![Windows app: a job running, with the 3D toolpath, progress, position and jog controls](docs/screenshots/windows-dashboard.png)

| Files | Settings | History |
|---|---|---|
| ![Files on the controller](docs/screenshots/windows-files.png) | ![Settings](docs/screenshots/windows-settings.png) | ![Job history](docs/screenshots/windows-history.png) |

| Monitor | Control | Files (3D preview) | History |
|---|---|---|---|
| ![Android: Monitor](docs/screenshots/android-monitor.png) | ![Android: Control](docs/screenshots/android-control.png) | ![Android: toolpath preview](docs/screenshots/android-files.png) | ![Android: job history](docs/screenshots/android-history.png) |

Windows app above, Android app below it, both taken with a pretend controller and made-up data (see
[tools/screenshots](tools/screenshots/README.md)).

> **Provided as-is. Not supported.** I made these apps for my own machine and I'm sharing them in case they help
> someone. I don't offer help, take feature requests or promise fixes. You're very welcome to **fork them and
> make them your own**; see [docs/FORKING.md](docs/FORKING.md).

> **How this was made:** these apps were vibe coded with [Claude Code](https://claude.com/claude-code). I described
> what I wanted and tested on my own machine, and Claude wrote the code. They work well on my X35, but they
> haven't had a traditional code review. The handoff notes in this repo (CLAUDE.md, docs/) are there so you or
> your own AI assistant can pick up where I left off.

## What they do

Both apps:
- Show machine state, the loaded file, position (in the machine's units) and axis Homed / Unhomed / limit badges.
- Job progress: percent, run time, elapsed, remaining and ETA. Start / Resume, Pause, Stop.
- Jog with step sizes (0.1, 1, 10, 100 mm) or a shuttle joystick (fast / slow), home all or one axis, zero all or
  one axis, go to XY or Z origin, Probe Z with a touch plate.
- Files: list, upload, load, and a 3D preview of the toolpath using the controller's own planned path.
- Camera view: live video from a Tapo C120 or any other IP camera with an RTSP address (played by libVLC), or the
  controller's USB camera.
- G-code pause messages as a pop-up, tool names from the program's comments.
- Optional job alerts: finished / stopped, waiting for you, errors, and "ending soon".
- Job history and maintenance reminders (needs the community firmware 3.3 or newer).
- Settings > Updates checks GitHub for new versions and installs them.
- Start, homing, probing and go to origin ask first. Jog buttons, the shuttle joystick and keyboard jogging move
  right away, like the controller's own screen. The on-screen E-stop is a *soft* e-stop with a confirm: it is
  not a substitute for the machine's hardwired E-stop.

**Android** (`app/`): Monitor, Control, Files and History tabs, portrait and landscape layouts. Android 12 or newer,
64-bit ARM phones only (built for a Pixel 8 Pro).

**Windows** (`desktop/`): one-screen dashboard laid out for 1920x1080, full screen for touchscreen PCs, every
feature tappable (no keyboard needed), optional keyboard jogging that starts off. Windows 10/11, 64-bit.

## Installing

Installers (APK for Android, MSI for Windows) are attached to this repo's
[Releases](https://github.com/temcneil/onefinity-remote/releases). On Android you need to
allow installing from your browser or file manager. After that, each app can update itself from Settings > Updates.

First run: open Settings and enter the controller's address (its IP, or `onefinity.local`), then Test. Under
Network camera, pick **Tapo C120** or **Other RTSP camera**. For a Tapo, make a camera account in the Tapo app
(Advanced settings > Camera account) and enter the camera's address, user and password. For any other camera,
paste its RTSP address (from its manual or app), plus a user and password if it needs them. The password is
stored encrypted on the device (Android Keystore / Windows DPAPI).

## Use at your own risk

This software moves a machine with a spinning cutter. Only tested with one machine (an X35 Woodworker), one
phone (Pixel 8 Pro) and one Windows PC. Keep a hand near a real E-stop, and air-cut first. No warranty; see
[LICENSE](LICENSE).

## Building

Android (Android Studio's JDK and the Android SDK; set `sdk.dir` in `local.properties`):

```powershell
.\gradlew.bat assembleDebug          # debug APK
.\gradlew.bat assembleRelease        # needs a signing key, see docs/FORKING.md
```

Windows (Gradle fetches a JDK 21 toolchain; needs VLC 3 installed at `C:\Program Files\VideoLAN\VLC`, which is
bundled into the installer):

```powershell
.\gradlew.bat -p desktop run         # run it
.\gradlew.bat -p desktop packageMsi  # build the installer
```

## For developers and AI coding assistants

- [CLAUDE.md](CLAUDE.md) / [AGENTS.md](AGENTS.md): build, versioning, release, testing, and rules.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): how the apps talk to the controller and how the code is split.
- [docs/DECISIONS.md](docs/DECISIONS.md): why things are the way they are (e.g. VLC for the Tapo stream).
- [docs/ROADMAP.md](docs/ROADMAP.md): ideas not built yet.
- [docs/FORKING.md](docs/FORKING.md): what to change for your own fork.

## License

GPL version 3 or later (see [LICENSE](LICENSE)). The Windows app uses vlcj, which is GPLv3, and both apps use
libVLC (LGPL). The Windows installer bundles VLC's libraries and plugins under their own licenses
(see [videolan.org](https://www.videolan.org/legal.html)). Onefinity, Buildbotics and Tapo are trademarks of their
owners; this project is not affiliated with or endorsed by any of them.
