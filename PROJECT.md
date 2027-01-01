# Signal Monitor

Desktop ADB dashboard and standalone Android app. Preserve desktop URLs, browser storage and probe identity. First independent Android release, dev.ohmydevops.signalmonitor, API 26+, English. Check a denied permission and a successful signal reading. Record while visible or during optional user-started foreground service monitoring. Refresh Overview every second and persist every five seconds. Keep SQLite v1 compatible on upgrade. Never infer coverage from missing readings.

## Design system

Use the desktop overview as reference. MainActivity.kt defines shared dark Material typography, rounded panels, 16 dp gutters and gold/teal series. Keep numbers secondary outside Overview. Unknown readings use a dash.
