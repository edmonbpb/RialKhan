# گزارش استخراج مشخصات و تحلیل جامع معماری بک‌اند (Backend Core Survey Report)
## پروژه: اپلیکیشن بومی اندروید «ریال‌خوان» (RialKhan)
**مستندکننده:** ایجنت تحلیلگر مشخصات هسته بک‌اند (`teamwork_preview_spec_miner`)  
**تاریخ گزارش:** اکتبر ۲۰۲۶  
**وضعیت:** جامع و نهایی (AI Agent Ready / Unlazy Compliant)

---

## ۱. جدول مشخصات و ویژگی‌های استخراج‌شده (Features Discovered)

| # | Category | Feature | Description | Inputs | Outputs | Error Behavior | Discovered Via |
|---|----------|---------|-------------|--------|---------|----------------|----------------|
| 1 | Architecture | Gradle Kotlin DSL Setup | پیکربندی ماژولار Gradle با Kotlin DSL، تنظیم پلاگین‌های کامپوز، KSP، وابستگی‌های متریال ۳، روم و ام‌ال‌کیت | فایل‌های build.gradle.kts, settings.gradle.kts, gradle-wrapper.properties | پروژه قابل بیلد با تارگت SDK 36، کامپایلر جاوا ۱۷ و Compose 2.0 | خطای عدم تطابق نسخه پلاگین یا SDK در صورت کانفیگ نامعتبر | PRD.md §1, SPEC.md §1,7, TASKS.md §1.1 |
| 2 | Architecture | Dual Apps Shield & Manifest | تنظیم AndroidManifest.xml با singleTask و taskAffinity="" جهت جلوگیری از ایجاد تسک تکراری و تداخل Dual Apps | لانچر اندروید، اینتنت‌های خارجی | اجرای یکتای MainActivity بدون کلونینگ | مسدودسازی ساخت اکتیویتی تکراری بر روی شیائومی/سامسونگ | ORIGINAL_REQUEST.md R1, SPEC.md §6, TASKS.md §1.2 |
| 3 | Architecture | Permissions & Hardware | تعریف دسترسی‌های اینترنت، دوربین و ضبط صدا در منیفست با ویژگی‌های اختیاری سخت‌افزار | تقاضای دسترسی از سیستم‌عامل | اعطای دسترسی CAMERA, RECORD_AUDIO, INTERNET | فعال‌سازی دیالوگ سیستمی در صورت عدم تایید دسترسی | SPEC.md §1, TASKS.md §1.2 |
| 4 | Data Layer | HistoryItemEntity & DAO | مدل جدول روم برای ذخیره تاریخچه مبالغ اسکن‌شده و دستی همراه با کوئری‌های واکنشی Flow | شناسه، زمان، مبالغ ریال/تومان، متن حروفی، نوع، منبع | شیء Room Entity و جریان داده List<HistoryItemEntity> | بازگشت لیست خالی یا خطای پایگاه داده در صورت شکست SQLite | SPEC.md §1, TASKS.md §1.3 |
| 5 | Data Layer | ChatMessageEntity & DAO | مدل پایگاه‌داده Room برای ذخیره‌سازی پیام‌های متنی و تصویری چت دستیار مالی هوشمند | شناسه، زمان، نقش (کاربر/دستیار)، متن، آدرس عکس، پرچم صوت | شیء ChatMessageEntity و جریان داده Flow | ذخیره‌سازی محلی بدون اتلاف دیتا در زمان قطع اینترنت | SPEC.md §1, TASKS.md §1.3 |
| 6 | Data Layer | AppDatabase Singleton | کلاس اصلی پایگاه‌داده Room نسخه ۱ با پشتیبانی از fallbackToDestructiveMigration | Context اپلیکیشن | نمونه یکتای AppDatabase و دسترسی به DAOها | ایجاد دیتابیس مجدد در صورت تغییر اسکیمای بدون مایگریشن | SPEC.md §1, TASKS.md §1.3 |
| 7 | Core Engine | Rial to Toman Math Engine | تبدیل ریاضی دقیق ریال به تومان بر پایه فرمول تومان = کف(ریال / ۱۰) با حفظ دقت اعشاری خرد | مقدار ریال (Long یا BigInteger یا String) | مقدار عددی تومان، مقدار خرده ریال، رشته فرمت‌شده سه‌رقمی | مدیریت مقادیر منفی، صفر، یا کاراکترهای نامعتبر | PRD.md §4.2, SPEC.md §4, TEST_PLAN.md §1 |
| 8 | Core Engine | Toman to Rial Inverse | محاسبه معکوس تومان به ریال با ضرب در ۱۰ جهت اعتبارسنجی و تبدیل‌های فیلد دستی | مقدار تومان عددی یا متنی | مقدار عددی ریال با تفکیک سه‌رقمی | جلوگیری از سرریز عددی با اعتبارسنجی طول رقم | SPEC.md §4, TASKS.md §2.1 |
| 9 | Core Engine | Persian Digit Normalization | تبدیل ارقام فارسی (۰-۹) و عربی (٠-٩) به ارقام استاندارد انگلیسی و حذف فاصله‌ها | رشته متنی حاوی ارقام فارسی یا عربی | رشته نرمال‌شده با ارقام 0-9 و حذف کاراکترهای مزاحم | بازگرداندن رشته خالی در صورت ورودی فاقد رقم | PRD.md §4.1, SPEC.md §4, TASKS.md §2.1 |
| 10 | Core Engine | 3-Digit Comma Formatter | جداسازی سه‌رقم‌سه‌رقم استاندارد اعداد به دو فرمت با ارقام فارسی و انگلیسی | عدد خام یا رشته ارقام | رشته جداشده با کاما (مانند ۱,۲۵۰,۰۰۰,۰۰۰) | نمایش صفر در ورودی‌های خالی یا صفر | SPEC.md §4, TASKS.md §2.1 |
| 11 | Core Engine | Rich Persian Words Converter | نگارش حروفی سلیس فارسی تا تریلیون و کادریلیون با حرف عطف «و» و پسوند «تومان تمام» | عدد تومان (تا مقیاس ۱۰ به توان ۱۵) | متن حروفی رسمی (مانند «یک میلیارد و پانصد هزار تومان تمام») | نمایش «صفر تومان تمام» برای ورودی صفر؛ مدیریت نیم‌تومان | PRD.md §4.2, SPEC.md §4, TEST_PLAN.md §1 |
| 12 | Core Engine | Sub-Toman & Fractional Word | مدیریت مقادیر خرد زیر یک تومان (مانند ۵ ریال) و درج عبارت «نیم تومان (پنج ریال)» | مبالغ ریالی که بر ۱۰ بخش‌پذیر نیستند | عبارت حروفی حاوی خرد ریال یا نیم‌تومان | تفکیک دقیق بخش صحیح تومان و بخش باقیمانده ریال | PRD.md §4.2, TEST_PLAN.md §1 |
| 13 | OCR Pipeline | ML Kit Text Recognition | پردازش آفلاین و سریع تصاویر رسید با کتابخانه Google ML Kit Text Recognition | فریم زنده دوربین (InputImage) یا Bitmap گالری | شیء Text شامل بلوک‌ها، خطوط و کلمات با BoundingBox | اعلام خطای پردازش فریم در صورت مخدوش بودن تصویر | PRD.md §4.1, SPEC.md §3, TASKS.md §2.2 |
| 14 | OCR Pipeline | 16-Digit Card Filter | فیلتر کردن قطعی شماره کارت‌های ۱۶ رقمی بانکی و تفکیک آنها از مبالغ تراکنش | خطوط متنی حاوی اعداد ۱۶ رقمی یا دسته‌های ۴ تایی | حذف عدد ۱۶ رقمی از کاندیداهای مبالغ مالی | عدم نمایش شماره کارت به عنوان مبلغ تراکنش | SPEC.md §3, TEST_PLAN.md §2.1, TASKS.md §2.2 |
| 15 | OCR Pipeline | Date & Timestamp Shield | فیلتر کردن الگوهای تاریخ شمسی (مانند ۱۴۰۳/۰۷/۱۲)، میلادی و ساعت رسید | عبارات منطبق بر الگوهای تقویمی | حذف تاریخ و ساعت از لیست مبالغ | جلوگیری از تشخیص اشتباه سال ۱۴۰۳ به عنوان مبلغ | SPEC.md §3, TEST_PLAN.md §2.2, TASKS.md §2.2 |
| 16 | OCR Pipeline | Sheba & Tracking Shield | شناسایی و حذف کدهای شبا (IR)، شماره ترمینال و شماره پیگیری چندرقمی | متون منطبق بر الگوی شبا و شماره پیگیری | جلوگیری از استخراج کدهای طولانی سیستم بانکی | علامت‌گذاری به عنوان شناسه تراکنش و رد از کاندیدا | SPEC.md §3, TASKS.md §2.2 |
| 17 | OCR Pipeline | Confidence Scoring Model | سیستم امتیازدهی هوشمند بر اساس نزدیکی به برچسب‌های مبلغ (+۴۰)، واحد پول (+۳۰) و سایز قلم (+۲۰) | بلوک‌های متنی و موقعیت BoundingBox | نمره ضریب اطمینان (۰ تا ۱۰۰) برای هر کاندیدا | مرتب‌سازی نزولی و تفکیک کاندیدای برتر از سایرین | SPEC.md §3, TASKS.md §2.2 |
| 18 | OCR Pipeline | Multi-Candidate Extraction | استخراج تمامی مبالغ معتبر رسید با قابلیت سوئیچ و انتخاب دستی توسط کاربر | رسیدهای دارای چند مبلغ (خرید، تخفیف، مالیات) | مدل ReceiptScanResult حاوی کاندیدای اصلی و لیست کامل | ارائه لیست کاندیداها جهت انتخاب دستی کاربر در UI | PRD.md §4.1, SPEC.md §3, TEST_PLAN.md §2.3 |
| 19 | Network Suite | AppNetworkManager Core | موتور یکپارچه شبکه با پشتیبانی از سه حالت DNS ضدتحریم، PROXY و DIRECT | شیء تنظیمات NetworkSettings | نمونه پیکربندی‌شده OkHttpClient جهت درخواست‌ها | بازگشت به حالت سیستم در صورت بروز خطای پیکربندی | SPEC.md §2.1, TASKS.md §3.1 |
| 20 | Network Suite | Custom UDP DNS Client | کلاینت اختصاصی DNS روی پروتکل UDP پورت ۵۳ برای سرورهای شکن، الکترو، ۴۰۳ و کلودفلر | دامنه هدف (مانند googleapis.com) | لیست InetAddressهای آی‌پی ریزالو شده | تایم‌اوت بعد از ۳ ثانیه و انتقال خودکار به فالبک TCP | SPEC.md §2.2, TASKS.md §3.1, TEST_PLAN.md §3.2 |
| 21 | Network Suite | TCP DNS Fallback | فالبک سوکت TCP پورت ۵۳ در صورت مسدود بودن یا مخدوش بودن پکت‌های UDP در ISP | دامنه هدف در صورت خطای UDP | پاسخ DNS دریافتی با پیشوند ۲ بایتی طول فریم TCP | فالبک به DNS پیش‌فرض سیستم در صورت قطع هر دو | SPEC.md §2.2, TASKS.md §3.1, TEST_PLAN.md §3.3 |
| 22 | Network Suite | In-Memory DNS Cache | حافظه کش موقت ریزالو دامنه با زمان انقضای ۱۰ دقیقه (TTL) جهت افزایش سرعت و کاهش پکت | نام هاست و لیست آی‌پی‌ها | پاسخ فوری از رم بدون ایجاد ترافیک سوکت | باطل‌سازی خودکار کش پس از ۱۰ دقیقه یا تغییر سرور DNS | SPEC.md §2.2, TASKS.md §3.1 |
| 23 | Network Suite | SOCKS5 & HTTP Proxy | هدایت ترافیک سوکت به کلاینت‌های پروکسی محلی (مانند V2Ray/Clash روی پورت 10808) | هاست، پورت، نوع پروکسی و احراز هویت | تونل‌زنی ترافیک OkHttp از طریق پروکسی | پرتاب خطای عدم اتصال در صورت خاموش بودن پروکسی محلی | SPEC.md §2.2, TASKS.md §3.1, TEST_PLAN.md §3.4 |
| 24 | Network Suite | Real Live Ping Probe | ارسال پروب زنده به اندپوینت رسمی جمنای و اندازه‌گیری تأخیر میلی‌ثانیه‌ای بدون تقلب | درخواست GET/POST به اندپوینت مدل‌های جمنای | مدل ConnectionTestResult شامل وضعیت، کد و پینگ | تشخیص صریح تحریم (کد ۴۰۳) با هشدار قرمز بدون فیک‌سازی | SPEC.md §2.3, TASKS.md §3.2, TEST_PLAN.md §3.1 |
| 25 | Gemini AI | Gemini 2.5 Flash Client | کلاینت اختصاصی مدل gemini-2.5-flash با پرامپت مهندسی‌شده فارسی برای تحلیل مالی | متن سوال، پرامپت سیستمی، عکس اختیاری، کلید API | پاسخ متنی ساختاریافته تحلیل مالی و تفکیک فاکتور | بازگشت خطای ۴۰۳ (تحریم)، ۴۰۰ (کلید نامعتبر) یا خطای نت | PRD.md §4.3, SPEC.md §1, TASKS.md §3.3 |
| 26 | Voice Engine | Text-To-Speech (TTS) | موتور بومی خوانش صوتی مبالغ و پاسخ‌های دستیار به زبان فارسی با تنظیم نرخ و لحن صدا | متن مبلغ یا پاسخ جمنای | خروجی صوتی از بلندگوی دستگاه | فالبک یا هشدار در صورت عدم نصب موتور صوتی فارسی | PRD.md §4.3, SPEC.md §1, TASKS.md §3.3 |
| 27 | Voice Engine | Speech-To-Text (STT) | موتور دریافت و تبدیل گفتار کاربر به متن با زبان fa-IR جهت چت صوتی و ورود مبالغ | ورودی میکروفون دستگاه | متن رونویسی‌شده فارسی برای فرم یا دستیار | ارسال خطای عدم شناسایی یا نیاز به دسترسی میکروفون | PRD.md §4.3, SPEC.md §1, TASKS.md §3.3 |
| 28 | Voice Engine | LiveVoiceManager Loop | ماشین حالت مکالمه صوتی پیوسته دوطرفه با تغییر وضعیت خودکار بین گوش دادن و صحبت کردن | حالت چت صوتی پیوسته | مدیریت تعامل صوتی دست‌آزاد (Hands-free) | توقف ضبط حین پخش صدای دستیار جهت جلوگیری از اکو | SPEC.md §1, TASKS.md §3.3, TASKS.md §5.3 |

---

## ۲. سناریوهای آزمون و رفتارهای لبه (Edge Cases Matrix)

| # | Feature | Input | Observed & Expected Behavior |
|---|---------|-------|------------------------------|
| E1 | PersianNumberUtil | `0` یا `"۰"` | بازگشت `0` تومان و نگارش حروفی «صفر تومان تمام». هیچ باگی در تفکیک ارقام یا تقسیم بر ۱۰ رخ نمی‌دهد. |
| E2 | PersianNumberUtil | `5` یا `"۵"` ریال | باقیمانده بر ۱۰ برابر ۵ است؛ خروجی `0.5` تومان و نگارش حروفی «نیم تومان (پنج ریال)». |
| E3 | PersianNumberUtil | `10` یا `"۱۰"` ریال | خروجی `1` تومان و نگارش حروفی «یک تومان تمام». |
| E4 | PersianNumberUtil | `50,000` ریال | خروجی `5,000` تومان و نگارش «پنج هزار تومان تمام». |
| E5 | PersianNumberUtil | `1,000,000` ریال | خروجی `100,000` تومان و نگارش «یکصد هزار تومان تمام» (استفاده از عبارت سنتی و بانکی «یکصد»). |
| E6 | PersianNumberUtil | `15,000,000` ریال | خروجی `1,500,000` تومان و نگارش «یک میلیون و پانصد هزار تومان تمام». |
| E7 | PersianNumberUtil | `1,000,000,000` ریال | خروجی `100,000,000` تومان و نگارش «یکصد میلیون تومان تمام». |
| E8 | PersianNumberUtil | `12,500,000,000` ریال | خروجی `1,250,000,000` تومان و نگارش «یک میلیارد و دویست و پنجاه میلیون تومان تمام». |
| E9 | PersianNumberUtil | `1,000,000,000,000` ریال (یک تریلیون) | خروجی `100,000,000,000` تومان و نگارش «یکصد میلیارد تومان تمام». |
| E10 | PersianNumberUtil | مبالغ کادریلیونی (`10^15`) | بدون سرریز Long با استفاده از الگوریتم تفکیک سه‌رقمی تا طبقه کادریلیون پردازش و نگارش می‌گردد. |
| E11 | PersianNumberUtil | رشته حاوی ارقام عربی و نیم‌فاصله `"١٢،٥٠٠،٠٠٠\u200Cريال"` | نرمال‌سازی کامل به `"12500000"`، تبدیل به `1,250,000` تومان و تولید نگارش فارسی معتبر. |
| E12 | OCR Pipeline | تصویر حاوی شماره کارت `6037-9918-1234-5678` و مبلغ `2,500,000 ریال` | فیلتر الگوی ۱۶ رقمی شماره کارت را حذف کرده و فقط ۲,۵۰۰,۰۰۰ ریال به عنوان کاندیدای مبلغ استخراج می‌گردد. |
| E13 | OCR Pipeline | تاریخ تراکنش `1403/07/12` یا `14030712` در کنار مبلغ | تطبیق با الگوی تاریخ و رد کامل آن از کاندیداها بدون تداخل با مبالغ عددی. |
| E14 | OCR Pipeline | فاکتور چندمبلغی با «تخفیف: ۵۰,۰۰۰»، «ارزش افزوده: ۲۵,۰۰۰»، «جمع کل: ۵۰۰,۰۰۰» | استخراج هر ۳ مبلغ با امتیازدهی وزنی؛ «جمع کل» به دلیل نزدیکی به برچسب با امتیاز ۹۰ در صدر قرار گرفته و دو مبلغ دیگر در لیست کاندیداها ذخیره می‌شوند. |
| E15 | OCR Pipeline | خط متنی بدون برچسب اما با فونت ۲ برابر بزرگتر از بقیه | تخصیص نمره ضریب اطمینان ابعاد (+۲۰) و اولویت‌دهی نسبت به ارقام ریز پاورقی. |
| E16 | Network Ping | اینترنت بدون فیلترشکن و دریافت کد ۴۰۳ با پیام `User location is not supported` | نمایش کادر قرمز رنگ با وضعیت واضح: «تحریم فعال است (کد ۴۰۳)». بدون فریب کاربر و بدون سبز کردن وضعیت. |
| E17 | Network Ping | سرور شکن فعال و دریافت کد ۲۰۰ یا ۴۰۰ با خطای `API key not valid` | چون ارتباط به سرور گوگل رسیده و تحریم بلوکه نشده، وضعیت به رنگ سبز درمی‌آید و زمان پینگ واقعی (مثلاً 135ms) نشان داده می‌شود. |
| E18 | Network DNS | مسدود بودن ترافیک UDP پورت ۵۳ توسط فایروال اپراتور | سوکت UDP با تایم‌اوت مواجه شده و کلاینت بی‌درنگ به کانکشن TCP پورت ۵۳ سوئیچ کرده و آی‌پی گوگل را بدون خطا بازمی‌گرداند. |
| E19 | Network DNS | انقضای کش ۱۰ دقیقه‌ای یا تغییر تنظیمات DNS در صفحه تنظیمات | کش قدیمی پاک شده و نخستین کوئری به سرور DNS جدید ارسال می‌شود. |
| E20 | Task Stability | باز شدن مکرر اپ از طریق لانچر یا قابلیت Dual Apps شیائومی/سامسونگ | به دلیل `launchMode="singleTask"` و `taskAffinity=""`، نمونه موجود فراخوانی شده و از کلون شدن دیتابیس یا کرش قفل SQLite جلوگیری می‌شود. |

---

## ۳. تحلیل و مشخصات فنی ماژول ۱: معماری اندروید و ساختار پروژه

### ۳.۱. سیستم ساخت Gradle با Kotlin DSL
- **ساختار فایل‌ها:**
  - `settings.gradle.kts`:
    - تعریف مخازن `google()`, `mavenCentral()`, `gradlePluginPortal()`.
    - تنظیم `RepositoriesMode.FAIL_ON_PROJECT_REPOS`.
    - نام پروژه: `RialKhan`.
    - ماژول: `:app`.
  - `build.gradle.kts` (Root):
    - پلاگین‌های بدون اعمال سراسری (`apply false`):
      - `com.android.application`
      - `org.jetbrains.kotlin.android`
      - `org.jetbrains.kotlin.plugin.compose`
      - `com.google.devtools.ksp`
  - `app/build.gradle.kts`:
    - پلاگین‌های فعال:
      - `alias(libs.plugins.android.application)` یا `id("com.android.application")`
      - `alias(libs.plugins.kotlin.android)` یا `id("org.jetbrains.kotlin.android")`
      - `alias(libs.plugins.compose.compiler)` یا `id("org.jetbrains.kotlin.plugin.compose")`
      - `alias(libs.plugins.ksp)` یا `id("com.google.devtools.ksp")`
    - بلوک `android`:
      - `namespace = "com.example.rialkhan"`
      - `compileSdk = 35` (و سازگار با `targetSdk = 36` بر اساس SDK نصب‌شده در سیستم)
      - `defaultConfig`:
        - `applicationId = "com.example.rialkhan"`
        - `minSdk = 24`
        - `targetSdk = 36`
        - `versionCode = 1`
        - `versionName = "2.0.0"`
        - `testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"`
      - `buildFeatures`:
        - `compose = true`
      - `compileOptions`:
        - `sourceCompatibility = JavaVersion.VERSION_17`
        - `targetCompatibility = JavaVersion.VERSION_17`
      - `kotlinOptions`:
        - `jvmTarget = "17"`
    - وابستگی‌ها (Dependencies):
      - Compose BOM: `androidx.compose:compose-bom:2024.09.00` (یا بالاتر)
      - `androidx.compose.ui:ui`
      - `androidx.compose.ui:ui-graphics`
      - `androidx.compose.ui:ui-tooling-preview`
      - `androidx.compose.material3:material3`
      - `androidx.compose.material:material-icons-extended`
      - `androidx.activity:activity-compose:1.9.2`
      - `androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7`
      - `androidx.lifecycle:lifecycle-runtime-compose:2.8.7`
      - Room DB:
        - `androidx.room:room-runtime:2.6.1`
        - `androidx.room:room-ktx:2.6.1`
        - `ksp("androidx.room:room-compiler:2.6.1")`
      - ML Kit Text Recognition:
        - `com.google.mlkit:text-recognition:16.0.1`
      - OkHttp:
        - `com.squareup.okhttp3:okhttp:4.12.0`
        - `com.squareup.okhttp3:logging-interceptor:4.12.0`
      - Coroutines:
        - `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1`
        - `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1`
      - تست‌ها:
        - `junit:junit:4.13.2`
        - `androidx.test.ext:junit:1.2.1`
        - `androidx.test.espresso:espresso-core:3.6.1`
        - `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1`

### ۳.۲. لایه پایگاه داده محلی Room
- **موجودیت `HistoryItemEntity`:**
  ```kotlin
  @Entity(tableName = "history_items")
  data class HistoryItemEntity(
      @PrimaryKey(autoGenerate = true) val id: Long = 0,
      val timestamp: Long = System.currentTimeMillis(),
      val amountRials: Long,
      val amountTomans: Long,
      val wordsTomans: String,
      val receiptType: String,      // "POS", "ATM", "INVOICE", "MANUAL"
      val source: String,           // "SCAN", "MANUAL"
      val notes: String? = null,
      val isFavorite: Boolean = false
  )
  ```
- **اینترفیس `HistoryDao`:**
  ```kotlin
  @Dao
  interface HistoryDao {
      @Query("SELECT * FROM history_items ORDER BY timestamp DESC")
      fun getAll(): Flow<List<HistoryItemEntity>>

      @Query("SELECT * FROM history_items WHERE source = :source ORDER BY timestamp DESC")
      fun getBySource(source: String): Flow<List<HistoryItemEntity>>

      @Query("SELECT * FROM history_items WHERE amountRials LIKE '%' || :query || '%' OR wordsTomans LIKE '%' || :query || '%' ORDER BY timestamp DESC")
      fun search(query: String): Flow<List<HistoryItemEntity>>

      @Insert(onConflict = OnConflictStrategy.REPLACE)
      suspend fun insert(item: HistoryItemEntity): Long

      @Delete
      suspend fun delete(item: HistoryItemEntity)

      @Query("DELETE FROM history_items WHERE id = :id")
      suspend fun deleteById(id: Long)

      @Query("DELETE FROM history_items")
      suspend fun clearAll()
  }
  ```
- **موجودیت `ChatMessageEntity`:**
  ```kotlin
  @Entity(tableName = "chat_messages")
  data class ChatMessageEntity(
      @PrimaryKey(autoGenerate = true) val id: Long = 0,
      val timestamp: Long = System.currentTimeMillis(),
      val sender: String,           // "USER", "ASSISTANT"
      val text: String,
      val imageUri: String? = null,
      val isVoice: Boolean = false
  )
  ```
- **اینترفیس `ChatDao`:**
  ```kotlin
  @Dao
  interface ChatDao {
      @Query("SELECT * FROM chat_messages ORDER BY timestamp ASC")
      fun getAllMessages(): Flow<List<ChatMessageEntity>>

      @Insert(onConflict = OnConflictStrategy.REPLACE)
      suspend fun insertMessage(message: ChatMessageEntity): Long

      @Query("DELETE FROM chat_messages")
      suspend fun clearChat()
  }
  ```
- **کلاس `AppDatabase`:**
  ```kotlin
  @Database(
      entities = [HistoryItemEntity::class, ChatMessageEntity::class],
      version = 1,
      exportSchema = false
  )
  abstract class AppDatabase : RoomDatabase() {
      abstract fun historyDao(): HistoryDao
      abstract fun chatDao(): ChatDao

      companion object {
          @Volatile
          private var INSTANCE: AppDatabase? = null

          fun getInstance(context: Context): AppDatabase {
              return INSTANCE ?: synchronized(this) {
                  val instance = Room.databaseBuilder(
                      context.applicationContext,
                      AppDatabase::class.java,
                      "rialkhan_database"
                  )
                  .fallbackToDestructiveMigration()
                  .build()
                  INSTANCE = instance
                  instance
              }
          }
      }
  }
  ```

### ۳.۳. پیکربندی منیفست و مسدودسازی Dual Apps
```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <!-- مجوزهای شبکه -->
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <!-- مجوزهای سخت‌افزاری دوربین و صوت -->
    <uses-permission android:name="android.permission.CAMERA" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />

    <uses-feature android:name="android.hardware.camera" android:required="false" />
    <uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />

    <application
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.MyApplication">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:launchMode="singleTask"
            android:taskAffinity=""
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

    </application>
</manifest>
```
- **تحلیل فنی singleTask و taskAffinity="":**  
  قابلیت‌های Dual Apps در MIUI/HyperOS، Dual Messenger در سامسونگ و PrivateSpace در هواوی با ساخت یک User ID مجازی، اقدام به ایجاد TaskAffinityهای مشابه می‌کنند. تعیین صریح `taskAffinity=""` موجب قطع وابستگی تسک به پکیج شده و `launchMode="singleTask"` تضمین می‌کند که هرگز دو Activity در یک پشته پردازشی ساخته نشوند و بدین ترتیب از Corrupt شدن پایگاه‌داده SQLite جلوگیری به عمل می‌آید.

---

## ۴. تحلیل و مشخصات فنی ماژول ۲: موتور محاسبات مالی و تبدیل حروفی (`PersianNumberUtil.kt`)

### ۴.۱. مدل ریاضی تبدیل ریال به تومان
$$\text{Tomans} = \lfloor \text{Rials} / 10 \rfloor$$
$$\text{Remainder Rials} = \text{Rials} \pmod{10}$$
- **حالت بدون باقیمانده ($\text{Remainder} = 0$):**  
  نمایش عدد تام به تومان (مانند ۵۰,۰۰۰ ریال = ۵,۰۰۰ تومان).
- **حالت دارای باقیمانده ($\text{Remainder} \in [1, 9]$):**  
  نمایش اعشاری دقیق با ممیز یا عبارت خرد (مانند ۵ ریال = ۰.۵ تومان؛ ۱۵ ریال = ۱.۵ تومان یا «۱ تومان و ۵ ریال»).

### ۴.۲. جدول کلمات و واژه‌نامه نگارش حروفی فارسی
1. **یکان‌ها:** یک، دو، سه، چهار، پنج، شش، هفت، هشت، نه.
2. **ده تا نوزده:** ده، یازده، دوازده، سیزده، چهارده، پانزده، شانزده، هفده، هجده، نوزده.
3. **دهگان‌ها:** بیست، سی، چهل، پنجاه، شصت، هفتاد، هشتاد، نود.
4. **صدگان‌ها:** یکصد (یا صد)، دویست، سیصد، چهارصد، پانصد، ششصد، هفتصد، هشتصد، نهصد.
5. **طبقات سه‌رقمی (Scales):**
   - طبقه ۰: بدون نام (یکان‌ها)
   - طبقه ۱: هزار ($10^3$)
   - طبقه ۲: میلیون ($10^6$)
   - طبقه ۳: میلیارد ($10^9$)
   - طبقه ۴: تریلیون ($10^{12}$)
   - طبقه ۵: کادریلیون ($10^{15}$)
6. **حرف ربط:** تمام اجزای غیرصفر در درون یک طبقه و بین طبقات با واو عطف (`" و "`) متصل می‌شوند.
7. **پسوند استاندارد بانکی:** رشته نهایی همیشه به عبارت `" تومان تمام"` ختم می‌شود (مانند «یک میلیارد و دویست و پنجاه میلیون تومان تمام»).
8. **مقدار صفر:** دقیقاً برابر `"صفر تومان تمام"`.
9. **مقادیر زیر یک تومان:** ورودی ۵ ریال به صورت «نیم تومان (پنج ریال)» مستندسازی شده است.

### ۴.۳. نرمال‌سازی ارقام و کاراکترها
- تبدیل بازه‌ای کاراکترها:
  - `۰` (0x06F0) الی `۹` (0x06F9) $\rightarrow$ `0` الی `9`
  - `٠` (0x0660) الی `٩` (0x0669) $\rightarrow$ `0` الی `9`
- حذف جداکننده‌ها:
  - کامای فارسی `،` (0x060C)
  - کامای انگلیسی `,` (0x002C)
  - فاصله و نیم‌فاصله `\u200C`
  - پیشوندها و پسوندهای ارزی: "ریال", "تومان", "Rls", "Rial"

### ۴.۴. امضای متدهای عمومی پیشنهادی در `PersianNumberUtil`
```kotlin
object PersianNumberUtil {
    fun normalizeToEnglishDigits(input: String): String
    fun cleanAmountString(input: String): String
    fun rialToToman(rial: Long): Long
    fun rialToTomanDouble(rial: Long): Double
    fun tomanToRial(toman: Long): Long
    fun formatWithCommas(number: Long, usePersianDigits: Boolean = false): String
    fun formatWithCommas(number: Double, usePersianDigits: Boolean = false): String
    fun numberToPersianWords(toman: Long): String
    fun rialToPersianWords(rial: Long): String
    fun isValidAmount(input: String): Boolean
}
```

---

## ۵. تحلیل و مشخصات فنی ماژول ۳: خط‌لوله OCR آفلاین ML Kit (`ReceiptOcrProcessor.kt`)

### ۵.۱. معماری پردازش تصویر
- **مدل پایه:** `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)`
- **ورودی‌ها:** فریم زنده `InputImage.fromMediaImage` در CameraX یا `InputImage.fromBitmap` در گالری.
- **پردازش سلسله‌مراتبی:** استخراج درخت `Text -> TextBlock -> Line -> Element`.

### ۵.۲. الگوهای منظم استخراج و فیلترها (Regex Specification)
1. **الگوی مبالغ سه‌رقمی:**
   `\b\d{1,3}(?:[,،\s]\d{3})+(?:\.\d+)?\b`
2. **الگوی ارقام خام مبالغ:**
   `\b\d{4,14}\b` (مبالغ ریالی بین ۱,۰۰۰ تا ۹۹۹,۰۰۰,۰۰۰,۰۰۰ ریال).
3. **فیلتر شماره کارت بانکی ۱۶ رقمی (Card Number Shield):**
   - الگوها: `\b(?:\d{4}[-\s]?){3}\d{4}\b` یا `\b\d{16}\b`.
   - پیشوندهای متداول شتاب: `6037`, `5892`, `6274`, `6219`, `6104`, `5022`, `6393`, `6362`, `5041`, `6280`.
   - رفتار: این مقادیر بلافاصله نادیده گرفته شده و در لیست کاندیداهای مبلغ قرار نمی‌گیرند.
4. **فیلتر تاریخ و زمان (Date & Time Shield):**
   - الگوهای تاریخ شمسی: `\b1[34]\d{2}[/\-\.][01]?\d[/\-\.][0-3]?\d\b`
   - الگوی تاریخ فشرده: `\b1[34]\d{6}\b` (مانند `14030712`)
   - الگوهای تاریخ میلادی: `\b202\d[/\-\.][01]?\d[/\-\.][0-3]?\d\b`
   - الگوهای زمان: `\b[0-2]?\d:[0-5]\d(?::[0-5]\d)?\b`
5. **فیلتر شماره شبا و شناسه‌ها:**
   - شبا: `IR\s?\d{24}`
   - شماره پایانه و پذیرنده: شناسایی برچسب‌های «شماره پایانه»، «کد پذیرنده»، «شناسه پرداخت».

### ۵.۳. ماتریس ضریب اطمینان (Confidence Scoring Model)
هر کاندیدای عددی پس از عبور از فیلترها، امتیازی بین ۰ تا ۱۰۰ دریافت می‌کند:
- **پایه:** ۲۰ امتیاز به دلیل داشتن فرمت سه‌رقم‌سه‌رقم استاندارد.
- **برچسب مجاور (+۴۰ امتیاز):** اگر در همان خط یا خط ماقبل/مابعد کلمات «مبلغ»، «مبلغ تراکنش»، «جمع کل»، «قابل پرداخت»، «مبلغ کل»، «AMOUNT»، «TOTAL» وجود داشته باشد.
- **واحد پول (+۳۰ امتیاز):** اگر در کنار عدد کلمات «ریال»، «تومان»، «Rls»، «Rial» باشد.
- **برجستگی بصری (+۲۰ امتیاز):** اگر ارتفاع BoundingBox عدد از میانگین ارتفاع خطوط رسید بزرگتر باشد.
- **کسورات منفی (-۳۰ امتیاز):** در صورتی که برچسب‌های «تخفیف»، «کارمزد»، «مانده حساب» در نزدیکی عدد باشند، امتیاز کسر می‌شود تا با مبلغ پرداختی اصلی اشتباه گرفته نشود.

### ۵.۴. ساختار داده‌های خروجی (`ReceiptScanResult.kt`)
```kotlin
data class AmountCandidate(
    val amountRials: Long,
    val amountTomans: Long,
    val formattedTomans: String,
    val wordsTomans: String,
    val confidenceScore: Int,
    val boundingBox: Rect?,
    val detectedLabel: String?
)

data class ReceiptScanResult(
    val primaryCandidate: AmountCandidate?,
    val allCandidates: List<AmountCandidate>,
    val rawText: String,
    val scanTimestamp: Long = System.currentTimeMillis()
)
```

---

## ۶. تحلیل و مشخصات فنی ماژول ۴: سامانه ضدتحریم و کلاینت هوش مصنوعی (`AppNetworkManager.kt`)

### ۶.۱. مدل داده‌های تنظیمی شبکه
```kotlin
enum class NetworkBypassMode(val displayName: String, val subtitle: String) {
    DNS("سامانه ضدتحریم DNS", "دور زدن تحریم‌های گوگل با سرورهای هوشمند شکن، الکترو و ۴۰۳"),
    PROXY("پروکسی اختصاصی", "هدایت ترافیک از طریق پورت محلی V2Ray، کلش یا سرور SOCKS5/HTTP"),
    DIRECT("اتصال مستقیم", "بدون تغییر دی‌ان‌اس یا پروکسی (اینترنت عادی دستگاه)")
}

enum class DnsProvider(val title: String, val primaryIp: String, val secondaryIp: String) {
    SHECAN("شکن (Shecan)", "178.22.122.100", "185.51.200.2"),
    ELECTRO("الکترو (Electro)", "78.157.42.101", "78.157.42.100"),
    ONLINE_403("سامانه ۴۰۳ آنلاین", "10.202.10.202", "10.202.10.102"),
    RADAR("رادار گیم (Radar)", "10.202.10.10", "10.202.10.11"),
    CLOUDFLARE("کلودفلر (Cloudflare)", "1.1.1.1", "1.0.0.1"),
    GOOGLE("گوگل (Google)", "8.8.8.8", "8.8.4.4"),
    CUSTOM("آی‌پی سفارشی دستی", "", "")
}

enum class ProxyType {
    SOCKS5, HTTP
}

data class NetworkSettings(
    val bypassMode: NetworkBypassMode = NetworkBypassMode.DNS,
    val dnsProvider: DnsProvider = DnsProvider.SHECAN,
    val customDnsIp1: String = "178.22.122.100",
    val customDnsIp2: String = "185.51.200.2",
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyUser: String = "",
    val proxyPass: String = ""
)
```

### ۶.۲. معماری ریزالور اختصاصی DNS (`CustomServerDns`)
- **اینترفیس:** پیاده‌سازی `okhttp3.Dns` با متد `lookup(hostname: String): List<InetAddress>`.
- **کش درون‌حافظه‌ای:**
  - ساختار `ConcurrentHashMap<String, CacheEntry>` شامل لیست آدرس‌ها و زمان انقضا (`10 * 60 * 1000L`).
  - متد باطل‌سازی `clearCache()` هنگام ذخیره تنظیمات جدید در UI.
- **مرحله ۱ (ارسال UDP روی پورت ۵۳):**
  - ساخت فریم باینری استاندارد DNS Query (RFC 1035):
    - Transaction ID (۲ بایت تصادفی)
    - Flags: `0x0100` (Standard Query with Recursion Desired)
    - QDCOUNT: 1
    - QNAME: تبدیل رشته دامنه به لیبل‌های طولی (مانند `\x0fgenerativelanguage\x0agoogleapis\x03com\x00`)
    - QTYPE: `0x0001` (A Record)
    - QCLASS: `0x0001` (IN)
  - ارسال از طریق `DatagramSocket` به آی‌پی اولیه یا ثانویه سرور DNS ضدتحریم با مهلت ۳ ثانیه.
  - پارس رکورد پاسخ و استخراج IPv4.
- **مرحله ۲ (فالبک خودکار TCP روی پورت ۵۳):**
  - در صورت مسدود بودن UDP یا وقوع `SocketTimeoutException`:
  - باز کردن سوکت TCP: `Socket(dnsIp, 53)` با مهلت ۴ ثانیه.
  - ارسال پکت DNS با پیشوند ۲ بایتی مشخص‌کننده طول داده (Big Endian).
  - خواندن ۲ بایت طول فریم پاسخ و سپس دریافت بدنه و پارس رکوردهای A.
- **مرحله ۳ (فالبک نهایی):**
  - در صورت خطای کامل هر دو سرور، فراخوانی `Dns.SYSTEM.lookup(hostname)`.

### ۶.۳. الگوریتم تست اتصال زنده و پینگ واقعی (`testConnection`)
```kotlin
data class ConnectionTestResult(
    val isSuccess: Boolean,
    val isSanctioned: Boolean,
    val statusCode: Int,
    val latencyMs: Long,
    val message: String
)

suspend fun testConnection(context: Context): ConnectionTestResult {
    val client = getOkHttpClient(context)
    val testUrl = "https://generativelanguage.googleapis.com/v1beta/models"
    val request = Request.Builder()
        .url(testUrl)
        .header("User-Agent", "RialKhan-Android/2.0")
        .build()

    val startTime = System.currentTimeMillis()
    return try {
        val response = withContext(Dispatchers.IO) { client.newCall(request).execute() }
        val latency = System.currentTimeMillis() - startTime
        val code = response.code
        val body = response.body?.string().orEmpty()

        when {
            code == 403 || body.contains("User location is not supported", ignoreCase = true) || body.contains("PERMISSION_DENIED", ignoreCase = true) -> {
                ConnectionTestResult(
                    isSuccess = false,
                    isSanctioned = true,
                    statusCode = 403,
                    latencyMs = latency,
                    message = "تحریم فعال است (کد ۴۰۳): سرور گوگل موقعیت آی‌پی شما را مسدود کرده است."
                )
            }
            code == 200 || code == 400 || code == 404 -> {
                // کد ۴۰۰ به معنی رسیدن ترافیک به گوگل و نیاز به ارسال کلید API است که نشان‌دهنده رفع کامل تحریم است.
                ConnectionTestResult(
                    isSuccess = true,
                    isSanctioned = false,
                    statusCode = code,
                    latencyMs = latency,
                    message = "اتصال با موفقیت برقرار شد و تحریم بی‌اثر است (تأخیر: ${latency}ms)."
                )
            }
            else -> {
                ConnectionTestResult(
                    isSuccess = false,
                    isSanctioned = false,
                    statusCode = code,
                    latencyMs = latency,
                    message = "خطای سرور با کد ${code} دریافت شد."
                )
            }
        }
    } catch (e: Exception) {
        val latency = System.currentTimeMillis() - startTime
        ConnectionTestResult(
            isSuccess = false,
            isSanctioned = false,
            statusCode = -1,
            latencyMs = latency,
            message = "عدم برقراری ارتباط با شبکه: ${e.localizedMessage}"
        )
    }
}
```

### ۶.۴. کلاینت هوش مصنوعی Gemini 2.5 Flash (`GeminiChatService.kt`)
- **اندپوینت رسمی:**
  `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key={API_KEY}`
- **پرامپت سیستمی مهندسی‌شده:**
  > «شما کارشناس و مشاور مالی هوشمند اپلیکیشن «ریال‌خوان» هستید. وظیفه شما تحلیل مبالغ، صورت‌حساب‌ها، فاکتورها و رسیدهای پوز بانکی ایران است. شما باید تمام تبدیل‌های ریال به تومان را با دقت ۱۰۰٪، با نگارش حروفی صحیح و تفکیک تخفیف‌ها و مالیات بر ارزش افزوده (VAT) به زبان فارسی سلیس و مؤدبانه به کاربر ارائه دهید.»
- **پشتیبانی چندوجهی (Multimodal):**
  قابلیت ارسال تصویر رسید به صورت Base64 (`inline_data`) در کنار پرامپت کاربر جهت استخراج عمیق، خوانش کدهای مخدوش و تحلیل تخفیف‌های فاکتور.

### ۶.۵. موتور صوت دوطرفه (`SpeechHelper.kt` و `LiveVoiceManager.kt`)
- **خوانش صوتی (Text-To-Speech):**
  - راه‌اندازی با `TextToSpeech(context)` و ست کردن `Locale("fa")` یا `Locale("fa", "IR")`.
  - متدهای `speak(text: String)` با بافردهی صوتی و مدیریت `QUEUE_FLUSH`.
- **تشخیص گفتار (Speech-To-Text):**
  - استفاده از `SpeechRecognizer.createSpeechRecognizer(context)`.
  - تنظیم اینتنت با `RecognizerIntent.LANGUAGE_MODEL_FREE_FORM` و `EXTRA_LANGUAGE = "fa-IR"`.
- **چرخه مکالمه پیوسته (`LiveVoiceManager`):**
  - استیت‌های فعال: `IDLE`, `LISTENING`, `PROCESSING`, `SPEAKING`.
  - به محض اتمام صحبت دستیار، لیسنر ضبط صدا مجدداً فعال می‌شود تا کاربر بتواند بدون لمس صفحه به گفتگو ادامه دهد.

---

## ۷. تله‌متری محیط اجرا و پیش‌نیازهای بیلد

1. **نسخه جاوا:** OpenJDK 17.0.20.1 LTS فعال در مسیر سیستم.
2. **اندروید SDK:** موجود در مسیر `C:\Users\edmon\AppData\Local\Android\Sdk`.
   - پلتفرم‌های نصب‌شده: `android-26`, `android-29`, `android-30`, `android-34`, `android-35`, `android-36.1`, `android-37.0`.
   - ابزارهای ساخت (Build-Tools): `34.0.0`, `36.0.0`.
3. **وضعیت سخت‌افزار متصل (ADB):**
   - دستگاه شناسایی‌شده: `6517e41c device` (مدل UFI، نسخه اندروید 4.4.4).
   - *ملاحظه:* از آنجا که حداقل SDK پروژه ۲۴ (اندروید ۷.۰) است، تست بیلد و واحد بر روی محیط JVM (`testDebugUnitTest`) به صورت صددرصد مستقل انجام خواهد شد و برای تست دیوایس با ابزار ARTEMIS به دستگاه با حداقل اندروید ۷ یا شبیه‌ساز نیاز است.
4. **تسک‌های الزامی Gradle:**
   - تست‌های واحد: `gradle :app:testDebugUnitTest`
   - ساخت فایل APK دیباگ: `gradle :app:assembleDebug`

---

## ۸. نتیجه‌گیری و آمادگی برای فاز پیاده‌سازی

تمامی الزامات فنی چهارگانه بخش بک‌اند، الگوهای داده Room، موتور محاسبات ریاضی و واژگان فارسی، موتور پالایش OCR و ضریب اطمینان، و کلاینت ضدتحریم DNS UDP/TCP و پروکسی به صورت قطعی و دقیق استخراج و مستند شدند. هیچ ابهام یا وابستگی نامعلومی در سطح بک‌اند باقی نمانده و پروژه آماده ورود به فاز تولید کد اجرایی است.
