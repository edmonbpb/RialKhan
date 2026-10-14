# سند مشخصات فنی و معماری پروژه (Technical Specification: SPEC.md)
## نام پروژه: ریال‌خوان (RialKhan) — دستیار هوشمند تبدیل ریال به تومان و مدیریت مالی
**نسخه سند:** ۲.۱.۰  
**زبان و بستر توسعه:** Kotlin | Jetpack Compose (Material Design 3) | Min SDK 24 | Target SDK 36  
**معماری:** Clean Architecture + MVVM با جریان داده یک‌طرفه (UDF) و Reactive StateFlow

**وضعیت انطباق با کد:** تمام بند ۱ تا ۶ این سند سطر‌به‌سطر از روی شاخهٔ زندهٔ `com.rialkhan.app` خوانده شده‌اند و هر ادعا شمارهٔ فایل و سطر خود را کنار دارد. آنچه در کد نیست، در این سند هم نیست: درِ گوگل پیکربندی‌نشده است (بند ۳.۳)، موتور آفلاین فارسی‌خوان نیست (بند ۲.۲)، و پشتیبانِ محلی دستگاهِبند است، ولی نسخة Drive با کلیدِ همان حساب باز می‌شود (بند ۳.۵). بندهای باز: هیچ سنجش دستی روی دستگاه برای این سند انجام نشده است (بند ۷).

---

## ۱. ساختار ماژول‌ها و پکیج‌های سورس‌کد

بستهٔ برنامه `com.rialkhan.app` است؛ `applicationId` و `namespace` هر دو همان‌اند (`app/build.gradle.kts:31` و `:27`). شاخهٔ قدیمی `com.example` دیگر در مخزن وجود ندارد.

```
com.rialkhan.app/                        # app/build.gradle.kts:27,31
├── RialKhanApp.kt                       # Application؛ ساخت دیتابیس تکین
├── MainActivity.kt                      # launchMode="singleTask" (Manifest:27)، دروازهٔ دسترسی، بدنهٔ ۷۶۰dp
├── auth/
│   ├── GoogleSignInLauncher.kt          # دروازهٔ هویت گوگل؛ پنجرهٔ حساب اندروید، سپس نشست فایربیس
│   ├── GoogleDriveTokenSource.kt        # توکن drive.appdata از Play Services، در لحظهٔ مصرف
│   ├── DriveTokenSource.kt              # درزِ منبع توکل (همان را فایربیس می‌دهد، هم تست)
│   ├── CloudBackupEngine.kt             # مسیر ابری نسخهٔ ۲: کلیدِ حساب، فهرست تصویرها، یک فایل به‌ازای فیش
│   ├── GoogleDriveSyncManager.kt        # پشتیبان محلی، بسته‌مهرشدهٔ rkb با کلیدِ دستگاه
│   └── GoogleIdentityLauncher.kt        # قرارداد نتیجه‌های دروازه (SignedIn / Cancelled / Failed)
├── data/
│   ├── local/AppDatabase.kt             # Room نسخهٔ ۲ با Migration(1,2) دست‌نویس
│   ├── local/dao/{HistoryDao,ChatDao}.kt
│   ├── local/entity/{HistoryItemEntity,ChatMessageEntity}.kt
│   ├── mapper/HistoryMapper.kt
│   ├── model/{ConversionResult,OcrCandidate,OcrResult}.kt
│   ├── network/{AntiSanctionDns,AppNetworkManager,DnsConfig,GeminiClient}.kt
│   └── repository/{ChatRepository,HistoryRepository}.kt
├── domain/
│   ├── engine/PersianNumberUtil.kt      # هستهٔ ریاضی و نگارش حروفی فارسی
│   ├── ocr/ReceiptOcrProcessor.kt       # موتور آفلاین ML Kit + خط‌لولهٔ فیلتر و امتیازدهی
│   └── vision/ReceiptVisionScanner.kt   # خط لولهٔ بینایی ماشین و فال‌بک محلی
├── ui/
│   ├── navigation/AppScreen.kt          # هفت مقصد؛ LOGIN و NETWORK در نوار پایین نیستند
│   ├── camera/ReceiptCameraPreview.kt   # پیش‌نمای زندهٔ CameraX و چرخش فریم به وضعیت درست
│   ├── components/
│   │   ├── BentoGridDashboard.kt        # داشبورد مقادیر سریع
│   │   ├── FloatingFinancialIsland.kt   # جزیرهٔ مالی شناور + ردیف مبالغ میانبر
│   │   ├── GlassComponents.kt           # GlassSurface، GlassCard، PersianAmountCard، StatusBadge
│   │   ├── UiKit.kt                     # SectionCard، NoticeBanner، SelectChip، RadioDot
│   │   ├── VoiceCustomizationSheet.kt   # شیت زیروبمی و سرعت و تست زنگ
│   │   └── VoiceWaveform.kt             # نمودار موج و پنل گفتگوی زنده
│   ├── screens/
│   │   ├── ScanScreen.kt                # رسید با بینایی ماشین، متن خام، محدودیت‌ها
│   │   ├── ManualInputScreen.kt         # تبدیل دستی، شمارشگر صفرها، پیش‌فاکتور
│   │   ├── AssistantScreen.kt           # چت جمنای و استودیوی صوتی زنده
│   │   ├── HistoryScreen.kt             # تاریخچه، جست‌وجو، فیلتر، خروجی متنی
│   │   ├── NetworkSettingsScreen.kt     # DNS، پروکسی، پروب زنده
│   │   ├── SettingsScreen.kt            # پوسته، قلم، صدا، کلید API، پشتیبان
│   │   └── LoginScreen.kt               # دروازهٔ ورود: دو در، بدون فیلد ایمیل
│   ├── theme/{Color,Theme,ThemeMode,Dimens,AppTypographyConfig}.kt
│   └── viewmodel/MainViewModel.kt       # مدل‌نمای مرکزی؛ مالک کل چرخهٔ حیات
└── util/
    ├── AccessStateManager.kt            # دو پرچم دروازه + نشانی حساب، ماندگار در SharedPreferences
    ├── ChimePlayer.kt                   # سنتز زنگ دو فرکانسی با هالهٔ اکو
    ├── ImageEncoder.kt                  # مقیاس ۱۲۰۰ پیکسل، JPEG ۸۵٪، Base64 بدون شکست خط
    ├── LiveVoiceManager.kt              # گفتگوی زندهٔ دوطرفه روی SpeechRecognizer
    ├── SpeechHelper.kt                  # TextToSpeech فارسی، زیروبمی/سرعت، خوانش با زنگ
    ├── ThemePreferencesManager.kt       # پیکربندی برنامه در SharedPreferences
    └── UserApiKeyManager.kt             # مهر کلید API با Keystore و فال‌بک صریح
```

**وابستگی‌های اعلام‌شده در `app/build.gradle.kts`:** Jetpack Compose (BOM 2024.09.00)، Room 2.7.0 با کامپایلر KSP، CameraX 1.5.0، `com.google.mlkit:text-recognition:16.0.1`، OkHttp 4.10.0 با logging-interceptor، Gson 2.11.0 و coroutines 1.10.2 (`app/build.gradle.kts:170-241`، `gradle/libs.versions.toml:91`). فایربیس در این برنامه هست: پلاگینِ `google-services` اعلام شده (`app/build.gradle.kts:9`) و BoM با `firebase-auth` در بلوکِ `dependencies` است (`implementation(platform(libs.firebase.bom))` در `app/build.gradle.kts:205`)؛ افزونهٔ `secrets` فایل `.env` را به `BuildConfig` می‌گذارد (`app/build.gradle.kts:160-168`). کتابخانه‌های Credential Manager و GoogleId هم اعلام شده‌اند: `implementation(libs.androidx.credentials)`، `implementation(libs.androidx.credentials.play.services)` و `implementation(libs.googleid)` در `app/build.gradle.kts:220-222`. پیش‌تر همین سطر می‌گفت فایربیس در برنامه نیست و این سه اعلام نشده‌اند -- با دیسک نمی‌خواند و در سطرِ B-88 ثبت شد.

**پیکربندی زمان اجرا:** `minSdk = 24`، `targetSdk = 36`، `compileSdk = 36.1` (`app/build.gradle.kts:28,32,33`). `versionName` برابر `2.1.0` و `versionCode` برابر `2` است (`app/build.gradle.kts:37-38`)؛ رشتهٔ «۲٫۱٫۰» در عنوان این سند دیگر با نسخۀ بیلد نمی‌جنگد، چون همان است. درونِ فایلِ پشتیبان هم نسخه به‌عنوان یک رشتهٔ ثابت نوشته نشده: `BackupPayload.appVersion` پیش‌فرضش `BuildConfig.VERSION_NAME` است (`auth/GoogleDriveSyncManager.kt:44`)، پس پشتیبان همیشه نسخهٔ واقعیِ همان بیلد را حمل می‌کند. دو چیزِ دیگرِ همین سطر هم درست‌اند: `schemaVersion` دو است (`:42` و `:51-52`) و مجوزهای اعلان‌شده `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `GET_ACCOUNTS`، `RECORD_AUDIO` با `camera` غیرضروری (`AndroidManifest.xml:5-12`).

---

## ۲. مشخصات موتور بینایی ماشین و OCR

دو موتور داریم، دو هویت، و هیچ‌کدام جای دیگری را جا نمی‌زند: `domain/vision/ReceiptVisionScanner.kt` برای مسیر گوگل و `domain/ocr/ReceiptOcrProcessor.kt` برای مسیر آفلاین دستگاه.

### ۲.۱. خط لولهٔ چندرسانه‌ای (Gemini Vision)
1. **آماده‌سازی تصویر:** بلندترین ضلع حداکثر `1200px`، کیفیت JPEG ۸۵٪ و Base64 با `NO_WRAP` (`util/ImageEncoder.kt:21,25,64`, `VISION_MAX_EDGE`, `JPEG_QUALITY`). اگر رمزگذاری نشود، نتیجه `ImageUnavailable` است نه یک خوانش خالی (`ReceiptVisionScanner.kt:50-57`).
2. **بدنهٔ درخواست:** `contents` با `parts` (تصویر `inline_data` و سپس متن پرامپت)، `system_instruction` به‌شکل مستقل و `generationConfig` را هم خودش می‌سازد: `temperature = 0.3`، و سقفِ تولید دو مقدار دارد که در همان درخواست انتخاب می‌شود -- ۸۱۹۲ برای پرسشی که تصویرِ رسید همراهش است (`RECEIPT_VISION_MAX_OUTPUT_TOKENS` در `GeminiClient.kt:458`) و ۱۰۲۴ برای گفت‌وگویِ متنی (`TEXT_CHAT_MAX_OUTPUT_TOKENS` در `GeminiClient.kt:463`). عددِ ۲۰۴۸ تنها پیش‌فرضِ کلاسِ `GenerationConfig` است و هیچ‌جا مصرف نمی‌شود، چون هر دو جای ساختِ درخواست مقدارِ خودشان را می‌فرستند (`data/network/GeminiClient.kt:567-573`). **هیچ `responseMimeType` باز نمی‌شود** — این ساختار در `GeminiClient.kt:70-73` وجود ندارد — و `system_instruction` هم یک `Content` نیست، چون API نقش `system` را نمی‌پذیرد (`GeminiClient.kt:34-40`). به همین دلیل قید «فقط JSON، بدون قفس کد» در خودِ پرامپت نوشته شده و سپس در پارس هر قفسی را می‌زاید (`ReceiptVisionScanner.kt:172-199, 253-267`).
3. **آدرس و کلید:** پروب و فهرست مدل‌ها به `https://generativelanguage.googleapis.com/v1beta/models` و فراخوان اصلی به `…/{model}:generateContent` (`data/network/AppNetworkManager.kt:18`، `GeminiClient.kt:275`). کلید در سرآمد `x-goog-api-key` می‌رود، هرگز در رشتهٔ پرس‌وجوی `?key=`، تا در لاگ پروکسی و تاریخچه کپی نشود (`AppNetworkManager.kt:20-24`). **اندازۀ زنده (۱۴۰۵/۰۷/۱۵، بی‌کلید):** دو پرسشِ بی‌کلید از همین میزبان به همان دو نشانی پاسخِ خودِ دروازۀ گوگل را داد (`403` در هر دو، زیرِ یکِ ثانیه) و متنِ خطا «Method doesn't allow unregistered callers» بود؛ پس «این مدل از این ماشین قابلِ دسترسی نیست» درست نیست. آنچه این اندازه نمی‌گوید وجود/فعالِ مدل برای کلیدِ مورداست، چون آن با کلید سنجیده می‌شود (`docs/reports/raw/model-endpoint-reachability.txt`).
4. **مدل:** `gemini-2.5-flash` به‌عنوان پیش‌فرض پین‌شده (`GeminiClient.kt:455`). عمداً هیچ شناسهٔ دومِ ساختگی وجود ندارد: اگر گوگل همین را برای این کلید نپذیرد، برنامه از خودِ کلید می‌پرسد چه مدل‌هایی دارد (`listAvailableModels` / `listModelsForGeneration` در `GeminiClient.kt:483-488`) و تنها مدلی را جایگزین می‌کند که `generateContent` را اعلام کرده باشد (`GeminiClient.kt:221-233` و پالایش `modelIds` در `:130-140`). هر مدلی که آزموده شود در پیام خطا نام برده می‌شود.
5. **قرارداد خروجی مدل:** یک شیء JSON با `raw_text`، `amount_rial`، `store_name`، `tracking_code`، `date_time` و کلید اختیاری `amount_unit` (`ReceiptVisionScanner.kt:194-198`). فیلد مبلغ عمداً `JsonElement` است تا `1500000` و `"۱,۵۰۰,۰۰۰ ریال"` و `"1500000.0"` پیش از اعتبارسنجی به Double تبدیل نشوند (`:489-502`).
6. **اعتبارسنجی، نه اعتماد:** مبلغ باید در بازهٔ `1` تا `10^15` ریال باشد؛ بالاتر از آن «شماره است نه مبلغ» و رد می‌شود (`:165-166, 295-302`). اگر `raw_text` خالی باشد، مبلغ تنها پذیرفته نمی‌شود (`:304-310`). نقض قالب به `MalformedModelOutput` می‌رود با متن خام مدل، و هیچ‌گاه به صفر یا مقدار ساختگی (`:274-295, 473-478`).
7. **واحد:** تبدیل تومان/ریال در همین لایه انجام نمی‌شود؛ `reportedUnitFa` و `amountMayBeToman` بیرون داده می‌شوند و فراخوان یک‌جا و دیدنی ضرب می‌کند (`:312-338`, `ScanScreen.kt:1068-1073`, `MainViewModel.kt:1203-1204`, `amountInRial`).
8. **نتیجهٔ نهایی:** چهار شاخهٔ بسته — `Recognised`، `VisionUnavailable` (کلید نبود / شبکه نبود / تحریم / رد درخواست / تصویر نامعتبر)، `MalformedModelOutput`، `NoAmountFound` (`:458-486`). شکست هرگز به موفقِ خالی بدل نمی‌شود.

### ۲.۲. محدودیت ثبت‌شدهٔ موتور آفلاین (مهم‌ترین تصحیح این سند)
`ReceiptOcrProcessor` کلاینت ML Kit را با `TextRecognizerOptions` برمی‌دارد که **خط لاتین** است (`domain/ocr/ReceiptOcrProcessor.kt:9` و `:28`). پس:
- این موتور **متن فارسی و عربی رسید را نمی‌خواند** و نمی‌تواند «استخراج بی‌نقص متن خام فارسی» باشد؛ ادعای دقیق و کامل متنِ رسید فقط روی مسیر بینایی ماشین برقرار است.
- حداکثر کاری که روی تصویر می‌کند برداشتن **گروه‌های رقم ASCII** است؛ یعنی مبلغی که می‌دهد ممکن است شمارهٔ پیگیری یا هر عدد دیگر باشد (`domain/ocr/ReceiptOcrProcessor.kt:46-47`, `RAW_AMOUNT_REGEX`).
- خودِ کد همین را در داده می‌نویسد: `LOCAL_ENGINE_LIMITATIONS_FA` سه جملهٔ صریح است و `ReadingEngine.LocalMlKit` برچسب «موتور آفلاین محدود دستگاه (ML Kit — خط لاتین)» را حمل می‌کند (`ReceiptVisionScanner.kt:229-234, 908-916`)؛ `ScanScreen` همان‌ها را در پنل «محدودیت‌های این خوانش» چاپ می‌کند و نه ادعای دقت (`ui/screens/ScanScreen.kt:693-694, 826-830`, `LimitationsPanel`).

### ۲.۳. خط‌لولهٔ محلی: فیلتر و امتیازدهی
`processText` / `processVisionText` متن را خط‌به‌خط نرمال می‌کند (`ReceiptOcrProcessor.kt:136-170`) و سپس سه فاز اجرا می‌شود:
1. **سپر دادهٔ حساس** پیش از استخراج مبلغ: کارت ۱۶ رقمی، تاریخ‌های شمسی/میلادی/فشرده، شبا، و خطوط پیگیری/مرجع/RRN/STAN/پایانه/پذیرنده با برچسب `[SHIELDED]` از متن بیرون کشیده می‌شوند (`:35-42, 183-228`).
2. **استخراج کاندیدا:** الگوی عدد فرمت‌شده با جداکننده و الگوی عدد پیوستهٔ ۴ تا ۱۵ رقم؛ شماره همراه `09xxxxxxxxx` حذف می‌شود (`:45-46, 244-289`).
3. **امتیازدهی:** مجاورت با کلیدواژهٔ مبلغ (تا +۵۵)، واحد پول (+۳۰)، بزرگی قلم نسبت به میانه (+۲۰)، فرمت سه‌رقمی (+۱۰)؛ سپس حذف تکراری و رتبه‌بندی (`:49-71, 326-404, 292-309`).

### ۲.۴. چه زمانی فهرست «چند عدد» دیده می‌شود
بر خلاف نسخهٔ قدیمی، در خوانشِ قطعیِ بینایی ماشین هیچ کاندیدایی نمایش داده نمی‌شود. این فهرست فقط وقتی می‌آید که موتور محلی تصمیم را قطعی نکرده باشد: `showCandidates = reading.engine == LocalMlKit && candidates.size > 1` (`ScanScreen.kt:163-165`)، و همان‌جا هم متنش این است که «هیچ‌کدام قطعی نیست» (`:941-944`).

---

## ۳. چرخهٔ امنیت، احراز هویت و پشتیبان

### ۳.۱. مدل وضعیت دسترسی
`AccessState` دقیقاً سه فیلد دارد و یک شرط: `isLoggedIn`، `isGuestMode`، `accountEmail`، و `isLocked = !isLoggedIn && !isGuestMode` (`util/AccessStateManager.kt:19-25`). کلیدهای ماندگار `is_logged_in`، `is_guest_mode`، `account_email` در فایل `rialkhan_auth_prefs` هستند (`:46-48, 160`). `accountEmail` فقط دادهٔ نمایشی است و هرگز دسترسی نمی‌سازد (`:11-14`). تنها راه‌های ورود به این وضعیت `enterAsGuest()` و `signInWith()`‌اند و هیچ مسیری متن تایپ‌شدهٔ کاربر را به نشانی ایمیل تبدیل نمی‌کند (`:104-107`, و `AccessStateManager.kt:76-79`).

### ۳.۲. دروازه و چرخهٔ خروج
1. تا `accessState.isLocked` برقرار است، کل ترکیبِ صفحه فقط `LoginScreen` است: بدون `Scaffold`، بدون نوارها و بدون مقصد ناوبری (`MainActivity.kt:101-121`).
2. دکمهٔ خروج در نوار بالا با رنگ خطای تم و لااقل ۴۸dp است (`MainActivity.kt:284-301`, `MinTouchTarget`, `errorColor`) و یک لمس کافی نیست: دیالوگ تأیید می‌آید و متنش صریحاً می‌گوید تاریخچهٔ محلی دست‌نخورده می‌ماند (`MainActivity.kt:308-334`, `RialKhanLogoutDialog`).
3. `logoutUser()` اول هر سه کلید دروازه را در یک commit پایین می‌آورد (`lockOut()`) و بعد در یک کروتینِ کران‌دار نشستِ واقعی را تمام می‌کند — فایربیس و رکوردِ محلیِ حساب در پنجرهٔ انتخاب (`MainViewModel.kt`، `GoogleSignInLauncher.signOut()`؛ `AccessStateManager.kt`). نسخهٔ پیشین فقط پرچم را پایین می‌آورد و نشستی زنده روی دستگاه می‌گذاشت.
4. حالت مهمان یک لمس است و هیچ بخشی را نمی‌بندد (`LoginScreen.kt:211-217`, `onGuestContinued`, `MainViewModel.kt:411-414`, `continueAsGuest`).

### ۳.۳. درِ گوگل: باز شده، و آنچه هنوز بیرون از کد مانده
درِ هویت حالا پیاده‌سازیِ واقعی دارد: `auth/GoogleSignInLauncher.kt` پنجرهٔ حسابِ اندروید را باز می‌کند و `SignedIn` تنها وقتی برمی‌گردد که گوگل نشانی را پس داده **و** فایربیس با توکنِ شناسایی نشست ساخته باشد؛ نشانی خالی، نبودِ توکن شناسایی، ردِ فایربیس و نتیجه‌ای که هرگز نمی‌رسد همه `Failed` یا `Cancelled`اند (`auth/GoogleSignInLauncher.kt`). نشستِ واقعی از همان `requestIdentity` می‌آید: صفحهٔ ورود آن را با فعالیتِ میزبان صدا می‌زند و تا پاسخِش می‌ایستد (`LoginScreen.kt:155`)، و `GoogleSignInLauncher` هم `override` همان روش است (`GoogleSignInLauncher.kt:115`). **پیش‌شرطِ درِ گوگل**: بی‌تونلِ کاربر، گوگل به `verifyAssertion` پاسخِ ۴۰۳ می‌دهد؛ اگر پاسخ HTML باشد (`isTransportPageAnswer`) همان جمله ظاهر می‌شود: «تونل یا فیلترشکن خود را روشن کنید و دوباره تلاش کنید.» (`TURN_ON_TUNNEL_FA` -- `GoogleSignInLauncher.kt:534`).

پشت درِ توکن، `auth/GoogleDriveTokenSource.kt` نشسته: `drive.appdata` در لحظهٔ مصرف خواسته می‌شود، هیچ‌جا کش نمی‌شود، و هر دامنهٔ دیگری **پیش از ساختنِ درخواست** رد می‌شود. `MainActivity` دیگر نمونهٔ پیکربندی‌نشده نمی‌سازد؛ `LoginScreen` هم دو قدمی شد: از `MainViewModel` یک `googleIdentityLauncher` می‌گیرد و `requestIdentity` را صدا می‌زند؛ دو نامی که این سطر پیش‌تر می‌آورد -- `googleSignInIntent` و `finishGoogleSignIn` -- در هیچ فایلِ این مخزن نیست.

کارهای باقی‌مانده بیرون از کد است، نه داخل آن: (۱) SHA-1 گواهی debug روی اپِ `com.rialkhan.app.rkdev` در کنسول فایربیس — تا نباشد ورودِ واقعی روی گوشیِ آزمایشی کار نمی‌کند؛ (۲) روشن‌کردنِ Authentication → Sign-in method → **Google**؛ (۳) برای کاربرِ عمومی، تأییدِ صفحهٔ اجازهٔ OAuth چون `drive.appdata` در گوگل «حساس» است؛ (۴) SHA-1ِ بیلدِ release، که کلیدِ release هنوز ساخته نشده.
5. پیادهٔ `requestIdentity` با `CredentialManager` → یک `GetCredentialRequest` که تنها یک گزینه دارد، `GetSignInWithGoogleOption` → خواندنِ `id-token` با `GoogleIdTokenCredential.createFrom` → دادنِ همان توکن به فایربیس؛ `SignedIn` فقط وقتی می‌آید که فایربیس آن توکن را پذیرفته باشد. **هیچ راستی‌آزماییِ محلیِ توکن انجام نمی‌شود:** `GoogleIdTokenVerifier` و `BeginSignInRequest` هیچ‌کدام در این مخزن وجود ندارند، و همین است که نیمۀ سنجیده‌نشدهٔ سطر B-33 را باز می‌گذارد.

`LoginScreen` هم این را به کاربر می‌گوید: پیش از اولین لمس، پیام `NotConfigured` را نمایش می‌دهد (`LoginScreen.kt:134, 197-198`, `NoticeBanner`) و هیچ فیلد ایمیلی در صفحه نیست (`:69-78`). نکتهٔ مهم: هویتِ تأییدشده یعنی ID token؛ با پشتیبان‌گیری Drive یکی نیست و هرگز نباید «درایو فعال» خوانده شود (`GoogleIdentityLauncher.kt:40-43`).

### ۳.۴. حالت مهمان در برابر گوگل
هویت و اجازه دو پرسشِ جدااند. `auth/GoogleSignInLauncher.kt` پنجرهٔ حسابِ خودِ اندروید را باز می‌کند و تنها وقتی نشستی می‌سازد که گوگل نشانی را پس بدهد **و** فایربیس آن را پذیرفته باشد؛ نشانی خالی، بی‌توکنِ شناسایی، یا نتیجه‌ای که هرگز برنگشت هیچ‌کدام `SignedIn` نمی‌شوند. `auth/GoogleDriveTokenSource.kt` توکن `drive.appdata` را در همان لحظه‌ای که همگام‌سازی خرجش می‌کند می‌خواهد و هیچ‌گاه نگهش نمی‌دارد، و هر دامنه‌ای جز پوشهٔ پنهانِ اپ را پیش از ساختنِ درخواست رد می‌کند. نبودِ توکن، نبودِ نشست، یا نبودِ اجازه همه به `SyncOutcome.Skipped` با دلیلِ فارسی می‌رسند — هرگز باکسِ سبز. خروج هم پرچم دروازه را پایین می‌آورد و هم نشستی که روی دستگاه مانده تمام می‌کند.

### ۳.۵. پشتیبان محلی و ابری (واقعیتِ سیم و مهر)
- **بسته‌رمزنگاری:** `AES/GCM/NoPadding` با سرآغاز `RKB` نسخهٔ ۱، IV دوازده‌بایتی جلوی بدنه و `updateAAD(MAGIC)`؛ فایل پسوند `.rkb` دارد (`auth/GoogleDriveSyncManager.kt:222-253`). هیچ‌گاه JSON بی‌رمز روی دیسک نمی‌نشیند.
- **کلیدِ فایلِ محلی دستگاه‌بند است:** کلید AES در `AndroidKeyStore` با نام `rialkhan_backup_key` ساخته می‌شود و غیرقابل‌استخراج است (`GoogleDriveSyncManager.kt:563-584`, `BackupDeviceKey`). **پیامدِ صریح، فقط برای فایلِ `.rkb` و کپیِ پیش از بازیابی:** آن دو روی گوشیِ دیگر باز نمی‌شوند. **نسخۀ ابر این محدودیت را ندارد:** کلیدِ داده‌اش تصادفی و متعلق به همان حساب است و در همان `appDataFolder` می‌ماند، پس برای باز کردنش روی گوشیِ دوم لازم نیست کلید با گوشیِ مقصد باز‌مهر شود؛ و اگر آن کلید با کلیدِ بسته نخورد، بازیابی همچنان صادقانه با `BackupSealMismatchException` رد می‌شود. اگر Keystore هیچ کلیدی ندهد، پشتیبانِ محلی ساخته نمی‌شود تا فایلِ بی‌رمز ساخته نشود.
- **سیم Drive:** آپلود `multipart/related` است که **قسمت نخستش JSON ابرداده** است و ابرداده `"parents": ["appDataFolder"]` را می‌برد؛ `multipart/form-data` رد می‌شود (`:70-74, 140-145, 95-101`). فهرست‌گیری باید `spaces=appDataFolder` را بفرستد، وگرنه پاسخ ریشهٔ عادی Drive است و «پشتیبان پیدا شد» دروغ می‌شود (`:107-117`). بارگذاری دوم `PATCH` روی شناسهٔ موجود است نه `POST` تازه (`:129-133`). پاسخ ۲xx که شناسهٔ فایل نداشته باشد هم شکست است (`:164-172`). نبود توکن `Skipped` است، نه موفق و نه خطا (`:174-178`).
- **مسیر محلی:** همیشه کار می‌کند و نتیجه‌اش `LocalFileWritten` با مسیر است و هرگز واژهٔ ابری نمی‌گیرد (`:328-340`, `:57`). بازیابی در یک تراکنش Room جایگزین می‌کند تا تاریخچهٔ نیمه‌کاره نماند (`:517-534`).

---

## ۴. معماری واکنش‌گرا و سازگاری با تبلت و فولدبل

### ۴.۱. سقف‌های عرض و هدف لمسی (همگی در کد)
- **بدنهٔ محتوا:** `private val ContentMaxWidth = 760.dp` و همان روی جعبهٔ بدنه با `widthIn(max = …)` و `Alignment.TopCenter` (`MainActivity.kt:367` و `:155-162`, `:118`). دروازهٔ ورود هم همین سقف را دارد (`LoginScreen.kt:123, 257`).
- **نوار ناوبری پایین:** `private val BottomBarMaxWidth = 640.dp` با `widthIn(max = …)` روی خود `NavigationBar` و وسط‌چین در جعبهٔ تمام‌عرض (`MainActivity.kt:368`, `:201`, `:139-147`).
- **هدف لمسی ۴۸dp:** توکن `MinTouchTarget = 48.dp` در `ui/theme/Dimens.kt:25` است و در ۶۴ نقطه به کار رفته؛ نمونه‌های مستند: دکمهٔ خروج با `sizeIn(minWidth/minHeight = MinTouchTarget)` (`MainActivity.kt:285-288`)، دو دکمهٔ دیالوگ خروج با `heightIn(min = MinTouchTarget)` (`:338, 351`)، چیپ‌های کاندیدا (`ScanScreen.kt:968-970`, `CandidateChips`) و چیپ‌های انتخاب (`UiKit.kt:152`, `SelectChip`).

### ۴.۲. ناوبری واقعی
`AppScreen` هفت مقدار دارد: `LOGIN`، `SCAN`، `MANUAL`، `ASSISTANT`، `HISTORY`، `NETWORK`، `SETTINGS`. `LOGIN` و `NETWORK` در نوار پایین نیستند (`ui/navigation/AppScreen.kt:22-28`) و `bottomBarEntries` همان پنج مقصد را می‌دهد (`:31`). `setScreen` انتخاب `LOGIN` را رد می‌کند؛ دروازه قفل است نه تب (`MainViewModel.kt:435-436`).

### ۴.۳. مقیاس قلم
`fs(base) = (base * LocalFontScale.current).sp` (`AppTypographyConfig.kt:157`) و پله‌ها `۰٫۸۸ / ۱٫۰۰ / ۱٫۱۵ / ۱٫۳۰` با پنجرهٔ کلی `0.85 – 1.30` هستند (`:89-101`). هیچ چیدمانی در این برنامه ارتفاع ثابت زیر ۴۸dp برای متن بلند ندارد؛ به‌جایش `heightIn(min = …)` و `lineHeight` به کار رفته تا در ۱۳۰٪ بریده نشود (`ScanScreen.kt:484-491`).

---

## ۵. هستهٔ ضدتحریم: دی‌ان‌اس، پروکسی و داوری صادقِ اتصال

### ۵.۱. ریزش دایره‌ای resolver
برای هر سرور انتخابی، به ترتیب **UDP پورت ۵۳** و سپس **TCP پورت ۵۳ روی همان سرور** آزموده می‌شود؛ اگر یکی پاسخ داد، همان کش می‌شود و بس (`data/network/AntiSanctionDns.kt:49-70`, توابع `queryUdpDns:83`، `queryTcpDns:111`، قاب TCP با پیشوند طول دو بایتی در `:151-159` طبق RFC 1035 بند 4.2.2). دلیلش صریح در کد نوشته شده: فایروالی که UDP را می‌اندازد معمولاً TCP همان resolver را باز می‌گذارد (`:50-51`).

**و تسلیم شدن به resolver اپراتور رد شده است:** وقتی هیچ سروری جواب نداد، `lookup` به `Dns.SYSTEM` بازنمی‌گردد — چون آن کار lookup را به resolver مسموم‌شدهٔ ISP برمی‌گرداند و کل ماژول ضدتحریم را بی‌اثر می‌کند — بلکه `IOException` با پیام فارسی «هیچ‌کدام از سرورهای دی‌ان‌اس پاسخ ندادند (UDP و TCP پورت ۵۳)» پرتاب می‌شود (`:73-78`). تنها حالتی که عمداً به سیستم می‌روید حالت `SYSTEM` است (`:42-47`). کش درون‌حافظه‌ای ده دقیقه زنده است (`:148`).

### ۵.۲. دَه حالت DNS
`DnsMode` این ده حالت را با نشانی‌های IP ثابتِ خودشان دارد: پیش‌فرض سیستم، شکن، الکترو، ۴۰۳ آنلاین، رادار، هاست‌ایران، بگذر، کلادفلر (که صریحاً «تحریم را دور نمی‌زند» نوشته شده)، گوگل، و دی‌ان‌اس سفارشی (`data/network/DnsConfig.kt:9-68`). تنها `CUSTOM` می‌تواند IP کاربر را بگیرد (`:83-91`). سنجهٔ تأخیر، پروب **UDP** به `generativelanguage…` را برای هر سرور می‌آزماید و `SYSTEM` را با resolver سیستم مقایسه می‌کند (`AppNetworkManager.kt:429-468`, `testDnsLatency`)؛ فهرست شش‌تایی که خودکار سنجیده می‌شود در `MainViewModel.kt:722-731`, `benchmarkDnsServers` است.

### ۵.۳. پروب اتصال: چاهارده داوری، سه رنگ
`GeminiProbeVerdict` **چاهارده** وضعیت دارد: `ModelsListed`، سه وضعیت «مسیر باز» (`RouteOpenMissingArgument`، `RouteOpenUnknownPath`، `RouteOpenKeyRefused`)، `GeoSanctioned`، `ServerRefusal`، `RequestRejected`، `UnexpectedStatus`، و پنج شکست انتقال (`TimedOut`، `ConnectionFailed`، `DnsResolutionFailed`، `TlsFailed`، `TransportError`) (`AppNetworkManager.kt:71-85`). سبز فقط به چهار موردِ آن فهرست داده می‌شود — یعنی `ModelsListed` و سه وضعیت مسیرِ باز — و بقیه چیزی را اثبات‌شده نمی‌دانند (`:66-69, 134-189`):
- `200` یعنی فهرست مدل‌ها آمد؛ `400` یعنی درخواست به خود سرویس رسید ولی آرگومان کلید نداشت؛ `404` یعنی مسیر و DNS باز است؛ `403` **بدون** نام‌بردن از منطقه یعنی مسیر باز و کلید رد شده. هیچ‌کدام تحریم نیستند (`:143-167`).
- `403` تنها آنگاه تحریم است که بدنه جای فراخوان را نام برده باشد؛ `PERMISSION_DENIED` به‌تنهایی مبهم است و `403` کلید نامعتبر را به سرخ کشیدن یعنی نشان دادن باکس خطا روی اتصال سالم (`:26-34, 35-63`).
- `5xx` و `4xx` دیگر و هر کد غیرمنتظره `Error`اند با همین جمله که «اتصال به گوگل اثبات نشده است» (`:169-188`).
- شکست سوکت هم هرگز داوری «متصل» نمی‌گیرد: نوع خطا از زنجیرهٔ cause خوانده می‌شود (`classifyProbeFailure:192-213`) و پیام، برچسب فارسی همان دلیل + تأخیر اندازه‌گیری‌شده + «اتصال به گوگل اثبات نشده است» است (`classifyGeminiProbeFailure:216-226`). هیچ وضعیت ثابت «فعال» در هیچ جای این مسیر وجود ندارد.

### ۵.۴. پروکسی
HTTP و SOCKS5 با هاست و پورت دلخواه پشتیبانی می‌شوند (`:259-266`) و این با کلاینت‌های V2Ray/Clash روی پورت لوکال سازگار است. **محدودیت ثبت‌شده:** احراز هویت پروکسی فقط برای HTTP انجام می‌شود؛ تونل SOCKS5 جایی برای گذاشتن نام‌کاربری/گذرواژه ندارد و `proxyAuthenticator` عمداً تنظیم نمی‌شود تا دست‌دادن موفق جا نزده شود (`:267-275`). تابع `proxyCredentialsUnsupported()` همان حالت را خبر می‌دهد (`:281-283`) و `NetworkSettingsScreen` آن را به کاربر می‌گوید (`ui/screens/NetworkSettingsScreen.kt:148`).

---

## ۶. دایرهٔ کلید API و پیکربندی
- دو قالب کلید پذیرفته می‌شود: `AIza` + ۳۵ نویسه (کلاً ۳۹) و کلید نوینِ هوش مصنوعی گوگل با پیشوند `AQ`، بدنهٔ نقطه‌دار و طول ۴۰ تا ۵۳؛ چون گوگل قالب را چرخانده، رد کردن دومی کلیدهای واقعی را قفل می‌کند (`util/UserApiKeyManager.kt:30-59`).
- کلید کاربر با کلید غیرقابل‌استخراج Keystore مهر می‌شود؛ دستگاهی که Keystore ندارد به SharedPreferences خصوصی می‌افتد ولی همین را در `isPlaintextFallback` ثبت می‌کند و UI آن را می‌داند (`:89-124`, `MainViewModel.kt:250`).
- اگر کاربر هیچ کلیدی نگذاشته باشد، `readKey()` به کلید بسته‌بندی‌شده از `.env` از راه `BuildConfig` برمی‌گردد، و مقادیر نمونه‌ای مثل `YOUR_API_KEY` عمداً بی‌اثرند (`:159-165`). «پاک کردن کلید» یک opt-out صریح است و نباید در راه‌اندازی بعدی کلید بسته‌بندی را زنده کند (`:137-147`).

---

## ۷. شکاف‌های باز این سند
1. **سنجش روی دستگاه، ناقص است:** ۱۰ آزمونِ instrumented روی SM-A155F سبز شده‌اند و چند مسیرِ صفحه (زنگ، ورود، تاریخچه، تبدیل) با دست روی گوشی بازخوانی شدند، ولی بند ۲ تا ۶ این سند هنوز «همه‌شان با رابطِ واقعی اندازه گرفته شده» را ندارند — به‌ویژۀ بند ۴ (تبلت و فولدبل) و گفت‌وگویِ صوتیِ زنده.
2. **دستیابی مدل پین‌شده:** آیا `gemini-2.5-flash` با یک کلید تازه واقعاً صدا زده می‌شود، در این مخزن اثبات نشده است؛ `GeminiClient.listAvailableModels` دقیقاً برای پاسخ این پرسش ساخته شده و در `GeminiModelDiscoveryTest` پارسِ آن پوشش داده شده، ولی نتیجهٔ زنده ثبت نشده است.
3. **درِ گوگل ساخته شد، اما برای بستۀ توسعه:** گام‌هایِ بند ۳.۳ این سند انجام شد و `SignedIn` روی گوشی ساخته شد (درِ Credential Manager؛ سطرِ T-37 در `docs/ISSUES.md`). برای `com.rialkhan.app` هنوز OAuth client اندروید لازم است و این بیرون از این سیستم است.
4. **پشتیبانِ بین‌دستگاهی برای نسخۀ ابر حل شده است:** کلیدِ داده در همان `appDataFolder` با حساب می‌ماند (`CloudDataKey.kt`، `CloudBackupEngine.kt:349-363`) و بازیابی روی یک گوشیِ با همان حساب سنجیده شد؛ فایلِ **محلی** عمداً با `BackupDeviceKey` دستگاه‌بند مانده است. آنچه در بند ۳.۵ باز می‌ماند آزمونِ نهایی روی یک گوشیِ فیزیکیِ دوم است، نه کمبودِ کد.
