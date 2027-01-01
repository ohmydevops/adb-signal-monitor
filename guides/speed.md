[← Signal Monitor](../README.md)

## Optional speed test

The Android companion requires Android 13+ and a local debug build. Set JAVA_HOME to a JDK 17+ and ANDROID_HOME to the SDK with platform 36+ and build tools 36+. On macOS or Linux run:

```sh
./build.sh
adb -s SERIAL install --no-incremental -r build/probe.apk
```

Replace SERIAL with the selected phone from `adb devices -l`. Install the probe on each phone you want to test. The dashboard starts a short foreground service via ADB. The service is restricted to callers with Android's DUMP permission. It stores a single result read via run-as. Do not distribute the debug APK or its local signing key. Remove it with `adb -s SERIAL uninstall local.signalmonitor.probe`.

Each manually confirmed test sends a request to speed.cloudflare.com from the phone, downloads 4 MB and uploads 1 MB of zeros. Cloudflare receives the route's public IP. HTTPS time includes connection setup. These are approximate single-transfer rates, not sustained capacity or ICMP ping. Phone default follows the app's Android route, which may include a VPN. Direct tests request a specific non-VPN Android network and can expose that network's IP. This does not change the system-wide data SIM. Data must be enabled. Some devices only allow the selected data SIM. VPN policies, carrier restrictions or unavailable subscription metadata can prevent a direct test. Failed tests never retry over another network.

The web server binds only to loopback. Only local machine users should have access. No analytics. Never commit database files, pairing details, exports or build artifacts.

Rebuild and reinstall the probe for live route, VPN and active data SIM status on the desktop. These describe the probe's default connection. Direct tests use the selected route instead. Older probes still support speed tests but omit live status and variation. New probes measure the median of five short HTTPS requests and the mean absolute difference between successive times. These are application timings, including connection setup.
