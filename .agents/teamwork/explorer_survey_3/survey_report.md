# گزارش جامع بررسی معماری آزمون و زیرساخت بیلد پروژه «ریال‌خوان»
## Comprehensive Test Strategy, Build Environment & ARTEMIS Verification Survey Report
**تاریخ:** ۳ اکتبر ۲۰۲۶  
**شناسه عامل:** `teamwork_preview_explorer` (`explorer_survey_3`)  
**نسخه پروژه:** RialKhan 2.0.0 (Native Android / Kotlin / Jetpack Compose)

---

## ۱. خلاصه‌ی مدیریتی (Executive Summary)

این گزارش تحلیلی به بررسی عمیق و نقشه‌برداری جامع از الزامات تست، تضمین کیفیت، بیلد گریدل، و اعتبارسنجی خودکار پروژه «ریال‌خوان» بر اساس اسناد مرجع (`ORIGINAL_REQUEST.md`, `TEST_PLAN.md`, `SPEC.md`, `TASKS.md`, `PRD.md`) و محیط واقعی سیستم توسعه می‌پردازد.

شش حوزه کلیدی مورد بررسی عبارتند از:
1. **ماتریس آزمون‌های ریاضی و بردارهای محاسباتی پولی:** پوشش کامل مقادیر مرزی از صفر، اعداد خرد زیر یک تومان، مبالغ متداول، اسناد بانکی و املاک میلیاردی، تا تریلیون و کادریلیون، تبدیل ارقام فارسی/عربی، و جداسازی سه‌رقمی.
2. **سناریوهای آزمون OCR رسیدهای بانکی:** سازوکار دقیق فیلتر کردن شماره کارت‌های ۱۶ رقمی، تاریخ‌های شمسی/میلادی، شماره شبا، شماره‌های پیگیری، و سیستم وزن‌دهی ضریب اطمینان (Confidence Scoring) برای مبالغ چندکاندیدایی.
3. **پروب آزمون زنده ضدتحریم (Live Ping Probe):** پروتکل ارتباطی با اندپوینت جمنای، ریزالو دی‌ان‌اس اختصاصی UDP/TCP پورت ۵۳، پروکسی SOCKS5/HTTP، و الزام اکید به گزارش صادقانه خطای ۴۰۳ تحریم جغرافیایی بدون فیک‌سازی.
4. **معماری سوئیت‌های آزمون JUnit:** ساختار فایل‌های تست واحد بر بستر JVM، متدهای تست اختصاصی، فیک‌های سبک داده، و اعتبارسنجی کدهای ریال‌خوان.
5. **محیط بیلد و گریدل (Gradle Kotlin DSL):** نیازمندی‌های نسخه‌های SDK (حداقل ۲۴، هدف و کامپایل ۳۵/۳۶)، سازگاری با OpenJDK 17 نصب‌شده، کش‌های موجود گریدل، و دستورات رسمی `testDebugUnitTest` و `assembleDebug`.
6. **آمادگی برای تست سخت‌افزاری و اتوماسیون هوشمند ARTEMIS:** استراتژی Dynamic-First برای مکان‌یابی المان‌های کامپوز، تحلیل دستگاه متصل فعلی (کشف باگ عدم تطابق SDK در دیوایس API 19 متصل)، و الزامات تست سناریوهای SingleTask و جلوگیری از کلونینگ Dual Apps.

---

## ۲. ماتریس آزمون‌های ریاضی و بردار‌های تبدیل (Mathematical Test Matrix Vectors)

### ۲.۱. جدول رسمی بردارهای تبدیل مالی (برگرفته از TEST_PLAN.md و توسعه‌یافته)

| ردیف | ورودی ریال (عددی یا رشته) | خروجی تومان مورد انتظار | نگارش حروفی فارسی مورد انتظار | نوع حالت لبه / توضیح سناریو |
| :---: | :--- | :--- | :--- | :--- |
| **V1** | `0` یا `۰` | `0` تومان | «صفر تومان تمام» | مقدار مرزی صفر مطلق |
| **V2** | `5` یا `۵` | `0.5` یا `خرد` | «نیم تومان (پنج ریال)» | خرد زیر یک تومان رسمی |
| **V3** | `10` یا `۱۰` | `1` تومان | «یک تومان تمام» | مینیمم واحد رسمی شمارش پولی |
| **V4** | `15` | `1.5` | «یک تومان و پنج ریال» | مبلغ غیرقابل تقسیم با باقیمانده اعشاری |
| **V5** | `50,000` | `5,000` تومان | «پنج هزار تومان تمام» | تبدیل اسکناس متداول ۵۰ هزار ریالی |
| **V6** | `1,000,000` | `100,000` تومان | «یکصد هزار تومان تمام» | تراکنش خرد فروشگاهی دستگاه کارتخوان |
| **V7** | `15,000,000` | `1,500,000` تومان | «یک میلیون و پانصد هزار تومان تمام» | فاکتور خرید متداول سوپرمارکت و میادین |
| **V8** | `1,000,000,000` | `100,000,000` تومان | «یکصد میلیون تومان تمام» | سقف انتقال روزانه ساتنا یا پایا |
| **V9** | `12,500,000,000` | `1,250,000,000` تومان | «یک میلیارد و دویست و پنجاه میلیون تومان تمام» | معاملات ملکی و خودرو (عبور از سقف ۳۲ بیتی سرریز Int) |
| **V10** | `1,000,000,000,000` | `100,000,000,000` تومان | «یکصد میلیارد تومان تمام» | اسناد کلان مالی، گمرکی و بازرگانی (سطح تریلیون ریال) |
| **V11** | `1,000,000,000,000,000` | `100,000,000,000,000` تومان | «یکصد تریلیون تومان تمام» | سطح تریلیون تومان / پتا ریال |
| **V12** | `10,000,000,000,000,000` | `1,000,000,000,000,000` تومان | «یک کادریلیون تومان تمام» | سقف مقیاس کادریلیون (Quadrillion Scale) |
| **V13** | `-50,000` | `-5,000` تومان | «منفی پنج هزار تومان تمام» | مبالغ منفی (بستانکار / برگشت تراکنش) |
| **V14** | `0000100` | `10` تومان | «ده تومان تمام» | صفرهای پیشین (Leading Zeros) |
| **V15** | `۲,۵۰۰,۰۰۰ ریال` | `250,000` تومان | «دویست و پنجاه هزار تومان تمام» | ارقام فارسی با جداکننده و برچسب ریال |
| **V16** | `٢٥٠٠٠٠٠` | `250,000` تومان | «دویست و پنجاه هزار تومان تمام» | ارقام عربی شرقی (Eastern Arabic) |

### ۲.۲. الزامات محاسباتی و نکات مهندسی ضدخطا
1. **استفاده اجباری از `Long` به جای `Int`:**
   - در کاتلین حداکثر مقدار `Int` برابر `2,147,483,647` است. هر مبلغ ریالی بالاتر از ۲.۱۴ میلیارد ریال (مانند ردیف V9 با ۱۲.۵ میلیارد ریال) در صورت استفاده از `Int` منجر به سرریز حسابی (Integer Overflow) و تبدیل به مقادیر منفی نامعتبر خواهد شد. بنابراین تمام محاسبات پولی در `PersianNumberUtil` باید بر بستر `Long` (با ظرفیت تا ۹ کوینتیلیون) پیاده‌سازی شوند.
2. **الگوریتم تقطیع سه‌رقمی و نگارش حروفی:**
   - تبدیل طبقاتی عدد: `هزار`، `میلیون`، `میلیارد`، `تریلیون`، `کادریلیون`.
   - مدیریت حرف عطف «و»: پیوند بخش‌های غیرصفر بدون قرارگیری «و» در انتهای عبارت یا تکرار نامناسب.
   - پسوند اجباری: عبارت نهایی با پسوند دقیق «تومان تمام» خاتمه می‌یابد.
3. **نرمال‌سازی ارقام (Digit Normalization):**
   - جایگزینی کاراکترهای یونیکد فارسی `[\u06F0-\u06F9]` و عربی `[\u0660-\u0669]` با `0-9`.
   - حذف کامل جداکننده‌های هزارگان شامل کامای انگلیسی (`,`), کامای فارسی (`،` / `\u060C`)، جداکننده اعشار عربی (`٫` / `\u066B`)، و انواع فاصله‌ها (فاصله عادی، فاصله نشکن `\u00A0`، فاصله باریک `\u2009`).

---

## ۳. سناریوهای آزمون OCR رسیدهای بانکی (Bank Receipt OCR Test Scenarios)

### ۳.۱. سناریوهای اعتبارسنجی فیلترهای هوشمند

#### سناریو ۱: حفاظت در برابر شماره کارت بانکی (Card Number Shielding)
- **شرح آزمون:** کارت‌خوان‌ها شماره کارت ۱۶ رقمی مشتری را با الگوهای مختلف ثبت می‌کنند.
- **نمونه بردار ورودی:**
  ```text
  فروشگاه کوروش
  شماره کارت: 6037-9918-1234-5678
  مبلغ خرید: 2,500,000 ریال
  کد پیگیری: 894125
  ```
- **رفتار مورد انتظار:**
  - شماره ۱۶ رقمی `6037991812345678` بر اساس طول و الگوی ۴ تایی باید مستقیماً فیلتر شود.
  - این رقم هرگز نباید به عنوان مبلغ تراکنش به کاربر پیشنهاد گردد.
  - تنها مبلغ استخراجی معتبر: `۲,۵۰۰,۰۰۰ ریال` (`۲۵۰,۰۰۰ تومان`).

#### سناریو ۲: جلوگیری از اشتباه گرفتن تاریخ و زمان با مبلغ
- **نمونه بردار ورودی:**
  ```text
  تاریخ تراکنش: 1403/07/12
  زمان: 18:45:22
  پایانه: 98124018
  مبلغ: 350,000 ریال
  ```
- **رفتار مورد انتظار:**
  - تطبیق الگوهای تاریخ شمسی (`1[34]\d{2}[/-]\d{1,2}[/-]\d{1,2}` یا رقم ۸ رقمی شروع شونده با ۱۴۰) نباید به عنوان مبلغ `۱۴۰,۳۰۷,۱۲ ریال` تفسیر شود.
  - الگوی ساعت `18:45:22` به عنوان زمان نادیده گرفته شود.
  - مبلغ استخراجی معتبر: `۳۵۰,۰۰۰ ریال`.

#### سناریو ۳: محافظت در برابر شماره شبا (IBAN) و شماره ترمینال
- **نمونه بردار ورودی:**
  ```text
  شبا: IR120170000000123456789012
  شماره مرجع: 409182312019
  مبلغ: 12,000,000 RLS
  ```
- **رفتار مورد انتظار:**
  - شماره ۲۶ کاراکتری شبا با پیشوند `IR` فیلتر شود.
  - شماره مرجع ۱۲ رقمی به دلیل عدم برچسب مبلغ فیلتر یا دارای جریمه امتیازی شود.
  - مبلغ استخراجی معتبر: `۱۲,۰۰۰,۰۰۰ ریال` (`۱,۲۰۰,۰۰۰ تومان`).

#### سناریو ۴: فاکتورهای چندمبلغی با تخفیف، مالیات و مبلغ قابل پرداخت
- **نمونه بردار ورودی:**
  ```text
  فاکتور فروش کالا
  جمع اقلام: 5,000,000 ریال
  تخفیف نقدی: 500,000 ریال
  مالیات بر ارزش افزوده: 450,000 ریال
  مبلغ قابل پرداخت: 4,950,000 ریال
  ```
- **رفتار مورد انتظار:**
  - استخراج آرایه مرتب‌شده از تمام کاندیداها:
    1. کاندیدای برتر (هایلایت سبز/بنفش): `۴,۹۵۰,۰۰۰ ریال` به دلیل دارا بودن برچسب صریح «قابل پرداخت».
    2. کاندیدای دوم: `۵,۰۰۰,۰۰۰ ریال` (جمع اقلام).
    3. کاندیدای سوم: `۵۰۰,۰۰۰ ریال` با برچسب مشخص تخفیف.
    4. کاندیدای چهارم: `۴۵۰,۰۰۰ ریال` با برچسب مالیات.
  - امکان سوییچ سریع کاربر میان کاندیداها روی صفحه نمایش.

### ۳.۲. فرمول امتیازدهی ضریب اطمینان (Confidence Scoring Algorithm)
در کلاس `ReceiptOcrProcessor`:
- وجود کلمات کلیدی «مبلغ»، «قابل پرداخت»، «جمع کل»، «مبلغ تراکنش» در فاصله ۱ خطی: **+۴۰ امتیاز**
- وجود واحدهای ارزی «ریال»، «تومان»، «RLS»: **+۳۰ امتیاز**
- ارتفاع یا مساحت قلم بزرگ‌تر از میانگین فریم (بر اساس BoundingBox): **+۲۰ امتیاز**
- نزدیکی به برچسب‌های متناقض («شماره کارت»، «پیگیری»، «تاریخ»، «ترمینال»): **-۵۰ امتیاز یا فیلتر قطعی**

---

## ۴. نیازمندی‌های پروب آزمون زنده ضدتحریم (Anti-Sanction Live Ping Probe)

### ۴.۱. اصل عدم فیک‌سازی و صداقت در نمایش وضعیت تحریم
یکی از کلیدی‌ترین شاخص‌های پذیرش (Acceptance Criteria 3 و R3)، ارسال پروب واقعی به اندپوینت رسمی جمنای است:
`https://generativelanguage.googleapis.com/v1beta/models`

در صورت عدم استفاده از DNS ضدتحریم یا عدم اتصال پروکسی، سرورهای گوگل با دریافت آی‌پی ایران کد وضعیت `403 Forbidden` و متن پیام زیر را بازمی‌گردانند:
`"User location is not supported for the API use."` یا `"PERMISSION_DENIED"`

**قانون قطعی سیستم:**
- برنامه تحت هیچ شرایطی نباید این خطا را پنهان کند یا دکمه را سبز نشان دهد!
- پیام شفاف و صریح در کادر قرمز نمایش داده می‌شود:
  *«تحریم فعال است (کد ۴۰۳): سرور گوگل موقعیت آی‌پی را مسدود کرده است. لطفا یکی از سرورهای DNS شکن، الکترو یا پروکسی را فعال نمایید.»*

### ۴.۲. جدول حالات پروب و تحلیل پاسخ

| کد وضعیت HTTP | پیام دریافتی | تحلیل وضعیت | واکنش UI و وضعیت بج |
| :---: | :--- | :--- | :--- |
| **403** | `User location is not supported` | تحریم موقعیت جغرافیایی ایران فعال است | نمایش کادر قرمز رنگ هشدار تحریم با تاخیر اندازه‌گیری‌شده |
| **200** | لیست مدل‌ها | عبور موفق از تحریم و کلید معتبر | کادر سبز رنگ درخشان با تاخیر بر حسب ms (مثال: `135ms`) |
| **400** | `API key not valid` / `Missing API Key` | عبور موفق از تحریم (اندپوینت بدون تحریم پاسخ داده اما کلید خالی است) | کادر سبز/آبی با پیام ارتباط موفق با گوگل |
| **404** | `Resource not found` | عبور موفق از تحریم در سطح شبکه | کادر سبز رنگ |
| **Timeout** | `SocketTimeoutException` | انسداد پروتکل یا قطعی اینترنت | کادر نارنجی با هشدار تایم‌اوت ارتباط |
| **UnknownHost** | `UnknownHostException` | خطای ریزالو در سرور DNS | کادر قرمز با اعلام عدم دسترسی به سرور DNS |

### ۴.۳. معماری لایه DNS و فالبک سوکت
کلاس `CustomServerDns` که اینترفیس `okhttp3.Dns` را پیاده‌سازی می‌کند:
1. **ارسال اولیه بر بستر UDP (پورت ۵۳):** ایجاد `DatagramSocket` با مهلت زمانی ۳۰۰۰ میلی‌ثانیه به سمت سرورهای انتخابی (شکن: `178.22.122.100`، الکترو: `78.157.42.101`، ۴۰۳: `10.202.10.202`).
2. **فالبک فوری به TCP (پورت ۵۳):** در صورتی که اپراتور یا فایروال محلی پکت‌های UDP 53 را دراپ کند، برنامه بلافاصله یک `Socket` تی‌سی‌پی با پیشوند طول ۲ بایتی پکت استاندارد DNS باز کرده و ریزالو را به پایان می‌رساند.
3. **کش محلی ۱۰ دقیقه‌ای:** نگهداری رکوردهای پاسخ با ساختار `ConcurrentHashMap<String, CachedDnsEntry>` جهت ممانعت از ارسال پکت‌های مکرر و افزایش سرعت بارگذاری به زیر ۲۰ میلی‌ثانیه در درخواست‌های بعدی.

---

## ۵. معماری و سوئیت‌های آزمون خودکار JUnit

### ۵.۱. سوئیت‌های پیشنهادی و حوزه‌های اعتبارسنجی

```
app/src/test/java/com/example/
├── util/
│   ├── PersianNumberUtilTest.kt          # تست جامع ریاضی، ارقام، کلمات، و مقیاس کادریلیون
│   └── UserApiKeyManagerTest.kt          # تست اعتبارسنجی فرمت کلیدهای API جمنای
├── ocr/
│   └── ReceiptOcrProcessorTest.kt        # تست فیلترهای کارت، تاریخ، و محاسبه امتیاز اطمینان
├── network/
│   └── AppNetworkManagerTest.kt          # تست تفسیر کدهای پروب، تفکیک ۴۰۳، و پایداری کش DNS
└── theme/
    └── TypographyConfigTest.kt           # تست محدودسازی مقیاس قلم (۸۸٪ تا ۱۳۰٪)
```

### ۵.۲. نمونه پیاده‌سازی تست‌های واحد (تست‌های نمونه برای تیم پیاده‌سازی)

#### ۱. کلاس `PersianNumberUtilTest.kt`:
```kotlin
package com.example.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PersianNumberUtilTest {

    @Test
    fun testMathematicalTestMatrixVectors() {
        // V1: Zero Boundary
        assertEquals(0L, PersianNumberUtil.rialToToman(0L))
        assertEquals("صفر تومان تمام", PersianNumberUtil.numberToWordsTomans(0L))

        // V2: Sub-Toman fractional
        assertEquals("نیم تومان (پنج ریال)", PersianNumberUtil.formatRialsToWords(5L))

        // V3: Minimum official unit
        assertEquals(1L, PersianNumberUtil.rialToToman(10L))
        assertEquals("یک تومان تمام", PersianNumberUtil.numberToWordsTomans(1L))

        // V5: 50,000 Rials
        assertEquals(5_000L, PersianNumberUtil.rialToToman(50_000L))
        assertEquals("پنج هزار تومان تمام", PersianNumberUtil.numberToWordsTomans(5_000L))

        // V6: 1,000,000 Rials
        assertEquals(100_000L, PersianNumberUtil.rialToToman(1_000_000L))
        assertEquals("یکصد هزار تومان تمام", PersianNumberUtil.numberToWordsTomans(100_000L))

        // V7: 15,000,000 Rials
        assertEquals(1_500_000L, PersianNumberUtil.rialToToman(15_000_000L))
        assertEquals("یک میلیون و پانصد هزار تومان تمام", PersianNumberUtil.numberToWordsTomans(1_500_000L))

        // V8: 1,000,000,000 Rials
        assertEquals(100_000_000L, PersianNumberUtil.rialToToman(1_000_000_000L))
        assertEquals("یکصد میلیون تومان تمام", PersianNumberUtil.numberToWordsTomans(100_000_000L))

        // V9: 12,500,000,000 Rials (Testing 64-bit Long)
        assertEquals(1_250_000_000L, PersianNumberUtil.rialToToman(12_500_000_000L))
        assertEquals("یک میلیارد و دویست و پنجاه میلیون تومان تمام", PersianNumberUtil.numberToWordsTomans(1_250_000_000L))

        // V10: 1,000,000,000,000 Rials
        assertEquals(100_000_000_000L, PersianNumberUtil.rialToToman(1_000_000_000_000L))
        assertEquals("یکصد میلیارد تومان تمام", PersianNumberUtil.numberToWordsTomans(100_000_000_000L))

        // V12: 10 Quadrillion Rials
        assertEquals(1_000_000_000_000_000L, PersianNumberUtil.rialToToman(10_000_000_000_000_000L))
        assertEquals("یک کادریلیون تومان تمام", PersianNumberUtil.numberToWordsTomans(1_000_000_000_000_000L))
    }

    @Test
    fun testPersianAndArabicDigitNormalization() {
        val inputPersian = "۱۲,۵۰۰,۰۰۰"
        val inputArabic = "١٢٥٠٠٠٠٠"
        assertEquals(12_500_000L, PersianNumberUtil.parseCleanNumber(inputPersian))
        assertEquals(12_500_000L, PersianNumberUtil.parseCleanNumber(inputArabic))
    }
}
```

#### ۲. کلاس `ReceiptOcrProcessorTest.kt`:
```kotlin
package com.example.ocr

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptOcrProcessorTest {

    @Test
    fun testCardNumberShielding() {
        val textWithCard = "شماره کارت: 6037-9918-1234-5678 مبلغ: 2,500,000 ریال"
        val isFilteredCard = ReceiptOcrProcessor.isCardNumberPattern("6037-9918-1234-5678")
        assertTrue("Card number must be detected and shielded", isFilteredCard)
    }

    @Test
    fun testDateShielding() {
        val dateText = "1403/07/12"
        assertTrue("Solar date pattern must be shielded", ReceiptOcrProcessor.isDatePattern(dateText))
    }
}
```

#### ۳. کلاس `AppNetworkManagerTest.kt`:
```kotlin
package com.example.network

import org.junit.Assert.assertEquals
import org.junit.Test

class AppNetworkManagerTest {

    @Test
    fun testSanctionEvaluation() {
        // Code 403 must evaluate strictly to SANCTION_BLOCKED
        val result403 = AppNetworkManager.evaluateResponseStatus(403, "User location is not supported")
        assertEquals(ProbeStatus.SANCTION_BLOCKED, result403.status)

        // Codes 200, 400, 404 must evaluate to SUCCESS_UNBLOCKED
        val result200 = AppNetworkManager.evaluateResponseStatus(200, "{}")
        assertEquals(ProbeStatus.SUCCESS_UNBLOCKED, result200.status)

        val result400 = AppNetworkManager.evaluateResponseStatus(400, "API key not valid")
        assertEquals(ProbeStatus.SUCCESS_UNBLOCKED, result400.status)
    }
}
```

---

## ۶. بررسی محیط بیلد و پیکربندی Gradle Kotlin DSL

### ۶.۱. وضعیت سخت‌افزاری و نرم‌افزاری کشف‌شده در سیستم میزبان
در جریان کاوش میدانی، وضعیت زیر در سیستم میزبان استخراج گردید:
- **نسخه JDK موجود:** `BellSoft Liberica OpenJDK 17.0.20.1 LTS` در مسیر:
  `C:\Program Files\BellSoft\LibericaJDK-17-Full\`
  این نسخه تطابق ۱۰۰٪ با نیازمندی‌های Android Gradle Plugin 8.x و جاوا ۱۷ دارد.
- **مسیر رسمی Android SDK:**
  `C:\Users\edmon\AppData\Local\Android\Sdk`
- **پلتفرم‌های اندروید نصب‌شده در SDK:**
  - `android-26`, `android-29`, `android-30`, `android-34`, `android-35`, `android-36.1`, `android-37.0`
- **ابزارهای بیلد (Build-Tools) نصب‌شده:**
  - `34.0.0`, `36.0.0`
- **توزیع‌های آماده Gradle Wrapper در حافظه کش:**
  - `gradle-8.7-bin`, `gradle-8.9-bin` در مسیر `C:\Users\edmon\.gradle\wrapper\dists`
  - وجود فایل فیزیکی `gradle-wrapper.jar` در پروژه مجاور (`C:\Users\edmon\Desktop\azangoo v2.1\gradle\wrapper\gradle-wrapper.jar`)

### ۶.۲. ساختار و کانفیگ پیشنهادی بیلد گریدل

#### فایل `local.properties`:
```properties
sdk.dir=C\:\\Users\\edmon\\AppData\\Local\\Android\\Sdk
```

#### فایل `gradle/wrapper/gradle-wrapper.properties`:
```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.7-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

#### فایل `settings.gradle.kts`:
```kotlin
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "RialKhan"
include(":app")
```

#### فایل `build.gradle.kts` ریشه:
```kotlin
plugins {
    id("com.android.application") version "8.7.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    id("com.google.devtools.ksp") version "2.0.20-1.0.25" apply false
}
```

#### فایل `app/build.gradle.kts`:
```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.example.rialkhan"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.rialkhan"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "2.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Navigation & Lifecycle
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Room Database
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    // ML Kit Text Recognition
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Networking
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
```

### ۶.۳. فرامین اجرای تست و بیلد نهایی
1. **اجرای تست‌های واحد در ترمینال:**
   ```bash
   ./gradlew :app:testDebugUnitTest
   ```
2. **بیلد پکیج APK نسخه دیباگ:**
   ```bash
   ./gradlew :app:assembleDebug
   ```
   خروجی فایل APK در مسیر زیر تولید خواهد شد:
   `app/build/outputs/apk/debug/app-debug.apk`

---

## ۷. آمادگی برای تست و اتوماسیون هوشمند ARTEMIS

### ۷.۱. استراتژی مکان‌یابی المان‌ها (Dynamic-First, Coordinate-Fallback)
مطابق با قوانین جهانی تست موبایل ARTEMIS، تست‌های UI باید مقاوم در برابر تغییر رزولوشن و جابجایی پیکسل‌ها باشند. در فریم‌ورک Jetpack Compose، تمامی تعاملات باید بر بستر `testTag` استاندارد نام‌گذاری شوند تا عامل خودکار ARTEMIS (اعم از Flash یا Pro) بتواند به سرعت درخت المان‌ها را بدون نیاز به هاردکد کردن مختصات لمسی کشف کند.

#### جدول شناسه تگ‌های الزامی المان‌های کامپوز:
| شناسه TestTag | کامپوننت مقصد | هدف در تست خودکار ARTEMIS |
| :--- | :--- | :--- |
| `tag_nav_scan` | تب اسکن دوربین | ناوبری به صفحه اسکنر رسید |
| `tag_nav_manual` | تب ورود دستی | ناوبری به ماشین‌حساب و ورودی دستی |
| `tag_nav_assistant` | تب دستیار هوش مصنوعی | ناوبری به چت و گفتگوی جمنای |
| `tag_nav_history` | تب تاریخچه | مشاهده تراکنش‌های ثبت‌شده |
| `tag_nav_settings` | تب تنظیمات | ورود به تغییر تم، شبکه و کلید API |
| `tag_input_amount_field` | فیلد ورود مبلغ دستی | تایپ مستقیم مبالغ میلیاردی و تریلیونی |
| `tag_quick_add_100k` | دکمه سریع +۱۰۰ هزار | افزودن فوری مبلغ |
| `tag_quick_add_1m` | دکمه سریع +۱ میلیون | افزودن فوری مبلغ |
| `tag_quick_add_10m` | دکمه سریع +۱۰ میلیون | افزودن فوری مبلغ |
| `tag_floating_island` | جزیره مالی معلق | بررسی حضور کامپوننت شناور |
| `tag_toman_display` | متن تومان درشت | اعتبارسنجی خروجی بلادرنگ تبدیل |
| `tag_words_display` | نگارش حروفی فارسی | اعتبارسنجی انطباق با جدول ماتریس |
| `tag_btn_copy` | دکمه کپی جزیره مالی | بررسی اکشن کلیپ‌بورد |
| `tag_btn_speak` | دکمه گوینده صوتی | بررسی فعال‌سازی TTS |
| `tag_btn_ping_test` | دکمه تست اتصال جمنای | تریگر کردن پروب زنده در تب شبکه |
| `tag_ping_status_badge` | نشانگر وضعیت پینگ | استخراج وضعیت کادر (قرمز برای ۴۰۳، سبز برای ۲۰۰) |
| `tag_ocr_candidate_chip` | چیپ مبالغ کاندیدا در اسکن | انتخاب دستی مبلغ استخراج‌شده |

### ۷.۲. کشف بحرانی سخت‌افزاری و هشدار ناسازگاری دیوایس متصل فعلی (Device Telemetry Caveat)
در حین کاوش با دستور `adb devices -l`، دستگاه زیر کشف گردید:
- شناسه سخت‌افزاری: `6517e41c`
- سازنده و مدل: `HiMI UFI`
- نسخه اندروید سیستم‌عامل: `4.4.4 (KitKat)`
- سطح API: **API 19**

**⚠️ تحلیل مخاطره بحرانی (Critical Blocker Analysis):**
- مشخصات صریح معماری ریال‌خوان در `SPEC.md` و الزامات مدرن Jetpack Compose، حداقل نسخه اندروید را **`minSdk = 24`** (Android 7.0 Nougat) تعیین کرده است.
- در صورتی که فایل APK ریال‌خوان با `minSdk = 24` روی دستگاه `6517e41c` (که API 19 است) نصب شود، با خطای صریح زیر از جانب سیستم‌عامل مواجه شده و نصب لغو می‌گردد:
  ```
  INSTALL_FAILED_OLDER_SDK: Failed to parse package: Requires newer sdk version 24 (current version is 19)
  ```
- **راهکار و توصیه اجرایی:**
  برای تست روی سخت‌افزار واقعی یا شبیه‌ساز، کاربر یا محیط اتوماسیون باید یک گوشی اندروید نسخه ۷ به بالا (مانند گوشی سامسونگ ذکر شده در دستور کار اصلی یا یک ایمولاتور AVD اندروید با API 34/35) متصل کند.

### ۷.۳. راستی‌آزمایی پایداری تسک و مسدودسازی Dual Apps
برای اطمینان از صحت پیکربندی `android:launchMode="singleTask"` و `android:taskAffinity=""`:
- پس از نصب برنامه، با دستور زیر در خط فرمان می‌توان از تک‌پنجره‌ای بودن برنامه اطمینان حاصل نمود:
  ```bash
  adb shell dumpsys activity activities | findstr "com.example.rialkhan"
  ```
- باز کردن مکرر برنامه از طریق اینتنت لانچر نباید تسک جدیدی در استک اندروید ایجاد کند.

---

## ۸. جمع‌بندی و نتیجه‌گیری (Conclusion)
تمام مشخصات مربوط به تست‌های ریاضی، فیلترهای استخراج OCR رسید بانکی، سامانه ضدتحریم و پروب شبکه، سوئیت‌های آزمون خودکار JUnit، محیط بیلد گریدل، و فریم‌ورک تست خودکار ARTEMIS استخراج شده و نقشه راه دقیق آن ترسیم گردید. پروژه از منظر معماری تست دارای شفافیت ۱۰۰٪ است و تیم توسعه می‌تواند فازهای ۱ تا ۶ را منطبق بر این نقشه پیاده‌سازی نماید.
