# Roadmap (ideas not built)

Nothing here is promised.

- **Generic RTSP camera** in both apps, so any IP camera with an RTSP URL works, not only a Tapo (planned next).
- **More testing on a real machine:** jog, home, Z-probe and file upload from the apps; the G-code pause pop-up
  in a long job; everything against the community firmware 4.x.
- Screenshots in the README, taken against a simulated controller (the desktop `snapshot` task plus a fake
  controller would do it).
- Automated tests: a fake controller (websocket + REST) to drive `CncClient` and `JobWatcher` in unit tests.
- Deliberately left out: macros, MDI and console (use the controller's own screen for those).
