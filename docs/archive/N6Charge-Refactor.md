# N6 Charge 2.0 | Architecture and Room migration plan

**Decision proposed for v1.8**  
Make Room the authoritative store for recorded sessions and learned state. Keep the current adaptive UI and auto-calibration behaviour through the migration. Start with one Android application module and one pure JVM engine module. Keep CSV as optional import and export. No background collection by default, cloud account, or new permissions.

## Why change the boundary first?

| Current implementation | Risk | Replacement |
|---|---|---|
| Main, Monitor, Diagnostics and Recorder each read battery properties | Different timestamps, duplicated work and UI-driven sampling | One process-scoped battery sampler and one ordered stream of immutable observations |
| Session.add produces a 22-column CSV line while updating the model and summary | A file-format change can affect calculations | A pure engine returns measurement, interval, forecast and model updates. The CSV writer only formats stored results. |
| Recorder overwrites session.csv and saves a text checkpoint every ten ticks | One session survives. Summary and file can disagree after interruption. | Transactional session history and an explicit interrupted state |
| Sessions polls static Recorder fields and reads a preference string | Recreated screens have to guess what is running | Observable repository queries and a lifecycle-aware ViewModel |
| Learning stores a comma-separated learned18 value in display preferences | Fragile upgrades and difficult audit | Typed band statistics and taper profile with an explicit model version |
| build.sh calls javac, AAPT2, D8 and signing tools directly | AndroidX dependency resolution and schema generation need a build system | Gradle wrapper, Kotlin DSL, version catalogue, KSP, exported Room schemas and CI |

### Scope boundaries

Keep package app.n6charge.monitor, minimum API 28, update signing identity and existing notification IDs. Use a version code above 9 for an upgrade test. Keep the current Views and Java maths until parity is proved. Add Kotlin for new Android components, coroutines and Flow. Use constructor injection with a small application container. Introduce additional modules, a UI rewrite or a DI framework only if the app grows enough to justify them.

## Runtime design

**Acquisition.** BatterySource wraps the sticky battery broadcast and BatteryManager reads. Give each snapshot one monotonic timestamp, a sequence, raw signed current, voltage, counter, broadcast age, flags and capabilities. Read on a dedicated dispatcher. Preserve unavailable values as null. Keep the unit heuristic and sign treatment versioned. Record screen state via the interactive flag. Do not infer charger output or a unique charger identity from battery power.

**Ownership.** A CaptureCoordinator accepts dashboard, notification, recorder and diagnostic subscriptions. Run one 1 Hz loop while needed. Recorder takes precedence for learning. The foreground service owns recorder lifetime, notification, wake lock and stop conditions. A screen opening or folding only changes subscriptions. Diagnostics can request extra read-only probes. A notification-only request never starts a saved recording. Without recording, keep live samples in a bounded in-memory ring, save learned aggregates only, and release resources after the last subscriber leaves.

**Processing.** Send observations to a single ordered processor. Use a bounded channel and explicit overload handling. Never silently drop persisted samples. Only the UI may conflate live frames. Feed the engine exactly once and pass timestamps in, removing the second clock read currently in Learning.sample. Reuse Meter, Calibration and the calculation parts of Session. Distinguish counter intervals, intervals with complete sensor data, accepted calibration blocks and forecast bins. Their filters differ. Preserve the v1.8 seed of 1.91, three multiplier bands, eight taper bands, matched-time thresholds and separate average and ETA calculations. Continue learning automatically without a manual multiplier.

**Storage and UI.** One app-scoped Room database. Keep DAOs internal to the data layer. RecordingRepository handles start, stop, history, detailed readings, export and deletion. LearningRepository supplies typed model state. A single transactional writer coordinates both. Use StateFlow for current measurements and Room Flow projections for history and selected sessions. Collect with lifecycle awareness. Do not observe the entire sample table for a dashboard graph. Use the existing 60-second ring for live display, bounded time-range queries for charts, and stable keyset pages for exports. Use DataStore only for simple display preferences if needed.

### Suggested source layout

| Location | Responsibilities |
|---|---|
| :engine | Pure measurement types, active-time logic, interval matching, learning, taper model, forecasting and replay tests |
| :app / capture | Android sensor adapter, clock, subscription coordination, recording service and plug-in notifications |
| :app / data | Room entities, DAOs, repositories, model snapshots, importer and export adapters |
| :app / ui | Dashboard, recorder, history, detail and diagnostics ViewModels with existing Android Views |
| :app / bootstrap | Application-scoped dependency wiring, upgrade gate and stale session recovery |

## Database v1

The companion schema.sql is a SQLite design prototype. Implement equivalent invariants using Room entities, generated schemas, unique indexes, transaction validation and tests. Use Room 2.8.5 as the reviewed baseline. Pin a compatible Android Gradle Plugin, Kotlin, KSP, JDK and wrapper together during the build spike. Verify generated DDL rather than assuming Room emits every draft CHECK constraint.

| Table | Grain and purpose |
|---|---|
| recording | One per run. Start and stop UTC, source, algorithm version, status, optional charger label. A unique nullable slot allows one active recording. |
| sample | One row per recording and sequence. Relative elapsed time, battery readings, status, screen, temperature, input limits and the values actually shown, including multiplier and ETA. |
| power_interval | One completed counter interval keyed to its ending sample. Store duration, gain, average counter watts, nullable matched raw watts, boundary levels, mixed screen state and validity. A missing reading is distinct from zero. |
| recording_event | Sparse plug, pause, resume, gap, reset, thermal or acquisition events. Use typed columns or a new child table for future high-rate channels. |
| calibration_band | One row per version and charge band. Store both discounted energies, running mean, M2, accepted duration and count. Preserve W·ms as mJ. |
| taper_band | One row per version and lower percentage boundary. Persist rate in µAh/ms and observed duration. |
| import_receipt | One per source type and digest. Retain a receipt after a session is deleted to prevent accidental auto-import on the next launch. |

Use elapsed time for energy, gaps and ETA error. Wall clock is for display only. Legacy files have no reliable absolute start, so allow unknown dates. Mark the algorithm version independently of the database version. Keep original predictions and calibration factors immutable. A future model comparison should write a separate versioned replay, never replace the historical readings. For future charger comparisons use an optional user label. Any added metrics must declare units, cadence and missing-value behaviour.

### Durability and recovery

1. Create the active row in a transaction. Serialise repeated start and stop commands. Use an explicit state transition for active → full, stopped, unplugged, timeout, failed or interrupted.
2. Start with one transaction per tick containing the sample, completed intervals, events and any model change. Publish committed progress only after success. Measure battery cost on the Find N6 before experimenting with batching. If a transaction fails, discard speculative model changes, reload the last committed model, stop capture and show a recoverable error.
3. On cold process start, mark orphaned active rows interrupted before accepting a new recording. Retain committed data and never bridge a gap across reboot. Do not mark a live service interrupted on ordinary screen recreation.
4. Keep recorded history local until the user deletes it. Show database size and a low-storage warning. Do not silently evict history. Cascade deletion to samples, intervals and events. Keep aggregate learning separate and explain that clearing learning and deleting sessions are different actions.
5. Preserve the current four-hour limit, disconnect grace, optional notification and automatic stop at full. Do not start or extend recording just to train the model.

## Upgrade without losing the current session

**Legacy → Room is a one-time import.** A Room schema migration starts only after the first Room database exists.

1. Gate recording and learning until the app-private legacy file and preferences have been examined. Skip absent inputs. Never scan user storage. External CSV files require an explicit file-picker action.
2. Validate headers, declared units, field counts, finite numbers, booleans, and ascending elapsed times. Treat blanks as unknown. Preserve recorded multipliers. Derive mixed-screen intervals from the full span, including both endpoints. Quarantine malformed or truncated rows with a visible recovery option. Keep the original available for export.
3. Compute SHA-256 over the source bytes. Stream validated rows into a transaction and create a receipt atomically. On failure, roll back the import and leave the source untouched. Check counts, final elapsed time, total counter gain and matched ratio before cutover. Never train on previously recorded CSV rows during import.
4. Parse display/learned18 separately. Validate all 34 fields, finite values, ranges and three calibration plus eight taper records. Import all learned state once under an independent receipt. Preserve valid learning even if the CSV is absent. Do not use a silent reset on parse failure. Clearing calibration must not re-import legacy values. Treat session/report as an old display string, not a data source.
5. Keep the original files read-only during the transition. Handle explicit deletion or reset so legacy copies cannot resurrect data. Once new sessions exist, an old binary cannot display them. Provide export or a forward fix, never a destructive downgrade.
6. Commit generated Room schemas to Git. Test all future upgrade paths with MigrationTestHelper and assertions on the data itself. Never ship destructive fallback for charging history.

## Query acceptance tests

The companion queries.sql contains four executable projections. The first two are energy-weighted, so short noisy intervals do not get the same influence as long intervals.

| Question | Acceptance condition |
|---|---|
| Does the 1× sensor agree with counter power? | Divide summed counter energy by summed raw sensor energy on identical matched intervals. Never average individual ratios. |
| Does screen state change charging? | Group by charge range and screen state. Exclude mixed and boundary-crossing intervals. Show coverage and compare similar charge levels, thermal conditions and chargers before drawing conclusions. |
| How accurate was the ETA? | Compare the first eligible app prediction with actual time to 100%. Exclude incomplete and unknown-outcome sessions. Report wall time and active time separately in the UI. |
| Can a recording be exported safely? | Freeze a sequence watermark and page by primary key. Join interval measurements onto ending samples only. Preserve the legacy 22-column order and null conventions. |

Add indexes only after inspecting query plans with realistic history. A one-second four-hour recording contains up to roughly 14,400 readings. Benchmark a history of 100 long sessions, measuring write latency, storage, memory and battery drain. Introduce per-minute summary tables only if measurements justify them.

## Delivery order and release gates

| Change | Deliverable | Gate before moving on |
|---|---|---|
| 1 · Build and baseline | Gradle wrapper, CI, :engine tests, unchanged screens and recorder | Clean build and signed update over v1.8. Replay output agrees with the old implementation. |
| 2 · Capture boundary | Typed snapshots, one sampler and deterministic engine. Keep the CSV writer temporarily. | Dashboard + recorder + notifications still give one sample and one learning update per tick. Rotation and fold changes do not start a new session. |
| 3 · Room and importer | Entities, DAOs, transactions, legacy import, recovery, versioned schema and fixtures | Repeat import, malformed file, interrupted write, missing counter, model reset and migration tests pass. Compare against CSV only in test builds. |
| 4 · Room cutover | Room becomes the only recorder writer. History list, detail, delete, CSV export and summary use repositories. | Record A then B. Both survive restart. Deleting A leaves B and learned state intact. No runtime dependency on a CSV file. |
| 5 · Analysis | Charge curves, screen-state comparisons, forecast error and calibration history | Query plans, storage and endurance tests pass on the target phone. Verify screen-off capture and process interruption on ColorOS. |

**First shippable milestone:** a signed update that imports v1.8 data and lets the user record, inspect, export and delete multiple sessions without losing calibration. Defer Compose conversion, automatic charger identification and algorithm tuning until this is stable.

## Prototype evidence and limits

From the extracted folder, run `python3 verify.py /path/to/N6-Charge.csv` with a compatible v1.8-format report. The script uses a temporary in-memory SQLite database. It is a design check, not a production importer or an Android benchmark. No phone data is bundled.

The supplied session produced 490 samples and 89 matched intervals covering 455.536 s. Matched averages were 19.0998 W from the counter and 9.9817 W from the raw sensor, yielding 1.91347×. This session-wide ratio differs slightly from the calibration algorithm’s accepted-block estimate. The session stopped at 90%, so it contributed no completed ETA error. A synthetic four-hour fixture verified 14,401 endpoint-inclusive samples in 29 pages and a known +3 minute ETA error. Repeat import, cascade deletion and a duplicate active row were checked in SQLite. Room compilation, actual Android migrations and device behaviour remain implementation work.

## Android references

- [Architecture recommendations](https://developer.android.com/topic/architecture/recommendations)
- [Room releases and dependencies](https://developer.android.com/jetpack/androidx/releases/room)
- [Asynchronous Room queries](https://developer.android.com/training/data-storage/room/async-queries)
- [Testing Room migrations](https://developer.android.com/training/data-storage/room/migrating-db-versions)
