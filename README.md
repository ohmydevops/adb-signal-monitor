# ADB Signal Monitor

A local dashboard for comparing two Android radios over USB or wireless ADB. Python standard library, browser Canvas and IndexedDB. No cloud account or hosted dashboard.

## Run

1. Install Python 3.9+ and Android SDK Platform Tools. Put adb on PATH or set the ADB environment variable to the executable.
2. Authorize a single Android device. For wireless debugging use Android's pairing screen with `adb pair HOST:PAIR_PORT`, then `adb connect HOST:DEBUG_PORT` if needed. Verify with `adb devices`. Keep wireless debugging on a trusted network.
3. Run `python3 monitor.py` (Windows: `py monitor.py`). On macOS you can also double-click Monitor.command.
4. Keep the collector running and visit http://127.0.0.1:8765/ in the same browser profile. Use --quiet to skip auto-open. Stop with Ctrl+C.

## Measurements and retention

Live charts cover the last minute of LTE RSRP. Compare RSRQ, RSSNR, RSSI, signal level, timing advance, CQI, bandwidth and available NR measurements in History. Android models vary in what they expose via dumpsys. Missing values are left blank. Bandwidth represents the first reported component. The two cards follow physical slot indices 0 and 1. Use one device per browser profile and collector directory. A SIM swap can mix histories in a slot.

The desktop SQLite file is a rolling 24-hour catch-up buffer. Keep the tab open or revisit daily. With the collector stopped, the Mac asleep or ADB disconnected, there are gaps. Browser history defaults to 30 days, configurable from 1 to 365 days. Each minute is split by slot, carrier, network, band, channel and service state. Numeric measurements retain sums, counts and extremes. History charts group long periods into larger time buckets. CSV contains matching minute summaries in UTC. Times in the UI are local.

Browser storage can be evicted. Request persistent storage in the Storage panel and export important data. Clearing browser data does not erase the desktop buffer. To reset everything stop the collector, delete buffer.sqlite and clear site data. Use the loopback URL consistently. Different ports, localhost vs 127.0.0.1 and separate profiles have separate archives.

## Optional speed test

The Android companion requires Android 13+ and a local debug build. Set JAVA_HOME to a JDK 17+ and ANDROID_HOME to the SDK with platform 36+ and build tools 36+. On macOS or Linux run:

```sh
./build.sh
adb install --no-incremental -r build/probe.apk
```

The dashboard starts a short foreground service via ADB. The service is restricted to callers with Android's DUMP permission. It stores a single result read via run-as. Do not distribute the debug APK or its local signing key. Remove it with `adb uninstall local.signalmonitor.probe`.

Each manually confirmed test sends a request to speed.cloudflare.com from the phone, downloads 4 MB and uploads 1 MB of zeros. Cloudflare receives the route's public IP. HTTPS time includes connection setup. These are approximate single-transfer rates, not sustained capacity or ICMP ping. Phone default follows the app's Android route, which may include a VPN. Direct tests request a specific non-VPN Android network and can expose that network's IP. This does not change the system-wide data SIM. Data must be enabled. Some devices only allow the selected data SIM. VPN policies, carrier restrictions or unavailable subscription metadata can prevent a direct test. Failed tests never retry over another network.

The web server binds only to loopback. Only local machine users should have access. No analytics. Never commit database files, pairing details, exports or build artifacts.
