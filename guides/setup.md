[← Signal Monitor](../README.md)

## Quick start

1. Download and extract the ZIP. Install [Python 3.9+](https://www.python.org/downloads/) and [Platform Tools](https://developer.android.com/tools/releases/platform-tools). Put the extracted platform-tools folder beside monitor.py or add adb to PATH.
2. Launch the monitor using the table below. No pip packages are needed.
3. Open [Connect](http://127.0.0.1:8765/#connect) and follow the USB or Wi-Fi steps. Keep one authorized Android device connected. For a bundled adb, run the commands in the platform-tools directory using ./adb or .\adb.exe in PowerShell.
4. Keep the terminal running. To install the web app, open [Settings](http://127.0.0.1:8765/#settings) in a regular Chrome or Edge window and select Install when offered. The app still needs the local collector for live readings.

| OS | Launcher | Terminal alternative |
| --- | --- | --- |
| Windows | Monitor.cmd | `py -3 monitor.py` |
| macOS | Monitor.command | `python3 monitor.py` |
| Linux | `sh Monitor.sh` | `python3 monitor.py` |

