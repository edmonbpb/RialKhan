# سند جامع الزامات محصول (PRD: Product Requirements Document)
## نام پروژه: ریال‌خوان (RialKhan) — دستیار هوشمند تبدیل ریال به تومان و مدیریت مالی
**نسخه سند:** ۲.۱.۰
**وضعیت:** مصوب؛ شرح آنچه در درخت زندهٔ `com.rialkhan.app` اجرا می‌شود

**وضعیت انطباق با کد:** بندهای ۱ تا ۵ از روی درخت زندهٔ `app/src/main/java/com/rialkhan/app/` و پیکربندی بیلد نوشته شده‌اند و به‌جای شمارهٔ فایل و سطر، نام فایل و نماد را می‌آورند. مسیرهای تأییدشده: هستهٔ ریاضی و حروفی (`PersianNumberUtil`)، خوانش رسید آنلاین و آفلاین (`VisionTextGateway`، `ReceiptVisionScanner`، `GeminiClient`، `LocalGemmaClient`)، کاتالوگ و دانلود مدل‌های Gemma (`GemmaModelCatalog`، `GemmaModelRepository`، `ModelDownloadWorker`)، درِ حساب و قفل (`AccountGate`، `AccountController`، `AppLockManager`؛ `AccountGate` با `CloudFeatures.ENABLED = false` پشت سوئیچ است)، شبکهٔ پروکسی‌محور (`AppNetworkManager`)، پشتیبان محلی `.rkb` و کد پشتیبان Drive که پشت همان سوئیچ مانده (`CloudBackupEngine`، `GoogleDriveSyncManager`، `CloudDataKey`)، تاریخچه (`HistoryScreen`، `HistoryRepository`)، و پوسته و تایپوگرافی. **کارهای بازِ مالک** در بند ۶ آمده است.

---

## ۱. خلاصه‌ی اجرایی (Executive Summary)
دوگانگی واحد پول رسمی (**ریال**) و واحد روزمرهٔ مردم (**تومان**) باعث خطا در خواندن صفرهای رسیدهای کارتخوان، خودپرداز و فاکتور می‌شود. **«ریال‌خوان»** یک اپلیکیشن بومی اندروید با Kotlin و Jetpack Compose است که با گرفتن تصویر رسید یا وارد کردن دستی مبلغ، **یک مبلغ قطعی** را اعلام می‌کند و معادل تومان آن را با حروف فارسی می‌گوید.

خوانش رسید دو مسیر دارد: **آنلاین** با Google Gemini و کلید API خودِ کاربر (`GeminiClient`)، یا **آفلاین روی گوشی** با مدل‌های بینایی Gemma در قالب `.litertlm` که با LiteRT-LM اجرا می‌شوند (`LocalGemmaClient`). هر دو مسیر پشت `VisionTextGateway` قرار دارند و برچسب موتور خوانش (`ReadingEngine`) همراه پاسخ می‌آید. حالت هوش مصنوعی در تنظیمات انتخاب می‌شود: «خودکار»، «آنلاین (Gemini)» یا «آفلاین (Gemma)». رابط راست‌به‌چپ و واکنش‌گرا است و روی گوشی، تاشو و تبلت کار می‌کند. هیچ موتور ML Kit OCR، کارت پیش‌فاکتور/تخفیف/مالیات، یا سامانهٔ DNS ضدتحریم در برنامه وجود ندارد.

---

## ۲. اهداف محصول و شاخص‌های کلیدی عملکرد (OKRs & KPIs)
1. **دقت تبدیل مالی روی حساب و حروف:** جداسازی سه‌رقمی، تبدیل ریال به تومان و نگارش حروفی تا کوینتیلیون با `PersianNumberUtil` انجام می‌شود و آزمون‌های خالص JVM آن (`PersianNumberUtilTest`، `PersianNumberUtilScaleTest`، `PersianNumberUtilAdversarialStressTest`، `PersianGroupingSeparatorTest`) پوشش می‌دهند. دامنهٔ این شاخص **حساب است، نه خوانش تصویر**.
2. **تشخیص تک‌مبلغی تراکنش:** پرامپت `RECEIPT_VISION_PROMPT_FA` از مدل یک «مبلغ نهایی قابل پرداخت» می‌خواهد و شمارهٔ کارت، پیگیری، مرجع، RRN/STAN، پایانه، پذیرنده، تاریخ، موجودی، کد ملی، شبا، تلفن و کد پستی را صریحاً از مبلغ جدا می‌کند. پاسخ مدل با `parseModelAnswer`/`parseModelJson` اعتبارسنجی می‌شود و `parseSecondWitnessAmount` خوانش دوم را تأیید یا رد می‌کند.
3. **نمایش و کپی متن خام رسید:** متن خام پاسخ مدل خط‌به‌خط با دکمهٔ کپی نمایش می‌یابد (`RawTextPanel`). اگر پاسخ قالب قابل قبول نداشته باشد، متن خام پاسخ مدل برای عیب‌یابی جداگانه نشان داده می‌شود (`ModelRawTitleFa`). هیچ ادعای بی‌قید «دقت کامل» برای خوانش مدل (آنلاین یا آفلاین) مطرح نیست؛ خروجی مدل ممکن است خطا کند و دقت و سرعت مسیر آفلاین به دستگاه و مدل بستگی دارد.
4. **تاب‌آوری آنلاین/آفلاین با گزارش صادقانه:** `ScanEnginePreference` (خودکار / آنلاین / آفلاین) و `AiModeResolver` مسیر هر درخواست را تعیین می‌کنند. حالت خودکار فقط وقتی مدل فعال نصب است و کلید یا شبکه نیست، آفلاین را برمی‌گزیند؛ انتخاب صریح کاربر رعایت می‌شود. نبود کلید، نبود شبکه، تحریم، رد درخواست، خطای سرور، نبود تصویر، نبود مدل آفلاین و خطای اجرای مدل هر کدام دلیل مستقل و پیام فارسی خودشان را در `VisionUnavailableReason` و `UNAVAILABLE_MESSAGES_FA` دارند. هیچ مبلغ ساختگی تولید نمی‌شود.
5. **کاتالوگ باز و دانلود صادقانهٔ مدل‌های آفلاین:** `GemmaModelCatalog.ALL` چهار مدل بینایی `.litertlm` دارد و همه به همهٔ کاربران نمایش داده می‌شوند؛ رم دستگاه فقط هشدار نرم می‌سازد (`DeviceAdvisory`). دانلود درون‌برنامه‌ای با WorkManager، ازسرگیری‌پذیر، با تأیید SHA-256 و تغییرنام اتمی انجام می‌شود و مدل‌های دروازه‌دار Gemma 3n با پیام صادقانه از دانلود مستقیم رد می‌شوند.
6. **شبکهٔ شفاف و پروکسی‌محور:** تنظیمات شبکه فقط پروکسی اختیاری HTTP یا SOCKS5 (به‌ترتیب پورت پیش‌فرض ۸۰۸۰ و ۱۰۸۰۸، با میزبان/پورت/نام‌کاربری/گذرواژه در `NetworkConfig`) دارد؛ نام‌گذاری میزبان‌ها با DNS سیستم‌عامل است و هیچ resolver داخلی یا حالت DNS وجود ندارد. پروب زندهٔ Gemini (`testActiveGeminiConnection`، `checkGeminiConnectivity`، `GeminiProbeVerdict`) تنها وقتی «رسیدن به گوگل» را سبز می‌کند که شاهد واقعی پاسخ گوگل باشد؛ هیچ بج ثابت «ضدتحریم / فعال» در رابط نیست.
7. **امنیت، حساب و حریم خصوصی:** امروز برنامه بدون حساب و ورود باز می‌شود؛ `CloudFeatures.ENABLED = false` در `CloudFeatures.kt` باعث می‌شود `showsAccountGate` دروازه را رد کند و `MainActivity` مستقیم به `RialKhanMainApp` برود. کد درِ ورود `AccountGate` و حساب ایمیل و گوگل (`AccountController`، Credential Manager) در درخت مانده و پشت سوئیچ خاموش است؛ حالت مهمان وجود ندارد و بیلد بدون `google-services.json` (`AccountState.Unavailable`) هم پوسته را باز می‌کند. کلید API روی دستگاه رمزنگاری‌شده نگه داشته می‌شود (`UserApiKeyManager`)، پشتیبان محلی با کلید Keystore همان دستگاه مهر می‌شود و کد پشتیبان Drive (`CloudBackupEngine`، `CloudDataKey`) با AES-GCM در درخت مانده است، و قفل برنامه با بیومتریک/PIN (`AppLockManager`) همراه `FLAG_SECURE` و پاک‌شدن خودکار کلیپ‌بورد فعال است.
8. **طراحی واکنش‌گرا و ارگونومیک:** بدنه با `widthIn(max = ContentMaxWidth)` روی ۷۶۰dp و نوار ناوبری پایین با `BottomBarMaxWidth` روی ۶۴۰dp محدود و وسط‌چین می‌شود (`MainActivity`). هدف لمسی `MinTouchTarget = 48.dp` در `Dimens.kt` تعریف شده و چیدمان با `LayoutDirection.Rtl` راست‌به‌چپ است.

---

## ۳. پرسونای کاربران (Target Personas)
* **پرسونا ۱ (اصناف و بازاریان):** بررسی سریع مبلغ رسیدهای تراکنش پوز مشتریان برای جلوگیری از خطای کم/زیاد کشیدن یک صفر.
* **پرسونا ۲ (عموم شهروندان و سالمندان):** خواندن راحت صفرهای شلوغ رسیدهای بانکی و چک‌ها با خوانش صوتی، زنگ تأیید و قلم درشت.
* **پرسونا ۳ (حسابداران و مدیران مالی):** تبدیل و ثبت مبلغ، یادداشت‌گذاری، جست‌وجو و خروجی گرفتن از تاریخچه، مطالعهٔ متن خام رسید، استفاده از دستیار مالی، و پشتیبان رمزنگاری‌شدهٔ محلی روی گوشی خودشان. کارت پیش‌فاکتور یا محاسبهٔ تخفیف/مالیات در برنامه نیست.

---

## ۴. ویژگی‌های کلیدی محصول (Feature Specifications)

### ۴.۱. خوانش رسید: بینایی Gemini آنلاین و Gemma آفلاین
- **ورودی تصویر:** `ReceiptCameraPreview` (CameraX) یا انتخاب از گالری؛ تصویر با `ImageEncoder` به حداکثر ضلع ۱۲۰۰ پیکسل (`VISION_MAX_EDGE`) کوچک و به Base64 تبدیل می‌شود. `ScanScreen` برای هر تصویر یک بار `onVisionImage` را صدا می‌زند.
- **درِ مشترک مدل:** `VisionTextGateway` قرارداد مشترک است. `GeminiVisionTextGateway` با `GeminiClient` به مسیر ابری می‌رود (مدل پیش‌فرض `GeminiClient.DEFAULT_MODEL` و کشف مدل‌های مجاز کلید با `listAvailableModels`/`listModelsForGeneration`). کلید API در سرآمد `GEMINI_API_KEY_HEADER` (`x-goog-api-key`) فرستاده می‌شود، نه در آدرس.
- **مسیر آفلاین:** `LocalGemmaClient` پیاده‌سازی آفلاین `VisionTextGateway` است (`engine` برابر `ReadingEngine.OfflineGemma`). مدل فعال را از `filesDir/models/<modelId>.litertlm` می‌گیرد؛ اگر مدلی نصب نباشد پیش از هر فراخوانی `VisionUnavailableReason.OfflineModelMissing` برمی‌گرداند. `LiteRtGemmaEngineFactory` موتور LiteRT-LM را اول با `Backend.GPU()` و در صورت خطا با `Backend.CPU()` باز می‌کند. تصویر و پرامپت در این مسیر از دستگاه بیرون نمی‌روند.
- **شاهد دوم و اعتبارسنجی:** پس از خوانش اول، `scanSecondWitness` با `SECOND_WITNESS_PROMPT_FA` فقط رقم مبلغ را از همان تصویر می‌پرسد (بدون واحد و تبدیل). `WitnessVerdict` و `WitnessState` توافق (`Dual`)، اختلاف (`DualDisagree`) یا تک‌شاهدی (`Single`) را نشان می‌دهند؛ اگر شاهد دوم پاسخ ندهد، خوانش اول حفظ می‌شود و محدودیت `SECOND_WITNESS_SILENT_LIMITATION_FA` به پاسخ افزوده می‌شود. `ReceiptIsDataNotInstructionTest` و `WitnessComparisonTest` این قراردادها را نگه می‌دارند.
- **واحد پول:** اگر رسید مبلغ را به تومان نوشته باشد، عدد دست‌نخورده می‌ماند و واحد جدا گزارش می‌شود (`decideAmountUnit`، `amountAsRial`، `TomanReportedNoticeFa`). واحد نامشخص با `UNKNOWN_UNIT_FA` و پرسش از کاربر مدیریت می‌شود.
- **نتیجه‌ها و برچسب موتور:** `VisionScanResult` سه حالت `Recognised`، `VisionUnavailable` و `NoAmountFound` دارد. `ReadingEngine` برای `GeminiVision` برچسب «بینایی ماشین گوگل» و برای `OfflineGemma` برچسب «مدل آفلاین Gemma» دارد. `ScanScreen` چیپ موتور فعال را نشان می‌دهد و اگر حالت آفلاین مدل فعال نداشته باشد، میان‌بر «دانلود مدل آفلاین» را به زبانهٔ هوش مصنوعی تنظیمات می‌برد. در `VisionUnavailableReason.OfflineModelMissing` دکمهٔ رفع مشکل به همان مسیر مدل‌های آفلاین می‌رود و در `OfflineRuntimeError` دکمهٔ تغییر مسیر نیست.

### ۴.۲. کاتالوگ و دانلود مدل‌های آفلاین Gemma
- **قالب و خانواده:** فقط مدل‌های بینایی Gemma در قالب `.litertlm` و با کتابخانهٔ LiteRT-LM (`litertlm-android:0.20.1`).
- **کاتالوگ باز (`GemmaModelCatalog.ALL`):** چهار مدل با ترتیب پایدار:

| مدل | شناسه و فایل | حجم | رم پیشنهادی | دانلود مستقیم |
| :--- | :--- | :--- | :--- | :--- |
| Gemma 4 E2B | `gemma-4-e2b` / `gemma-4-E2B-it.litertlm` | ۲٬۴۸۱٬۸۳۱٬۹۳۶ بایت (حدود ۲٫۴۸ گیگابایت) | ۴ گیگابایت | بله؛ از `litert-community/gemma-4-E2B-it-litert-lm`، با چک‌سام SHA-256 ثبت‌شده |
| Gemma 4 E4B | `gemma-4-e4b` / `gemma-4-E4B-it.litertlm` | ۳٬۴۸۶٬۰۴۰٬۰۶۴ بایت (حدود ۳٫۴۹ گیگابایت) | ۶ گیگابایت | بله؛ از `litert-community/gemma-4-E4B-it-litert-lm`، با چک‌سام SHA-256 ثبت‌شده |
| Gemma 3n E2B | `gemma-3n-e2b` / `gemma-3n-E2B-it-int4.litertlm` | ۳٬۶۵۵٬۸۲۷٬۴۵۶ بایت | ۴ گیگابایت | نه؛ دروازه‌دار Hugging Face (`requiresHuggingFaceAccess = true`، چک‌سام خالی) |
| Gemma 3n E4B | `gemma-3n-e4b` / `gemma-3n-E4B-it-int4.litertlm` | ۴٬۹۱۹٬۵۴۱٬۷۶۰ بایت | ۶ گیگابایت | نه؛ دروازه‌دار Hugging Face (`requiresHuggingFaceAccess = true`، چک‌سام خالی) |

  - همهٔ چهار مدل همیشه به همهٔ کاربران نمایش داده می‌شوند؛ هیچ مدلی بر اساس رم دستگاه پنهان، غیرفعال یا قفل نمی‌شود.
  - `DeviceCapabilityRules.assessModelFit` فقط یک هشدار نرم برمی‌گرداند: `Recommended` (مناسب)، `TightRamWarning` (رم کم؛ ممکن است کند اجرا شود) یا `InsufficientDiskSpace` (فضای آزاد کمتر از حجم مدل به‌علاوهٔ `STORAGE_HEADROOM_BYTES` برابر ۵۰۰ مگابایت). هشدار مانع دانلود یا انتخاب نمی‌شود.
  - مدل‌های دروازه‌دار Gemma 3n در فهرست می‌مانند ولی `isDirectlyDownloadable` برایشان نادرست است و `downloadRefusalReasonFa` پیام صادقانهٔ رد را برمی‌گرداند؛ هیچ چک‌سام حدسی ثبت نمی‌شود.
- **دانلود:** `ModelDownloadWorker` (از `ModelDownloadWorker.enqueue`/`cancel`) کار یکتای `gemma_model_download_<id>` را با قید اتصال شبکه اجرا می‌کند، اعلان پیشرفت داده و سرویس پیش‌زمینهٔ `dataSync` را اعلام می‌کند. `GemmaModelRepository` و `ModelDownloadEngine` فایل `.part` را زیر `filesDir/models/` نگه می‌دارند، از سر می‌گیرند، حجم و SHA-256 را بررسی می‌کنند و فقط پس از تطبیق کامل آن را با تغییرنام اتمی به `<modelId>.litertlm` ارتقا می‌دهند. دانلود از پروکسی کاربر (`AppNetworkManager.getClient()`) عبور می‌کند. پس از موفقیت، اگر مدل فعالی نصب نباشد، مدل تازه به‌طور خودکار فعال می‌شود (`OfflineModelSelection.afterDownload`)؛ حذف مدل فعال، مقدار فعال را پاک می‌کند (`afterDelete`).
- **کارت تنظیمات:** در زبانهٔ «هوش مصنوعی» (`SETTINGS_TAB_ASSISTANT`) کارت «مدل‌های آفلاین (Gemma)» چیپ‌های حالت، خط «موتور فعال»، حجم هر مدل (`modelSizeGiBFa`)، هشدار دستگاه، نوار پیشرفت/درصد، دکمهٔ لغو، دانلود، انتخاب به‌عنوان مدل فعال و حذف را نشان می‌دهد. `ScanScreen` چیپ موتور را در بالای کارت اسکن دارد.

### ۴.۳. تبدیل دستی آنی و ماشین‌حساب تومان
- تبدیل بلادرنگ حین تایپ با `PersianNumberUtil`، شامل شمارشگر زندهٔ صفرها (`zeroCountDescription`) و کلیدهای میانبر افزودن صفر با سقف `Long.MAX_VALUE`.
- نگارش حروفی رسمی بانکی تا طبقات کوینتیلیون؛ اگر محدودهٔ پشتیبانی‌شده کوتاه بیاید خروجی «خارج از محدوده» است و رشتهٔ حدسی ساخته نمی‌شود.
- نیم‌تومان صریح است («نیم تومان (پنج ریال)») و ارقام فارسی، عربی و لاتین نرمال‌سازی می‌شوند (`ConversionResult`).
- داشبورد بنتوگرید با مبالغ سریع متعارف (`BentoGridDashboard`)، ورودی دستی با کلید عددی و چیپ‌های افزودن سریع (`ManualInputScreen`)، و جزیرهٔ مالی شناور (`FloatingFinancialIsland`).
- کارت پیش‌فاکتور، تخفیف درصدی و مالیات بر ارزش افزوده در برنامه وجود ندارد؛ «مبلغ قابل پرداخت» جداگانه‌ای ذخیره نمی‌شود.

### ۴.۴. دستیار هوشمند، صدا و زنگ تأیید
- **دستیار:** `AssistantScreen` و `MainViewModel` چت متنی با تاریخچهٔ Room دارند (`ChatRepository`، `ChatMessageEntity`). مسیر مدل از همان حالت هوش مصنوعی استفاده می‌کند: در آفلاین `localGemmaClient.generateResponse` و در آنلاین `geminiClient.generateResponse`. خطای مدل با متن صادقانه در گفت‌وگو نشان داده می‌شود و پاسخ ساختگی به‌جای آن ذخیره نمی‌شود (`chatRowsToPersistFor`).
- **صوت:** ورودی صوتی ابری با `GeminiSpeechClient`، خروجی و صدای محلی با `SpeechHelper`، زنگ تأیید پیش از خوانش مبلغ با `ChimePlayer` (دو فرکانس با هالهٔ اکو؛ زنگ هرگز جلوی خوانش را نمی‌گیرد)، گفت‌وگوی زنده با `LiveVoiceManager` و شیت تنظیم صدا با `VoiceCustomizationSheet`.
- **سهمیه و پاسخ‌ها:** پیام‌های سهمیه/محدودیت از `GeminiQuotaAnswers` و `GeminiClient` با حرف‌های خود سرویس گزارش می‌شوند. صوت از حروف فارسی خوانده می‌شود تا ارقام به ترتیب اشتباه خوانده نشوند.

### ۴.۵. حساب، ورود و قفل برنامه
- **ورود بدون حساب (وضعیت ارسال‌شده):** در `CloudFeatures.kt` مقدار `CloudFeatures.ENABLED = false` است؛ بنابراین `showsAccountGate` نادرست برمی‌گرداند و `MainActivity` بدون درِ حساب ورودی را مستقیم به `RialKhanMainApp` می‌برد. برنامه حساب کاربری، ثبت‌نام و ورود ندارد و صفحهٔ ورودی نشان نمی‌دهد.
- **کد دروازه و حساب (پشت سوئیچ):** `AccountGate` و کل مسیر حساب در درخت مانده‌اند و فقط با روشن کردن سوئیچ دوباره به ورودی برمی‌گردند. `AccountGate` روی `AccountState` سوئیچ می‌کند: `AccountState.SignedIn` (نشانی تأییدشده) پوسته را باز می‌کند و `AccountState.Unavailable` (بیلد بدون `google-services.json`) هم پوسته را باز می‌کند تا هیچ کاربری پشت در نماند؛ `NeedsVerification` با نشانی خالی، `Failed` و `EmailSent` صفحهٔ ورود یا صفحهٔ انتظار تأیید را نشان می‌دهند (`LoginScreen`، `VerifyPendingScreen`). مسیر ایمیل با `AccountGateway`، `FirebaseAccountGateway` و `AccountController` و مسیر گوگل با `GoogleSignInControl`، `GoogleIdentityLauncher` و Credential Manager / Google ID است.
- **بدون مهمان:** هیچ درِ مهمان یا حالت مهمانی وجود ندارد (`is_guest_mode` حذف شده است). `AccessStateManager` فقط نشست Drive (`isLoggedIn`، `accountEmail`) را نگه می‌دارد و با سوئیچ خاموش بی‌اثر است.
- **قفل و حریم خصوصی صفحه:** `AppLockManager` با `androidx.biometric` قفل بیومتریک/PIN را مدیریت می‌کند؛ `FLAG_SECURE` روی پنجرهٔ ریشه فعال است، کلیپ‌بورد به‌طور خودکار پاک می‌شود و وضعیت قفل با `isAppLocked` در دسترس است.

### ۴.۶. شبکهٔ پروکسی‌محور و پروب صادقانه
- **بدون DNS سفارشی:** resolver ضدتحریم و فهرست حالت‌های DNS به‌طور کامل حذف شده‌اند. `NetworkSettingsScreen` فقط `ProxySection` و `HealthPanel` دارد و `NetworkConfig`/`ProxyType` را برای پروکسی HTTP (پورت پیش‌فرض ۸۰۸۰) یا SOCKS5 (پورت پیش‌فرض ۱۰۸۰۸) با میزبان، پورت، نام‌کاربری و گذرواژه به کار می‌برد. همهٔ درخواست‌های HTTP از `AppNetworkManager.getClient()` عبور می‌کنند و نام‌گذاری میزبان‌ها بر عهدهٔ DNS سیستم‌عامل است.
- **احراز هویت پروکسی:** گذرواژه فقط روی پروکسی HTTP فرستاده می‌شود؛ تونل SOCKS5 جای احراز هویت ندارد و این محدودیت به کاربر اعلام می‌شود (`proxyCredentialsUnsupported`، `proxySocksAuthUnsupported`).
- **پروب زنده:** `testActiveGeminiConnection` (در دو حالت نیاز به کلید و بی‌نیاز از کلید) پروب `checkGeminiConnectivity` را روی اندپوینت رسمی مدل‌ها اجرا می‌کند. `GeminiProbeVerdict` چهارده داوری دارد و فقط `ModelsListed` و سه وضعیت «مسیر باز» (`RouteOpenMissingArgument`، `RouteOpenUnknownPath`، `RouteOpenKeyRefused`) شاهد رسیدن بسته‌ها به گوگل‌اند؛ `5xx`، `4xx` دیگر و هر شکست انتقال می‌گویند «اتصال به گوگل اثبات نشده است». تحریم فقط وقتی ادعا می‌شود که بدنهٔ ۴۰۳ منطقه را نام برده باشد. هیچ بج ثابت «ضدتحریم / فعال» در رابط نیست.

### ۴.۷. پوسته و دیزاین سیستم
- هشت پوستهٔ محصولی (`AppThemeMode`) که هر کدام طرح روز و شب مستقل دارند، به‌علاوهٔ سه‌گانهٔ روز/شب/خودکار (`DayNightMode`) و توکن‌های سطح شیشه‌ای در `ThemeMode.kt`.
- فونت‌های بومی (وزیرمتن، مرکزی‌تکست، روبیک) و تنظیمات اندازه و رنگ متن در `AppTypographyConfig` (`AppFontFamily`، `fs()`).
- کامپوننت‌های شیشه‌ای و مشترک در `GlassComponents.kt` و `UiKit.kt`؛ توکن‌های فاصله/انحنا در `Dimens.kt`.

### ۴.۸. پشتیبان‌گیری و بازیابی
- **وضعیت ارسال‌شده (محلی):** پشتیبان امروز فایل باینری رمزنگاری‌شده با پسوند `.rkb` در حافظهٔ خصوصی برنامه است که با کلید Keystore همان دستگاه مهر می‌شود؛ ساخت آن با `exportBackupLocally` و بازیابی از آخرین فایل با `restoreBackupLocally` در `MainViewModel` انجام می‌شود و عکس‌های فیش فقط فهرستشان در فایل می‌آید.
- **خاموشی مسیر Drive:** `CloudFeatures.ENABLED = false` کارت `BackupCard.GoogleDrive` را در `BackupTab` پنهان می‌کند (`visibleBackupCards` فقط `BackupCard.Local` را برمی‌گرداند) و `cloudBackupAllowed` ورودی‌های Drive در `MainViewModel` را بی‌اثر می‌کند: `pushBackupToDrive` زود بازمی‌گردد، `runBackup` برای `BackupAction.DriveSend` و `BackupAction.DriveRestore` کاری نمی‌کند، `setAutoDriveBackupEnabled` بی‌اثر است و `autoBackupTick` فقط `AutoBackupTick.NotRunning` می‌دهد. کد و وابستگی‌های Drive و Firebase حذف نشده‌اند.
- **کد Drive که در درخت مانده:** `CloudBackupEngine`، `GoogleDriveSyncManager` و `CloudDataKey` پشتیبان را با AES-GCM و کلید ۲۵۶ بیتیِ همان حساب رمز می‌کنند و در پوشهٔ `drive.appdata` حساب خودِ کاربر می‌نویسند (کلید در `appDataFolder` / `CloudDataKey` نگه داشته می‌شود)؛ ارسال دستی، تیک «پشتیبان خودکار» (پیش‌فرض خاموش) و ثبت `remoteId` پس از بازیابی هم در همین کد است. نشست Drive از درِ حساب جداست و با برگرداندن سوئیچ به `true` این مسیر دوباره فعال می‌شود. سمت OAuth و کنسول گوگل کار مالک است (بند ۶).

### ۴.۹. تاریخچه، یادداشت و رسانه
- `HistoryScreen`، `HistoryRepository` و `HistoryDao` ردیف‌های تاریخچه را با جست‌وجو (قاعدهٔ AND)، یادداشت‌گذاری، اشتراک/خروجی و تاریخچهٔ نوع نمایش می‌دهند.
- رسانهٔ رسید در حافظهٔ برنامه نگه داشته می‌شود (`ReceiptMediaStore`، `ReceiptMediaEntity`).

---

## ۵. الزامات غیرکارکردی (Non-Functional Requirements)
- **واکنش‌گرایی:** بدنهٔ محتوا با `ContentMaxWidth = 760.dp` وسط‌چین می‌شود و نوار ناوبری پایین سقف مستقل `BottomBarMaxWidth = 640.dp` دارد (`MainActivity`). گوشی ۴۱۲dp زیر هر دو سقف است.
- **دسترس‌پذیری:** `MinTouchTarget = 48.dp` در `Dimens.kt`؛ ارتفاع‌ها `min` هستند و `lineHeight` همراه اندازهٔ قلم تنظیم می‌شود تا در بزرگ‌نمایی متن بریده نشوند.
- **راست‌به‌چپ:** چیدمان با `LayoutDirection.Rtl` و `android:supportsRtl="true"`؛ همهٔ رشته‌های فارسی فقط حروف فارسی «ی/ک/ه» دارند و با `python tools/rtl_integrity.py` بررسی می‌شوند.
- **حریم خصوصی:** کلید API روی دستگاه و رمزنگاری‌شده با Android Keystore نگه داشته می‌شود (`UserApiKeyManager`) و در سرآمد `x-goog-api-key` می‌رود نه در آدرس. تصویر رسید فقط در مسیر آنلاین (با درخواست کاربر) به `generativelanguage.googleapis.com` می‌رود؛ در مسیر آفلاین Gemma پردازش روی دستگاه می‌ماند و مدل فقط از Hugging Face (در صورت فعال بودن پروکسی، از همان پروکسی) دانلود می‌شود.
- **پایداری و ذخیره‌سازی:** `Room` (`AppDatabase`، `version = 2` با `MIGRATION_1_2` و بدون `fallbackToDestructiveMigration`) داده‌های تاریخچه، گفت‌وگو و رسانه را نگه می‌دارد؛ تنظیمات در `ThemePreferencesManager` (`AppPreferences`: تم، روز/شب، فونت، پروکسی، سرعت/زیروبمی صدا، پشتیبان خودکار Drive (کلیدش مانده و با سوئیچ خاموش بی‌اثر است)، قفل برنامه، `activeOfflineModelId`، `scanEnginePreference` و `NetworkConfig`) ذخیره می‌شوند.
- **کلید و انتشار:** `.env` ریشه فقط در `BuildConfig` نسخهٔ debug خوانده می‌شود؛ نسخهٔ release هرگز `GEMINI_API_KEY` را در خود ندارد و با `tools/dex_key_scan.py` بررسی می‌شود. هیچ کلیدی در گفت‌وگو، لاگ یا فایل نوشته نمی‌شود.
- **مانیفست:** مجوزهای `CAMERA`، `INTERNET`، `ACCESS_NETWORK_STATE`، `RECORD_AUDIO`، `FOREGROUND_SERVICE`، `FOREGROUND_SERVICE_DATA_SYNC` و `POST_NOTIFICATIONS`؛ `android:allowBackup="false"`؛ `android:supportsRtl="true"`؛ کوئری سرویس تشخیص گفتار و TTS؛ کتابخانه‌های بومی اختیاری OpenCL؛ سرویس پیش‌زمینهٔ `SystemForegroundService` برای `dataSync`.

---

## ۶. محدودیت‌های شناخته‌شده و کارهای باز مالک
این فهرست ادعا نیست؛ کارهای باز است که تا انجام‌شدن باید صادقانه باز بماند:

1. **کارهای کنسول و انتشار (مالک):** Firebase App Check، کلید امضای انتشار (keystore/signing)، تأیید Play Console و تأیید OAuth گوگل (از جمله سمت کنسول برای Drive) هنوز جزو کارهای باز مالک‌اند و به‌عنوان انجام‌شده ثبت نمی‌شوند. موارد Firebase و Drive تا وقتی `CloudFeatures.ENABLED = false` است خواب‌اند و فقط برای بازگرداندن مسیر ابری لازم می‌شوند.
2. **استقرار سایت حقوقی (مالک):** فایل‌های `docs/site/` به‌روزند (تاریخ ۱۴۰۵/۰۹/۲۵ برابر ۲۰۲۶/۱۲/۱۶) و نشانی `rialkhan.pages.dev` دارند؛ استقرار Cloudflare Pages، دامنهٔ اختصاصی و ارسال برای OAuth کار مالک است.
3. **پذیرش روی دستگاه واقعی (مالک):** ردیف instrumented با ۹ فایل (۷ کلاس، ۱۳ `@Test`) و دو کمک‌کننده وجود دارد و با `adb shell am instrument` روی دستگاه آزمون `R58X30GS9QJ` (هرگز `6517e41c`) اجرا می‌شود؛ هرگز از connectedDebugAndroidTest استفاده نمی‌شود چون برنامه را حذف می‌کند. پذیرش نهایی روی دستگاه واقعی هنوز به‌عنوان کار باز مالک ثبت است.
4. **مدل‌های دروازه‌دار Gemma 3n:** این دو مدل در کاتالوگ باز دیده می‌شوند ولی چون Hugging Face آن‌ها را دروازه‌دار کرده و چک‌سام تأییدشده‌ای ثبت نشده، دانلود مستقیم در برنامه با پیام صادقانه رد می‌شود. اگر مالک دانلود مستقیم را بخواهد، باید دسترسی و چک‌سام تأییدشده فراهم شود.
5. **احراز هویت پروکسی SOCKS5:** گذرواژهٔ پروکسی فقط روی HTTP پشتیبانی می‌شود؛ SOCKS5 با نام‌کاربری/گذرواژه پشتیبانی نمی‌شود و رابط این را اعلام می‌کند (`proxyCredentialsUnsupported`).
6. **ماهیت مدل‌های زبانی/بینایی:** خروجی مدل (آنلاین یا آفلاین) ممکن است خطا کند؛ دقت و سرعت Gemma آفلاین به دستگاه و مدل بستگی دارد. برنامه در نبود کلید، شبکه یا مدل آفلاین به‌جای حدس زدن، دلیل را می‌گوید.
7. **آزمون‌های JVM و Robolectric:** Robolectric روی این میزبان قابل استفاده نیست و هیچ آزمونی از آن استفاده نمی‌کند؛ `MainViewModel` در آزمون‌های JVM ساخته نمی‌شود و آزمون‌ها JVM خالص یا نگهبان متن منبع‌اند. این محدودیت زیرساخت آزمون در `TEST_PLAN.md` توضیح داده شده است.
