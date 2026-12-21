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
- `GoogleAuth.kt` – Login ด้วย Google (Credential Manager + Sign in with Google)
- `RouteMap.kt` – draws the GPS route of a run on a Canvas (no map tiles, no API key)
- `LocalStore.kt` – local cache (JSON files in app-private storage): accumulated run history, last dashboard per range, finished-activity details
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

## Login ด้วย Google
ปุ่ม "เข้าสู่ระบบด้วย Google" อยู่ที่การ์ดบัญชีบนสุดของหน้าหลัก (ไม่บังคับ ใช้งานแอปได้แม้ไม่ล็อกอิน) ชื่อและอีเมลเก็บในเครื่องเท่านั้น ยังไม่มีเซิร์ฟเวอร์ของแอปมายืนยัน ID token

ตั้งค่าครั้งเดียวใน [Google Cloud Console](https://console.cloud.google.com/apis/credentials):
1. สร้าง/เลือกโปรเจกต์ แล้วตั้งค่า **OAuth consent screen** (เพิ่มอีเมลตัวเองเป็น Test user ถ้ายังเป็นโหมด Testing)
2. สร้าง **OAuth client ID ชนิด Android**: package `com.example.healthrunconnect` + SHA-1 ของคีย์ที่ใช้เซ็น APK (debug: `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`)
   - APK ที่ GitHub Actions build จะเซ็นด้วย debug keystore ของ runner ซึ่งเปลี่ยนไปทุกครั้ง ถ้าจะใช้ APK จาก Actions ให้เซ็นด้วย keystore คงที่ของคุณเองและใช้ SHA-1 ของมัน
3. สร้าง **OAuth client ID ชนิด Web application** แล้วคัดลอก Client ID (ลงท้าย `.apps.googleusercontent.com`)
4. ใส่ค่านั้นเป็น `GOOGLE_WEB_CLIENT_ID`: ในเครื่องใส่ใน `gradle.properties` (ห้าม commit) หรือ env var; บน GitHub ใส่เป็น repository secret ชื่อ `GOOGLE_WEB_CLIENT_ID`

ถ้ายังไม่ตั้งค่า ปุ่มจะแจ้งว่ายังไม่ได้ตั้งค่า Client ID

## เส้นทาง GPS และ Pace (หน้ารายละเอียดกิจกรรม)
- กราฟเส้นทางวิ่งวาดจากพิกัด GPS ใน Health Connect (ไม่มีแผนที่พื้นหลัง) ถ้า Health Connect ขออนุญาตรายกิจกรรม จะมีปุ่ม "อนุญาตดูเส้นทาง"
- กราฟ Pace ใช้ข้อมูลความเร็ว (`READ_SPEED`) ถ้าไม่มีจะคำนวณจากพิกัด GPS ทั้งสองกราฟแสดงเฉพาะเมื่อมีข้อมูลจริง ไม่ประมาณค่า
- ไอคอนแอปเป็น adaptive icon (หัวใจ + เส้นชีพจร) รองรับ themed icon บน Android 13+

## บันทึกข้อมูลในเครื่อง / ซิงค์ต่อเนื่อง
- ข้อมูลภาพรวมล่าสุดถูกบันทึกในพื้นที่ส่วนตัวของแอป (`filesDir/cache`, ไม่ถูกแบ็กอัปขึ้นคลาวด์) เปิดแอปแล้วแสดงทันที แล้วซิงค์จาก Health Connect ทับอัตโนมัติ (ทุก 2 นาทีขณะเปิดแอป และตอนกลับมาที่แอป)
- ประวัติการวิ่งสะสมเพิ่มขึ้นเรื่อย ๆ: กิจกรรมที่จบเกิน 6 ชั่วโมงและเคยคำนวณแล้วจะไม่ aggregate ซ้ำ อ่านเฉพาะกิจกรรมใหม่/เพิ่งจบ กิจกรรมที่ Health Connect ไม่มีแล้ว (เช่น เกินช่วงที่เก็บ) ยังแสดงจากที่บันทึกไว้ได้ ถ้าลบกิจกรรมใน Health Connect ต้องกด "ล้างข้อมูลที่บันทึกในเครื่อง" จึงจะหายจากแอปด้วย
- หน้ารายละเอียดกิจกรรมที่จบแล้ว (HR, เส้นทาง, pace) บันทึกไว้ เปิดซ้ำได้ทันที
- อ่านเร็วขึ้นด้วยการ aggregate หลายกิจกรรมพร้อมกัน (สูงสุด 4) และอ่านข้อมูลแต่ละประเภทแบบขนาน

## บันทึกเป็นไฟล์ในเครื่อง
การ์ด "บันทึกข้อมูลลงเครื่อง" ท้ายทุกแท็บ: ประวัติการวิ่งเป็น `.csv` และข้อมูลทั้งหมดที่ดึงมา (วิ่ง, VO₂max, ข้อมูลสุขภาพอื่น ๆ ตามช่วงที่เลือก) เป็น `.json` ใช้ตัวเลือกตำแหน่งไฟล์ของ Android (ไม่ต้องขอสิทธิ์พื้นที่เก็บข้อมูล) เลือกโฟลเดอร์ได้เอง เช่น Downloads
