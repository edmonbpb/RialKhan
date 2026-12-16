# نقشه راه اجرایی و چک‌لیست وظایف پیاده‌سازی (TASKS.md)
## راهنمای گام‌به‌گام برای تیم توسعه و ایجنت‌های عامل
**نام پروژه:** ریال‌خوان (RialKhan)
**نسخه:** ۲.۱.۰

**وضعیت انطباق با کد:** هر سطر این چک‌لیست وضعیت امروز درخت زندهٔ `com.rialkhan.app` را می‌گوید؛ فایل‌ها و نمادها با نام آمده‌اند نه با شمارهٔ سطر. درخت اصلی ۷۹ فایل Kotlin دارد و ردیف آزمون JVM آن ۹۷ فایل با ۱۰۷۲ متد `@Test` است. وظیفه‌ای که کد یا آزمونش نیست باز علامت خورده است. کارهای وابسته به مالک در بخش «بدهی فنی / کار باز» فهرست شده‌اند.

---

### فاز ۱: راه‌اندازی زیرساخت، ساختار پروژه و لایه داده (Foundation & Data Layer)
- [x] **وظیفه ۱.۱:** پیکربندی بیلد در `app/build.gradle.kts` و `gradle/libs.versions.toml`: بستهٔ `com.rialkhan.app`، `versionName = "2.1.0"` و `versionCode = 2`، `minSdk = 24`، `targetSdk = 36`، `compileSdk = 36` با `minorApiLevel = 1`، Java 11. کتابخانه‌ها: Kotlin `2.4.0`، AGP `9.1.1`، Compose BOM `2024.09.00` (Material 3)، Room `2.7.0` با KSP `2.3.5`، CameraX `1.5.0`، OkHttp `4.10.0`، Gson `2.11.0`، coroutines `1.10.2`، activity-compose `1.10.1`، `litertlm-android:0.20.1`، `work-runtime-ktx:2.11.2`، Firebase BOM `34.17.0` (فقط `firebase-auth`)، play-services-auth `21.1.1`، androidx.credentials `1.5.0` با credentials-play-services و googleid `1.1.1`، و `androidx.biometric:biometric:1.1.0` از `libs.androidx.biometric`. افزونهٔ `secrets` ریشهٔ `.env` (`GEMINI_API_KEY`) را فقط در `BuildConfig` نسخهٔ debug می‌گذارد؛ نسخهٔ release هرگز کلید را در خود ندارد.
- [x] **وظیفه ۱.۲:** پیکربندی `AndroidManifest.xml`: مجوزهای `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `RECORD_AUDIO`، `FOREGROUND_SERVICE`، `FOREGROUND_SERVICE_DATA_SYNC` و `POST_NOTIFICATIONS`؛ کوئری‌های `android.speech.RecognitionService` و `android.intent.action.TTS_SERVICE`؛ کتابخانه‌های بومی اختیاری OpenCL (`libvndksupport.so`، `libOpenCL.so`، `libOpenCL-car.so`، `libOpenCL-pixel.so`)؛ `android:allowBackup="false"`؛ `android:supportsRtl="true"`؛ و اعلام سرویس پیش‌زمینهٔ `SystemForegroundService` برای `dataSync`.
- [x] **وظیفه ۱.۳:** لایهٔ داده با Room: `AppDatabase`، `ChatDao`، `HistoryDao`، `ReceiptMediaDao` و موجودیت‌های `ChatMessageEntity`، `HistoryItemEntity`، `ReceiptMediaEntity`؛ مخزن‌های `ChatRepository` و `HistoryRepository`؛ نگهداری رسانه در `ReceiptMediaStore`. تنظیمات در `ThemePreferencesManager` (`AppPreferences`) ذخیره می‌شود: تم، روز/شب، فونت، پروکسی، سرعت/زیروبمی صدا، پشتیبان خودکار Drive، قفل برنامه، `activeOfflineModelId`، `scanEnginePreference` و `NetworkConfig`.
- [x] **وظیفه ۱.۴:** پاک‌سازی کاتالوگ وابستگی‌ها: کتابخانه‌های بی‌استفاده از `gradle/libs.versions.toml` و `app/build.gradle.kts` حذف شدند و فقط وابستگی‌های زندهٔ بالا در بیلد مانده‌اند؛ `androidx.biometric` به کاتالوگ آمد و import بی‌استفادهٔ لاگ‌گیری از `AppNetworkManager` برداشته شد. وابستگی‌های حذف‌شده دیگر در بیلد یا کاتالوگ نیستند.

---

### فاز ۲: هستهٔ پردازش ریاضی و تبدیل (Core Engine)
- [x] **وظیفه ۲.۱:** `domain/engine/PersianNumberUtil.kt`: تبدیل ریال به تومان با `ConversionResult`، نگارش حروفی رسمی («یکصد»، «پانصد») تا طبقات هزار/میلیون/میلیارد/تریلیون/کادریلیون/کوینتیلیون، خروجی «خارج از محدوده» در نبود پشتیبانی، نرمال‌سازی ارقام فارسی/عربی/لاتین، شمارشگر زندهٔ صفرها (`zeroCountDescription`) و کلیدهای میانبر با سقف `Long.MAX_VALUE` (`ZeroShortcut`). آزمون‌ها: `PersianNumberUtilTest`، `PersianNumberUtilScaleTest`، `PersianNumberUtilAdversarialStressTest`، `PersianGroupingSeparatorTest`.
- [x] **وظیفه ۲.۲:** کارت پیش‌فاکتور، تخفیف درصدی و مالیات بر ارزش افزوده در برنامه وجود ندارد؛ کد و محاسبهٔ آن قبلاً حذف شده و امروز هیچ «مبلغ قابل پرداخت» جداگانه‌ای ذخیره نمی‌شود.
- [x] **وظیفه ۲.۳:** داشبورد بنتوگرید با مبالغ سریع (`ui/components/BentoGridDashboard.kt`)، جزیرهٔ مالی شناور (`ui/components/FloatingFinancialIsland.kt`) و ورود دستی با کلید عددی و چیپ‌های افزودن سریع (`ui/screens/ManualInputScreen.kt`).

---

### فاز ۳: معماری شبکه، پروکسی و ارتباط با هوش مصنوعی (Network & Gemini API)
- [x] **وظیفه ۳.۱:** `data/network/AppNetworkManager.kt` و `data/network/NetworkConfig.kt`: فقط پروکسی اختیاری HTTP (پورت پیش‌فرض ۸۰۸۰) یا SOCKS5 (پورت پیش‌فرض ۱۰۸۰۸) با میزبان/پورت/نام‌کاربری/گذرواژه (`ProxyType`، `NetworkConfig`). هیچ resolver داخلی، حالت DNS یا سامانهٔ ضدتحریم DNS وجود ندارد؛ نام‌گذاری میزبان‌ها با DNS سیستم‌عامل است و همهٔ HTTP از `AppNetworkManager.getClient()` عبور می‌کند. گذرواژه فقط روی HTTP اعمال می‌شود و محدودیت SOCKS5 با `proxyCredentialsUnsupported`/`proxySocksAuthUnsupported` اعلام می‌شود.
- [x] **وظیفه ۳.۲:** پروب زندهٔ Gemini روی اندپوینت رسمی مدل‌ها (`testActiveGeminiConnection`، `checkGeminiConnectivity`) با دستگاه داوری صادقانه (`GeminiProbeVerdict`، `classifyGeminiProbe`، `probeFailureLabelFa`). فقط `ModelsListed` و سه وضعیت «مسیر باز» شاهد رسیدن بسته‌ها به گوگل‌اند؛ `5xx`، `4xx` دیگر و شکست‌های انتقال صریحاً «اتصال به گوگل اثبات نشده است» می‌گویند. هیچ بج ثابت «ضدتحریم / فعال» در رابط وجود ندارد. آزمون `GeminiProbeHonestyTest` این داوری‌ها را می‌سنجد.
- [x] **وظیفه ۳.۳:** `data/network/GeminiClient.kt` برای خوانش رسید و چت (`generateResponse`، `listAvailableModels`، `listModelsForGeneration`، `refusalSentenceFa`)، نگهداری رمزنگاری‌شدهٔ کلید کاربر با `UserApiKeyManager` (Android Keystore)، ورودی صوتی ابری با `GeminiSpeechClient` و پاسخ‌های سهمیه با `GeminiQuotaAnswers`. کلید در سرآمد `GEMINI_API_KEY_HEADER` (`x-goog-api-key`) می‌رود نه در آدرس.

---

### فاز ۴: موتور طراحی بصری، پوسته‌ها و تایپوگرافی (UI Engine & Theming)
- [x] **وظیفه ۴.۱:** فونت‌های بومی وزیرمتن، مرکزی‌تکست و روبیک در منابع برنامه و انتخاب از `AppFontFamily` در `ui/theme/AppTypographyConfig.kt`.
- [x] **وظیفه ۴.۲:** موتور تایپوگرافی با اندازه و پالت رنگ قابل تنظیم و توابع `fs()` در `AppTypographyConfig.kt`.
- [x] **وظیفه ۴.۳:** هشت پوستهٔ محصولی در `ui/theme/ThemeMode.kt` (`AppThemeMode`) که هر کدام طرح روز و شب مستقل دارند، به‌علاوهٔ سه‌گانهٔ `DayNightMode` (روز/شب/خودکار)، کامپوننت‌های شیشه‌ای در `ui/components/GlassComponents.kt` و کیت مشترک در `ui/components/UiKit.kt`.

---

### فاز ۵: رابط کاربری صفحات و جریان‌های کاربری (Screens & Navigation)
- [x] **وظیفه ۵.۱:** صفحهٔ اسکن رسید (`ui/screens/ScanScreen.kt`) با `ReceiptCameraPreview` (CameraX) یا انتخاب از گالری، کوچک‌سازی تصویر به حداکثر ضلع ۱۲۰۰ پیکسل (`ImageEncoder`، `VISION_MAX_EDGE`)، نتیجهٔ تک‌مبلغی با حروف فارسی (`PersianAmountCard`)، متن خام و کپی (`RawTextPanel`)، نمایش وضعیت شاهد/محدودیت‌ها، چیپ موتور فعال و میان‌بر «دانلود مدل آفلاین» در نبود مدل آفلاین.
- [x] **وظیفه ۵.۲:** صفحهٔ تبدیل دستی (`ui/screens/ManualInputScreen.kt`) با شمارشگر صفرها، کلیدهای میانبر، چیپ‌های مبلغ سریع و جزیرهٔ مالی.
- [x] **وظیفه ۵.۳:** صفحهٔ دستیار (`ui/screens/AssistantScreen.kt`) با چت متنی، پیوست تصویر رسید، تاریخچهٔ Room و ورودی/خروجی صوتی (`LiveVoiceManager`، `SpeechHelper`، `VoiceWaveform`).
- [x] **وظیفه ۵.۴:** صفحهٔ تاریخچه (`ui/screens/HistoryScreen.kt`) با جست‌وجوی ترکیب AND، یادداشت، اشتراک/خروجی و رسانهٔ رسید (`HistoryRepository`، `ReceiptMediaStore`).
- [x] **وظیفه ۵.۵:** صفحهٔ تنظیمات (`ui/screens/SettingsScreen.kt`) با پنج زبانهٔ «ظاهر»، «شبکه»، «هوش مصنوعی»، «پشتیبان‌گیری» و «امنیت»؛ صفحهٔ تنظیمات شبکه (`ui/screens/NetworkSettingsScreen.kt`) با `ProxySection` و `HealthPanel`.

---

### فاز ۶: حساب، همگام‌سازی ابری و امنیت (Auth, Cloud Sync & Security)
- [~] **وظیفه ۶.۱:** درِ حساب در کد کامل است: `AccountGate` در `MainActivity.kt` تنها مسیر ورود به پوسته است. `AccountState.SignedIn` (ایمیل تأییدشده) و `AccountState.Unavailable` (بیلد بدون `google-services.json`، تا کسی بیرون نماند) پوسته را باز می‌کنند؛ `NeedsVerification` با نشانی خالی، `Failed` و `EmailSent` صفحهٔ ورود یا انتظار تأیید را نشان می‌دهند. مسیر ایمیل با `AccountGateway`، `FirebaseAccountGateway`، `AccountController`، `LoginScreen`، `VerifyPendingScreen` و مسیر گوگل با `GoogleSignInControl` و `GoogleIdentityLauncher` (Credential Manager / Google ID) پیاده شده است. هیچ درِ مهمان یا حالت مهمانی وجود ندارد؛ `AccessStateManager` فقط نشست Drive را نگه می‌دارد. **مانده (بیرون از کد، مالک):** تأیید OAuth گوگل و Play Console و پیکربندی کنسول.
- [x] **وظیفه ۶.۲:** پشتیبان رمزنگاری‌شدهٔ Drive با `CloudBackupEngine`، `GoogleDriveSyncManager` و `CloudDataKey`: رمزنگاری AES-GCM با کلید ۲۵۶ بیتی در `appDataFolder`/`CloudDataKey` و نوشتن در پوشهٔ `drive.appdata` حساب خود کاربر؛ ارسال دستی و تیک خودکار (پیش‌فرض خاموش)؛ بازیابی و ثبت `remoteId` پس از بازیابی. نشست Drive از درِ حساب جداست. سمت OAuth/کنسول گوگل کار مالک است.
- [x] **وظیفه ۶.۳:** قفل برنامه با `AppLockManager` (بیومتریک/PIN با `androidx.biometric`)، `FLAG_SECURE` روی پنجرهٔ ریشه، پاک‌شدن خودکار کلیپ‌بورد و وضعیت `isAppLocked` در `MainActivity`/`MainViewModel`.
- [x] **وظیفه ۶.۴:** کلید API فقط در `BuildConfig` نسخهٔ debug خوانده می‌شود و نسخهٔ release هرگز `GEMINI_API_KEY` را در خود ندارد (`tools/dex_key_scan.py`).

---

### فاز ۷: بینایی ماشین رسید، صدا و واکنش‌گرایی (Vision, Voice & Responsive)
- [x] **وظیفه ۷.۱:** `domain/offline/VisionTextGateway.kt` و `domain/vision/ReceiptVisionScanner.kt`: قرارداد مشترک `VisionTextGateway` با پیاده‌سازی‌های `GeminiVisionTextGateway` (آنلاین) و `LocalGemmaClient` (آفلاین)؛ `ReadingEngine` با برچسب‌های «بینایی ماشین گوگل» (`GeminiVision`) و «مدل آفلاین Gemma» (`OfflineGemma`). خوانش اول با `RECEIPT_VISION_PROMPT_FA` و شاهد دوم با `SECOND_WITNESS_PROMPT_FA` (`WitnessState`، `WitnessVerdict`، `compareWitnesses`)؛ پارس پاسخ با `parseModelAnswer`/`parseModelJson`/`parseSecondWitnessAmount`. بررسی داده‌بودن متن رسید در `ReceiptIsDataNotInstructionTest` و ترتیب شاهدها در `WitnessComparisonTest` نگه داشته می‌شود.
- [x] **وظیفه ۷.۲:** تصمیم تک‌مبلغی و واحد پول: پرامپت شمارهٔ کارت، پیگیری، مرجع، RRN/STAN، پایانه، پذیرنده، تاریخ، موجودی، کد ملی، شبا، تلفن و کد پستی را از مبلغ جدا می‌کند؛ `decideAmountUnit` و `amountAsRial` واحد گزارش‌شده را مدیریت می‌کنند و واحد نامشخص با `UNKNOWN_UNIT_FA` به پرسش از کاربر می‌رسد.
- [x] **وظیفه ۷.۳:** متن خام رسید خط‌به‌خط در `RawTextPanel` با دکمهٔ کپی نمایش می‌یابد و در صورت غیرقابل‌خواندن بودن پاسخ، متن خام پاسخ مدل با `ModelRawTitleFa` برای عیب‌یابی می‌آید. حالت‌های شکست در `VisionUnavailableReason` و `UNAVAILABLE_MESSAGES_FA` پیام‌های فارسی متمایز دارند (`NoApiKey`، `NoConnectivity`، `SanctionBlocked`، `RequestRejected`، `ServerUnavailable`، `ImageUnavailable`، `OfflineModelMissing`، `OfflineRuntimeError`) و `ScanScreen` برای هر کدام مسیر رفع مشکل را تعیین می‌کند.
- [x] **وظیفه ۷.۴:** صدا و زنگ: زنگ تأیید دوفرکانسی با هالهٔ اکو در `util/ChimePlayer.kt` که هرگز مانع خوانش نمی‌شود؛ شیت تنظیم زیروبمی/سرعت و تست زنگ در `ui/components/VoiceCustomizationSheet.kt`؛ خوانش مبلغ از حروف در `util/SpeechHelper.kt`؛ گفت‌وگوی زنده در `util/LiveVoiceManager.kt`.
- [x] **وظیفه ۷.۵:** واکنش‌گرایی و RTL: سقف عرض بدنه ۷۶۰dp (`ContentMaxWidth`) و نوار پایین ۶۴۰dp (`BottomBarMaxWidth`) در `MainActivity.kt`، هدف لمسی `MinTouchTarget = 48.dp` در `ui/theme/Dimens.kt`، چیدمان راست‌به‌چپ با `LayoutDirection.Rtl` و `android:supportsRtl="true"`.
- [x] **وظیفه ۷.۶:** آزمون‌های واحد JVM: **۹۷ فایل** با **۱۰۷۲ متد `@Test`** زیر `app/src/test/java/com/rialkhan/app/` و نتیجهٔ آخرین اجرای آفلاین: **۹۸ فایل نتیجهٔ XML (۹۸ سوئیت)، ۱۰۷۲ آزمون، ۰ شکست، ۰ خطا، ۰ رد**. ردیف instrumented: **۹ فایل** شامل ۷ کلاس با ۱۳ متد `@Test` و دو کمک‌کننده (`AppStateReset.kt`، `UiScroll.kt`). لینت: ۰ خطا، ۶۰ هشدار، ۴ راهنما. Robolectric روی این میزبان قابل استفاده نیست و هیچ آزمونی از آن استفاده نمی‌کند.

---

### فاز ۸: مدل‌های آفلاین Gemma و آماده‌سازی انتشار (Offline Gemma)
- [x] **وظیفه ۸.۱:** کاتالوگ و مشاورهٔ دستگاه: `domain/offline/GemmaModelCatalog.kt` با `GemmaModelSpec` و `GemmaModelCatalog.ALL` شامل چهار مدل `.litertlm` (Gemma 4 E2B و E4B قابل دانلود مستقیم با SHA-256 ثبت‌شده؛ Gemma 3n E2B و E4B دروازه‌دار با `requiresHuggingFaceAccess = true` و چک‌سام خالی و `isDirectlyDownloadable` نادرست). `domain/offline/DeviceCapabilityInspector.kt` با `DeviceAdvisory` (`Recommended`، `TightRamWarning`، `InsufficientDiskSpace`)، `DeviceCapabilityRules.assessModelFit` و سربار ذخیره‌سازی ۵۰۰ مگابایتی (`STORAGE_HEADROOM_BYTES`). کاتالوگ باز است و هشدار رم فقط نرم است؛ مدل‌ها پنهان، غیرفعال یا قفل نمی‌شوند. آزمون: `GemmaModelCatalogTest`.
- [x] **وظیفه ۸.۲:** دانلود و ذخیره‌سازی: `data/offline/GemmaModelRepository.kt` با `GemmaModelStorage`، `ModelDownloadEngine`، `OkHttpDownloadSource`، `OfflineModelSelection`، `DownloadRequestOutcome` و `downloadRefusalReasonFa`؛ و `data/offline/ModelDownloadWorker.kt` با کار یکتای `gemma_model_download_<id>`، پیش‌زمینهٔ `dataSync` و اعلان پیشرفت. فایل `.part` زیر `filesDir/models/` قابل ازسرگیری است، SHA-256 بررسی می‌شود و ارتقا با تغییرنام اتمی به `<modelId>.litertlm` انجام می‌شود؛ دانلود از پروکسی کاربر (`AppNetworkManager.getClient()`) عبور می‌کند. مدل دروازه‌دار یا ناشناخته با دلیل صادقانه رد می‌شود و پس از دانلود موفق، در نبود مدل فعال، مدل تازه خودکار فعال می‌شود. آزمون: `GemmaModelRepositoryTest`.
- [x] **وظیفه ۸.۳:** اجرای LiteRT-LM: `data/offline/LocalGemmaClient.kt` با `LocalGemmaClient` (پیاده‌سازی `VisionTextGateway` با `engine = ReadingEngine.OfflineGemma`)، `LocalGemmaSession`، `LocalGemmaEngineFactory` و `LiteRtGemmaEngineFactory` که `EngineConfig`/`Engine` را با `Backend.GPU()` می‌سازد و در خطا به `Backend.CPU()` برمی‌گردد؛ نبود مدل با `VisionUnavailableReason.OfflineModelMissing` و خطای زمان اجرا با `OfflineRuntimeError` گزارش می‌شود. قواعد ProGuard برای `LiteRtLmJni`، `LiteRtLmJniException`، `NativeLibraryLoader`، `InputData`، `InputData$*`، `BenchmarkInfo` و `EmbeddingResponse` در `app/proguard-rules.pro` نگه داشته می‌شوند. آزمون‌ها: `LocalGemmaClientTest` و `LiteRtLmProguardRulesTest`.
- [x] **وظیفه ۸.۴:** انتخاب حالت و سیم‌کشی: `ScanEnginePreference` (`Auto`، `OnlineGemini`، `OfflineGemma`) و `AiModeResolver` (خودکار فقط با مدل فعال نصب‌شده و نبود کلید یا شبکه آفلاین می‌رود؛ انتخاب صریح رعایت می‌شود). `MainViewModel` برای اسکن از `gateway` مناسب و برای چت از `localGemmaClient.generateResponse` در حالت آفلاین استفاده می‌کند و `chatTurnMayBeWritten` پارامتر `offlineReady` را می‌پذیرد. `ThemePreferencesManager` کلید `KEY_SCAN_ENGINE` (`scanEnginePreference`) را می‌خواند و می‌نویسد. آزمون‌ها: `OfflineModeWiringTest`، `OfflineModelsViewModelWiringTest`.
- [x] **وظیفه ۸.۵:** رابط کاربری مدل‌های آفلاین: `domain/offline/OfflineModelUi.kt` با `OfflineModelUi`، `DownloadProgressSnapshot`، `buildOfflineModelsUi`، `scanEnginePreferenceOf` و `modelSizeGiBFa`؛ کارت «مدل‌های آفلاین (Gemma)» در زبانهٔ «هوش مصنوعی» `SettingsScreen` (چیپ‌های حالت، خط «موتور فعال»، حجم، هشدار نرم، نوار پیشرفت/لغو/دانلود، انتخاب مدل فعال، حذف، پیام رد مدل دروازه‌دار) و چیپ موتور به‌همراه میان‌بر «دانلود مدل آفلاین» در `ScanScreen`. آزمون‌ها: `OfflineModelUiTest` و `OfflineModelsUiGuardTest`، به‌همراه `NoDnsRouteUiTest` و `StaleDnsCopyGuardTest` برای متن‌های شبکه‌ای.
- [x] **وظیفه ۸.۶:** سایت حقوقی زیر `docs/site/` (نسخه‌های HTML و متنی فارسی) با تاریخ ۱۴۰۵/۰۹/۲۴ برابر ۲۰۲۶/۱۲/۱۵ به‌روز شد و ادعاهای کهنه (پیش‌فاکتور، ML Kit، DNS ضدتحریم، مهمان) را ندارد؛ نشانی `rialkhan.pages.dev` است. استقرار Cloudflare و دامنهٔ اختصاصی کار مالک است.

---

### بدهی فنی / کار باز (Technical Debt & Open Work)
این موارد **انجام نشده‌اند** یا وابسته به مالک‌اند. تا بسته‌شدن، هرکدام باید باز بماند و در هیچ فهرست «تکمیل‌شده»ای نیاید.

1. **Firebase App Check (مالک):** پیکربندی و فعال‌سازی سمت کنسول Firebase و کلاینت App Check انجام نشده است.
2. **کلید امضای انتشار و امضا (مالک):** keystore و تنظیمات signing نسخهٔ release و گواهی انتشار هنوز کار باز مالک است.
3. **تأیید Play Console و OAuth گوگل (مالک):** تأیید برنامه در Play Console و تأیید OAuth گوگل (از جمله سمت کنسول برای دسترسی Drive) بیرون از کد است.
4. **استقرار Cloudflare (مالک):** استقرار Cloudflare Pages، دامنهٔ اختصاصی `rialkhan.pages.dev` و ارسال برای OAuth سایت حقوقی کار مالک است.
5. **پذیرش روی دستگاه واقعی (مالک):** ردیف instrumented وجود دارد (۹ فایل: ۷ کلاس با ۱۳ `@Test` و ۲ کمک‌کننده) و کامپایل آن با `:app:compileDebugAndroidTestKotlin --offline --no-configuration-cache` بررسی می‌شود. اجرای دستگاهی فقط با `adb shell am instrument` روی دستگاه آزمون `R58X30GS9QJ` (هرگز `6517e41c`) انجام می‌شود و **هرگز** با `:app:connectedDebugAndroidTest` که برنامه را حذف می‌کند. پذیرش نهایی روی دستگاه واقعی هنوز به‌عنوان کار باز ثبت است.
6. **دانلود مستقیم Gemma 3n:** اگر مالک دانلود مستقیم این دو مدل را بخواهد، باید دسترسی Hugging Face و چک‌سام تأییدشده فراهم شود؛ رفتار امروز نمایش در کاتالوگ باز و رد صادقانهٔ دانلود مستقیم است.
7. **احراز هویت پروکسی SOCKS5:** گذرواژهٔ پروکسی فقط روی HTTP پشتیبانی می‌شود؛ تونل SOCKS5 جای احراز هویت ندارد و UI این محدودیت را اعلام می‌کند. راه‌حل واقعی (تونل SOCKS5 احرازشونده) نوشته نشده است.
