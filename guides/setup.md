[← Signal Monitor](../README.md)

## Desktop setup with ADB

Prefer to monitor directly on your phone? The [Android app](android.md) works without ADB.

> [!WARNING]
> ADB lets an authorized computer run commands on your phone. Only authorize a computer you trust. Keep pairing codes private and never give an untrusted AI agent access. Turn off USB debugging and Wireless debugging when finished.

1. Download and extract the ZIP. Install [Python 3.9+](https://www.python.org/downloads/) and [Platform Tools](https://developer.android.com/tools/releases/platform-tools). Put the extracted platform-tools folder beside monitor.py or add adb to PATH.
2. Launch the monitor using the table below. No pip packages are needed.
3. Open [Connect](http://127.0.0.1:8765/#connect) and follow the USB or Wi-Fi steps. Repeat for each phone. **All phones** plots one line per SIM with a valid LTE reading. Select a card for the individual dashboard. Use the phone picker to reopen an offline archive. For a bundled adb, run the commands in the platform-tools directory using ./adb or .\adb.exe in PowerShell.
4. Keep the terminal running. To install the web app, open [Settings](http://127.0.0.1:8765/#settings) in a regular Chrome or Edge window and select Install when offered. The app still needs the local collector for live readings.

| OS | Launcher | Terminal alternative |
| --- | --- | --- |
| Windows | Monitor.cmd | `py -3 monitor.py` |
| macOS | Monitor.command | `python3 monitor.py` |
| Linux | `sh Monitor.sh` | `python3 monitor.py` |
