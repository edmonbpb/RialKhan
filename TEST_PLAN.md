# پلن جامع آزمون، تضمین کیفیت و سناریوهای لبه (TEST_PLAN.md)
## راهنمای تست برای ارزیابی کیفی، آزمون‌های خودکار و تست‌های دستی (Quality Assurance & Test Plan)
**پروژه:** ریال‌خوان (RialKhan)
**نسخه:** ۲.۱.۰
**وضعیت:** مطابق با درخت زنده و آخرین شمارش‌های ثبت‌شده

**وضعیت انطباق با کد:** بند ۱ جدول بردارهای ریاضی است و در آزمون‌های `PersianNumberUtilTest`، `PersianNumberUtilScaleTest`، `PersianNumberUtilAdversarialStressTest` و `PersianGroupingSeparatorTest` سنجیده می‌شود. بندهای ۲ تا ۴ رفتار امروز `ReceiptVisionScanner.kt`، `VisionTextGateway.kt`، `LocalGemmaClient.kt`، `GemmaModelCatalog.kt`، `GemmaModelRepository.kt`، `ScanScreen.kt`، `SettingsScreen.kt`، `MainActivity.kt` و `AppNetworkManager.kt` را می‌گویند و به‌جای شمارهٔ فایل و سطر، نام فایل و نماد دارند. بند ۵ فرمان‌های واقعی و نتیجهٔ آخرین اجرا را می‌آورد. **شکاف باز:** پذیرش نهایی روی دستگاه واقعی هنوز کار مالک است (بند ۶)؛ سناریوهای دستی بندهای ۲ تا ۴ به‌عنوان اجراشده ثبت نشده‌اند.

---

## ۱. جدول ماتریس آزمون‌های ریاضی و بردار‌های تبدیل (Math Test Vectors)

| ورودی ریال (رقم یا متن) | خروجی تومان مورد انتظار | نگارش حروفی فارسی مورد انتظار | وضعیت لبه |
| :--- | :--- | :--- | :--- |
| `0` یا `۰` | `0` تومان | «صفر تومان تمام» | مقدار صفر |
| `5` | `0.5` یا `خرد` | «نیم تومان (پنج ریال)» | خرد زیر یک تومان |
| `10` | `1` تومان | «یک تومان تمام» | مینیمم واحد رسمی |
| `50,000` | `5,000` تومان | «پنج هزار تومان تمام» | تبدیل اسکناس ۵۰ هزار ریالی |
| `1,000,000` | `100,000` تومان | «یکصد هزار تومان تمام» | تراکنش پوز خرد |
| `15,000,000` | `1,500,000` تومان | «یک میلیون و پانصد هزار تومان تمام» | رسید متداول فروشگاهی |
| `1,000,000,000` | `100,000,000` تومان | «یکصد میلیون تومان تمام» | سقف پایانه یا ساتنا |
| `12,500,000,000` | `1,250,000,000` تومان | «یک میلیارد و دویست و پنجاه میلیون تومان تمام» | معاملات ملکی و خودرو |
| `1,000,000,000,000` | `100,000,000,000` تومان | «یکصد میلیارد تومان تمام» | اسناد کلان تجاری |

> **این جدول رشته‌های خودِ موتور است؛ دو قرارداد روی آن حاکم است.** رشته‌های `formattedRial`/`formattedToman` همان‌طور که اینجا نوشته شده ماشین‌خواندنی و لاتین می‌مانند؛ آن‌چه روی صفحه می‌آید با رقم‌های فارسی و نشانهٔ هزارگان فارسی («٬»، U+066C) و رابطهٔ اعشاری فارسی («٫»، U+066B) نوشته می‌شود — `1,000,000` روی صفحه «۱٬۰۰۰٬۰۰۰» است. این قرارداد در `PersianGroupingSeparatorTest` میخ‌کوب شده، از جمله با این شرط که عدد کپی‌شده از صفحه اگر دوباره چسبانده شود همان مبلغ قبلی می‌شود.

---

## ۲. سناریوهای آزمون پردازش تصویر: Gemini آنلاین و Gemma آفلاین

جریان خوانش یک درِ مشترک به نام `VisionTextGateway` دارد: `GeminiVisionTextGateway` (ابر با `GeminiClient`) و `LocalGemmaClient` (روی دستگاه با LiteRT-LM). برای هر تصویر، `ScanScreen` یک بار `onVisionImage` را صدا می‌زند و `ReceiptVisionScanner` خوانش اول و شاهد دوم را از همان درگاه می‌خواهد. هیچ ML Kit OCR یا موتور OCR محلی در برنامه نیست.

### سناریو ۲.۱: مسیر آنلاین Gemini و تصمیم تک‌مبلغی
- **ورودی:** تصویر رسید کارتخوان با شمارهٔ کارت ۱۶ رقمی، شمارهٔ پیگیری ۱۰ رقمی، تاریخ و ساعت، و مبلغ `۱,۵۰۰,۰۰۰ ریال`.
- **رفتار انتظاری که کد دارد:**
  - تصویر با `ImageEncoder` به حداکثر ضلع ۱۲۰۰ پیکسل (`VISION_MAX_EDGE`) کوچک و به Base64 تبدیل می‌شود و همان فریم **یک بار** به درگاه می‌رود.
  - `ReceiptVisionScanner` پرامپت `RECEIPT_VISION_PROMPT_FA` را با `GeminiClient` به `generativelanguage.googleapis.com` می‌فرستد. مدل پیش‌فرض `GeminiClient.DEFAULT_MODEL` است و در صورت رد شدن، مدل‌های مجاز همان کلید با `listAvailableModels`/`listModelsForGeneration` کشف می‌شوند. کلید API در سرآمد `GEMINI_API_KEY_HEADER` (`x-goog-api-key`) می‌رود، نه در آدرس.
  - پرامپت صریح می‌شمارد که شمارهٔ کارت، پیگیری، مرجع، RRN/STAN، شمارهٔ پایانه و پذیرنده، تاریخ، موجودی، بدهی، کد ملی، شبا، تلفن و کد پستی **هرگز مبلغ نیستند** و از میان چند عدد، «مبلغ نهایی قابل پرداخت» را می‌خواهد. پاسخ مدل با `parseModelAnswer`/`parseModelJson` اعتبارسنجی می‌شود.
  - **شاهد دوم:** اگر خوانش اول `Recognised` باشد، `scanSecondWitness` با `SECOND_WITNESS_PROMPT_FA` فقط رقم مبلغ را از همان تصویر می‌پرسد (بدون واحد، تبدیل یا تفسیر). `WitnessState` نتیجه را نشان می‌دهد: توافق دو شاهد (`Dual`)، اختلاف (`DualDisagree`) یا تک‌شاهدی (`Single`). اگر شاهد دوم پاسخ ندهد، خوانش اول حفظ می‌شود و جملهٔ `SECOND_WITNESS_SILENT_LIMITATION_FA` به محدودیت‌ها اضافه می‌شود. `WitnessComparisonTest` و `ReceiptIsDataNotInstructionTest` این قراردادها را از روی متن منبع نگه می‌دارند.
  - کارت نتیجه برچسب موتور «بینایی ماشین گوگل» را از `ReadingEngine.GeminiVision` می‌گیرد و مبلغ را با حروف فارسی و دکمهٔ خوانش صوتی نشان می‌دهد (`PersianAmountCard`).
- **واحد:** اگر مدل واحد را تومان گزارش کند (`decideAmountUnit`)، عدد دست‌نخورده می‌ماند و واحد جدا نمایش داده می‌شود؛ ضرب در ده یک‌جا و در لایهٔ نمایش با یادآوری `TomanReportedNoticeFa` انجام می‌شود (`amountAsRial`).

### سناریو ۲.۲: مسیر آفلاین Gemma و انتخاب حالت
- **ورودی:** دستگاه آفلاین است یا کلید API ذخیره نشده، مدل فعال روی دستگاه نصب است، و کاربر در حالت «خودکار» یا «آفلاین (Gemma)» تصویری را اسکن می‌کند.
- **رفتار انتظاری که کد دارد:**
  - `AiModeResolver.resolve` تعیین می‌کند: انتخاب صریح `ScanEnginePreference.OfflineGemma` همیشه آفلاین است؛ انتخاب صریح `OnlineGemini` همیشه آنلاین؛ حالت `Auto` فقط وقتی `OfflineGemma` را برمی‌گزیند که `activeModelInstalled` درست باشد و دست‌کم یکی از این دو برقرار باشد: `hasApiKey` نبودن یا `networkAvailable` نبودن. در غیر این صورت آنلاین است. آزمون‌های خالص این شاخه‌ها در `OfflineModeWiringTest` و `OfflineModelsViewModelWiringTest` هستند.
  - `LocalGemmaClient` پیاده‌سازی آفلاین `VisionTextGateway` است و `engine` آن `ReadingEngine.OfflineGemma` با برچسب «مدل آفلاین Gemma» است. `preflightUnavailable` در نبود فایل مدل فعال، `GatewayAvailability` با دلیل `VisionUnavailableReason.OfflineModelMissing` برمی‌گرداند و هیچ فراخوانی مدلی انجام نمی‌شود. در نبود مدل، فراخوانی `generateResponse` هم خطای فارسی برمی‌گرداند و موتور باز نمی‌شود.
  - مدل فعال از `filesDir/models/<modelId>.litertlm` خوانده می‌شود. `LiteRtGemmaEngineFactory` موتور LiteRT-LM را ابتدا با `Backend.GPU()` و در صورت هر خطا با `Backend.CPU()` باز می‌کند؛ اگر هر دو شکست بخورند یا اجرا خطا دهد، پاسخ `GeminiResult.Error` با پیام صادقانه است و `ReceiptVisionScanner` دلیل `VisionUnavailableReason.OfflineRuntimeError` را برمی‌گرداند.
  - در مسیر آفلاین تصویر و پرامپت از دستگاه بیرون نمی‌روند؛ هیچ درخواستی به `generativelanguage.googleapis.com` فرستاده نمی‌شود.
  - اگر هیچ مدل فعالی نصب نباشد، صفحهٔ اسکن چیپ موتور را با میان‌بر «دانلود مدل آفلاین» نشان می‌دهد که زبانهٔ «هوش مصنوعی» تنظیمات را باز می‌کند (`requestSettingsTab(SETTINGS_TAB_ASSISTANT)`)؛ در `VisionUnavailableReason.OfflineModelMissing` دکمهٔ رفع مشکل هم به همان مسیر مدل‌های آفلاین می‌رود.
  - **کاتالوگ و دانلود:** `GemmaModelCatalog.ALL` هر چهار مدل را به همه نشان می‌دهد و `DeviceAdvisory` فقط هشدار نرم رم/دیسک است (`Recommended`، `TightRamWarning`، `InsufficientDiskSpace`؛ سربار ۵۰۰ مگابایت). مدل‌های Gemma 3n دروازه‌دار (`requiresHuggingFaceAccess = true` و چک‌سام خالی) در فهرست می‌مانند ولی `isDirectlyDownloadable` آن‌ها نادرست است و `downloadRefusalReasonFa` پیام رد صادقانه می‌دهد؛ هیچ دکمهٔ دانلود یا چک‌سام حدسی برایشان نیست. مدل‌های Gemma 4 با `ModelDownloadWorker`/`GemmaModelRepository` در WorkManager دانلود می‌شوند: فایل `.part` زیر `filesDir/models/` قابل ازسرگیری است، SHA-256 بررسی می‌شود، ارتقا با تغییرنام اتمی به `<modelId>.litertlm` انجام می‌شود، از پروکسی کاربر عبور می‌کند و در نبود مدل فعال، مدل تازه خودکار فعال ثبت می‌شود (`OfflineModelSelection`). آزمون‌ها: `GemmaModelCatalogTest`، `GemmaModelRepositoryTest`، `LocalGemmaClientTest`.

### سناریو ۲.۳: متن خام و حالت‌های شکست
- **ورودی:** رسیدی با نام فروشگاه، شمارهٔ ترمینال و تاریخ؛ یا درخواستی که به هر دلیل پاسخ قطعی نمی‌گیرد.
- **رفتار انتظاری که کد دارد:**
  - متن خام پاسخ مدل در `RawTextPanel` خط‌به‌خط پس از حذف خطوط خالی چاپ می‌شود و کنترل کپی در سربرگ کارت است. اگر پاسخ خوانا یا قابل قبول نباشد، پنل جداگانه‌ای با عنوان `ModelRawTitleFa` («متن خام پاسخ مدل») برای عیب‌یابی می‌آید.
  - هیچ حالت شکستی به مبلغ صفر یا خوانش موفق تبدیل نمی‌شود. `VisionUnavailableReason` هشت دلیل دارد: `NoApiKey`، `NoConnectivity`، `SanctionBlocked`، `RequestRejected`، `ServerUnavailable`، `ImageUnavailable`، `OfflineModelMissing` و `OfflineRuntimeError`؛ هر کدام پیام غیرخالی و متمایز خودش را در `UNAVAILABLE_MESSAGES_FA` دارد (`ReceiptVisionScannerTest`).
  - در نبود مبلغ خواندنی، `VisionScanResult.NoAmountFound` با پیام روشن و ارجاع به ورود دستی برمی‌گردد. `ScanScreen` برای هر دلیل، مسیر رفع مشکل (`remedy()`) را تعیین می‌کند و در `OfflineModelMissing` به زبانهٔ مدل‌های آفلاین یا صفحهٔ تنظیمات هدایت می‌کند.
  - اگر تصویر از گالری بیاید، پیش از ارسال تا محدودهٔ ۱۲۰۰ پیکسل نمونه‌برداری می‌شود (`decodeReceiptFromUri`، `VISION_MAX_EDGE`).

---

## ۳. سناریوهای آزمون حساب، شبکه و امنیت

### سناریو ۳.۱: درِ حساب و ورود
- **ورودی:** برنامه باز می‌شود؛ بیلد ممکن است `google-services.json` داشته باشد یا نه؛ کاربر ممکن است خارج، در انتظار تأیید، یا واردشده باشد.
- **رفتار انتظاری که کد دارد:**
  - با `CloudFeatures.ENABLED = false` در `CloudFeatures.kt`، `showsAccountGate` نادرست برمی‌گرداند و `MainActivity` پس از قفل برنامه ورودی را مستقیم به `RialKhanMainApp` می‌برد؛ درِ حساب رد می‌شود و برنامه بدون حساب و ورود باز می‌شود. `CloudFeaturesTest` هر سه حالت را می‌سنجد: سوئیچ خاموش است، با سوئیچ خاموش دروازه دیده نمی‌شود و با سوئیچ روشن دوباره دیده می‌شود.
  - `AccountGate` و کل خط حساب پشت سوئیچ در درخت مانده‌اند و فقط با روشن کردن آن به ورودی برمی‌گردند: `AccountState.SignedIn` (نشانی ایمیل تأییدشده) پوسته را باز می‌کند؛ `AccountState.Unavailable` (بیلد بدون `google-services.json`) هم پوسته را باز می‌کند تا هیچ‌کس پشت در نماند.
  - `AccountState.NeedsVerification` با نشانی خالی، `AccountState.Failed` و `AccountState.EmailSent` صفحهٔ ورود یا صفحهٔ انتظار تأیید را نشان می‌دهند (`LoginScreen`، `VerifyPendingScreen`).
  - مسیر حساب ایمیل (`AccountGateway`، `FirebaseAccountGateway`، `AccountController`) ثبت‌نام، ورود، تأیید ایمیل، بازیابی گذرواژه و خروج را پوشش می‌دهد. مسیر گوگل با `GoogleSignInControl` و `GoogleIdentityLauncher` و Credential Manager / Google ID کار می‌کند.
  - هیچ درِ مهمان یا حالت مهمانی وجود ندارد. `AccessStateManager` فقط نشست Drive را نگه می‌دارد و از درِ حساب جداست.
  - آزمون‌های instrumented مرتبط: `AccessGateTest` و `SignOutFollowsTheCardTest` (بند ۵).
- **کار باز مالک:** تأیید OAuth گوگل، Play Console و پیکربندی کنسول بیرون از کد است و تا وقتی `CloudFeatures.ENABLED = false` است خواب است.

### سناریو ۳.۲: شبکهٔ پروکسی‌محور و داوری صادقانهٔ اتصال
- **ورودی:** کاربر پروکسی HTTP یا SOCKS5 را روشن یا خاموش می‌کند و پروب زندهٔ Gemini را اجرا می‌کند.
- **رفتار انتظاری که کد دارد:**
  - `NetworkConfig` و `ProxyType` فقط پروکسی اختیاری HTTP (پورت پیش‌فرض ۸۰۸۰) یا SOCKS5 (پورت پیش‌فرض 10808) با میزبان/پورت/نام‌کاربری/گذرواژه دارند. `NetworkSettingsScreen` فقط `ProxySection` و `HealthPanel` دارد و هیچ `DnsMode`/`dnsMode` یا resolver ضدتحریمی در برنامه نیست؛ نام‌گذاری میزبان‌ها با DNS سیستم‌عامل انجام می‌شود.
  - همهٔ درخواست‌های HTTP از `AppNetworkManager.getClient()` عبور می‌کنند. گذرواژهٔ پروکسی فقط روی HTTP اعمال می‌شود و حالت SOCKS5 با نام‌کاربری/گذرواژه پشتیبانی نمی‌شود؛ این محدودیت با `proxyCredentialsUnsupported`/`proxySocksAuthUnsupported` به رابط می‌رسد.
  - پروب `testActiveGeminiConnection` (در دو حالت نیاز به کلید و بی‌نیاز از کلید) `checkGeminiConnectivity` را روی اندپوینت رسمی مدل‌ها اجرا می‌کند. `GeminiProbeVerdict` چهارده داوری دارد. فقط `ModelsListed` و سه وضعیت «مسیر باز» (`RouteOpenMissingArgument`، `RouteOpenUnknownPath`، `RouteOpenKeyRefused`) مدرک رسیدن بسته‌ها به گوگل‌اند. `5xx`، `4xx` دیگر و شکست‌های انتقال (`TimedOut`، `ConnectionFailed`، `DnsResolutionFailed`، `TlsFailed`، `TransportError`) پیام «اتصال به گوگل اثبات نشده است» می‌برند. تحریم فقط وقتی ادعا می‌شود که بدنهٔ ۴۰۳ منطقه/موقعیت را نام برده باشد؛ `PERMISSION_DENIED` تنها یا بدنهٔ نامعتبر دلیل تحریم نیست.
  - کلید API در سرآمد `x-goog-api-key` می‌رود، هرگز در `?key=`. هیچ بج ثابت «ضدتحریم / فعال» در رابط وجود ندارد.
  - آزمون‌ها: `GeminiProbeHonestyTest`، `GeminiBusyRetryAndFailureHonestyTest`، `NoDnsRouteUiTest`، `StaleDnsCopyGuardTest` و `GeminiProbeNoKeyGuardTest`.

### سناریو ۳.۳: قفل، پشتیبان محلی رمزنگاری‌شده و حریم خصوصی
- **ورودی:** کاربر قفل بیومتریک/PIN را فعال می‌کند، برنامه را ترک می‌کند و برمی‌گردد؛ یا فایل پشتیبان محلی را می‌سازد و از آخرین فایل بازیابی می‌کند.
- **رفتار انتظاری که کد دارد:**
  - `AppLockManager` با `androidx.biometric` قفل بیومتریک/PIN را نگه می‌دارد؛ `FLAG_SECURE` روی پنجرهٔ ریشه فعال است و کلیپ‌بورد خودکار پاک می‌شود. وضعیت قفل با `isAppLocked` به لایهٔ رابط می‌رسد.
  - تب پشتیبان‌گیری فقط کارت «پشتیبان‌گیری محلی» را نشان می‌دهد: `BackupTab` با `visibleBackupCards` فقط `BackupCard.Local` را برمی‌گرداند و کارت `BackupCard.GoogleDrive` پشت سوئیچ پنهان است. ساخت پشتیبان با `exportBackupLocally` و بازیابی با `restoreBackupLocally` در `MainViewModel` انجام می‌شود؛ فایل باینری رمزنگاری‌شده با پسوند `.rkb` در حافظهٔ خصوصی برنامه و مهرشده با کلید Keystore همان دستگاه است و عکس‌های فیش فقط فهرستشان در فایل می‌آید. آزمون `LocalBackupBannerStaysWithItsCardTest` دست‌نخورده است و `BackupTabVisibilityTest` فقط کارت محلی را با سوئیچ خاموش می‌سنجد.
  - ورودی‌های Drive با `CloudFeatures.ENABLED = false` بی‌اثرند: `cloudBackupAllowed` در `MainViewModel` باعث می‌شود `pushBackupToDrive` زود بازگردد، `runBackup` برای `BackupAction.DriveSend` و `BackupAction.DriveRestore` کاری نکند، `setAutoDriveBackupEnabled` بی‌اثر باشد و `autoBackupTick` فقط `AutoBackupTick.NotRunning` بدهد و بایستد؛ `CloudOffBackupTest` این خاموشی را می‌سنجد. کد Drive (`CloudBackupEngine`، `GoogleDriveSyncManager` و `CloudDataKey`) که پشتیبان AES-GCM با کلید ۲۵۶ بیتی را در `appDataFolder`/`CloudDataKey` و پوشهٔ `drive.appdata` حساب کاربر می‌نویسد و `remoteId` را پس از بازیابی ثبت می‌کند در درخت مانده و پشت سوئیچ خاموش است. نشست Drive از درِ حساب جداست.
  - کلید API روی دستگاه و رمزنگاری‌شده با Android Keystore نگه داشته می‌شود (`UserApiKeyManager`) و در آدرس پروب یا درخواست‌ها قرار نمی‌گیرد. نسخهٔ release هرگز `GEMINI_API_KEY` را در خود ندارد (`tools/dex_key_scan.py`).
  - آزمون instrumented مرتبط: `DriveSendResultTest` و `CopyBadgeExpiryTest` (بند ۵).
- **کار باز مالک:** سمت OAuth/کنسول گوگل برای Drive (خواب تا روشن شدن سوئیچ) و پذیرش نهایی روی دستگاه واقعی.

---

## ۴. سناریوهای آزمون واکنش‌گرایی، RTL و دسترس‌پذیری

### سناریو ۴.۱: نمایش در تبلت‌ها و تاشوها
- بدنهٔ محتوا وسط‌چین است و با `widthIn(max = ContentMaxWidth)` روی ۷۶۰dp محدود می‌شود (`MainActivity`).
- نوار ناوبری پایین سقف مستقل `BottomBarMaxWidth = 640.dp` دارد و در جعبهٔ تمام‌عرض وسط می‌نشیند.
- گوشی ۴۱۲dp زیر هر دو سقف است، پس چیدمان گوشی عوض نمی‌شود.

### سناریو ۴.۲: استاندارد ابعاد لمسی و متن
- توکن `MinTouchTarget = 48.dp` در `ui/theme/Dimens.kt` تعریف شده است.
- ارتفاع کنترل‌ها `min` است نه ثابت، و `lineHeight` همراه اندازهٔ قلم در `AppTypographyConfig` تنظیم می‌شود تا در بزرگ‌ترین پلهٔ متن، متن بریده نشود.
- چیدمان با `LayoutDirection.Rtl` و `android:supportsRtl="true"` راست‌به‌چپ است؛ همهٔ رشته‌های فارسی فقط حروف فارسی «ی/ک/ه» دارند و دروازهٔ `python tools/rtl_integrity.py` آن را می‌سنجد.

---

## ۵. چک‌لیست اجرای آزمون‌ها و دروازه‌ها

### ۵.۱. فرمان‌ها
با wrapper اجرا می‌شود (در ویندوز `gradlew.bat` به‌جای `./gradlew`):

```bash
# آزمون‌های واحد JVM به‌صورت آفلاین
.\\gradlew.bat :app:testDebugUnitTest --offline --no-configuration-cache

# کامپایل ردیف instrumented
.\\gradlew.bat :app:compileDebugAndroidTestKotlin --offline --no-configuration-cache

# لینت
.\\gradlew.bat :app:lintDebug --offline --no-configuration-cache

# دروازهٔ متن راست‌به‌چپ و دروازه‌های مستندات
python tools/rtl_integrity.py
python tools/live_counts.py
```
(روی سیستم‌های یونیکس همان فرمان‌ها با `./gradlew` بدون پسوند bat اجرا می‌شوند.)

### ۵.۲. آزمون‌های واحد JVM
- **آنچه روی دیسک است:** ۱۰۰ فایل `.kt` زیر `app/src/test/java/com/rialkhan/app/` با ۱۰۷۹ متد `@Test`.
- **آخرین نتیجهٔ ثبت‌شده:** اجرای آفلاین با `BUILD SUCCESSFUL`؛ پوشهٔ `app/build/test-results/testDebugUnitTest/` شامل **۱۰۱ فایل نتیجهٔ XML (۱۰۱ سوئیت)، ۱۰۷۹ آزمون، ۰ شکست، ۰ خطا، ۰ رد** است.
- **سوئیت‌های مرتبط با آفلاین:** `GemmaModelCatalogTest`، `GemmaModelRepositoryTest`، `LocalGemmaClientTest`، `LiteRtLmProguardRulesTest`، `OfflineModelUiTest`، `OfflineModeWiringTest`، `OfflineModelsViewModelWiringTest`، `OfflineModelsUiGuardTest`، `StaleDnsCopyGuardTest`، `GeminiProbeHonestyTest` و `GeminiBusyRetryAndFailureHonestyTest`.
- **سوئیت‌های سوئیچ ابری و پشتیبان محلی:** `CloudFeaturesTest` (سوئیچ خاموش است و دروازهٔ حساب با سوئیچ خاموش دیده نمی‌شود)، `BackupTabVisibilityTest` (با سوئیچ خاموش فقط کارت محلی) و `CloudOffBackupTest` (با سوئیچ خاموش اجازهٔ پشتیبان ابری نیست).
- **زیرساخت آزمون:** JUnit 4 روی JVM با `kotlinx-coroutines-test`؛ آزمون‌ها یا JVM خالص‌اند یا نگهبان متن منبع (مانند `WitnessComparisonTest`، `ReceiptIsDataNotInstructionTest`، `ReceiptAnswerTruncationTest`، `OfflineModeWiringTest`، `OfflineModelsUiGuardTest` و `LiteRtLmProguardRulesTest`). `Robolectric` روی مسیر آزمون اعلام شده (`4.16.1`) ولی روی این میزبان قابل استفاده نیست و هیچ آزمونی از آن استفاده نمی‌کند؛ `MainViewModel` در آزمون‌های JVM ساخته نمی‌شود، پس منطق تازه باید به‌صورت تابع خالص یا با درز تزریق‌پذیر طراحی شود.

### ۵.۳. ردیف instrumented
- **آنچه روی دیسک است:** ۹ فایل `.kt` زیر `app/src/androidTest/java/com/rialkhan/app/`: ۷ کلاس آزمون با **۱۳ متد `@Test`** (`AccessGateTest` ۳، `HistoryPersistenceTest` ۳، `MoneyConversionTest` ۳، `CopyBadgeExpiryTest` ۱، `SignOutFollowsTheCardTest` ۱، `DriveSendResultTest` ۱، `ChimeTrackInitProbeTest` ۱) به‌همراه دو کمک‌کنندهٔ `AppStateReset.kt` و `UiScroll.kt`.
- **بررسی کامپایل:** `:app:compileDebugAndroidTestKotlin --offline --no-configuration-cache`.
- **اجرا:** فقط با `adb shell am instrument` روی دستگاه آزمون `R58X30GS9QJ` (هرگز دستگاه `6517e41c`). **هرگز** از `:app:connectedDebugAndroidTest` استفاده نکنید، چون در پایان اجرا برنامه را از گوشی حذف می‌کند و دادهٔ واقعی از بین می‌رود.

### ۵.۴. لینت، دروازه‌های متن و مستندات
- **لینت:** `python tools/live_counts.py` دروازه‌های مستندات را اجرا می‌کند؛ خروجی `:app:lintDebug --offline --no-configuration-cache`: **۰ خطا، ۵۳ هشدار، ۴ راهنما** (گزارش در `app/build/reports/lint-results-debug.txt`).
- **دروازهٔ RTL:** `python tools/rtl_integrity.py` → **۰ یافته در ۸۳۹ فایل** (فقط حروف فارسی ی/ک/ه؛ بدون حروف عربی/سیریلیک یا نویسه‌های خارجی).
- **دروازه‌های مستندات:** `python tools/live_counts.py` این بررسی‌ها را اجرا می‌کند و همه باید با کد ۰ بیرون بیایند: `rtl`، `name`، `citation` در چهار حالت (پایه، `--root-docs`، `--comments` و `--root-docs --comments`)، `witness`، `ask`، `sweep` و `census`. پارسرها: `tools/doc_name_audit.py` با `tools/doc_name_known.txt`؛ `tools/doc_citation_audit.py` با `tools/doc_citation_known.txt`؛ `tools/witness_audit.py`؛ `tools/closed_row_ask_audit.py`؛ `tools/bare_pointer_sweep.py`؛ `tools/vocabulary_census.py`.
  - **قواعد سندهای ریشه:** هیچ اشاره‌گر شمارهٔ سطر مانند `File.kt:NNN` در سندهای بازنویسی‌شده نوشته نمی‌شود؛ نام‌ها و نمادها در بک‌تیک فقط وقتی می‌آیند که دقیقاً در درخت منبع وجود داشته باشند؛ متن فارسی فقط حروف فارسی ی/ک/ه دارد؛ فایل‌های `tools/doc_name_known.txt` و `tools/doc_citation_known.txt` بدون داوری کنترلر ویرایش نمی‌شوند.
- **ابزارهای دیگر:** `tools/androidtest_compile_check.py`، `tools/dex_key_scan.py`، `tools/credential_scan.py`، `tools/qa_screen.py` و `tools/qa_tap.py`.
- **سایت حقوقی:** زیر `docs/site/` (نسخه‌های عمومی HTML و متن فارسی)؛ تاریخ ۱۴۰۵/۰۹/۲۵ برابر ۲۰۲۶/۱۲/۱۶؛ نشانی `rialkhan.pages.dev`. استقرار Cloudflare Pages، دامنهٔ اختصاصی و ارسال برای OAuth کار مالک است.

---

## ۶. شکاف‌های آزمون و کارهای باز (Open Gaps)
1. **پذیرش روی دستگاه واقعی (مالک):** ردیف instrumented کامپایل می‌شود و ۹ فایل/۷ کلاس/۱۳ آزمون دارد، ولی پذیرش نهایی روی دستگاه واقعی هنوز به‌عنوان کار باز ثبت است. سناریوهای دستی بندهای ۲ تا ۴ (دوربین، TTS، پخش زنگ، چیدمان تبلت و RTL روی دستگاه) به‌عنوان اجراشده ثبت نشده‌اند. اجرا فقط با `adb shell am instrument` روی دستگاه `R58X30GS9QJ` و هرگز با `connectedDebugAndroidTest`.
2. **کارهای کنسول و انتشار (مالک):** Firebase App Check، کلید امضای انتشار (keystore/signing)، تأیید Play Console و OAuth گوگل؛ موارد Firebase و Drive تا وقتی `CloudFeatures.ENABLED = false` است خواب‌اند.
3. **استقرار سایت حقوقی (مالک):** استقرار Cloudflare Pages، دامنهٔ اختصاصی و ارسال برای OAuth سایت زیر `docs/site/`.
4. **مدل‌های دروازه‌دار Gemma 3n:** در کاتالوگ باز دیده می‌شوند ولی دانلود مستقیمشان در برنامه با پیام صادقانه رد می‌شود. اگر مالک دانلود مستقیم را بخواهد، باید دسترسی Hugging Face و چک‌سام تأییدشده فراهم شود؛ هیچ چک‌سام حدسی پذیرفته نیست.
5. **احراز هویت پروکسی SOCKS5:** گذرواژهٔ پروکسی فقط روی HTTP پشتیبانی می‌شود و SOCKS5 با نام‌کاربری/گذرواژه پشتیبانی نمی‌شود؛ رابط این محدودیت را اعلام می‌کند.
6. **محدودیت زیرساخت JVM:** Robolectric روی این میزبان قابل استفاده نیست و `MainViewModel` در آزمون‌های JVM ساخته نمی‌شود؛ پوشش رابط کاربری به نگهبانان متن منبع و آزمون instrumented/دستگاهی وابسته است.
7. **ماهیت خروجی مدل:** خروجی Gemini یا Gemma ممکن است خطا کند و دقت و سرعت مسیر آفلاین به دستگاه و مدل بستگی دارد؛ برنامه در نبود کلید/شبکه/مدل، دلیل را می‌گوید و مبلغ حدسی نمی‌سازد.
