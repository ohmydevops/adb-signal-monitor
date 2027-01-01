[← Signal Monitor](../README.md)

## Measurements and retention

Live charts cover the last minute of LTE RSRP. Compare RSRQ, RSSNR, RSSI, signal level, timing advance, CQI, bandwidth and available NR measurements in History. Android models vary in what they expose via dumpsys. Missing values are left blank. Bandwidth represents the first reported component. The two cards follow physical slot indices 0 and 1. Each identified phone has its own SQLite buffer, IndexedDB archive, retention setting and speed test log. The collector groups USB and wireless transports by the reported device serial, falling back to Android ID if necessary. A reset can change that identity. Previous history contains records from before device identification and is kept separate. A SIM swap can mix histories in a slot.

The desktop SQLite file is a rolling 24-hour catch-up buffer. Keep the tab open or revisit daily to sync all phones. With the collector stopped, the Mac asleep or ADB disconnected, there are gaps. Browser history defaults to 30 days, configurable from 1 to 365 days. Each minute is split by slot, carrier, network, band, channel and service state. Numeric measurements retain sums, counts and extremes. History charts group long periods into larger time buckets. CSV contains matching minute summaries in UTC. Times in the UI are local.

Browser storage can be evicted. Request persistent storage in the Storage panel and export important data. Clearing browser data does not erase the desktop buffer. To reset everything stop the collector, delete buffer.sqlite and buffer-*.sqlite and clear site data. Use the loopback URL consistently. Different ports, localhost vs 127.0.0.1 and separate profiles have separate archives.


## Archive controls

Settings shows estimated browser IndexedDB usage when available and the size of the desktop SQLite file. Export all downloads JSON with UTC minute records, named metrics, units, sample counts, minima, means, maxima and saved speed tests. The export includes operator names and timestamps. Review before sharing. Clear all history removes saved readings in this browser and the local buffer after confirmation. Collection resumes immediately. Other profiles, downloaded files and the Android probe's last temporary result are separate.

## Cellular registration

Overview shows packet registration reported by Android for each SIM. Details lists other technologies as unknown unless Android reports registration. The serving LTE cell's NR indication does not establish whether 5G can be used here. No active network scan is performed. A registered SIM need not be carrying internet traffic.
