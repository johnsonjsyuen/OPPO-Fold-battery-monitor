# N6 Charge 2.0

An offline battery monitor tuned for the OPPO Find N6. No internet permission, tracking or ads. Optional plug-in monitoring uses a foreground service and notification access. A fresh install starts with empty history and a 1.91× calibration seed. All recordings and learned values stay in one private Room database. No account, storage access or setup is required.

* Live watts use battery voltage times the magnitude of Android's current sensor while charging. The Find N6 compatibility heuristic treats raw magnitudes up to 20,000 as mA and larger ones as microamps. This can misread very low microamp currents. Live power automatically uses a multiplier learned from matching raw sensor and counter energy. Counter-based average and time remain independent.
* The sensor average appears after warm-up if at least 95% of the interval has sensor coverage. It integrates readings up to three seconds apart. Elapsed time is minutes and seconds.
* Average power uses changes in the charge counter in µAh, multiplied by each interval’s mean voltage and divided by elapsed time. It starts with the first increase and requires 15 seconds of completed intervals. A pause, disconnect, counter drop, invalid reading, gap over 90 seconds or app restart can reset measurement. Keep the monitor screen open for consistent sampling. Counter data is required for this average.
* Time to full uses the recent charging rate with a 90-second exponential weighting. Remaining charge is estimated from Android’s percentage and charge counter. Below 10% or outside a plausible 4–7 Ah capacity range it uses the nominal 6 Ah. Android’s own estimate may appear during warm-up. Later tapering can lengthen actual time.
* Show battery details reveals temperature, cycle count and reported input limits where available. The product of those limits is not a live USB wattage measurement.

## Automatic learning

No manual calibration is needed. The default estimate of 1.91× comes from a Find N6 session near 80–90%. The app learns separately at 0–79%, 80–89% and 90–100%. The starting value in an unobserved range is provisional.

* Learning runs on the visible dashboard or during a session recording. The recorder takes precedence so the same interval cannot be counted twice. Start the recorder for screen-off learning. The plug-in notification uses the current factor.
* Samples compare raw sensor power integrated over time against charge gained times voltage. The first increment anchors each uninterrupted window. Missing readings, decreasing charge, pauses and sampling gaps over three seconds break the window. Eligible matched intervals form blocks of at least 60 seconds. Average counter power must be between 1 and 85 W and the block ratio between 0.65 and 3. The app applies the ratio of accumulated energies, gradually discounting older blocks after an hour. Only accepted blocks persist. The dashboard includes the current partial block in its time display.
* Confidence describes agreement between blocks, not absolute measurement accuracy. Learning means fewer than two blocks. Moderate requires three minutes and at most 12% relative standard deviation. High requires ten minutes and at most 6%. Other results are Low. Settings shows all three ranges and lets you clear local learning without deleting recordings.
* For the ETA the app also tracks counter gain per millisecond in late-charge bands starting at 80, 85, 88, 90, 92, 94, 96 and 98%. After at least 45 seconds in a band it can extend the forecast for observed slower rates, with full weighting at two minutes. The model carries a slowdown into the remaining percentage points without compounding it. Unseen charging conditions, different adapters, heat and charge limits can still cause errors. A run ending at 90% cannot validate time to 100%.

## Adaptive dashboard

At 560 dp of usable window width the dashboard switches to two columns. The battery gauge sits beside a 60-second history of live battery power. Only foreground readings are plotted. Blank segments indicate missing data. The graph and its peak use the current sensor multiplier. Narrow windows stack these readings, hide the graph and collapse secondary details. Resizing reuses the meter and history.

Open Settings for calibration history, plug-in notifications and the reported voltage and current limits. The Session recorder and Diagnostics buttons open their respective screens directly.

## Charging session recorder

Open Battery diagnostics → Charging session recorder. Start just before plugging in. Leaving the recorder screen does not stop the session. The optional plug-in monitor is separate and can stay off. The phone can sleep with the screen off while a foreground service uses a partial wake lock to keep sampling roughly once per second. This uses some power. Android may still interrupt the process. The recorder does not restart after a reboot.

Stop from the app or notification. Automatic stops occur at 100%, 30 seconds after unplugging, after five minutes without an initial connection or at four hours. A charge limit below 100% may require a manual stop. Tap a recording to inspect its summary or delete it. Deleting a completed recording also deletes its samples but not the calibration. No history is automatically evicted. An interrupted session retains its last committed readings and is marked interrupted on the next launch.

* Each tick commits the sample, summary and any model changes together. The summary uses minutes:seconds. Active time uses Android's charging status. Gaps over three seconds are excluded from energy comparisons. Screen averages omit intervals spanning a state change.
* Counter power appears on completed counter intervals. The session ratio divides counter energy by raw sensor energy over identical matched intervals after 30 seconds of coverage. Each sample keeps its original multiplier and app forecast.
* Capacity is estimated after at least ten percentage points of uninterrupted charging. The first app ETA is compared at 100% against both total and active time from that prediction.
* No contacts, location, device identifiers, account details or network permissions are needed.

## Diagnostics on a phone

Open **Battery diagnostics** before connecting power. Plug in, keep the app visible for 60 seconds, then tap **Copy report**. The screen stays awake during the run. The report is held in memory until you leave or restart. Returning from the background pauses the run. It stops automatically after two minutes. Inspect the text before sharing. No report is sent over the network.

* BatteryManager samples roughly once per second. The counter's smallest observed change and typical interval describe this session only. Driver precision may be higher.
* The screen records numeric and boolean extras from Android's BATTERY_CHANGED broadcast, including vendor additions if present. Some identifiers are filtered. No private APIs are invoked.
* Read-only checks cover selected files under /sys/class/power_supply and /sys/class/oplus_chg. Missing or denied files are normal. An inaccessible field or a lack of changes does not establish what the ColorOS animation uses. Look for decimal or high-resolution state of charge fields that track the animation. The main screen's ≈ value remains an estimate.
* The report leaves raw current untouched regardless of calibration.

## Download a debug APK

Open [Build N6 Charge](https://github.com/johnsonjsyuen/OPPO-Fold-battery-monitor/actions/workflows/android.yml), select a successful run and download **N6Charge-debug-…** under **Artifacts**. Unzip it to get `app-debug.apk`. Every push to `main` and pull request targeting `main` triggers a build automatically. You can also select **Run workflow**.

These are test builds. Different runners can use different debug signing keys. Uninstalling to switch keys deletes local recordings and calibration.

## Build and test

Use a standard OpenJDK 17 or 21, Android SDK platform 36 and build tools 36.0.0. Set ANDROID_HOME or use local.properties. From this directory:

```sh
./gradlew :engine:check :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

The Java engine has no Android dependencies. Its replay tests run with assertions enabled. Local Android tests use Robolectric and Room. The generated schema is under app/schemas. Verify the foreground service, wake lock, plug-in alerts, display folding and process interruption on the target device before release.
