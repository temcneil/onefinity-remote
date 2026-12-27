# Working on Onefinity Remote (for Claude and other AI coding assistants)

Read this, then [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [docs/DECISIONS.md](docs/DECISIONS.md). Odd-looking
choices (VLC instead of ExoPlayer, confirm dialogs everywhere, no keyboard dependence on Windows) are deliberate.

## What this is

Two Kotlin + Jetpack Compose apps that remote-control an Onefinity X35 controller over the LAN:
- `app/`: Android (Compose, minSdk 31, arm64-v8a only).
- `desktop/`: Windows (Compose for Desktop, JDK 21, MSI via jpackage). A separate Gradle build (`-p desktop`).
- `shared/`: plain Kotlin used by both through `srcDir("../shared/src/main/kotlin")` (not a Gradle module):
  controller client, machine state, toolpath loading, tool names, alerts, history/maintenance models, theme
  accents, update checker, some shared Compose views.

The original owner does not maintain this for others. Treat it as a starting point for your fork.

## Build and run

```powershell
.\gradlew.bat assembleDebug               # Android debug APK -> app/build/outputs/apk/debug
.\gradlew.bat installDebug                # to a phone on ADB
.\gradlew.bat -p desktop run              # Windows app from source
.\gradlew.bat -p desktop packageMsi       # MSI -> desktop/build/compose/binaries/main/msi
.\gradlew.bat -p desktop snapshot "-PsnapArgs=<outdir> 1920 1080 1 Toolpath"   # off-screen PNG of the dashboard
```

- The Windows build copies libVLC and its plugins from `C:\Program Files\VideoLAN\VLC` into the installer. VLC 3
  must be installed on the build PC.
- Android release builds are signed with a key outside the repo (`%USERPROFILE%\.onefinity-signing\keystore.properties`
  with storeFile/storePassword/keyAlias/keyPassword). Without it, release builds are unsigned. Android refuses to
  update an installed app signed with a different key, so keep one key per install base.
- Gradle needs `dl.google.com` (Google's Maven) for AndroidX and Compose artifacts.

## Versions and releases

- Bump `versionName` and `versionCode` in `app/build.gradle.kts` (code = major*10000 + minor*100 + patch) and
  `appVersion` in `desktop/build.gradle.kts` (MSI needs MAJOR.MINOR.BUILD). Each app shows its version in Settings.
- Releases are published to a **separate public repo** (`temcneil/onefinity-remote-releases`, set in
  `shared/.../update/UpdateChecker.kt`) with tags `android-vX.Y.Z` / `windows-vX.Y.Z` and the APK / MSI attached.
- Publish as **Pre-release** first. The in-app updater ignores pre-releases; a human approves by unticking
  Pre-release (Release label None). Don't mark releases as approved yourself unless the owner tells you to.
- Never install onto the owner's phone or PC without asking first.

## Testing

No automated tests. What has worked:
- Compile both apps, then the desktop `snapshot` task to see the dashboard without a window.
- A real controller (or the controller's demo mode) for anything that moves. Test motion with the spindle off and
  Z well clear, and say plainly what was and wasn't tested on a real machine.
- Endpoints and state keys are the same ones the controller's own web UI uses (see ARCHITECTURE.md). The firmware
  repo has a Playwright harness that fakes the controller's state feed; the same idea works for these apps.

## Rules

- Everything that moves the machine asks for confirmation, except jogging (step buttons, shuttle, keyboard), which
  moves right away like the controller's own screen. The soft E-stop has a confirm because a phone in a
  pocket is easy to bump; it is not a safety device.
- Every Windows feature must be usable by touch alone (the shop PC often has no keyboard). Keyboard jogging stays
  behind a toggle that starts off.
- Secrets: the camera password is encrypted at rest (Android Keystore AES-GCM in `settings/Settings.kt`, Windows
  DPAPI in `desktop/Settings.kt`). Never commit addresses, passwords or signing keys. Default controller address is
  `onefinity.local`; no camera by default.
- Keep `shared/` free of Android and Swing imports so both apps compile it.
- Keep working with stock firmware 1.6.6: features that need the community firmware (history, maintenance) must
  degrade quietly when the endpoints are missing.
