# Architecture

## The pieces

```
 Android phone (app/)            Windows PC (desktop/)
        \                              /
         \  shared/ (plain Kotlin, compiled into both)
          \     CncClient, MachineState, Toolpath, JobWatcher, UpdateChecker...
           v                          v
   Onefinity controller (Raspberry Pi, port 80)        Tapo camera (RTSP, port 554)
     ws://<host>/websocket   live state                   rtsp://<user>:<pass>@<host>:554/stream1|stream2
     /api/...                REST                         played by libVLC in both apps
     /api/video              USB camera MJPEG
```

No server or cloud of our own: the apps talk straight to the controller, exactly like its own web UI does.
GitHub is only contacted for update checks.

## Controller API used

All found by reading the controller's own web UI. Same on stock 1.6.6 and the community firmware.

| Call | Use |
|---|---|
| `ws://host/websocket` | Full state on connect, then deltas (JSON). Text frames sent are run as MDI G-code (jog steps, go to origin, probe). |
| `PUT /api/estop`, `/api/clear` | Soft E-stop and clear |
| `PUT /api/home`, `/api/home/{axis}` | Homing |
| `PUT /api/start`, `pause`, `unpause`, `stop` | Job control |
| `PUT /api/position/{axis}` `{"position":0}` | Zero an axis |
| `PUT /api/message/{id}/ack` | Dismiss a G-code pause message |
| `GET /api/file/{name}` / `PUT /api/file/{name}` | Select / upload a file (uploads are also registered in config.json the way the web UI does it) |
| `GET /api/path/{name}` (+ `/positions`, `/speeds`) | The controller's own planned toolpath, for the 3D preview |
| `PUT /api/jog` `{"ts", "x", "y", "z"}` | Continuous (shuttle) jogging, velocities -1..1, refreshed while held |
| `GET /api/config/load` | Units, motors/axes, probe settings, tool table |
| `GET /api/video` | MJPEG from the controller's USB camera |
| `GET /api/history`, `/api/maintenance...` | Job history and maintenance (community firmware 3.3+ only) |

State keys worth knowing: `xx` (READY / RUNNING / HOLDING / STOPPING / ESTOPPED), `cycle`, `{axis}p` and
`offset_{axis}` (work position = p - offset), `{motor}homed`, `selected`, `plan_time`, `messages`, `pr` (pause reason).

## Code layout

| Path | What |
|---|---|
| `shared/.../cnc/CncClient.kt` | Connection, state flow, all REST calls, probe G-code |
| `shared/.../cnc/MachineState.kt` | Typed view of the state dict, units, axis status |
| `shared/.../cnc/ToolTable.kt` | Tool names from the program's comments |
| `shared/.../cnc/ShopRecords.kt` | History and maintenance models |
| `shared/.../toolpath/Toolpath.kt` | Loads the planned path |
| `shared/.../alerts/JobWatcher.kt` | Turns state changes into job alerts (each app shows them its own way) |
| `shared/.../update/UpdateChecker.kt` | Reads GitHub releases (platform tag prefix, skips pre-releases) |
| `shared/.../theme/Accent.kt`, `sharedui/` | Accent colours and Compose views used by both apps |
| `app/.../MainActivity.kt`, `MainViewModel.kt`, `OnefinityApp.kt` | Tabs, one app-wide controller connection |
| `app/.../ui/` | Monitor, Control, Files, History, Settings screens; landscape variants; probe dialog; shuttle |
| `app/.../video/` | Tapo (libVLC) and controller camera (MJPEG) views |
| `app/.../alerts/AlertService.kt` | Foreground service that keeps watching while alerts are on |
| `app/.../update/AppUpdater.kt` | Downloads the APK and hands it to the system installer |
| `desktop/.../Main.kt`, `AppModel.kt` | Window, full screen, app state |
| `desktop/.../ui/Dashboard.kt` | The single 1920x1080 screen |
| `desktop/.../video/` | Tapo through vlcj, controller camera MJPEG |
| `desktop/.../Snapshot.kt` | Off-screen render for checking layouts |

## Settings storage

- Android: DataStore preferences; camera password AES-GCM encrypted with a key in the Android Keystore.
- Windows: `%APPDATA%\OnefinityRemote\settings.properties`; camera password protected with DPAPI.
