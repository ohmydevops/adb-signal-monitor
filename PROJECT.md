# Signal Monitor

Desktop ADB dashboard and standalone Android app. Preserve desktop URLs, browser storage and probe identity. First independent Android release, dev.ohmydevops.signalmonitor, API 26+, English. Check a denied permission and a successful signal reading. Record while visible or during optional user-started foreground service monitoring. Refresh Overview every second and persist every ten seconds by default (5, 10, 30 or 60 seconds). Keep SQLite v1 compatible on upgrade. Never infer coverage from missing readings.

## Design system

Use the desktop overview as reference. MainActivity.kt defines shared dark Material typography, rounded panels, 16 dp gutters and gold/teal series. Keep numbers secondary outside Overview. Unknown readings use a dash.

Desktop discovery groups USB and Wi-Fi by hashed phone identity. Keep legacy history separate. Use synthetic fixtures for multi-device screenshots. Android History pages are grouped by timestamp. Drawer opening is button-only.

Pages uses a synthetic three-phone demo and separate Android and desktop guides. Keep SignalMonitor.apk alongside the versioned signed APK in each release for direct downloads.
Android 1.3 uses carbon blue surfaces. Speed test polls only while resumed. Keep phone numbers out of persistence and exports.
The app stores optional location inside existing per-SIM JSON. Missing fixes have no location field. Charts and maps select real timestamps per bucket. Map tiles require explicit opt-in.
Use SignalMonitor-VERSION.apk for public downloads. Keep the package-named APK for 1.5.1 and SignalMonitor.apk for earlier clients.

Android 1.6 records service events without numeric placeholders. Airplane mode, powered-off radios and inactive monitoring leave gaps. Preserve intervalSeconds and breakBefore in the existing JSON. Keep the coverage strip independent of chart grouping. Restore only a previously enabled foreground recorder after package replacement on the same boot. GPS resumes from the visible app.
Use a normalized Web Mercator camera for map gestures and keep the manual view stable on live updates. Settings groups recording, GPS, storage and updates. Speed history opens separately from live connection details.
Live map follow uses opt-in GPS fixes between recording intervals without inserting preview rows. Draw direction arrows only on continuous GPS spans. Refresh signal independently from saved history.
Use the existing RSRQ thresholds for individual SIM map colors. Android 11+ serving packet cell identities require opt-in location and precise permission. Compare only consecutive samples for the same subscription in memory. Keep previousCell and previousObservedAt inside the signal JSON for retention, export and the Cells filter. Never infer physical towers.
Map markers show physical slots 1 and 2 on the left and right. Plain overview dots carry no quality information. Missing halves are gray. The map uses the same historical records and requires no migration.

## Map markers and motion

Record the active subscription count with each radio reading. Legacy rows infer the SIM layout from the slots present at that timestamp. Animate the chart viewport and map camera while preserving measured values, gaps and route order. Direct touch gestures bypass camera easing.

History owns saved map routes and local calendar dates, including 23- and 25-hour days. Live map starts a fresh view each time it becomes visible. List pagination applies the time and SIM predicates before selecting timestamps.

The 512 MB default covers SQLite history and stored street tiles. External exports and transient SQLite journals are outside that budget. Evict complete timestamps. Only resume a previously active recorder on the same boot. Automatic GPS recovery on Android 10+ requires separately granted background location access. Signal-only recovery must still work without it.
