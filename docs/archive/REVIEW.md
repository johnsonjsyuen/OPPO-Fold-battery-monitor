# N6 Charge 2.0 — plan review against v1.8

**Recommendation: proceed with the build and replay baseline. Hold the production migration until the upgrade path and import contract are demonstrated.** The two-module split, single ordered writer, separate learning and history, and deferral of algorithm changes are good choices. Keep those boundaries.

## Release blocker — prove the update can reach existing data

The plan’s first gate (line 93) requires a signed update. `source/README.md:47,55` says a fresh local key differs from the distributed APK’s key, and CI generates a temporary one. Uninstalling to work around a mismatch would remove the private CSV and preferences the importer needs. Backup is disabled (`source/AndroidManifest.xml:7`).

Compare the installed release and candidate signing certificates with `apksigner verify --print-certs`. Confirm access to the original signing path or a compatible signing lineage. Test an in-place update from a populated distributed v1.8 install, without clearing data, and verify both session and learning after two launches. A same-key lab pair tests the importer, not release compatibility. If signing continuity is unavailable, scope the fallback to user-exported CSV; it cannot reconstruct `learned18`.

## High priority — specify the importer before implementing Room

1. **Accept the format v1.8 actually writes.** `source/src/Calibration.java:102–118` emits 34 values **and a trailing comma**. A split retaining empty fields returns 35 tokens. Allow one terminal delimiter, reject internal omissions, and test with real `encode()` output, including untrained zero-valued bands. Do not reuse `restore()` as validation: it silently defaults on failure. Test that reset followed by restart does not restore legacy learning.
2. **Distinguish absent, rejected and unmatched intervals.** `source/src/Session.java:53–86` writes `0,0` for delta/duration when there is no interval. An interval above 85 W retains positive delta/duration but blank counter power. A valid counter interval can lack matched sensor watts. Preserve all three cases on export; only the last contributes to counter averages, and none to the matched ratio. Preserve the 30-second ratio threshold and compare rounded CSV values with an explicit tolerance (`Session.java:23–26`).
3. **Resolve partial recovery versus rollback.** Plan lines 70–73 leave unclear whether one truncated final row blocks all future recording. Keep the original available, offer a validated-prefix import or explicit skip, and persist the decision separately from learned-state import. Never bridge a corrupt middle row or infer completion from a partial file. Test failure before commit, retry, deletion and restart. A damaged CSV must not prevent valid learning from being recovered.

## High priority — define parity for the shared sampler

- **Choose what each view displays.** The dashboard reads the multiplier before learning and may show Android’s fallback ETA (`source/src/Main.java:318–352`). The recorder updates learning before selecting the factor and records only the app forecast (`Recorder.java:53–58`, `Session.java:47–52`). One undifferentiated ETA or multiplier cannot always reproduce both. Keep app ETA separate from display fallback and label its source. Replay the tick that accepts a calibration block and the first ticks with only an Android ETA. Verify fallback never enters app forecast-error analysis.
- **Separate subscriptions from learning ownership.** `Monitor.java:31–75` is sticky, listens for plug events and displays readings for 30 seconds without training. `Recorder.java:39–70,75–94` is non-sticky, with a five-minute initial unplug allowance and 30-second disconnect grace after connection. Restore monitoring independently after process death, mark the recording interrupted and release the sampler when the live display expires if no other subscriber remains. Test monitor-only operation for zero learning writes. On dashboard/recorder handoff, preserve the owner-change reset of partial blocks (`Calibration.java:48–59`), not just one update per tick.

## Before schema freeze and release

- **Calibration history:** The proposed band tables hold current aggregates per algorithm version, not a time series. Discounted energies and resets cannot be reversed (`Calibration.java:15–22`). If phase 5 needs confidence or factor history across resets, define snapshots and retention now, or explicitly limit history to factors stored on recorded samples.
- **Move essential device checks earlier:** Phase 4 is the first shippable milestone, but phase 5 owns screen-off and interruption testing. Require a screen-off run, process kill, low-storage write failure and restart on the target phone before shipping. Verify the last committed sample and model agree, no stale active slot blocks the next run, and the foreground service releases its wake lock. Keep the large-history benchmark separate.
- **Make prototype claims reproducible:** Neither attachment includes `schema.sql`, `queries.sql`, `verify.py` or the cited session CSV. Supply the scripts and a synthetic fixture with expected results before treating the SQL projections or prototype numbers as verified.

## Verification performed

The original Java assertion suite passed, including the 16.1588 W / 16 min replay. Reproduce from `N6Charge/source` in Bash:

```bash
out=$(mktemp -d)
javac -d "$out" src/{Meter,Trace,Dashboard,Calibration,Session,Test}.java &&
  java -ea -cp "$out" app.n6charge.monitor.Test
```

This verifies the v1.8 JVM baseline only. No Android build, signed installation, Room migration, SQL prototype or device test was performed. Source and plan were left unchanged.
