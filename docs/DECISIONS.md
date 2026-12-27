# Decisions and lessons learned

- **Native apps, not a web page.** The owner wanted a real phone app with camera video and a Windows app for a
  touchscreen shop PC. Kotlin + Compose on both lets most logic live in `shared/`.
- **`shared/` is a source folder, not a Gradle module.** The Android and desktop builds use different Gradle and
  Kotlin plugin setups; sharing sources was the simplest thing that worked.
- **Tapo video uses libVLC, not ExoPlayer.** The Tapo C120's RTSP stream has irregular RTP timestamps. ExoPlayer
  scheduled frames into the future, then paused, jumped and froze on one frame. libVLC with clock sync off and no
  audio just shows frames as they arrive. A watchdog reconnects if playback stops advancing for 5 s, and there's a
  Reconnect button and a TCP/UDP setting.
- **Tapo is the default camera.** The controller's USB camera was unplugged for a while (suspected of crashing
  the controller's own browser) and the apps went Tapo-only. When a new USB camera worked, it came back as the
  second view, but Tapo stays the default.
- **Confirm before anything that moves**, including the soft E-stop (a phone in a pocket gets bumped). The real
  E-stop is the hardwired one.
- **Touch-first Windows app.** The shop PC is a touchscreen, often without a keyboard: full screen has a button,
  Files and Settings open as in-app panels so full screen holds, keyboard jogging is opt-in.
- **Shuttle jog: Fast is 100 mm/s, Slow is half.** Uses `/api/jog` with a timestamp and is stopped on release,
  on leaving the screen and on pause.
- **3D preview uses the controller's planned path** (`/api/path`) instead of parsing G-code in the app, so it
  matches what the machine will do (arcs, units, offsets).
- **One controller connection per app** (Android 1.5.0): alerts, tabs and the foreground service share it, so the
  controller isn't hit with several websockets.
- **Updates from this repo's GitHub releases.** Up to Android 1.7.0 / Windows 1.8.1 they came from a separate
  public repo (temcneil/onefinity-remote-releases) because the source was private. Android 1.7.1 / Windows 1.8.2 were
  published in both repos so installed copies could move over. The update check skips
  pre-releases so the owner approves each version on GitHub first, the same flow as the firmware.
- **The Android signing key lives outside the repo.** Losing or changing it means uninstalling the app to update.
- **The Windows MSI is patched after packaging** (Windows 1.8.1): `desktop/fix-msi-upgrade.ps1` removes jpackage's
  `JpFindRelatedProducts` action. For this per-user install it failed (MsiEnumRelatedProducts error 87) and wiped the
  list of older versions, so each upgrade left old entries in Add/Remove Programs. Never uninstall those by hand:
  they share the app's files.
- **Defaults carry no personal data**: controller `onefinity.local`, no camera configured.
