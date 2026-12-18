# HealthRun Connect (starter project)

Android app (Kotlin + Jetpack Compose) that reads running and wellness data from Health Connect.

## Structure
- `HealthRepository.kt` – Health Connect access (paged reads, aggregate per run, latest HRV/VO2max)
- `HealthViewModel.kt` – UI state, availability / permission handling
- `MainActivity.kt` – activity, permissions, sharing
- `ChartView.kt` – small Canvas line chart (no external chart library)
- `ActivityDetail.kt` – per-activity detail model and heart-rate-zone calculation
- `HealthMetrics.kt` – list of every record type shown in the "ทั้งหมด" tab (label, unit, per-record summary)
- `Screens.kt` – Compose UI (today / history / progress / all-data tabs)
- `PermissionsRationaleActivity.kt` – privacy rationale screen required by Health Connect
- `ChatGptShare.kt` – builds a 30-day summary prompt and shares it to the ChatGPT app (only when the user taps the button)
- `DropboxExport.kt` – exports the 30-day run history as CSV to the Dropbox app
- `Theme.kt` – Material 3 theme (fixed dark)

## Build
1. Android Studio (Ladybug or newer), SDK Platform 35, JDK 17.
2. Open this folder as an existing Gradle project (Gradle 8.11.1 is set in `gradle/wrapper/gradle-wrapper.properties`; run `gradle wrapper` once if you want `gradlew` scripts).
3. Install/enable Health Connect on the device (built in on Android 14+).
4. Run, tap **เชื่อมต่อ Health Connect**, grant permissions.
5. APK: Build > Build Bundle(s) / APK(s) > Build APK(s) -> `app/build/outputs/apk/debug/`.

## Behaviour notes
- Running = `EXERCISE_TYPE_RUNNING` and `RUNNING_TREADMILL` sessions in the last 30 days.
- Distance / average HR per run use Health Connect aggregation (dedupes overlapping sources).
- Only exercise + distance permissions are required; every other permission is optional and shows "—" / "ไม่มีข้อมูล" if missing or not written by the source app. Nothing is estimated.
- The "ทั้งหมด" tab reads ~30 record types (steps, calories, sleep, weight, blood pressure, SpO2, nutrition, ...) for the last 30 days, one card per type with the latest value and up to 100 recent entries. A failure in one type does not affect the others. Menstruation / sexual-activity records are intentionally not read.
- HRV and VO2max show the latest reading in the window, with its date.

## Not verified / next steps
- Not compiled or device-tested in the authoring environment.
- Charts, Room cache, `READ_HEALTH_DATA_HISTORY` (data older than 30 days), strings.xml localization, app icon, R8 rules.
- Health Connect data access policy, privacy policy and Play Console declarations are required before public release.
- Tapping a run opens its detail: duration, energy (active/total), distance, steps, average pace, max/avg HR and time per HR zone (% of the highest HR seen in the last 30 days, not an age-based estimate). Missing data shows "—".
- Activity detail also plots heart rate across the whole run (zone bands behind the line) and can be shared as CSV (summary table + per-sample HR). The VO2max tab summarises every reading in the last 30 days as a chart plus stats, with CSV export.
- Data range chips (30 days / 90 days / 1 year / all) apply to every tab; the choice is remembered. Going beyond 30 days needs the `READ_HEALTH_DATA_HISTORY` permission, which is requested together with the others. Per record type at most 20 pages x 1000 records are read (newest first); a truncated count is shown as "≥".
