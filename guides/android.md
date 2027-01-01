# Signal Monitor for Android

Download the signed APK from [Releases](https://github.com/ohmydevops/adb-signal-monitor/releases/latest). Install it and tap **Allow phone access** to read the active SIMs. No ADB, computer, account or root required.

- **Overview** refreshes every second and shows the latest minute. History is saved every five seconds, including during optional background recording. Android reports cached values, so consecutive samples may repeat. Signal bars require Android 9+, LTE and NR details require Android 10+ and modem support. Android 8 supports basic SIM and device information. CPU usage and the desktop probe's SIM switching are unavailable.
- **Settings → Background recording** is off by default. Turn it on to keep recording after leaving the app. Allow notifications and tap **Stop** in the notification to finish. Sampling targets five seconds without wake locks. Sleep, system restrictions and restarts can interrupt recording. It does not restart on boot.
- **History** shows 60 timestamps per page. Switch between Chart and List, use Older or Newer, and toggle SIMs and metrics. Each chart uses its own scale. Latest refreshes the page. The app stores readings in the app's private SQLite database for 30 days by default, adjustable from 1 to 365. Cleanup runs when monitoring starts and periodically while active. Longer retention uses more space. JSON export includes Unix timestamps in milliseconds, carrier names, SIM slots and available measurements with units in field names. Review exports before sharing. Uninstalling removes local history. Desktop history stays separate.
- **Speed test** contacts speed.cloudflare.com only on request. It transfers about 5 MB over the current default network, including VPNs. Change the network in Android before testing. Results reflect a short HTTPS transfer and can differ from sustained throughput.

[Build from source](../docs/DEVELOPMENT.md) · [Back to project](../README.md)

Speed test refreshes the app's route, Android validation status and data SIM every second while visible. Android 8–10 show the preferred data SIM. The optional Show SIM number action requests phone number access. Numbers may be missing or outdated and are excluded from storage and exports. The response count covers five short HTTPS requests, not packet loss.
