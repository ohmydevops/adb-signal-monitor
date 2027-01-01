# Signal Monitor for Android

Download the signed APK from [Releases](https://github.com/ohmydevops/adb-signal-monitor/releases/latest). Install it and tap **Allow phone access** to read the active SIMs. No ADB, computer, account or root required.

- **Overview** refreshes every second and shows the latest minute. History is saved every ten seconds by default, including during optional background recording. Android reports cached values, so consecutive samples may repeat. Signal bars require Android 9+, LTE and NR details require Android 10+ and modem support. Android 8 supports basic SIM and device information. CPU usage and the desktop probe's SIM switching are unavailable.
- **Settings → Recording → Record in background** is off by default. Turn it on to keep recording after leaving the app. Allow notifications and tap **Stop** in the notification to finish. Sampling targets 5, 10, 30 or 60 seconds without wake locks. Sleep, system restrictions and restarts can interrupt recording. It does not restart on boot.
- **History** shows 60 timestamps per page. Chart opens on the past hour. Use List → Filters to set start and end times and choose a SIM when multiple slots appear in that range. List and Cells share their time and SIM filters. Older and Newer page through filtered results. Filters → Reset restores defaults in the editor. Apply saves changes and Cancel discards them. The app stores readings in the app's private SQLite database for 30 days by default, adjustable from 1 to 365. Cleanup runs when monitoring starts and periodically while active. History and street tiles share a 512 MB default limit. Change it in Settings → Storage & export using MB or GB (minimum 1 MB, no 1 GB ceiling). Up to 5% is reserved for tiles, capped at 16 MB. Oldest timestamps expire first when either limit is reached. Export before updating if your archive is already above the limit. JSON export includes Unix timestamps in milliseconds, carrier names, SIM slots and available measurements with units in field names. Review exports before sharing. Uninstalling removes local history. Desktop history stays separate.
- **Speed test** contacts speed.cloudflare.com only on request. It transfers about 5 MB over the current default network, including VPNs. Change the network in Android before testing. Results reflect a short HTTPS transfer and can differ from sustained throughput.

[Build from source](../docs/DEVELOPMENT.md) · [Back to project](../README.md)

Speed test refreshes the app's route, Android validation status and data SIM every second while visible. Android 8–10 show the preferred data SIM. The optional Show SIM number action requests phone number access. Numbers may be missing or outdated and are excluded from storage and exports. The response count covers five short HTTPS requests, not packet loss.

### Signal map

Turn on **Settings → Include location** and allow precise access before starting a recording. The setting is off by default. Start background recording while the app is visible to keep collecting after leaving it. GPS uses additional power. At the selected interval the app saves available SIM measurements together with a GPS fix at most five seconds old, if available. Missing fixes are omitted. Exports contain any recorded coordinates, accuracy when reported, and GPS fix times. Review files before sharing.

Open **Live map** for a trail that starts when the screen opens. In **History → Map**, choose Today, Yesterday, 2 days ago or Calendar. The route shows the last GPS sample per minute by default. Tap Filters to change the interval or scroll the date bar for Custom range. By default, one and five minutes show every location. One hour shows the last recorded location in each five-minute interval. Longer ranges use wider intervals. Select a point or step between times to view the SIM readings. The chart samples the last signal and speed test separately, including times without GPS. Street tiles are optional and disclose the viewed area to OpenStreetMap. The offline plot works without tiles.


Use **Filters** to override Auto with a custom interval. All samples are available for windows up to six hours. Choose 10 or 30 seconds for finer detail. This changes display grouping only. The last actual sample in each interval is shown with its timestamp. Gaps in GPS readings break the line.

**Speed history** lists successful and failed tests with the tested route, available measurements and error details. It uses the same retention and JSON export as other readings. The current route can differ from earlier results.

**Settings → Updates** checks GitHub Releases for a newer APK. Daily checks while the app is open are optional and off by default. Installation stays manual.

### Interruptions and updates

History shows a separate strip for each SIM, even when charts group readings. Red marks no service, amber marks emergency calls only and purple marks unavailable readings. The list shows each recorded event. These events have no signal value. Blank spans mean there are no records for that time. Airplane mode and powered-off radios skip signal and location samples. A gap alone cannot tell you why recording stopped.

Starting with 1.6, an active background recorder can resume after an in-place update on the same boot. Keep notifications and phone access enabled. On Android 10+, reopen the app to resume GPS, or optionally choose **Permissions → Location → Allow all the time** in Android settings before the next update. This grants background location access. Reopen the app if Android blocks the restart. If upgrading from an earlier release, turn recording back on once. Stopping the recorder cancels automatic recovery.

### Follow a live route

In **Live map**, tap **Follow GPS** to keep the latest fix centered. Pinch to adjust zoom. Tap **Locked** to pan again. **Fit route** returns to the whole track. The blue marker can move between saved readings. Check the last GPS time if the marker stops moving. Previewing a fix does not add a history entry.

The top line shows signal quality based on RSRQ, then RSRP in dBm and RSRQ in dB when available. Swipe across for additional SIMs. Arrows point from older to newer fixes. Short segments omit the arrow when it would overlap a marker. Lines show direction between samples, not an exact road route.

### Quality and cell changes

Zoom in to see signal quality. The legend shows the carrier recorded for each SIM at the selected time. Zoom in for S1 and S2 labels. One active SIM fills the circle. With two active SIMs, each gets half. S1 is the left half and S2 is the right. History keeps quality colors at every zoom. Live map simplifies distant points. Green means RSRQ of −10 dB or better, yellow means −15 to below −10 dB, and red means below −15 dB. These are the dashboard’s three practical bands. [Android allows carrier-specific thresholds](https://source.android.com/docs/core/connect/signal-strength). Gray means no usable RSRQ. A red cross means no service or emergency calls only. Tap a point for the measured value. Arrows point toward later readings. Zoom in to reveal closely spaced points. Gaps in recording break the line.

With **Include location** and precise location permission, Android 11+ may expose the [registered data cell](https://developer.android.com/reference/android/telephony/NetworkRegistrationInfo) for each SIM. A violet arc marks a change on the corresponding SIM side. **History → Cells** shows the previous and new identities and the first observation time. Coordinates are the phone’s GPS fix when available. A change may occur between samples or within one tower site. On some 5G connections Android only reports the LTE anchor. Missing identities and recording gaps break the comparison. Exports include cell IDs, which may reveal location even without GPS coordinates.

### Route or cell changes

Expand History in the navigation drawer and choose Chart, List, Map or Cells. On Map, open Filters and choose Cell changes to show each recorded change with GPS, without joining events. Choose Route to return. Cells includes changes without a location.

The RSRQ quality filter selects Good, Fair or Poor per SIM before grouping. All includes missing measurements and outages. A dash in one half of a point means that SIM did not match the filter. Filtered views exclude speed tests, which have no per-SIM RSRQ. A gap or an excluded stretch breaks the line. Short segments keep their line but omit the arrow when the markers leave too little room.
