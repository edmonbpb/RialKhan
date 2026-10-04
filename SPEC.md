# سند مشخصات فنی و معماری پروژه (Technical Specification: SPEC.md)
## نام پروژه: ریال‌خوان (RialKhan) — دستیار هوشمند تبدیل ریال به تومان
**زبان و بستر توسعه:** Kotlin | Jetpack Compose (Material Design 3) | Min SDK 24 | Target SDK 36  
**معماری:** Clean Architecture + MVVM با جریان داده یک‌طرفه (UDF) و StateFlow

---

## ۱. ساختار ماژول‌ها و پکیج‌های سورس‌کد
```
com.example/
├── MainActivity.kt                      # اکتیویتی اصلی با launchMode="singleTask" و Compose Root
├── auth/
│   ├── GoogleAuthManager.kt             # احراز هویت با اکانت گوگل
│   └── GoogleDriveSyncManager.kt        # پشتیبان‌گیری و بازیابی پایگاه داده در Google Drive
├── data/
│   ├── AppDatabase.kt                   # دیتابیس Room با نسخه و پشتیبانی از مایگریشن
│   ├── ChatDao.kt & ChatMessageEntity   # ذخیره‌سازی پیام‌های چت هوش مصنوعی
│   ├── HistoryDao.kt & HistoryEntity    # نگهداری سوابق رسیدها و تبدیل‌های مالی
│   └── HistoryRepository.kt             # لایه مخزن دسترسی به داده‌ها
├── network/
│   └── AppNetworkManager.kt             # هسته ضدتحریم (DNS هوشمند + پروکسی SOCKS5/HTTP + تست پینگ واقعی)
├── ocr/
│   ├── ReceiptOcrProcessor.kt           # موتور پردازش محلی تصاویر با Google ML Kit
│   └── ReceiptScanResult.kt             # مدل داده مبالغ، کاندیداها و ضرایب اطمینان
├── ui/
│   ├── MainViewModel.kt                 # مدل‌نمای مرکزی مدیریت تب‌ها، OCR، تم، صوت و چت
│   ├── screens/
│   │   ├── ScanScreen.kt                # اسکنر دوربین و گالری با ML Kit
│   │   ├── ManualInputScreen.kt         # تبدیل بلادرنگ دستی با جزیره مالی
│   │   ├── AssistantScreen.kt           # چت و گفتگوی هوشمند با جمنای
│   │   ├── HistoryScreen.kt             # نمایش و فیلتر سوابق مالی
│   │   ├── SettingsScreen.kt            # تنظیمات تم، تایپوگرافی، صدا و حساب
│   │   └── NetworkSettingsScreen.kt     # صفحه اختصاصی تنظیمات پیشرفته شبکه و DNS
│   └── theme/
│       ├── AppTypographyConfig.kt       # موتور داینامیک فونت، سایز و رنگ متن
│       ├── Color.kt                     # پالت رنگ‌های پایه
│       ├── Glassmorphism.kt             # کامپوننت‌های شیشه‌ای، کارت‌ها، قلم‌موها و انیمیشن
│       ├── Theme.kt                     # نقطه ورود Composable تم با LocalProviderها
│       ├── ThemeMode.kt                 # تعاریف پوسته‌های ۸گانه و کالراسکیماهای روز/شب
│       └── Type.kt                      # تایپوگرافی پایه متریال
└── util/
    ├── PersianNumberUtil.kt             # محاسبات ریاضی ریال/تومان، تبدیل حروفی و فرمت اعداد
    ├── SpeechHelper.kt                  # دستیار صوتی (Text-To-Speech و Voice Recognition)
    ├── LiveVoiceManager.kt              # موتور مکالمه صوتی پیوسته با هوش مصنوعی
    ├── GeminiChatService.kt             # ارتباط با Google Generative Language API
    ├── ThemePreferencesManager.kt      # ذخیره‌سازی ترجیحات تم، دارک‌مود و فونت در SharedPreferences
    └── UserApiKeyManager.kt             # مدیریت امن کلیدهای اختصاصی API جمنای کاربر
```

---

## ۲. مشخصات هسته شبکه و رفع تحریم (Anti-Sanction Network Engine)

### ۲.۱. ساختار تنظیمی `NetworkSettings`
```kotlin
enum class NetworkBypassMode(val displayName: String, val subtitle: String) {
    DNS("سامانه ضدتحریم DNS", "دور زدن تحریم‌های گوگل با سرورهای هوشمند شکن، الکترو و ۴۰۳"),
    PROXY("پروکسی اختصاصی", "هدایت ترافیک از طریق پورت محلی V2Ray، کلش یا سرور SOCKS5/HTTP"),
    DIRECT("اتصال مستقیم", "بدون تغییر دی‌ان‌اس یا پروکسی (اینترنت عادی دستگاه)")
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

### ۲.۲. کلاینت OkHttp یکپارچه
در `AppNetworkManager.kt`:
1. اگر `bypassMode == DNS`: پروکسی غیرفعال است (`NO_PROXY`) و از کلاس داخلی `CustomServerDns` با پروتکل UDP پورت ۵۳ و فالبک TCP پورت ۵۳ برای ریزالو آی‌پی‌های گوگل استفاده می‌شود.
2. اگر `bypassMode == PROXY`: دی‌ان‌اس سیستم حفظ شده و ترافیک به سوکت SOCKS5 یا HTTP مشخص‌شده ارسال می‌گردد.
3. در صورت تغییر تنظیمات، کش DNS بلافاصله باطل شده و کلاینت مجدداً نمونه‌سازی می‌شود.

### ۲.۳. الگوریتم تست اتصال و پینگ واقعی جمنای
```kotlin
suspend fun testConnection(context: Context): ConnectionTestResult {
    // ارسال پروب زنده به اندپوینت رسمی مدل‌های جمنای
    val testUrl = "https://generativelanguage.googleapis.com/v1beta/models"
    // بررسی دقیق پاسخ:
    // کد ۴۰۳ یا پیام‌های User location is not supported و PERMISSION_DENIED نشانه تحریم فعال هستند.
    // کدهای ۲۰۰، ۴۰۰ (نیازمند کلید API) یا ۴۰۴ نشانه باز بودن کامل ارتباط و دور زدن تحریم هستند.
    // زمان تاخیر بر حسب میلی‌ثانیه اندازه‌گیری و بدون تقلب گزارش می‌شود.
}
```

---

## ۳. موتور پردازش OCR رسید بانکی (`ReceiptOcrProcessor.kt`)

1. **مدل ML Kit:** استفاده از `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)` برای پردازش سریع آفلاین بر روی فریم‌های تصویر دوربین و عکس‌های گالری.
2. **الگوهای منظم ارقام (Regex Patterns):**
   - تطبیق الگوهای `\d{1,3}([,،\s]\d{3})+` جهت شناسایی ارقام تفکیک‌شده سه‌رقمی.
   - فیلتر کردن تاریخ‌ها، شماره کارت‌ها (۱۶ رقمی)، شماره شبا (IR) و شماره پیگیری.
   - جستجوی برچسب‌های متنی کلیدی در خطوط مجاور: «مبلغ»، «ریال»، «تومان»، «پرداخت»، «قابل پرداخت»، «جمع کل».
3. **تخصیص ضریب اطمینان (Confidence Scoring):**
   - وجود برچسب مبلغ نزدیک عدد: +۴۰ امتیاز
   - وجود کلمه ریال یا تومان: +۳۰ امتیاز
   - اندازه قلم بزرگتر در رسید (BoundingBox): +۲۰ امتیاز
   - استخراج تمام کاندیداها با قابلیت سوئیچ و انتخاب دستی توسط کاربر در UI.

---

## ۴. موتور ریاضی تبدیل ریال به تومان (`PersianNumberUtil.kt`)

- **فرمول پایه:** $\text{تومان} = \lfloor \text{ریال} / 10 \rfloor$؛ باقیمانده به صورت اعشار یا خرده‌ریال نمایش داده می‌شود.
- **تبدیل حروفی به فارسی:**
  - تفکیک طبقات عددی: هزار، میلیون، میلیارد، تریلیون، کادریلیون.
  - پیوند هوشمند با حرف عطف «و» و نگارش بدون ابهام در انتهای عبارت با پسوند «تومان تمام».
  - پشتیبانی کامل از تبدیل معکوس (تومان به ریال با ضرب در ۱۰).

---

## ۵. سیستم شخصی‌سازی بصری و تایپوگرافی (`AppTypographyConfig.kt`)

### ۵.۱. فونت‌های بومی نصب‌شده
- **وزیرمتن (`vazirmatn.ttf`):** قلم مدرن و رسمی فارسی.
- **مرکزی متن (`markazi_text.ttf`):** قلم مطبوعاتی، سنتی و اداری.
- **روبیک (`rubik.ttf`):** قلم هندسی با گوشه‌های نرم.
- **قلم سیستم و ماشین‌تحریر:** برای سازگاری حداکثری.

### ۵.۲. مقیاس‌پذیری متن
تولید داینامیک شیء `Typography` متریال ۳ در تابع `createCustomTypography` با اعمال ضریب مقیاس:
$$\text{ScaledSp} = \text{BaseSp} \times \text{scale}$$
(مقیاس بین ۰.۸۵ تا ۱.۳۰ با مقادیر از پیش‌تعیین‌شده ۸۸٪، ۱۰۰٪، ۱۱۵٪ و ۱۳۰٪).

### ۵.۳. پالت‌های تم ۸گانه
هر تم در `ThemeMode.kt` دو شیء مستقل `darkColorScheme` و `lightColorScheme` با کنتراست ارگونومیک (کاهش خستگی چشم و حذف سفیدی زننده) دارد.  
کارت‌ها از طریق `GlassCard` و لایه‌های پس‌زمینه از طریق `GlassBackground` به متغیر `LocalIsDarkTheme` گوش فرا می‌دهند.

---

## ۶. پایداری تسک و جلوگیری از کلونینگ ناخواسته
در `AndroidManifest.xml`:
```xml
<activity
    android:name=".MainActivity"
    android:exported="true"
    android:launchMode="singleTask"
    android:taskAffinity=""
    android:label="@string/app_name"
    android:theme="@style/Theme.MyApplication">
    <intent-filter>
        <action android:name="android.intent.action.MAIN" />
        <category android:name="android.intent.category.LAUNCHER" />
    </intent-filter>
</activity>
```
این پیکربندی مانع از باز شدن پنجره‌های تکراری و تداخل با قابلیت‌های Dual Apps رابط‌های شیائومی، سامسونگ و هواوی می‌گردد.

---

## ۷. نیازمندی‌های بیلد و وابستگی‌های Gradle (`build.gradle.kts`)
- `androidx.compose.material3:material3`
- `androidx.room:room-runtime`, `room-ktx`, `room-compiler` (KSP)
- `com.google.mlkit:text-recognition:16.0.1`
- `com.squareup.okhttp3:okhttp:4.12.0`
- `androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7`
- `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1`
- ابزار فونت: `font-util` جهت درج مستقیم فونت‌های گوگل در `app/src/main/res/font/`.
