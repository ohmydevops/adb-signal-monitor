# Signal Monitor

Track signal quality, device health and internet speed. Choose one version. Each keeps its own local history.

| Version | How it works | Get started |
| --- | --- | --- |
| **Native Android** | Install on your phone. No computer or ADB needed. Optional background recording. | [Get the APK](https://github.com/ohmydevops/adb-signal-monitor/releases/latest) · [Android guide](guides/android.md) |
| **Desktop** | Connect one or more phones via ADB over USB or Wi-Fi. See all signals together and keep each phone’s history separate on Windows, macOS or Linux. | [Download ZIP](https://github.com/ohmydevops/adb-signal-monitor/archive/refs/heads/main.zip) · [Desktop guide](guides/setup.md) |

[Website](https://ohmydevops.github.io/adb-signal-monitor/) · [Illustrated signal guide](https://ohmydevops.github.io/adb-signal-monitor/learn.html)

> [!WARNING]
> **Desktop only** — ADB lets an authorized computer run commands on your phone. Only authorize a computer you trust. Keep pairing codes private and never give an untrusted AI agent access. Turn off USB debugging and Wireless debugging when finished.

<a href="docs/all-phones.png"><img src="docs/all-phones.png" width="650" alt="Signal Monitor preview with sample Irancell and Hamrah Aval readings"></a>

### Desktop setup with a trusted local agent

```text
Clone https://github.com/ohmydevops/adb-signal-monitor.
Detect my OS, install missing prerequisites and guide me through
USB or Wi-Fi debugging. Start the dashboard, verify live readings
and give me the local URL. Let me enter pairing codes myself.
Remind me to disable debugging when done.
```

### Desktop quick start

1. Extract the ZIP. Install [Python 3.9+](https://www.python.org/downloads/) and [ADB](https://developer.android.com/tools/releases/platform-tools).
2. Run `Monitor.cmd` on Windows, `Monitor.command` on macOS or `sh Monitor.sh` on Linux.
3. Open [Connect](http://127.0.0.1:8765/#connect) and follow the USB or Wi-Fi steps.

[Installation](guides/setup.md) · [History & export](guides/history.md) · [Speed test setup](guides/speed.md)
