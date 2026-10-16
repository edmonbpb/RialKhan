# نقشه راه اجرایی و چک‌لیست وظایف پیاده‌سازی (TASKS.md)
## راهنمای گام‌به‌گام برای ایجنت هوش مصنوعی یا تیم توسعه (Autonomous Agent Implementation Plan)
**نام پروژه:** ریال‌خوان (RialKhan)  
**نسخه:** ۲.۱.۰  
**وضعیت:** فازهای ۱ تا ۵ و ۷ پیاده‌سازی و آزمون‌شده‌اند؛ فاز ۶ تنها بخش‌های مهمان/خروج/قفلش تمام شده است و درِ گوگل هنوز پیکربندی نشده است.

**وضعیت انطباق با کد:** هر سطر این چک‌لیست به فایلی ارجاع می‌دهد که همین حالا روی دیسک وجود دارد. نام‌های قدیمیِ شاخهٔ حذف‌شدهٔ `com.example` (`ReceiptOcrScanner.kt`، `ScanReceiptScreen.kt`، `ManualConverterScreen.kt`، `GeminiAssistantScreen.kt`، `GeminiChatService.kt`، `VoiceCustomizationBottomSheet.kt`، `Glassmorphism.kt`، `Type.kt`، `GuideScreen.kt`) در این فایل نیست؛ هرکدام با نام واقعی جایگزین شده‌اند. وظیفه‌ای که کد آن را ندارد باز علامت خورده است، نه تیک.

---

### فاز ۱: راه‌اندازی زیرساخت، ساختار پروژه و لایه داده (Foundation & Data Layer)
- [x] **وظیفه ۱.۱:** ایجاد `app/build.gradle.kts` با وابستگی‌های Compose (BOM 2024.09.00)، Room 2.7.0 + KSP، CameraX 1.5.0، `mlkit:text-recognition:16.0.1`، OkHttp 4.10.0، Gson 2.11.0 و coroutines 1.10.2 (`app/build.gradle.kts:73-121`, `gradle/libs.versions.toml`). افزونهٔ `secrets` فایل `.env` به `BuildConfig` می‌نگارد (`:66-70`).
- [x] **وظیفه ۱.۲:** پیکربندی `AndroidManifest.xml`: مجوزهای `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `GET_ACCOUNTS`، `RECORD_AUDIO`، دوربین غیرضروری، و `launchMode="singleTask"` با `taskAffinity=""` (`AndroidManifest.xml:5-12, 27-28`).
- [x] **وظیفه ۱.۳:** Room با `HistoryItemEntity` و `ChatMessageEntity` و مخزن `HistoryRepository` (`data/local/AppDatabase.kt:20-23`, `data/repository/HistoryRepository.kt`). **نکتهٔ ثبت‌شده:** دیتابیس `version = 2` است و `MIGRATION_1_2` داده را دست‌نخورده بالا می‌آورد؛ `fallbackToDestructiveMigration()` فراخوانی نشده، پس مهاجرتِ اسکیمایِ آینده دادهٔ موجود را پاک نمی‌کند (`AppDatabase.kt:25, 49, 85`). پیش‌تر همین نکته می‌گفت نسخه `1` است و پاک‌کردن فعال است -- با دیسک نمی‌خواند و در سطرِ B-88 ثبت شد.

---

### فاز ۲: هسته پردازش ریاضی و موتور هوشمند تبدیل (Core Engine)
- [x] **وظیفه ۲.۱:** کتابخانهٔ ریاضی و نگارش حروفی (`domain/engine/PersianNumberUtil.kt`):
  - تبدیل ریال به تومان با خروجی ساخت‌یافته و باقی‌ماندهٔ دیدنی (`:295-348`).
  - نگارش حروفی تا طبقات `هزار/میلیون/میلیارد/تریلیون/کادریلیون/کوینتیلیون`؛ اگر جدول طبقات کوتاه بیاید خروجی «خارج از محدوده» است، نه حروفِ ناقصِ باورپذیر (`:51-59, 62, 139`).
  - نگارش رسمی بانکی («یکصد»، «پانصد») و نیم‌تومان صریح (`:43-46, 318-325`).
  - نرمال‌سازی دوطرفهٔ ارقام فارسی (`۰-۹`)، عربی (`٠-٩`) و لاتین (`0-9`) (`:72-99`).
  - شمارشگر زنده صفرها و کلیدهای میانبر با سقف `Long.MAX_VALUE` (`:193-200, 233-263`).
- [x] **وظیفه ۲.۲:** کارت پیش‌فاکتور (`ui/components/AdvancedInvoiceCard.kt`) با حساب صحیح‌عدد در `domain/money/InvoiceMath.kt` ساخته شد -- تخفیف پیش از ارزش افزوده، گردکردن نیم‌بالا فقط در سطح ریال، و ردّ درصد بیرون از `۰..۱۰۰` به‌جای کشیدن بی‌صدای آن -- و بعد در B-50 (2026-10-10) **حذف شد**: هر دو فایل دیگر در `app/src` نیستند. شاهد: `docs/reports/raw/b50-01-invoice-card-removed.txt`.
- [x] **وظیفه ۲.۳:** داشبورد بنتوگرید مقادیر سریع (`ui/components/BentoGridDashboard.kt`) با چهار مقدار و باز‌پخش سه‌ستونه در عرض‌های `480dp` و `720dp` (`:53-62, 100-106`).

---

### فاز ۳: معماری شبکه، سامانه ضدتحریم و ارتباط با هوش مصنوعی (Network & Gemini API)
- [x] **وظیفه ۳.۱:** هستهٔ `data/network/AppNetworkManager.kt` با ده حالت DNS، پروکسی HTTP/SOCKS5 و کش resolver ده‌دقیقه‌ای (`DnsConfig.kt:3-68` `DnsMode`, `AppNetworkManager.kt:AppNetworkManager`, `AntiSanctionDns.kt:152-154`). **محدودیت ثبت‌شده:** گذرواژه تنها روی پروکسی HTTP فرستاده می‌شود؛ تونل SOCKS5 جای آن نیست و این به کاربر گفته می‌شود (`AppNetworkManager.kt:buildClient`).
- [x] **وظیفه ۳.۲:** پروب زنده به `https://generativelanguage.googleapis.com/v1beta/models` با چاهارده داوری مجزا؛ سبز تنها برای `ModelsListed` و سه وضعیت «مسیر باز» و جز آن همه می‌گویند «اتصال به گوگل اثبات نشده است» (`AppNetworkManager.kt:GEMINI_PROBE_ENDPOINT`, `AppNetworkManager.kt:GeminiProbeVerdict`, `AppNetworkManager.kt:classifyGeminiProbe`). **هیچ وضعیت ثابت «ضدتحریم / فعال» در کد وجود ندارد.**
- [x] **وظیفه ۳.۳:** ریزش DNS: برای هر سرور اول **UDP پورت ۵۳** و سپس **TCP پورت ۵۳ روی همان سرور**، و در سکوت همه، پرتاب `IOException` به‌جای بازگشت به resolver اپراتور (`AntiSanctionDns.kt:49-78, 83, 111, 151-159`).
- [ ] **وظیفه ۳.۴:** دستیار گفتگویی کامل است (`data/network/GeminiClient.kt` + `MainViewModel.kt:559-604`) و خطای گوگل را با حرف‌های خودِ گوگل نشان می‌دهد (`GeminiClient.kt:293-361`). **«وب زندهٔ جست‌وجو» (Google Search Grounding) پیاده نشده است:** ساختار درخواست هیچ `tools` ندارد و فقط `contents`، `system_instruction` و `generationConfig` فرستاده می‌شود (`GeminiClient.kt:23-60`).

---

### فاز ۴: موتور طراحی بصری، پوسته‌ها و تایپوگرافی (UI Engine & Theming)
- [x] **وظیفه ۴.۱:** فونت‌های محلی وزیرمتن، مرکزی‌تکست و روبیک در `app/src/main/res/font/` و انتخاب از `AppFontFamily` (`ui/theme/AppTypographyConfig.kt:34-53`).
- [x] **وظیفه ۴.۲:** موتور داینامیک تایپوگرافی با چهار پلهٔ اندازه در پنجرهٔ `0.85 – 1.30`، پنج پالت رنگ متن و توابع `fs()` (`AppTypographyConfig.kt:89-157` `AppFontSize/AppFontColorPreference`).
- [x] **وظیفه ۴.۳:** هشت پوستهٔ کامل، هر یک با نیم‌روز و نیم‌شب مستقل، به‌علاوه سه‌گانهٔ روز/شب/خودکار (`ui/theme/ThemeMode.kt:17-200` `DayNightMode`) و کامپوننت‌های شیشه‌ای در `ui/components/GlassComponents.kt` (نام فایل `Glassmorphism.kt` در کد نیست).

---

### فاز ۵: رابط کاربری صفحات و جریان‌های کاربری (Screens & Navigation)
- [x] **وظیفه ۵.۱:** صفحهٔ اسکن رسید (`ui/screens/ScanScreen.kt`) با پیش‌نمای زندهٔ CameraX، انتخاب از گالری، متن خام، پنل محدودیت‌ها و دکمهٔ کپی (`:152-164, 593-663`).
- [x] **وظیفه ۵.۲:** صفحهٔ تبدیل دستی (`ui/screens/ManualInputScreen.kt`) با شمارشگر صفرها، ردیف مبالغ میانبر، جزیرهٔ مالی و کارت پیش‌فاکتور (`:243-304, 376`).
- [x] **وظیفه ۵.۳:** صفحهٔ دستیار (`ui/screens/AssistantScreen.kt`) با چت متنی، پیوست تصویر رسید و پنل گفتگوی زنده (`:85-207`).
- [x] **وظیفه ۵.۴:** صفحهٔ تاریخچه (`ui/screens/HistoryScreen.kt`) با جست‌وجو، فیلتر نوع و خروجی متنی (`MainViewModel.kt` `setHistorySearchQuery/setHistoryTypeFilter/buildHistoryExport`).
- [x] **وظیفه ۵.۵:** صفحهٔ تنظیمات (`ui/screens/SettingsScreen.kt`) و صفحهٔ تنظیمات ضدتحریم (`ui/screens/NetworkSettingsScreen.kt`).
- [ ] **وظیفه ۵.۶:** صفحهٔ راهنمای قوانین چک صیادی (`GuideScreen.kt`) **در این مخزن وجود ندارد** و هیچ مقصدی برایش ثبت نشده است؛ `AppScreen` هفت مقدار دارد و راهنما در آن‌ها نیست (`ui/navigation/AppScreen.kt:12-32`).

---

### فاز ۶: احراز هویت، همگام‌سازی ابری و امنیت (Auth, Cloud Sync & Security)
- [~] **وظیفه ۶.۱:** **درِ گوگل در کد ساخته شد؛ دو قدم در کنسول مانده.** `auth/GoogleSignInLauncher.kt` پنجرهٔ حساب اندروید را باز می‌کند و `SignedIn` فقط با نشانیِ تأییدشدهٔ گوگل **و** نشستِ پذیرفته‌شدهٔ فایربیس برمی‌گردد؛ نشانی خالی، نبودِ id-token، ردِ فایربیس و نتیجه‌ای که برنمی‌گشت همه `Failed`/`Cancelled`اند (`GoogleSignInLauncher.kt`، آزمون‌های `GoogleSignInOutcomeMappingTest`). صفحه هم دو قدمی شد: `LoginScreen` نشانیِ launcher را از `MainViewModel` می‌خواند و سپس `requestIdentity` را صدا می‌زند؛ دو نامی که این‌جا نوشته شده بود (`googleSignInIntent` و `finishGoogleSignIn`) در هیچ فایلِ این مخزن نیستند. **مانده (بیرون از کد):** SHA-1 گواهی debug روی اپِ `com.rialkhan.app.rkdev`، روشن‌کردنِ Authentication → Sign-in method → **Google**، و برای انتشارِ عمومی تأییدِ صفحهٔ اجازهٔ OAuth (دامنهٔ `drive.appdata` در گوگل «حساس» است). **درِ مهمان همچنان همهٔ امکانات را بی‌درنگ باز می‌کند.**
- [x] **وظیفه ۶.۴:** مسیر Drive از توکلِ پلتفرم به فایربیس عوض شد: `auth/GoogleDriveTokenSource.kt` دامنهٔ `drive.appdata` را در لحظهٔ مصرف می‌خواهد، کش نمی‌کند و هر دامنهٔ دیگری را پیش از ساختنِ درخواست رد می‌کند؛ اگر توکن نبود نتیجه `Skipped` با دلیلِ فارسی است (`CloudBackupEngine.push()` → `DriveBackupProtocol.noTokenOutcome()`). **محدودیتِ کلیدِ دستگاه هم برداشته شد:** نسخهٔ ابر با کلیدِ ۲۵۶ بیتیِ حساب بسته می‌شود که در همان `appDataFolder` (`rialkhan_key.rkk`) می‌ماند، پس گوشیِ دوم بدون رمز باز می‌کند؛ فایلِ محلی عمداً با `BackupDeviceKey` می‌ماند. قیمتش در صفحهٔ تنظیمات صریح نوشته شده: کسی که حسابِ Drive را در دست داشته باشد، کلید را هم دارد.
- [x] **وظیفه ۶.۲:** حالت مهمان با یک لمس (`LoginScreen.kt:185-221` `onGuestContinued`, `MainViewModel.kt` `continueAsGuest`) و بدون نوشتن هیچ نشستی.
- [x] **وظیفه ۶.۳:** خروج و قفل فوری: دیالوگ تأیید، پایین‌آمدن هر دو پرچم در یک commit، پاک‌شدن نشانی حساب، و ترکیبِ صفحه‌ای که تا انتخاب دوبارهٔ یکی از دو در فقط `LoginScreen` است (`MainActivity.kt:101-121, 172-180, 276-330`, `MainViewModel.kt:386-404`, `AccessStateManager.kt:111-134`).
- [x] **وظیفه ۶.۴:** مسیر Drive از توکلِ پلتفرم به فایربیس عوض شد: `auth/GoogleDriveTokenSource.kt` دامنهٔ `drive.appdata` را در لحظهٔ مصرف می‌خواهد، کش نمی‌کند و هر دامنهٔ دیگری را پیش از ساختنِ درخواست رد می‌کند؛ نبودِ توکن/نشست/اجازه به `SyncOutcome.Skipped` با دلیلِ فارسی می‌رسد (`CloudBackupEngine`). **محدودیتِ کلیدِ دستگاه هم برداشته شد:** نسخهٔ ابر با کلیدِ ۲۵۶ بیتیِ حساب مهر می‌شود که در همان `appDataFolder` (`rialkhan_key.rkk`) می‌ماند، پس گوشیِ دوم بدون رمز باز می‌کند؛ فایلِ محلی عمداً با `BackupDeviceKey` می‌ماند. قیمتش در صفحهٔ تنظیمات صریح نوشته شده: کسی که حسابِ Drive را در دست داشته باشد، کلید را هم دارد. بازیابی هم پیش از نوشتن، کپیِ `pre_restore_<epoch>.rkb` می‌سازد.

---

### فاز ۷: بینایی ماشین گوگل، بهینه‌سازی اسکن، صدا و واکنش‌گرایی تبلت (Gemini Vision, OCR & Responsive)
- [x] **وظیفه ۷.۱:** موتور بینایی ماشین رسید در `domain/vision/ReceiptVisionScanner.kt` (نام فایل `ReceiptOcrScanner.kt` در کد نیست): تصویر ۱۲۰۰ پیکسل، پرامپت تک‌مبلغی، پارس اعتبارسنج‌شونده بدون تصویر و بدون شبکه، و فال‌بک محلی برچسب‌دار (`:50-66, 172-199, 274-339, 120-128`).
- [x] **وظیفه ۷.۲:** تصمیم تک‌مبلغی و حذف کاندیداها از مسیر گوگل؛ رد شمارهٔ کارت، پیگیری، RRN/STAN، تاریخ، موجودی و شمارهٔ پایانه، و سقف `۱۰^۱۵` ریال (`:165-166, 181-190, 295-302`). **فقط موتور آفلاین** وقتی بین چند عدد مردد است فهرست را نشان می‌دهد و همان‌جا هم می‌گوید هیچ‌کدام قطعی نیست (`ScanScreen.kt:139, 1374-1375` `isListingLocalNumbers/CandidatesNoteFa`).
- [~] **وظیفه ۷.۳:** «استخراج دقیق متن کامل خام فارسی» **برای مسیر گوگل** کامل است: پرامپت خط‌به‌خط با نیم‌فاصله می‌خواهد، اگر `raw_text` خالی باشد خوانش موفق اعلام نمی‌شود، و متن با دکمهٔ کپی نمایش داده می‌شود (`ReceiptVisionScanner.kt:205, 394-398`; `ScanScreen.kt:593-663`). **برای مسیر آفلاین برقرار نیست:** recognizer خط لاتین است و سه محدودیت ثبت‌شده در همان کلاس چاپ می‌شود (`ReceiptOcrProcessor.kt:9, 28`; `ReceiptVisionScanner.kt:230-235` `LOCAL_ENGINE_LIMITATIONS_FA`).
- [x] **وظیفه ۷.۴:** سنتز زنگ و شیت صدا. زنگ: دو فرکانس **۸۰۰Hz و ۱۰۵۰Hz** با میرایی زنگوله‌ای و **هالهٔ اکو** از دو تأخیر `55ms/0.30` و `110ms/0.12`، نرمال‌شده به قلهٔ `۰٫۸۵`، و هرگز مانع خوانش نمی‌شود (`util/ChimePlayer.kt:24-25, 41-50, 57-100, 120-144` `LowHz/HighHz`). شیت: `ui/components/VoiceCustomizationSheet.kt` (نام فایل `VoiceCustomizationBottomSheet.kt` در کد نیست) با اسلایدرهای زیروبمی و سرعت، تست زنگ و نمونهٔ گفتاری (`:60-70`). صوت از حروف خوانده می‌شود نه رقم‌ها (`SpeechHelper.kt:226` `toEnglishDigits`).
- [x] **وظیفه ۷.۵:** واکنش‌گرایی: بدنه در `ContentMaxWidth = 760.dp` و وسط‌چین، نوار ناوبری در `BottomBarMaxWidth = 640.dp`، و توکن `MinTouchTarget = 48.dp` که در ۶۴ نقطه به کار رفته است (`MainActivity.kt:157-161, 199-201, 336-338`; `Dimens.kt:25`).
- [x] **وظیفه ۷.۶:** آزمون‌های واحد: **۶۶ کلاس** با **۸۲۱ متد آزمون** زیر `app/src/test/java/com/rialkhan/app/`. شمارش و نتیجه از خودِ گزارش Gradle (`app/build/test-results/testDebugUnitTest/*.xml`) در اجرای ۲۰۲۶-۱۰-۱۴ خوانده شد: `failures=0 errors=0 skipped=0`. برای بازتولید: `./gradlew :app:testDebugUnitTest` (بند ۵ `TEST_PLAN.md`). **ادعای «۳۳ تسک خودکار موفق» در هیچ لاگ ساختمانی وجود نداشت و از این سند حذف شد.**

---

### بدهی فنی / کار باز (Technical Debt & Open Work)
این موارد **انجام نشده‌اند**. تا بسته‌شدن، هرکدام باید باز بماند و در هیچ فهرست «تکمیل‌شده»ای نیاید.

1. **شناسهٔ OAuth client گوگل.** لازم: OAuth client از نوع **Android** در Google Cloud Console برای بستهٔ `com.rialkhan.app` با SHA-1 گواهی امضا، سپس `GOOGLE_ANDROID_CLIENT_ID=<the id>` در `.env` (و جای خالی‌اش در `.env.example`)، سه خط `implementation(libs.androidx.credentials / …play.services / libs.googleid)` در `app/build.gradle.kts`، `<meta-data com.google.android.gms.version>` در manifest، و پیادهٔ `requestIdentity` با Credential Manager + **اعتبارسنجی توکن**. منبع: `auth/GoogleIdentityLauncher.kt:51-55`؛ `gradle/libs.versions.toml:98-100` (در کاتالوگ‌اند، اعلام نشده‌اند).
2. **آیا مدل پین‌شده با یک کلید تازه صدا زده می‌شود؟** `gemini-2.5-flash` در `GeminiClient.kt:455` پین شده و هیچ شناسهٔ دومِ ساختگی ندارد. `GeminiClient.listAvailableModels` (`:483`) و `listModelsForGeneration` (`:488`) دقیقاً برای پاسخ این پرسش ساخته شده‌اند؛ پارس و غربال `generateContent` در `GeminiModelDiscoveryTest` پوشش داده شده‌اند، ولی **هیچ نتیجهٔ زنده‌ای در این مخزن ثبت نشده است**.
3. **گذرواژهٔ SOCKS5 پشتیبانی نمی‌شود.** `proxyAuthenticator` عمداً برای SOCKS تنظیم نمی‌شود (`AppNetworkManager.kt:buildClient`) و `proxyCredentialsUnsupported()` همان را خبر می‌دهد (`AppNetworkManager.kt:proxyCredentialsUnsupported`). راه‌حلِ واقعی (تونل SOCKS5 احرازشونده) نوشته نشده است.
4. **بخشِ لمسیِ رابط، روی گوشیِ واقعی سنجیده می‌شود؛ Robolectric نه.** ردیفِ JVM ۶۶ کلاس و ۸۲۱ متد است (از خودِ `app/build/test-results/testDebugUnitTest/*.xml`، شمارشِ ۱۴۰۵/۰۷/۲۲). ردیفِ دستگاهی ۹ فایل با ۱۶ نشانهٔ `@Test` از خودِ منبع است؛ آنچه ۱۴۰۵/۰۷/۱۵ روی SM-A155F با `am instrument` سبز شد ۱۰ متد از ۱۱ متدِ همان روز بود، و این ردیفِ امروز هرگز به‌عنوان مجموعه‌ی اجراشده شمرده نشده است
5. **باز‌مهر پشتیبان بین دو دستگاه روی گوشیِ دوم اثبات نشده است.** کلیدِ بازکردن عمداً در همان پوشۀ پنهانِ Drive نگه داشته می‌شود (`rialkhan_key.rkk`) تا گوشیِ دوم بی‌رمزِ جدا باز کند؛ رفت‌وبرگشتِ کامل — فرستادن، جایگزینیِ داده، و برگشتنِ عکسِ فیش سربه‌سر — روی یک گوشی با همان حساب اندازه گرفته شد (`md5` یکسان پیش و پس از بازیابی)، ولی **یک دورِ واقعی «گوشیِ دوم» هنوز انجام نشده است.**
6. **صفحهٔ راهنمای چک صیادی** وجود ندارد (وظیفه ۵.۶).
7. **`web grounding` در دستیار** وجود ندارد (وظیفه ۳.۴).
8. **شمارهٔ نسخه خواندنی شد:** `versionName = "2.1.0"` و `versionCode = 2` در `app/build.gradle.kts:37-38`، هم‌خط با عنوانِ اسناد. (بند ۸ِ پیشین `2.0.0` را نقل می‌کرد.)
