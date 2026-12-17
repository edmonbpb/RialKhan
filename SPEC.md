# سند مشخصات فنی و معماری پروژه (Technical Specification: SPEC.md)
## نام پروژه: ریال‌خوان (RialKhan) — دستیار هوشمند تبدیل ریال به تومان و مدیریت مالی
**نسخه سند:** ۲.۱.۰  
**زبان و بستر توسعه:** Kotlin 2.4.0 | Jetpack Compose (Material Design 3) | Min SDK 24 | Target SDK 36 | Compile SDK 36.1  
**معماری:** Clean Architecture + MVVM با جریان داده یک‌طرفه (UDF) و Reactive StateFlow

**وضعیت انطباق با کد:** این نسخه از روی درختِ فعلی مخزن بازنویسی شده است (۸۰ فایل Kotlin زیر `app/src/main/java/com/rialkhan/app/`، ۲۶٬۰۸۵ سطر). هیچ اشارهٔ شماره‌سطر یا بندِ کهنه‌ای در این سند نیست؛ نام فایل‌ها و نمادها عین کد آمده‌اند. اپ امروز محلی‌محور است: با `CloudFeatures.ENABLED = false` در `CloudFeatures.kt` ورودی `MainActivity` بدون درِ حساب به `RialKhanMainApp` می‌رود و تب پشتیبان‌گیری فقط کارت محلی را نشان می‌دهد؛ کد و وابستگی‌های مسیر Google Drive و Firebase در درخت مانده و پشت همین سوئیچ خاموش‌اند. موتور OCR محلی ML Kit مدتی پیش حذف شده و جای آن مسیر آفلاین Gemma با LiteRT-LM نشسته است. سامانهٔ DNS ضدتحریم هم حذف شده و شبکه فقط پروکسی اختیاری HTTP/SOCKS5 و DNS سیستم‌عامل دارد. آنچه از کد بیرون است (کلید release، کنسول Firebase، App Check، تأیید OAuth، انتشار Cloudflare و اجرای پذیرش روی دستگاه) در بند ۷ صریح آمده است.

---

## ۱. ساختار ماژول‌ها و پکیج‌های سورس‌کد

بستهٔ برنامه `com.rialkhan.app` است و `applicationId` و `namespace` هر دو همان‌اند. `versionName` برابر `2.1.0` و `versionCode` برابر `2` است. پیکربندی بیلد: `minSdk = 24`، `targetSdk = 36`، `compileSdk = 36` (با `minorApiLevel = 1`)، Kotlin `2.4.0`، AGP `9.1.1` و Java 11 برای source/target.

```
com.rialkhan.app/
├── MainActivity.kt                      # تک‌اکتیویتی؛ ورودی به RialKhanMainApp یا AccountGate پشت سوئیچ و بدنهٔ ۷۶۰dp
├── RialKhanApp.kt                       # Application؛ دیتابیس Room
├── auth/
│   ├── CloudBackupEngine.kt             # پشتیبان ابری در Drive
│   ├── CloudDataKey.kt                  # کلید دادهٔ ابری + کدک Rfc4648Base64
│   ├── DriveTokenSource.kt              # درز منبع توکن
│   ├── GoogleDriveSyncManager.kt        # پشتیبان محلی/ابری و بازیابی
│   ├── GoogleDriveTokenSource.kt        # توکن drive.appdata از Play Services
│   ├── GoogleIdentityLauncher.kt        # قرارداد نتیجه‌های دروازهٔ گوگل
│   ├── GoogleSignInLauncher.kt          # دروازهٔ هویت گوگل
│   └── account/
│       ├── AccountGateway.kt            # قرارداد و AccountState
│       ├── AccountValidation.kt         # قواعد قالب ایمیل و رمز و نگاشت خطا
│       ├── FirebaseAccountGateway.kt    # پیاده‌سازی Firebase Auth
│       ├── GoogleClaimChecks.kt         # بررسی claimهای توکن گوگل
│       └── GoogleSignInAccountSource.kt # Credential Manager / Google ID
├── data/
│   ├── local/
│   │   ├── AppDatabase.kt               # Room نسخهٔ ۲
│   │   ├── dao/{ChatDao,HistoryDao,ReceiptMediaDao}.kt
│   │   └── entity/{ChatMessageEntity,HistoryItemEntity,ReceiptMediaEntity}.kt
│   ├── mapper/HistoryMapper.kt
│   ├── media/ReceiptMediaStore.kt       # ذخیرهٔ تصویر رسید در حافظهٔ برنامه
│   ├── model/{ConversionResult,OcrCandidate,OcrResult}.kt
│   ├── network/
│   │   ├── AppNetworkManager.kt         # کلاینت OkHttp با پروکسی و پروب صادق
│   │   ├── GeminiClient.kt              # درخواست‌های generateContent
│   │   ├── GeminiQuotaAnswers.kt        # خوانش پاسخ‌های سهمیه و تاریخ بازگشت
│   │   ├── GeminiSpeechClient.kt        # تبدیل متن به گفتار
│   │   └── NetworkConfig.kt             # ProxyType و NetworkConfig
│   ├── offline/
│   │   ├── GemmaModelRepository.kt      # دانلود، ذخیره‌سازی، فعال‌سازی و حذف
│   │   ├── LocalGemmaClient.kt          # پیاده‌سازی آفلاین VisionTextGateway
│   │   └── ModelDownloadWorker.kt       # کارگر WorkManager برای دانلود مدل
│   ├── repository/{ChatRepository,HistoryRepository}.kt
├── domain/
│   ├── engine/PersianNumberUtil.kt      # هستهٔ ریاضی و نگارش حروفی فارسی
│   ├── offline/
│   │   ├── DeviceCapabilityInspector.kt # DeviceAdvisory و سنجش حافظه/رم
│   │   ├── GemmaModelCatalog.kt         # کاتالوگ چهارتایی مدل‌های Gemma
│   │   ├── OfflineModelUi.kt            # مدل UI خالص برای مدل‌های آفلاین
│   │   └── VisionTextGateway.kt         # درگاه مشترک بینایی/متنی و انتخاب حالت
│   └── vision/ReceiptVisionScanner.kt   # اسکن رسید، شاهد دوم و اعتبارسنجی خروجی
├── ui/
│   ├── account/AccountController.kt     # کنترلر حساب برای صفحهٔ ورود و تأیید
│   ├── camera/ReceiptCameraPreview.kt   # پیش‌نمای زندهٔ CameraX
│   ├── components/
│   │   ├── BentoGridDashboard.kt        # داشبورد مقادیر سریع
│   │   ├── CameraRange.kt               # بازهٔ انتخاب برش دوربین
│   │   ├── FloatingFinancialIsland.kt   # جزیرهٔ مالی شناور + QuickAmountRow
│   │   ├── GlassComponents.kt           # GlassSurface، GlassCard، PersianAmountCard، StatusBadge
│   │   ├── GoogleSignInControl.kt       # دکمهٔ ورود گوگل
│   │   ├── KeyWizardCard.kt             # راهنمای دریافت کلید API
│   │   ├── UiKit.kt                     # SectionCard، NoticeBanner، SelectChip، RadioDot
│   │   ├── VoiceCustomizationSheet.kt   # شیت زیروبمی و سرعت و تست زنگ
│   │   └── VoiceWaveform.kt             # نمودار موج و LiveVoicePanel
│   ├── navigation/AppScreen.kt          # شش مقصد؛ NETWORK در نوار پایین نیست
│   ├── screens/
│   │   ├── AssistantScreen.kt           # چت و استودیوی صوتی
│   │   ├── HistoryScreen.kt             # تاریخچه، جست‌وجو، یادداشت و خروجی
│   │   ├── ManualInputScreen.kt         # تبدیل دستی، شمارشگر صفرها، کلیدها
│   │   ├── NetworkSettingsScreen.kt     # ProxySection، HealthPanel و پروب زنده
│   │   ├── ScanScreen.kt                # اسکن رسید، ScanEngineChip و نتیجه
│   │   ├── ScrollAnchor.kt              # لنگر پیمایش
│   │   ├── SettingsScreen.kt            # پنج تب؛ کارت مدل‌های آفلاین
│   │   └── account/{AccountStrings,LoginScreen,VerifyPendingScreen}.kt
│   ├── theme/{AppTypographyConfig,Color,Dimens,Theme,ThemeMode}.kt
│   └── viewmodel/MainViewModel.kt       # مدل‌نمای مرکزی؛ مالک کل چرخهٔ حیات
└── util/
    ├── AccessStateManager.kt            # فقط نشست Drive (isLoggedIn، accountEmail)
    ├── AppLockManager.kt                # قفل بیومتریک/PIN و LockChoice
    ├── ChimePlayer.kt                   # سنتز زنگ دو فرکانسی
    ├── CloudFeatures.kt                 # سوئیچ مسیر Google Drive/Firebase و showsAccountGate
    ├── CloudVoicePlayer.kt              # پخش صوت ابری
    ├── ImageEncoder.kt                  # مقیاس ۱۲۰۰ پیکسل و JPEG ۸۵٪
    ├── LiveVoiceManager.kt              # گفتگوی زندهٔ دوطرفه
    ├── SpeechHelper.kt                  # TextToSpeech فارسی و رویدادهایش
    ├── ThemePreferencesManager.kt       # AppPreferences در SharedPreferences
    └── UserApiKeyManager.kt             # مهر کلید API با Keystore
```

**وابستگی‌های اعلام‌شده در بیلد:** Compose BOM `2024.09.00` (Material 3)، Room `2.7.0` با KSP `2.3.5`، CameraX `1.5.0`، OkHttp `4.10.0`، Gson `2.11.0`، coroutines `1.10.2`، activity-compose `1.10.1`، `com.google.ai.edge.litertlm:litertlm-android:0.20.1` (LiteRT-LM)، `androidx.work:work-runtime-ktx:2.11.2`، Firebase BOM `34.17.0` (فقط `firebase-auth`)، play-services-auth `21.1.1`، androidx.credentials `1.5.0` با credentials-play-services و `com.google.android.libraries.identity.googleid:googleid:1.1.1`، و بیومتریک `androidx.biometric:biometric:1.1.0`. کتابخانه‌های بی‌استفاده در پاک‌سازی کاتالوگ از بیلد بیرون رفته‌اند. وابستگی‌های Firebase و حساب و Drive حذف نشده‌اند و پشت `CloudFeatures.ENABLED = false` خاموش‌اند. افزونهٔ `secrets` فایل ریشهٔ `.env` را فقط برای `BuildConfig` دیباگ می‌خواند؛ بیلد release هرگز `GEMINI_API_KEY` را درون خود ندارد (سنجش با `tools/dex_key_scan.py`).

**پیکربندی زمان اجرا و Manifest:** مجوزهای اعلام‌شده `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `RECORD_AUDIO`، `FOREGROUND_SERVICE`، `FOREGROUND_SERVICE_DATA_SYNC` و `POST_NOTIFICATIONS` هستند. Manifest برای `android.speech.RecognitionService` و `android.intent.action.TTS_SERVICE` اعلام `<queries>` دارد، کتابخانه‌های بومی اختیاری `libvndksupport.so`، `libOpenCL.so`، `libOpenCL-car.so` و `libOpenCL-pixel.so` را اختیاری می‌داند، `android:allowBackup="false"` و `android:supportsRtl="true"` را دارد و سرویس پیش‌زمینهٔ WorkManager با نوع `dataSync` را اعلام می‌کند. `MainActivity` با `launchMode="singleTask"` و `taskAffinity=""` ثبت شده است.

---

## ۲. مشخصات موتور بینایی ماشین (آنلاین و آفلاین)

خوانش رسید یک خط لولهٔ مشترک دارد: `ScanScreen` تصویر را از دوربین (`ReceiptCameraPreview`، CameraX) یا گالری می‌گیرد، `ImageEncoder` بلندترین ضلع را حداکثر `1200px` با JPEG ۸۵٪ و Base64 آماده می‌کند و `ReceiptVisionScanner` تصویر را از راه `VisionTextGateway` به یکی از دو موتور می‌فرستد. خروجی هر دو مسیر با یک قرارداد واحد پارس و اعتبارسنجی می‌شود و برچسب `ReadingEngine` (`GeminiVision` یا `OfflineGemma`) را با خود دارد.

### ۲.۱. درگاه مشترک و مسیر آنلاین Gemini
`VisionTextGateway` قرارداد مشترک است (`generateResponse` با `prompt`، `imageBase64`، `imageMimeType`، `model` و `history` و همچنین `preflightUnavailable`). پیاده‌سازی آنلاین `GeminiVisionTextGateway` است که به `GeminiClient` تکیه می‌کند. مشخصات مسیر آنلاین:
1. **آدرس و کلید:** آدرس پایه `https://generativelanguage.googleapis.com/v1beta/models` (`GEMINI_PROBE_ENDPOINT`) و فراخوان `…/{model}:generateContent` است. کلید در سرآمد `x-goog-api-key` (`GEMINI_API_KEY_HEADER`) می‌رود، هرگز در رشتهٔ پرس‌وجوی `?key=` تا در لاگ پروکسی و تاریخچه نشت نکند.
2. **مدل:** پیش‌فرض پین‌شده `gemini-2.5-flash` (`DEFAULT_MODEL`) است. اگر کلید این مدل را نپذیرد، فهرست مدل‌های قابل‌دسترس خوانده و تنها مدلی جایگزین می‌شود که `generateContent` را اعلام کرده باشد.
3. **پرامپت و شاهد دوم:** پرامپت خوانش `RECEIPT_VISION_PROMPT_FA` است و دادهٔ رسید به‌عنوان دادهٔ بی‌اعتماد در قالب ثابت قرار می‌گیرد. برای کاهش خطا یک شاهد دوم با `SECOND_WITNESS_PROMPT_FA` روی همان تصویر اجرا می‌شود؛ حالت‌های `WitnessState` (`Single`، `Dual`، `DualDisagree`، `NeedsManualConfirm`) و `WitnessVerdict` (`Agree`، `Disagree`) وضعیت تطابق را نگه می‌دارند. اگر شاهد دوم شکست بخورد، محدودیت `SECOND_WITNESS_SILENT_LIMITATION_FA` به فهرست محدودیت‌ها اضافه می‌شود.
4. **قرارداد خروجی:** یک شیء JSON با `raw_text`، `amount_rial`، `store_name`، `tracking_code`، `date_time` و کلید اختیاری `amount_unit`. فیلد مبلغ به‌صورت `JsonElement` خوانده می‌شود تا پیش از اعتبارسنجی به Double تبدیل نشود.
5. **اعتبارسنجی نه اعتماد:** مبلغ باید در بازهٔ ۱ تا ۱۰^۱۵ ریال باشد؛ خروجی بدقالب به `MalformedModelOutput` می‌رود و هرگز به صفر یا مقدار ساختگی تبدیل نمی‌شود. اگر `raw_text` خالی باشد مبلغ تنها پذیرفته نمی‌شود. تبدیل واحد (ریال/تومان) در لایهٔ نمایش انجام می‌شود و `AmountUnit` و `ReceiptReading` واحد گزارش‌شده و تردید آن را حمل می‌کنند.
6. **نتیجهٔ بسته:** `VisionScanResult` دقیقاً چهار شاخه دارد: `Recognised`، `VisionUnavailable` (با `VisionUnavailableReason` شامل `NoApiKey`، `NoConnectivity`، `SanctionBlocked`، `RequestRejected`، `ServerUnavailable`، `ImageUnavailable`، `OfflineModelMissing` و `OfflineRuntimeError`)، `MalformedModelOutput` و `NoAmountFound`. شکست هرگز به خوانش موفقِ خالی بدل نمی‌شود.

### ۲.۲. مسیر آفلاین Gemma با LiteRT-LM
`LocalGemmaClient` پیاده‌سازی آفلاین `VisionTextGateway` است و از `LiteRtGemmaEngineFactory` برای ساخت نشست موتور استفاده می‌کند. موتور از کتابخانهٔ `litertlm-android` نسخهٔ `0.20.1` می‌آید و فایل مدل `.litertlm` از مسیر مدل فعال خوانده می‌شود:
- **ساخت موتور:** `LiteRtGemmaEngineFactory` با `EngineConfig` و `Engine` کار می‌کند، ابتدا با `Backend.GPU()` و در صورت شکست با `Backend.CPU()` تلاش می‌کند؛ نشست `LocalGemmaSession` گفت‌وگوها را می‌سازد و تاریخچهٔ `GeminiHistoryTurn` را به پیام‌های `Message.user` و `Message.model` نگاشت می‌کند.
- **پیش‌بررسی:** اگر فایلی برای مدل فعال نباشد، `preflightUnavailable` وضعیت `OfflineModelMissing` را برمی‌گرداند و اسکن بدون فراخوانی مدل با همان دلیل متوقف می‌شود. خطای زمان اجرا به `OfflineRuntimeError` نگاشت می‌شود و اگر مدل پاسخ ندهد، خوانشی ساخته نمی‌شود.
- **بهینه‌سازی:** نشست باز برای همان مسیر فایل دوباره استفاده می‌شود؛ با عوض شدن مدل، نشست قبلی بسته و نشست تازه باز می‌شود. فراخوان‌ها با قفل سریال می‌شوند و در `close()` نشست بسته می‌شود.
- **حفاظت ProGuard:** قواعد نگه‌داشت در `app/proguard-rules.pro` هفت نوع JNI موتور (`LiteRtLmJni`، `LiteRtLmJniException`، `NativeLibraryLoader`، `InputData`، `InputData$*`، `BenchmarkInfo`، `EmbeddingResponse`) را نگه می‌دارند و همین قواعد با `LiteRtLmProguardRulesTest` تضمین شده‌اند. کل بستهٔ `com.google.ai.edge.litertlm` نگه داشته نمی‌شود.

### ۲.۳. کاتالوگ مدل‌های آفلاین
کاتالوگ `GemmaModelCatalog.ALL` چهار مدل `.litertlm` دارد و برای همهٔ کاربران باز است؛ هیچ مدلی بر اساس رم پنهان، غیرفعال یا قفل نمی‌شود:

| مدل | شناسه | فایل | حجم (بایت) | SHA-256 | RAM پیشنهادی | وضعیت دانلود |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Gemma 4 E2B | `gemma-4-e2b` | `gemma-4-E2B-it.litertlm` | 2,481,831,936 | `3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415` | 4 GB | مستقیم از Hugging Face |
| Gemma 4 E4B | `gemma-4-e4b` | `gemma-4-E4B-it.litertlm` | 3,486,040,064 | `5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d` | 6 GB | مستقیم از Hugging Face |
| Gemma 3n E2B | `gemma-3n-e2b` | `gemma-3n-E2B-it-int4.litertlm` | 3,655,827,456 | تعیین‌نشده | 4 GB | گیت‌دار Hugging Face؛ دانلود مستقیم رد می‌شود |
| Gemma 3n E4B | `gemma-3n-e4b` | `gemma-3n-E4B-it-int4.litertlm` | 4,919,541,760 | تعیین‌نشده | 6 GB | گیت‌دار Hugging Face؛ دانلود مستقیم رد می‌شود |

- دو مدل Gemma 3n با `requiresHuggingFaceAccess = true` و `sha256` خالی علامت خورده‌اند؛ `isDirectlyDownloadable` برایشان نادرست است و `downloadRefusalReasonFa` دلیل صادقانه برمی‌گرداند. هیچ چک‌سام حدسی برای این دو نوشته نمی‌شود.
- `DeviceAdvisory` سه حالت `Recommended`، `TightRamWarning` و `InsufficientDiskSpace` دارد و `DeviceCapabilityRules.assessModelFit` آن را با ۵۰۰ مگابایت فضای اضافی (`STORAGE_HEADROOM_BYTES`) می‌سنجد. این هشدار فقط متنی و نرم است و در `OfflineModelUi` نگه داشته می‌شود.

### ۲.۴. دانلود، ذخیره‌سازی و فعال‌سازی
- **ذخیره‌سازی:** فایل نهایی در `filesDir/models/<modelId>.litertlm` است و فایل موقت `<modelId>.litertlm.part` کنار آن ساخته می‌شود (`GemmaModelStorage`). ارتقای فایل پس‌از تأیید SHA-256 با تغییر نام اتمی در همان پوشه انجام می‌شود.
- **دانلود قابل‌ازسرگیری:** `ModelDownloadEngine` با `DownloadSource` کار می‌کند (`OkHttpDownloadSource` درخواست `Range: bytes=<offset>-` و `Accept-Encoding: identity` می‌فرستد). پاسخ ۲۰۶ ادامه می‌دهد و ۲۰۰ از ابتدا شروع می‌کند. اندازهٔ کوتاه‌تر فایل `.part` را نگه می‌دارد تا دور بعد ادامه دهد؛ اندازهٔ بزرگ‌تر یا SHA-256 ناجور فایل موقت را دور می‌ریزد و خطای صادقانه می‌دهد. پیشرفت بر پایهٔ گام بایتی و ۱۰۰٪ نهایی گزارش می‌شود.
- **کارگر و اعلان:** `ModelDownloadWorker` یک `CoroutineWorker` با کار یکتای `gemma_model_download_<id>` است؛ قید اتصال شبکه دارد، در حالت foreground با نوع `dataSync` و اعلان پیشرفت کار می‌کند و از `AppNetworkManager.getClient()` (پس حساس به پروکسی کاربر) استفاده می‌کند.
- **رابط برنامه:** `GemmaModelRepository` نقطهٔ ورود اندرویدی است (`requestDownload`، `cancelDownload`، `deleteModel`، `setActiveModel`، `installedActiveModel`، `installedModelIds`، `activeModelId`، `performDownload`). نتیجهٔ درخواست با `DownloadRequestOutcome` (`Enqueued`، `AlreadyInstalled`، `Refused`) برگردانده می‌شود و `cancelDownload` کار را لغو و فایل موقت را پاک می‌کند.
- **انتخاب خودکار مدل فعال:** `OfflineModelSelection.afterDownload` پس از پایان دانلود، مدل تازه را وقتی فعال می‌کند که مدل فعال فعلی خالی یا نصب‌نشده باشد؛ `afterDelete` اگر مدل فعال حذف شده باشد آن را خالی می‌کند. `scanEnginePreference` و `activeOfflineModelId` در `AppPreferences` ذخیره می‌شوند و شنوندهٔ `SharedPreferences` تغییرات کارگر را به جریان `preferences` در ViewModel می‌رساند.

### ۲.۵. انتخاب حالت هوش مصنوعی
`ScanEnginePreference` سه حالت `Auto`، `OnlineGemini` و `OfflineGemma` دارد و `AiModeResolver.resolve` بر پایهٔ ترجیح کاربر، نصب بودن مدل فعال، وجود کلید API و دسترسی شبکه تصمیم می‌گیرد:
- `OfflineGemma` صریح همیشه `AiMode.OfflineGemma` را می‌دهد و `OnlineGemini` صریح همیشه `AiMode.OnlineGemini` را؛ ترجیح کاربر محترم است.
- در حالت `Auto` فقط وقتی مدل فعال نصب است و یا کلید API خالی است یا شبکه در دسترس نیست، `AiMode.OfflineGemma` انتخاب می‌شود؛ در غیر این صورت `AiMode.OnlineGemini`.

همین تصمیم در خوانش رسید (`MainViewModel` درگاه `localGemmaClient` را به `ReceiptVisionScanner` می‌دهد) و در چت (`runChatTurn` از `localGemmaClient.generateResponse` یا `geminiClient.generateResponse` استفاده می‌کند) اعمال می‌شود. جریان‌های `offlineModels`، `scanEnginePreference` و `activeAiMode` در ViewModel وضعیت زندهٔ UI را می‌سازند. در `SettingsScreen` کارت «مدل‌های آفلاین (Gemma)» با `SelectChip`های حالت، خط موتور فعال، حجم، هشدار نرم، نوار پیشرفت، دانلود/لغو/انتخاب/حذف و اجزای `OfflineModelCard` نمایش داده می‌شود. `ScanScreen` هم `ScanEngineChip` را نشان می‌دهد و اگر حالت آفلاین مدل فعال نداشته باشد، دکمهٔ «دانلود مدل آفلاین» کاربر را به تب «هوش مصنوعی» تنظیمات (`SETTINGS_TAB_ASSISTANT`) می‌برد.

### ۲.۶. چه زمانی کاندیدای چندگانه دیده می‌شود
در خوانش قطعی هیچ فهرست کاندیدایی نمایش داده نمی‌شود. فقط وقتی مقدار قطعی نیست یا واحد نیاز به انتخاب دارد، UI از خواننده می‌خواهد واحد را تأیید یا مبلغ را دستی بررسی کند؛ مقدار پیش‌فرض هرگز ساخته نمی‌شود.

---

## ۳. چرخهٔ امنیت، احراز هویت و پشتیبان

### ۳.۱. دروازهٔ حساب
**وضعیت ارسال‌شده:** در `CloudFeatures.kt` مقدار `CloudFeatures.ENABLED = false` است؛ بنابراین `showsAccountGate` نادرست برمی‌گرداند و `MainActivity` پس از قفل برنامه ورودی را مستقیم به `RialKhanMainApp` می‌برد. برنامه حساب کاربری، ثبت‌نام و ورود ندارد و هیچ صفحهٔ ورودی دیده نمی‌شود. `AccountGate` و کل خط حساب در درخت مانده‌اند و فقط با برگرداندن سوئیچ به `true` دوباره به ورودی برمی‌گردند؛ روی `AccountState` سوئیچ کامل دارند:
- `AccountState.SignedIn` (نشانی تأییدشده) بدنهٔ برنامه را باز می‌کند.
- `AccountState.Unavailable` (بیلد بدون `google-services.json`) هم بدنه را باز می‌کند تا هیچ‌کس بیرون نماند.
- `AccountState.NeedsVerification` با نشانی غیرخالی به `VerifyPendingScreen` می‌رود و با نشانی خالی یعنی «حسابی در کار نیست» و صفحهٔ ورود را نشان می‌دهد.
- `AccountState.EmailSent` و `AccountState.Failed` پاسخ‌های گذرای دکمه‌اند و روی صفحهٔ ورود/تأیید دیده می‌شوند.

خط حساب شامل `AccountGateway` و `FirebaseAccountGateway` (ثبت‌نام با ایمیل، ورود، ارسال ایمیل تأیید، بازنشانی رمز و خروج)، `AccountValidation`، `GoogleClaimChecks`، `GoogleSignInAccountSource`، `AccountController`، `AccountStrings`، `LoginScreen`، `VerifyPendingScreen`، `GoogleSignInControl`، `GoogleIdentityLauncher` و `GoogleSignInLauncher` است. درِ گوگل از Credential Manager و Google ID استفاده می‌کند. هیچ درِ «مهمان» وجود ندارد و `is_guest_mode` حذف شده است. `AccessStateManager` دیگر دروازهٔ برنامه نیست و فقط نشست Drive (`isLoggedIn` و `accountEmail`) را نگه می‌دارد؛ دروازه بالاتر از آن `AccountGate` است. آزمون `CloudFeaturesTest` هر سه حالت را نگه می‌دارد: سوئیچ آفلاین است، با سوئیچ خاموش دروازه دیده نمی‌شود و با سوئیچ روشن دوباره دیده می‌شود.

### ۳.۲. پشتیبان Drive و پشتیبان محلی
**وضعیت ارسال‌شده (محلی):** پشتیبان اصلی امروز فایل باینری رمزنگاری‌شده با پسوند `.rkb` در حافظهٔ خصوصی برنامه است که با کلید Keystore همان دستگاه مهر می‌شود؛ ساخت و بازیابی آن با `exportBackupLocally` و `restoreBackupLocally` در `MainViewModel` انجام می‌شود و عکس‌های فیش فقط فهرستشان در فایل می‌آید. در `SettingsScreen`، `BackupTab` با `visibleBackupCards` فقط `BackupCard.Local` را نشان می‌دهد و کارت `BackupCard.GoogleDrive` و `LaunchedEffect(driveConsent)` آن پشت `if (BackupCard.GoogleDrive in visibleBackupCards())` پنهان‌اند. در `MainViewModel` هم `cloudBackupAllowed` با `CloudFeatures.ENABLED = false` نادرست است؛ `pushBackupToDrive` زود بازمی‌گردد، `runBackup` برای `BackupAction.DriveSend` و `BackupAction.DriveRestore` کاری نمی‌کند، `setAutoDriveBackupEnabled` بی‌اثر است و `autoBackupTick` فقط یک بار `AutoBackupTick.NotRunning` می‌دهد و می‌ایستد. آزمون‌های `BackupTabVisibilityTest` و `CloudOffBackupTest` این خاموشی را نگه می‌دارند و پشتیبان محلی دست‌نخورده است.

**کد Drive که در درخت مانده:** `CloudBackupEngine`، `GoogleDriveSyncManager` و `CloudDataKey` پشتیبان رمزنگاری‌شده (`AES-GCM`، کلید داده در `appDataFolder` و `CloudDataKey`) را در فضای `drive.appdata` همان حساب کاربر می‌نویسند. ارسال دستی و تیک پشتیبان خودکار (پیش‌فرض خاموش) وجود دارد؛ جریان بازیابی تراکنشی است و پس از بازیابی `remoteId` تصویرها ثبت می‌شود (`ReceiptMediaEntity.remoteId` و `ReceiptMediaStore.recordRemoteId`). نشست Drive از دروازهٔ حساب جداست و توکن از `GoogleDriveTokenSource` / `DriveTokenSource` می‌آید. این مسیر با برگرداندن سوئیچ به `true` دوباره فعال می‌شود. سمت Google OAuth و کنسول، کار مالک است.

### ۳.۳. قفل برنامه و کلید API
- **قفل:** `AppLockManager` با `androidx.biometric` قفل بیومتریک/PIN را با `LockChoice` (`AnyAvailable`، `StrongBiometric`، `WeakBiometric`، `DeviceCredential`) مدیریت می‌کند؛ پرچم `FLAG_SECURE` روی پنجرهٔ ریشه، پاک‌سازی خودکار کلیپ‌بورد و جریان `isAppLocked` در ViewModel برقرار است. تنظیمات `appLockEnabled`، `appLockMethod` و `appLockSuggestionShown` در `AppPreferences` ذخیره می‌شوند.
- **کلید API:** `GeminiKeyFormat` دو قالب را می‌پذیرد: `AIza` + ۳۵ نویسه (کلاً ۳۹) و کلید نوین `AQ` نقطه‌دار با طول ۴۰ تا ۵۳. `UserApiKeyManager` کلید را با کلید غیرقابل‌استخراج Keystore مهر می‌کند و اگر Keystore نبود به SharedPreferences خصوصی می‌افتد و `isPlaintextFallback` را ثبت می‌کند. اگر کاربر کلیدی نگذاشته باشد `readKey()` به کلید بسته‌بندی‌شدهٔ `.env` از راه `BuildConfig` برمی‌گردد و مقادیر نمونه مثل `YOUR_API_KEY` بی‌اثرند. «حذف کلید» یک opt-out صریح است. بیلد release هرگز `GEMINI_API_KEY` را حمل نمی‌کند.

### ۳.۴. کارهای مالک بیرون از کد
این‌ها در کد نیستند و باید مالک انجام دهد: SHA-1 گواهی دیباگ در کنسول Firebase و روشن کردن روش ورود Google، تأیید صفحهٔ اجازهٔ OAuth برای `drive.appdata`، ساخت و نگهداری کلید release/امضای بیلد، تنظیم Firebase App Check، ثبت در Play Console، استقرار Cloudflare Pages و دامنهٔ اختصاصی، و اجرای پذیرش روی دستگاه واقعی. موارد مربوط به Firebase و Drive تا وقتی `CloudFeatures.ENABLED = false` است خواب‌اند و مانع استفادهٔ محلی از برنامه نیستند.

---

## ۴. معماری واکنش‌گرا و سازگاری با تبلت و فولدبل

- **سقف‌های عرض:** بدنهٔ محتوا با `ContentMaxWidth = 760.dp` و نوار ناوبری پایین با `BottomBarMaxWidth = 640.dp` محدود و وسط‌چین می‌شوند (`MainActivity`).
- **هدف لمسی:** `MinTouchTarget = 48.dp` در `ui/theme/Dimens.kt` و همهٔ دکمه‌ها و ردیف‌ها دست‌کم این ارتفاع را دارند.
- **ناوبری:** `AppScreen` شش مقصد دارد: `SCAN`، `MANUAL`، `ASSISTANT`، `HISTORY`، `NETWORK` و `SETTINGS`؛ `NETWORK` در نوار پایین نیست و `bottomBarEntries` پنج مقصد را برمی‌گرداند. مقصد `LOGIN` دیگر وجود ندارد؛ دروازه `AccountGate` پشت `showsAccountGate` است و با `CloudFeatures.ENABLED = false` ورودی مستقیم به `RialKhanMainApp` می‌رود.
- **مقیاس قلم:** `fs(base) = (base * LocalFontScale.current).sp` و چهار پلهٔ `AppFontSize` (`COMPACT` ۰٫۸۸، `STANDARD` ۱٫۰۰، `LARGE` ۱٫۱۵، `EXTRA_LARGE` ۱٫۳۰) با پنجرهٔ کلی `0.85` تا `1.30` و گرد شدن به نزدیک‌ترین پله (`AppTypographyConfig`). هیچ ارتفاع ثابتی زیر ۴۸dp برای متن بلند نیست و `heightIn(min = …)` و `lineHeight` به کار می‌رود.
- **پوسته و پالت:** هشت پوستهٔ `AppThemeMode` هر کدام نسخهٔ روز و شب مستقل دارند و جزئیاتشان در `DESIGN_SYSTEM.md` است.

---

## ۵. شبکه و پروکسی (بدون DNS سفارشی)

سامانهٔ DNS ضدتحریم از برنامه حذف شده است؛ هیچ حالت DNS، هیچ لیست سرور DNS و هیچ resolver سفارشی در کد نیست و نام‌گذاری نام میزبان‌ها به DNS سیستم‌عامل سپرده می‌شود. آنچه در تنظیمات شبکه مانده فقط پروکسی اختیاری HTTP/SOCKS5 است:
- **مدل داده:** `NetworkConfig` شامل `proxyEnabled`، `proxyHost` (پیش‌فرض `127.0.0.1`)، `proxyPort` (پیش‌فرض `10808`)، `proxyType`، `proxyUser` و `proxyPass` است و `hasProxyCredentials` را دارد. `ProxyType` دو مقدار `HTTP` با پورت پیش‌فرض `8080` و `SOCKS5` با پورت پیش‌فرض `10808` دارد. این تنظیمات در `AppPreferences` و SharedPreferences ذخیره می‌شوند.
- **کلاینت:** همهٔ ترافیک HTTP از `AppNetworkManager.getClient()` می‌گذرد؛ همین کلاینت در دانلود مدل‌های آفلاین هم به کار می‌رود. پروکسی HTTP و SOCKS5 با هاست و پورت دلخواه سازگار با V2Ray/Clash است. برای SOCKS5 احراز هویت نام‌کاربری/رمز در سطح سوکت پشتیبانی نمی‌شود و `proxySocksAuthUnsupported` در `NetworkSettingsScreen` این را صریح به کاربر می‌گوید؛ احراز هویت HTTP پر می‌شود.
- **صفحهٔ شبکه:** `NetworkSettingsScreen` با `ProxySection` (فعال‌سازی، انتخاب نوع، میزبان، پورت، نام‌کاربری/رمز و ذخیره) و `HealthPanel` ساخته شده است. `SettingsScreen` هم در تب «شبکه» کارت «شبکه و پروکسی» را با پیوند به «تنظیمات پیشرفتهٔ شبکه و پروکسی» نشان می‌دهد.
- **پروب صادق اتصال:** `testActiveGeminiConnection` یک پروب واقعی به فهرست مدل‌های Gemini می‌زند و خروجی را با `GeminiProbeVerdict` (چهارده مقدار، از جمله `ModelsListed`، سه حالت مسیر باز، `UnattributableRefusal`، `GeoSanctioned`، `ServerRefusal`، `RequestRejected`، `UnexpectedStatus` و پنج شکست انتقال) و `GeminiHealthStatus` (`Idle`، `Checking`، `Connected`، `SanctionBlocked`، `Error`، `NoKeyToTest`) گزارش می‌کند. `403` تنها وقتی تحریم جغرافیایی خوانده می‌شود که بدنه جای فراخوان را نام برده باشد؛ `PERMISSION_DENIED` تنها مبهم است و ۴۰۴ یعنی مسیر باز است ولی پاسخ ناشناخته بود. هیچ وضعیت ثابت «فعال» ساخته نمی‌شود و هر پیام شکست صریح می‌گوید اتصال اثبات نشده است. `GeminiProbeHonestyTest` و `NoDnsRouteUiTest` این قراردادها را نگه می‌دارند.

---

## ۶. کلید API و پیکربندی

- **ذخیرهٔ کلید:** `UserApiKeyManager` کلید را با Keystore رمز می‌کند، وضعیت `isPlaintextFallback` را نگه می‌دارد و قالب را با `GeminiKeyFormat` می‌سنجد. `ApiKeyValidation` سه حالت `Valid`، `Invalid` (با دلیل فارسی) و `Empty` دارد و `SettingsScreen` هشدار متناظر را نشان می‌دهد.
- **صوت:** `GeminiSpeechClient` صوت را از مدل TTS می‌گیرد (`SPEECH_MODEL_DEFAULT`، `SPEECH_VOICE_DEFAULT`) و کلید را در همان سرآمد `x-goog-api-key` می‌فرستد. کدک Base64 پیش‌فرض `Rfc4648Base64` است که روی JVM خالص و minSdk 24 کار می‌کند و `androidBase64Decode` هم برای اندروید تزریق می‌شود. `GeminiQuotaAnswers` پاسخ‌های سهمیه را به متن صادقانه و تاریخ بازگشت تبدیل می‌کند. `SpeechHelper`، `ChimePlayer`، `LiveVoiceManager` و `CloudVoicePlayer` مسیر گفتار و صدا را می‌سازند.
- **تنظیمات ماندگار:** `ThemePreferencesManager` و `AppPreferences` شامل `themeMode`، `dayNight`، `font`، فیلدهای پروکسی، `voiceRate`، `voicePitch`، `autoDriveBackupEnabled`، `appLockEnabled`، `appLockSuggestionShown`، `appLockMethod`، `activeOfflineModelId` و `scanEnginePreference` هستند. `networkConfig` از فیلدهای پروکسی ساخته می‌شود و شنوندهٔ تغییرات SharedPreferences جریان `preferences` را با تغییرات نوشته‌شده از کارگر دانلود هم‌گام می‌کند.
- **تب‌های تنظیمات:** پنج تب فارسی «ظاهر»، «شبکه»، «هوش مصنوعی»، «پشتیبان‌گیری» و «امنیت» (`SettingsTabs`). تب هوش مصنوعی هم کلید API و هم کارت «مدل‌های آفلاین (Gemma)» را دارد.
- **تاریخچه و رسانه:** `HistoryScreen` با `HistoryRepositoryImpl` و `HistoryDao` جست‌وجوی «و»ی (AND) روی ردیف‌ها، یادداشت، اشتراک/خروجی و حذف را دارد و تصاویر رسید در `ReceiptMediaStore` و `ReceiptMediaEntity` در حافظهٔ برنامه نگه داشته می‌شوند. چت با `ChatRepositoryImpl` و `ChatMessageEntity` در Room ذخیره می‌شود.

---

## ۷. شکاف‌ها و کارهای باقی‌مانده این سند

1. **اجرای پذیرش روی دستگاه:** لِین تست JVM (دستور `.\gradlew.bat :app:testDebugUnitTest --offline --no-configuration-cache`) با **۱۰۱ فایل نتیجه (۱۰۱ مجموعه)، ۱۰۷۹ آزمون، ۰ شکست، ۰ خطا و ۰ ردشده** سبز است و ۱۰۰ فایل تست Kotlin با ۱۰۷۹ متد `@Test` دارد (از جمله `CloudFeaturesTest`، `BackupTabVisibilityTest` و `CloudOffBackupTest`). لِین instrumented **۹ فایل** دارد: ۷ کلاس آزمون با **۱۳ متد `@Test`** به‌همراه دو کمک‌کننده؛ کامپایل آن با `.\gradlew.bat :app:compileDebugAndroidTestKotlin --offline --no-configuration-cache` بررسی می‌شود. اجرای واقعی روی دستگاه `R58X30GS9QJ` (هرگز دستگاه `6517e41c` و هرگز تسک connectedDebugAndroidTest که برنامه را حذف نصب می‌کند) کار مالک است و در این سند ادعا نمی‌شود. Robolectric روی این میزبان کار نمی‌کند و `MainViewModel` در تست JVM ساخته نمی‌شود؛ تست‌ها JVM خالص یا نگهبان متن منبع‌اند.
2. **Lint و دروازهٔ RTL:** `.\gradlew.bat :app:lintDebug --offline --no-configuration-cache` نتیجهٔ **۰ خطا، ۵۳ هشدار و ۴ نکته** دارد. دروازهٔ `python tools/rtl_integrity.py` **۰ یافته در ۸۳۹ فایل** می‌دهد.
3. **Gemma 3n:** دو مدل Gemma 3n در Hugging Face گیت‌دار دستی‌اند و SHA-256 آن‌ها تا پیش از انتشار باید توسط مالک تأیین شود؛ فعلاً در کاتالوگ دیده می‌شوند ولی دانلود مستقیمشان صادقانه رد می‌شود.
4. **کارهای بیرون از کد:** کلید release و امضا، پیکربندی کنسول Firebase و روش ورود Google، App Check، تأیید OAuth برای `drive.appdata`، ثبت Play Console، استقرار Cloudflare Pages و دامنهٔ اختصاصی، و اجرای پذیرش روی گوشی دوم برای بازیابی Drive. تا انجام این‌ها هیچ‌کدام «انجام‌شده» گزارش نمی‌شود. مسیر Drive و Firebase با `CloudFeatures.ENABLED = false` خاموش است؛ این کارها فقط برای روزی لازم‌اند که سوئیچ دوباره روشن شود.
5. **سایت حقوقی:** زیر `docs/site/` با تاریخ ۱۴۰۵/۰۹/۲۵ برابر با ۲۰۲۶/۱۲/۱۶ و میزبان `rialkhan.pages.dev` نگه داشته می‌شود؛ استقرار و دامنه کار مالک است. جزئیات آزمون‌ها و ابزارها در `TEST_INFRA.md` است.
