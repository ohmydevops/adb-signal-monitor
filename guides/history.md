[← Signal Monitor](../README.md)

## Measurements and retention

Live charts cover the last minute of LTE RSRP. Compare RSRQ, RSSNR, RSSI, signal level, timing advance, CQI, bandwidth and available NR measurements in History. Android models vary in what they expose via dumpsys. Missing values are left blank. Bandwidth represents the first reported component. The two cards follow physical slot indices 0 and 1. Use one device per browser profile and collector directory. A SIM swap can mix histories in a slot.

The desktop SQLite file is a rolling 24-hour catch-up buffer. Keep the tab open or revisit daily. With the collector stopped, the Mac asleep or ADB disconnected, there are gaps. Browser history defaults to 30 days, configurable from 1 to 365 days. Each minute is split by slot, carrier, network, band, channel and service state. Numeric measurements retain sums, counts and extremes. History charts group long periods into larger time buckets. CSV contains matching minute summaries in UTC. Times in the UI are local.

Browser storage can be evicted. Request persistent storage in the Storage panel and export important data. Clearing browser data does not erase the desktop buffer. To reset everything stop the collector, delete buffer.sqlite and clear site data. Use the loopback URL consistently. Different ports, localhost vs 127.0.0.1 and separate profiles have separate archives.

