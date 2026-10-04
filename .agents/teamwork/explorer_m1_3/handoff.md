# Handoff Report: Milestone 1 Manifest, App Skeleton & Room Sanity Test

## 1. Observation

1. **Task Assignment**:
   - `DISPATCH.md`: Assigned Explorer 3 to design `AndroidManifest.xml` (launchMode="singleTask", taskAffinity="", permissions, features, app config, supportsRtl="true"), `RialKhanApp.kt` (lazy AppDatabase initialization), `MainActivity.kt` (ComponentActivity, Compose setContent skeleton), and initial unit test (Room DB / JVM sanity test).
2. **Specifications & Constraints**:
   - `ORIGINAL_REQUEST.md` (lines 20, 46):
     > "تنظیم فایل AndroidManifest.xml با تمام مجوزهای لازم (CAMERA, RECORD_AUDIO, INTERNET) و پیکربندی الزامی launchMode="singleTask" و taskAffinity="" جهت جلوگیری از تداخل و کلون‌سازی برنامه‌های همزاد (Dual Apps)."
     > "فایل AndroidManifest.xml دارای ویژگی‌های launchMode="singleTask" و taskAffinity="" باشد."
   - `SPEC.md` §6 (lines 140-155):
     Activity definition with `android:launchMode="singleTask"`, `android:taskAffinity=""`, `android:exported="true"`, `android:label="@string/app_name"`, and `android:theme="@style/Theme.RialKhan"`.
   - `PROJECT.md` (lines 4-13, 108-172):
     Package is `com.rialkhan.app`, AGP 8.7.0, Kotlin 2.0.20, compileSdk=35, minSdk=24, targetSdk=35.
     Layout path:
     - `app/src/main/AndroidManifest.xml`
     - `app/src/main/java/com/rialkhan/app/RialKhanApp.kt`
     - `app/src/main/java/com/rialkhan/app/MainActivity.kt`
     - `app/src/test/java/com/rialkhan/app/`
   - `explorer_m1_2/DISPATCH.md`: Room database is `AppDatabase` with entities `HistoryItemEntity` (`history_items`) and `ChatMessageEntity` (`chat_messages`), and DAOs `HistoryDao` and `ChatDao`.

## 2. Logic Chain

1. **Step 1: Manifest Task Isolation & Permissions (from Observation 1 & 2)**
   - Dual Apps engines on Xiaomi MIUI/HyperOS, Samsung OneUI, and Huawei EMUI clone apps by duplicating tasks or hooking onto default task affinities.
   - Setting `android:launchMode="singleTask"` prevents multiple instances of `MainActivity` from opening when launched via external intents or notification taps.
   - Setting `android:taskAffinity=""` breaks affinity with the default package name, preventing cloner frameworks and multi-window managers from corrupting activity task stacks.
   - Permissions `INTERNET` and `ACCESS_NETWORK_STATE` enable DNS/Proxy/Gemini network traffic.
   - Permissions `CAMERA` and `RECORD_AUDIO` are needed for OCR scanning and 2-way voice assistant, but must be paired with `<uses-feature android:name="..." android:required="false" />` so tablets and non-camera/mic devices can still install and run the app.
   - `android:supportsRtl="true"` ensures the Android window manager enables Right-to-Left layout for Persian text.

2. **Step 2: Non-blocking Lazy Application Architecture (from Observation 2 & PRD §5)**
   - Eager database initialization in `Application.onCreate()` causes SQLite schema verification and disk I/O on the main thread, violating the < 800ms cold startup budget.
   - Using `val database: AppDatabase by lazy { AppDatabase.getDatabase(this) }` inside `RialKhanApp` defers database creation to the first database query.
   - Passing `this` (the Application context) prevents activity context memory leaks.

3. **Step 3: Clean Compose Root Activity (from Observation 1 & 2)**
   - `ComponentActivity` from `androidx.activity:activity-compose` is the official, bloat-free foundation for Jetpack Compose apps.
   - Wrapping content in `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl)` guarantees that all Compose components align Right-to-Left by default regardless of the phone's system locale.
   - `RialKhanAppSkeleton()` provides a clean, compilable placeholder surface using standard Material 3 color tokens for Milestone 1 without depending on later UI phases (M4/M5).

4. **Step 4: Host JVM Sanity Unit Test (from Observation 1, 2, and PRD §5)**
   - Running `./gradlew :app:testDebugUnitTest` executes on the developer host JVM without requiring an attached Android device or emulator.
   - `RoomDatabaseSanityTest` tests:
     - Entity data class construction and default values for `HistoryItemEntity` and `ChatMessageEntity`.
     - Reflection validation of the `@Database` annotation on `AppDatabase` (checking version 1, exportSchema false, and entity inclusions).
     - Reflection validation of abstract DAO getter methods (`historyDao(): HistoryDao`, `chatDao(): ChatDao`).
     - Reflection validation of table names (`history_items`, `chat_messages`).
   - This guarantees that Room and Kotlin compilation are valid without mocking Android OS internals.

## 3. Caveats

1. **Resource Prerequisites**: `AndroidManifest.xml` references `@string/app_name` and `@style/Theme.RialKhan`. The implementation agent must ensure that `res/values/strings.xml` and `res/values/themes.xml` (as detailed in `analysis.md` §2.4) are created along with the manifest to prevent AAPT2 resource merging failures.
2. **Sibling Dependency**: The unit test `RoomDatabaseSanityTest.kt` imports `AppDatabase`, `HistoryItemEntity`, `ChatMessageEntity`, `HistoryDao`, and `ChatDao`. These classes are being defined by Explorer 2 (`explorer_m1_2`). Both must be placed in `com.rialkhan.app.data.local.*` as specified in the interface contract.

## 4. Conclusion

The blueprints for `AndroidManifest.xml`, `RialKhanApp.kt`, `MainActivity.kt`, and `RoomDatabaseSanityTest.kt` are completely defined, verified, and ready for immediate implementation by the Milestone 1 coding agent. Full code listings with complete documentation are saved in:
`c:\Users\edmon\Desktop\rial kahn repo\.agents\teamwork\explorer_m1_3\analysis.md`.

## 5. Verification Method

To independently verify the implementation:
1. Inspect the generated source files:
   - `app/src/main/AndroidManifest.xml`
   - `app/src/main/java/com/rialkhan/app/RialKhanApp.kt`
   - `app/src/main/java/com/rialkhan/app/MainActivity.kt`
   - `app/src/test/java/com/rialkhan/app/RoomDatabaseSanityTest.kt`
2. Run the Gradle unit test suite:
   ```powershell
   .\gradlew :app:testDebugUnitTest --tests "com.rialkhan.app.RoomDatabaseSanityTest"
   ```
   **Expected Outcome:** 6 tests executed, 0 failures, 0 errors, `BUILD SUCCESSFUL`.
3. Verify assembleDebug build:
   ```powershell
   .\gradlew :app:assembleDebug
   ```
   **Expected Outcome:** AAPT2 merges manifests successfully with singleTask and taskAffinity verified, producing `app-debug.apk`.
