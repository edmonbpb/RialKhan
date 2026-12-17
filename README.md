# ریال‌خوان (RialKhan)
### دستیار هوشمند تبدیل ریال به تومان، خوانش رسید بانکی و مدیریت مالی
**توسعه‌یافته با Kotlin و Jetpack Compose | نگارش ۲.۱.۰**

**وضعیت انطباق با کد:** این README از روی درخت زندهٔ `com.rialkhan.app` نوشته شده است. `applicationId` و `namespace` هر دو `com.rialkhan.app` هستند؛ `versionName` برابر `"2.1.0"` و `versionCode` برابر `2` است. اپ امروز محلی‌محور است: با `CloudFeatures.ENABLED = false` بدون حساب و ورود باز می‌شود و پشتیبان‌گیری فقط محلی است؛ مسیر Google Drive و Firebase در درخت مانده و پشت همین سوئیچ خاموش است. سندها به‌جای شمارهٔ فایل و سطر، نام فایل و نماد را می‌آورند. **کارهای بازِ مالک** در `TASKS.md` (بخش «بدهی فنی / کار باز») آمده است: Firebase App Check، کلید امضای انتشار، تأیید Play Console و OAuth گوگل (موارد مربوط به Drive و Firebase تا وقتی سوئیچ خاموش است خواب‌اند)، استقرار Cloudflare برای سایت حقوقی، و پذیرش نهایی روی دستگاه واقعی.

---

## معرفی پروژه
«ریال‌خوان» یک اپلیکیشن بومی اندروید با Kotlin و Jetpack Compose است که برای حل دوگانگی **ریال** و **تومان** و خطای خواندن صفرها در رسیدهای کارتخوان، خودپرداز و فاکتورهای فروشگاهی ساخته شده است. این برنامه مبلغ رسید را می‌خواند، معادل تومان را به حروف فارسی می‌گوید، تبدیل و ماشین‌حساب دستی دارد و تاریخچه، دستیار گفتاری/متنی، پشتیبان رمزنگاری‌شدهٔ محلی روی خودِ دستگاه (فایل `.rkb`) و قفل برنامه را پوشش می‌دهد. برنامه بدون حساب کاربری و ورود باز می‌شود؛ مسیر Google Drive و Firebase پشت `CloudFeatures.ENABLED = false` خاموش است و کد و وابستگی‌هایش در درخت مانده‌اند.

خوانش رسید دو مسیر دارد:

- **آنلاین با Google Gemini:** درخواست به `generativelanguage.googleapis.com` با کلید API خودِ کاربر (`GeminiClient`)؛ کلید روی دستگاه و رمزنگاری‌شده با Android Keystore نگه داشته می‌شود (`UserApiKeyManager`).
- **آفلاین روی گوشی با مدل‌های بینایی Gemma:** مدل‌های `.litertlm` که با LiteRT-LM اجرا می‌شوند (`LocalGemmaClient` و `LiteRtGemmaEngineFactory`). جمینای آنلاین و Gemma آفلاین هر دو پشت یک درِ مشترک به نام `VisionTextGateway` قرار دارند و پاسخ هر خوانش برچسب موتور خودش را حمل می‌کند (`ReadingEngine`: «بینایی ماشین گوگل» یا «مدل آفلاین Gemma»).

حالت هوش مصنوعی با `ScanEnginePreference` انتخاب می‌شود: «خودکار»، «آنلاین (Gemini)» یا «آفلاین (Gemma)». `AiModeResolver` در حالت خودکار فقط وقتی مسیر آفلاین را برمی‌گزیند که یک مدل فعال روی دستگاه نصب باشد و یا کلید API نباشد یا شبکه در دسترس نباشد؛ انتخاب صریح کاربر همیشه رعایت می‌شود. چت دستیار هم از همین حالت استفاده می‌کند.

---

## فهرست اسناد مهندسی
همهٔ سندهای ریشه وضعیت امروز کد را می‌گویند و هیچ‌کدام ادعای بی‌مدرک ندارند:

1. **[سند الزامات محصول (PRD.md)](./PRD.md):** اهداف و شاخص‌ها، پرسوناها، ویژگی‌های تک‌مبلغی، مدل‌های آفلاین، دستیار و صدا، حساب و قفل، شبکه، پشتیبان‌گیری و **محدودیت‌های شناخته‌شده**.
2. **[سند معماری و مشخصات فنی (SPEC.md)](./SPEC.md):** چیدمان واقعی بسته‌ها، `VisionTextGateway` و مسیر LiteRT-LM، درِ حساب، پروکسی بدون DNS سفارشی، و پیکربندی بیلد.
3. **[دیزاین سیستم و الگوهای بصری (DESIGN_SYSTEM.md)](./DESIGN_SYSTEM.md):** توکن‌های فاصله و انحنا، تایپوگرافی، پوسته‌ها، کامپوننت‌ها و واکنش‌گرایی.
4. **[نمای کلی پروژه (PROJECT.md)](./PROJECT.md):** معماری، فهرست قابلیت‌ها و نقاط عطف.
5. **[نقشه راه و چک‌لیست تسک‌ها (TASKS.md)](./TASKS.md):** فازهای پیاده‌سازی، وظایف انجام‌شده و بخش **بدهی فنی / کار باز**.
6. **[پلن جامع آزمون و تضمین کیفیت (TEST_PLAN.md)](./TEST_PLAN.md):** بردارهای ریاضی، سناریوهای بینایی و آفلاین، حساب و شبکه، واکنش‌گرایی و فرمان‌های واقعی آزمون.
7. **[زیرساخت آزمون (TEST_INFRA.md)](./TEST_INFRA.md):** ابزارها، دروازه‌ها و شمارش‌های آزمون.

---

## قابلیت‌های برجسته
- **خوانش رسید با دوربین یا گالری:** `ScanScreen` و `ReceiptCameraPreview` (CameraX) یا انتخاب از گالری؛ تصویر به حداکثر ضلع ۱۲۰۰ پیکسل کوچک می‌شود (`ImageEncoder`، ثابت `VISION_MAX_EDGE`) و از `ReceiptVisionScanner` به `VisionTextGateway` می‌رود. خوانش اول مبلغ و متن خام را می‌خواهد و خوانش دوم (`SECOND_WITNESS_PROMPT_FA`) فقط برای تأیید رقم مبلغ است؛ `WitnessState` نتیجهٔ توافق یا اختلاف دو شاهد را نشان می‌دهد. متن خام با دکمهٔ کپی نمایش می‌یابد. هیچ ML Kit OCR در برنامه نیست.
- **کاتالوگ باز مدل‌های آفلاین Gemma:** `GemmaModelCatalog.ALL` چهار مدل بینایی `.litertlm` دارد:
  - **Gemma 4 E2B** (`gemma-4-e2b`): حدود ۲٫۴۸ گیگابایت، رم پیشنهادی ۴ گیگابایت، قابل دانلود مستقیم از `litert-community/gemma-4-E2B-it-litert-lm` با چک‌سام SHA-256 ثبت‌شده.
  - **Gemma 4 E4B** (`gemma-4-e4b`): حدود ۳٫۴۹ گیگابایت، رم پیشنهادی ۶ گیگابایت، قابل دانلود مستقیم از `litert-community/gemma-4-E4B-it-litert-lm` با چک‌سام SHA-256 ثبت‌شده.
  - **Gemma 3n E2B** (`gemma-3n-e2b`) و **Gemma 3n E4B** (`gemma-3n-e4b`): حدود ۳٫۶۶ و ۴٫۹۲ گیگابایت، دروازه‌دار در Hugging Face (`requiresHuggingFaceAccess = true` و چک‌سام خالی). این دو در فهرست دیده می‌شوند ولی دانلود مستقیمشان در برنامه با پیام صادقانه رد می‌شود (`downloadRefusalReasonFa`) و هیچ دانلود یا چک‌سام حدسی برایشان انجام نمی‌شود.
  - کاتالوگ **باز** است: هر چهار مدل به همهٔ کاربران نمایش داده می‌شوند و هیچ مدلی بر اساس رم دستگاه پنهان، غیرفعال یا قفل نمی‌شود. رم و فضای دیسک فقط یک هشدار نرم می‌سازند (`DeviceAdvisory`: مناسب، رم کم، یا فضای ذخیره‌سازی ناکافی با ۵۰۰ مگابایت سربار از `DeviceCapabilityRules.assessModelFit`).
- **دانلود درون‌برنامه‌ای مدل‌ها:** `ModelDownloadWorker` یک کار WorkManager در پیش‌زمینه (`dataSync` با اعلان پیشرفت) با نام یکتای `gemma_model_download_<id>` است؛ فایل `.part` زیر `filesDir/models/` قابل ازسرگیری است، پس از تأیید SHA-256 با تغییرنام اتمی به `<modelId>.litertlm` ارتقا می‌یابد، از پروکسی کاربر (`AppNetworkManager.getClient()`) عبور می‌کند و در صورت نبود مدل فعال به‌طور خودکار فعال ثبت می‌شود (`OfflineModelSelection`). `GemmaModelRepository` نقطهٔ ورود برنامه است: `installedModelIds`، `installedActiveModel`، `requestDownload`، `cancelDownload`، `deleteModel` و `setActiveModel`.
- **اجرای آفلاین با LiteRT-LM:** `LiteRtGemmaEngineFactory` موتور LiteRT-LM (`litertlm-android:0.20.1`) را اول با بک‌اند GPU و در خطا با CPU می‌سازد؛ `LocalGemmaClient` مدل فعال را از `filesDir/models/` می‌گیرد و پیش از اجرا نبود مدل را با `VisionUnavailableReason.OfflineModelMissing` و خطای زمان اجرا را با `OfflineRuntimeError` صادقانه گزارش می‌کند. قواعد ProGuard برای کلاس‌های JNI کتابخانه (`LiteRtLmJni`، `LiteRtLmJniException`، `NativeLibraryLoader`، `InputData` و واریانت‌ها، `BenchmarkInfo`، `EmbeddingResponse`) با `LiteRtLmProguardRulesTest` محافظت می‌شوند.
- **رابط مدل‌های آفلاین در تنظیمات:** زبانهٔ «هوش مصنوعی» در `SettingsScreen` کارت «مدل‌های آفلاین (Gemma)» را دارد: چیپ‌های حالت، خط «موتور فعال»، حجم هر مدل (`modelSizeGiBFa`)، هشدار نرم دستگاه (`DeviceAdvisory`)، نوار پیشرفت/لغو/دانلود، انتخاب به‌عنوان مدل فعال و حذف. `ScanScreen` هم چیپ موتور فعال و در نبود مدل آفلاین میان‌بر «دانلود مدل آفلاین» (باز کردن زبانهٔ هوش مصنوعی) را نشان می‌دهد.
- **تبدیل دستی و ماشین‌حساب تومان:** `PersianNumberUtil` تبدیل ریال به تومان، نگارش حروفی رسمی تا کوینتیلیون، نرمال‌سازی ارقام فارسی/عربی/لاتین، شمارشگر زندهٔ صفرها و کلیدهای میانبر با سقف `Long.MAX_VALUE` را دارد. ورود دستی با کلید عددی، چیپ‌های مبلغ سریع (`BentoGridDashboard`) و جزیرهٔ مالی شناور (`FloatingFinancialIsland`) انجام می‌شود. کارت پیش‌فاکتور، تخفیف درصدی یا مالیات بر ارزش افزوده در برنامه وجود ندارد.
- **دستیار و صدا:** `AssistantScreen` چت متنی با تاریخچهٔ Room دارد و درخواست‌ها را از همان حالت هوش مصنوعی می‌فرستد (در آفلاین از `localGemmaClient.generateResponse`). ورودی صوتی ابری با `GeminiSpeechClient` انجام می‌شود؛ TTS محلی، زنگ تأیید و مدیر گفت‌وگوی زنده در `SpeechHelper`، `ChimePlayer`، `LiveVoiceManager` و `VoiceCustomizationSheet` هستند و پاسخ‌های سهمیه از `GeminiQuotaAnswers` می‌آیند.
- **شبکه فقط پروکسی، بدون DNS سفارشی:** سامانهٔ ضدتحریم DNS و حالت‌های DNS به‌طور کامل حذف شده‌اند. `NetworkSettingsScreen` فقط پروکسی اختیاری HTTP (پورت پیش‌فرض ۸۰۸۰) یا SOCKS5 (پورت پیش‌فرض ۱۰۸۰۸) با میزبان/پورت/نام‌کاربری/گذرواژه (`NetworkConfig` و `ProxyType`)، پنل سلامت و یک پروب زندهٔ Gemini (`testActiveGeminiConnection`) دارد. همهٔ درخواست‌های HTTP از `AppNetworkManager.getClient()` عبور می‌کنند و نام‌گذاری میزبان‌ها به DNS سیستم‌عامل سپرده شده است. احراز هویت پروکسی فقط روی HTTP اعمال می‌شود و محدودیت SOCKS5 در رابط اعلام می‌شود (`proxyCredentialsUnsupported`).
- **حساب و ورود:** برنامه با `CloudFeatures.ENABLED = false` بدون حساب و بدون ورود باز می‌شود؛ در `MainActivity`، `showsAccountGate` دروازهٔ `AccountGate` را رد می‌کند و ورودی مستقیم به `RialKhanMainApp` می‌رود. کد دروازه و حساب در درخت مانده و پشت همین سوئیچ خاموش است: `AccountGate` روی `AccountState` سوئیچ می‌کند (`SignedIn` و `Unavailable` پوسته را باز می‌کنند و `NeedsVerification`، `Failed` و `EmailSent` صفحهٔ ورود یا صفحهٔ انتظار تأیید را نشان می‌دهند) و مسیر حساب شامل `AccountGateway`، `FirebaseAccountGateway`، `AccountController`، `LoginScreen`، `VerifyPendingScreen`، `GoogleSignInControl` و `GoogleIdentityLauncher` است. هیچ درِ مهمان یا حالت مهمانی وجود ندارد. `AccessStateManager` فقط نشست Drive را نگه می‌دارد، جدا از درِ حساب.
- **تاریخچه و رسانه:** `HistoryScreen`، `HistoryRepository` و `HistoryDao` ردیف‌های تاریخچه را با جست‌وجوی ترکیب AND، یادداشت، اشتراک/خروجی و رسانهٔ رسید (`ReceiptMediaStore` و `ReceiptMediaEntity`) در حافظهٔ برنامه نگه می‌دارند.
- **پشتیبان‌گیری محلی رمزنگاری‌شده روی خودِ دستگاه:** `BackupTab` در `SettingsScreen` فقط کارت «پشتیبان‌گیری محلی» را نشان می‌دهد؛ `visibleBackupCards` با `BackupCard.Local` کارت `BackupCard.GoogleDrive` را پشت سوئیچ نگه می‌دارد. پشتیبان یک فایل باینری رمزنگاری‌شده با پسوند `.rkb` در حافظهٔ خصوصی برنامه و مهرشده با کلید Keystore همین دستگاه است (`exportBackupLocally` و `restoreBackupLocally`)؛ عکس‌های فیش در فایل نیستند و فقط فهرستشان می‌آید. مسیر Drive (`CloudBackupEngine`، `GoogleDriveSyncManager`، `CloudDataKey`) و ارسال/بازیابی Drive و تیک خودکار با `CloudFeatures.ENABLED = false` خاموش‌اند: `cloudBackupAllowed` در `MainViewModel` ورودی‌های `pushBackupToDrive`، `BackupAction.DriveSend`، `BackupAction.DriveRestore` و `setAutoDriveBackupEnabled` را بی‌اثر می‌کند و `autoBackupTick` فقط `AutoBackupTick.NotRunning` می‌دهد. کد و وابستگی‌های Drive/Firebase حذف نشده‌اند و با برگرداندن سوئیچ به `true` برمی‌گردند. سمت OAuth/کنسول گوگل کار مالک است.
- **قفل و حریم خصوصی:** `AppLockManager` قفل بیومتریک/PIN را با `androidx.biometric` مدیریت می‌کند، `FLAG_SECURE` روی پنجرهٔ ریشه فعال است و کلیپ‌بورد پس از مدت کوتاه پاک می‌شود (`isAppLocked`). کلید API روی دستگاه رمزنگاری‌شده نگه داشته می‌شود و در سرآمد `GEMINI_API_KEY_HEADER` (`x-goog-api-key`) می‌رود نه در آدرس؛ هنگام خوانش آفلاین، تصویر و پرامپت از دستگاه بیرون نمی‌روند.
- **پوسته و چیدمان:** حالت‌های پوستهٔ شیشه‌ای با طرح روز و شب مستقل (`ThemeMode`، `AppThemeMode`، `DayNightMode`)، تایپوگرافی قابل تنظیم (`AppTypographyConfig`)، رابط راست‌به‌چپ با `LayoutDirection.Rtl`، سقف عرض ۷۶۰dp برای بدنه و ۶۴۰dp برای نوار پایین در `MainActivity`، و هدف لمسی `MinTouchTarget = 48.dp`.

---

## ساختار و نیازمندی‌های توسعه
- **بسته:** `com.rialkhan.app`؛ **نسخه:** `versionName = "2.1.0"` و `versionCode = 2`.
- **اندروید:** `minSdk = 24`، `targetSdk = 36`، `compileSdk = 36` (با `minorApiLevel = 1`)، Java 11.
- **زبان و کتابخانه‌ها:** Kotlin `2.4.0`، Jetpack Compose با BOM `2024.09.00` (Material 3)، Room `2.7.0` با KSP `2.3.5`، CameraX `1.5.0`، OkHttp `4.10.0`، Gson `2.11.0`، coroutines `1.10.2`، activity-compose `1.10.1`.
- **هوش مصنوعی و آفلاین:** `com.google.ai.edge.litertlm:litertlm-android:0.20.1` و `androidx.work:work-runtime-ktx:2.11.2`.
- **حساب و امنیت:** Firebase BOM `34.17.0` (فقط `firebase-auth`)، play-services-auth `21.1.1`، androidx.credentials `1.5.0` با credentials-play-services و `com.google.android.libraries.identity.googleid:googleid:1.1.1`، و `androidx.biometric:biometric:1.1.0` (از `libs.androidx.biometric`).
- **ابزار بیلد:** Gradle با Kotlin DSL و پلاگین `com.android.application` نسخهٔ `9.1.1`؛ افزونهٔ `secrets` ریشهٔ `.env` را می‌خواند (`GEMINI_API_KEY`) و فیلد `BuildConfig` فقط در debug ساخته می‌شود؛ نسخهٔ release هرگز کلید را در خود ندارد (با `tools/dex_key_scan.py` بررسی می‌شود). کلید را هرگز در گفت‌وگو، لاگ یا فایل ننویسید.
- **مجوزها و مانیفست:** `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `RECORD_AUDIO`، `FOREGROUND_SERVICE`، `FOREGROUND_SERVICE_DATA_SYNC` و `POST_NOTIFICATIONS`؛ کوئری‌های `android.speech.RecognitionService` و `android.intent.action.TTS_SERVICE`؛ کتابخانه‌های بومی اختیاری OpenCL (`libvndksupport.so`، `libOpenCL.so`، `libOpenCL-car.so`، `libOpenCL-pixel.so`)؛ `android:allowBackup="false"` و `android:supportsRtl="true"`؛ سرویس پیش‌زمینهٔ WorkManager (`SystemForegroundService`) برای `dataSync` اعلام شده است.
- **پوشش کد:** ۸۰ فایل Kotlin زیر `app/src/main/java/com/rialkhan/app/` (۲۶٬۰۸۵ سطر).
- **تست‌ها:**
  - **JVM (JUnit 4 + coroutines-test):** ۱۰۰ فایل آزمون با ۱۰۷۹ متد `@Test`؛ آخرین اجرای آفلاین: ۱۰۱ فایل نتیجهٔ XML (سوئیت)، **۱۰۷۹ آزمون، ۰ شکست، ۰ خطا، ۰ رد**. سوئیت‌های مرتبط با آفلاین: `GemmaModelCatalogTest`، `GemmaModelRepositoryTest`، `LocalGemmaClientTest`، `LiteRtLmProguardRulesTest`، `OfflineModelUiTest`، `OfflineModeWiringTest`، `OfflineModelsViewModelWiringTest`، `OfflineModelsUiGuardTest`، `StaleDnsCopyGuardTest`، `GeminiProbeHonestyTest` و `GeminiBusyRetryAndFailureHonestyTest`. سوئیت‌های سوئیچ ابری و پشتیبان محلی: `CloudFeaturesTest`، `BackupTabVisibilityTest` و `CloudOffBackupTest`.
  - **Instrumented:** ۹ فایل `.kt` در `app/src/androidTest/java/com/rialkhan/app/` شامل ۷ کلاس آزمون با ۱۳ متد `@Test` (`AccessGateTest` ۳، `HistoryPersistenceTest` ۳، `MoneyConversionTest` ۳، `CopyBadgeExpiryTest` ۱، `SignOutFollowsTheCardTest` ۱، `DriveSendResultTest` ۱، `ChimeTrackInitProbeTest` ۱) و دو کمک‌کنندهٔ `AppStateReset.kt` و `UiScroll.kt`. اجرای دستگاهی فقط با `adb shell am instrument` روی دستگاه آزمون `R58X30GS9QJ` (هرگز `6517e41c`) و **هرگز** با connectedDebugAndroidTest که برنامه را حذف می‌کند.
  - **Robolectric:** روی مسیر آزمون اعلام شده (`4.16.1`) ولی روی این میزبان قابل استفاده نیست و هیچ آزمونی از آن استفاده نمی‌کند؛ `MainViewModel` در آزمون‌های JVM ساخته نمی‌شود و آزمون‌ها JVM خالص یا نگهبانان متن منبع‌اند.
  - **لینت:** `:app:lintDebug` با ۰ خطا، ۵۳ هشدار و ۴ راهنما.
  - **دروازهٔ RTL:** `python tools/rtl_integrity.py` با ۰ یافته در ۸۳۹ فایل.
  - **دروازه‌های مستندات:** `python tools/live_counts.py`؛ دروازه‌های rtl، name، citation (در چهار حالت)، witness، ask، sweep و census باید همه با کد ۰ بیرون بیایند. جزئیات در `TEST_PLAN.md` و `TEST_INFRA.md`.

## فرمان‌ها (با wrapper)
```bash
# آزمون‌های واحد JVM به‌صورت آفلاین
./gradlew :app:testDebugUnitTest --offline --no-configuration-cache

# کامپایل ردیف instrumented
./gradlew :app:compileDebugAndroidTestKotlin --offline --no-configuration-cache

# لینت
./gradlew :app:lintDebug --offline --no-configuration-cache

# دروازه‌های متن و مستندات
python tools/rtl_integrity.py
python tools/live_counts.py
```
در ویندوز به‌جای `./gradlew` از `gradlew.bat` استفاده کنید. خروجی مورد انتظار از اجرای تازه: `BUILD SUCCESSFUL` با همان ۱۰۷۹ آزمون سبز و لینت بدون خطا. اجرای دستگاهی با `adb shell am instrument` و روی دستگاه آزمون `R58X30GS9QJ` انجام می‌شود، نه connectedDebugAndroidTest.
