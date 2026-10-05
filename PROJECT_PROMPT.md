# مستندات و پرامپت جامع ساخت برنامه «ریال‌خوان» (RialKhan)

این فایل حاوی مشخصات کامل، ساختار معماری، وابستگی‌ها، مجوزها و پرامپت جامع اجرایی برای ساخت و توسعه پروژه در **Android Studio** می‌باشد.

---

## ۱. پرامپت جامع و اجرایی برای Android Studio / AI Agents

```markdown
یک اپلیکیشن کامل، تجاری و مدرن اندروید با نام «ریال‌خوان» (RialKhan) به زبان Kotlin و فریم‌ورک Jetpack Compose با معماری Clean MVVM و استانداردهای طراحی Material Design 3 برای مدیریت مبالغ ریال و تومان، تبدیل هوشمند صفرها، اسکن فاکتورها، دستیار هوش مصنوعی و پشتیبان‌گیری ابری بساز.

### الف) معماری کلی و تکنولوژی‌ها:
1. **زبان و رابط کاربری:**
   - زبان Kotlin 2.0+ با Jetpack Compose و Material 3.
   - پشتیبانی کامل از چینش راست‌به‌چپ (RTL)، پشتیبانی از تم‌های تیره و روشن (Dark/Light Mode).
   - ساختار بدون باگ چیدمان، کامپوننت‌های مدرن (NavigationBar, Card, OutlinedTextField, FilterChip, FloatingActionButton).

2. **پایگاه داده محلی (Room Database):**
   - استفاده از Room با KSP شامل دو جدول اصلی:
     - `history_table`: ثبت تراکنش‌ها، مبالغ به ریال، تومان، معادل حروفی، تاریخ و نام فروشگاه/یادداشت.
     - `chat_messages_table`: ثبت سوابق گفتگو با دستیار هوش مصنوعی به همراه نقش کاربر و جمنای.

3. **پردازش تصویر و بینایی ماشین (ML Kit OCR):**
   - ادغام `com.google.mlkit:text-recognition` برای استخراج ارقام از تصاویر فاکتور و رسیدهای کاغذی کارتخوان به صورت ۱۰۰٪ آفلاین و آنی.
   - الگوریتم هوشمند رگولار اکسپرشن (Regex) برای پاکسازی علائم پولی، جداکننده‌های کاما و رفع خطای صفرهای اضافه.

4. **احراز هویت یکپارچه (Single Login Session):**
   - ترکیب Google Credential Manager (`androidx.credentials`) و Firebase Auth (`firebase-auth`).
   - ایجاد یک نشست ورود واحد که همزمان چت هوش مصنوعی را بازگشایی کرده و پشتیبان‌گیری ابری در گوگل درایو را فعال می‌سازد.
   - امکان انتخاب اکانت‌های ذخیره‌شده در گوشی یا ورود دستی جیمیل.

5. **پشتیبان‌گیری ابری Google Drive:**
   - امکان ذخیره بسته پشتیبان اطلاعات در ۳ حالت: ۱) فقط درایو ۲) فقط حافظه گوشی ۳) همگام در هر دو.
   - امکان ایجاد خروجی فایل JSON و بازیابی (Restore) سریع اطلاعات.

6. **دستیار هوش مصنوعی جمنای (Gemini Assistant & Live):**
   - چت متنی کاملاً آزاد (Unrestricted) برای گفتگو پیرامون مسائل روزمره، محاسبه تخفیف و مالیات، تبدیل چک‌های صیادی و نگارش متن.
   - قابلیت گفتگوی زنده صوتی (Gemini Live) با گوی نورانی متحرک (Pulsing Animated Orb) واکنش‌گرا به بلندی صدای کاربر، همراه با تشخیص گفتار (SpeechRecognizer) و پاسخ‌دهی صوتی (Text-To-Speech).

---

### ب) ماژول‌ها و تب‌های برنامه:

#### ۱. تب اسکن رسید و فاکتور (OCR Scanner):
- امکان عکس‌برداری مستقیم یا انتخاب تصویر رسید از گالری.
- شامل دکمه‌های بارگذاری ۳ نمونه پیش‌فرض (رسید پوز، فاکتور بلند سوپرمارکت، چک صیادی).
- کادر تفکیک مبالغ پیشنهادی کاندیدا، تبدیل به تومان، محاسبه ۱۰٪ مالیات، تلفظ صوتی و دکمه کپی سریع.

#### ۲. تب تبدیل دستی و ماشین‌حساب (Manual Converter):
- سوییچ دوطرفه ریال به تومان و تومان به ریال.
- جداسازی ۳ رقمی خودکار ارقام (مثلاً: ۱۵,۰۰۰,۰۰۰).
- معادل‌سازی سریع به حروف فارسی (مثلاً: «یک میلیون و پانصد هزار تومان»).
- دکمه پخش صوتی تلفظ صحیح مبلغ، دکمه‌های سریع ۰۰ و ۰۰۰، و محاسبه گر ارزش افزوده و تخفیف.

#### ۳. تب سوابق و تاریخچه (History):
- نمایش کارت‌های زیبای تراکنش‌ها با برچسب زمان و نوع ورودی (اسکن/دستی).
- فیلد جستجوی زنده بر اساس مبالغ یا توضیحات.
- کارت آمار مجموع هزینه‌ها و مبالغ ثبت‌شده، با امکان حذف تکی یا پاکسازی کلی.

#### ۴. تب دستیار هوش مصنوعی و Gemini Live:
- قفل‌گشایی پس از ورود به حساب گوگل.
- محیط چت تعاملی با پیام‌های حباب‌دار، کپی و پخش صوتی پیام‌ها.
- دکمه شاخص شروع گفتگوی زنده (Gemini Live) با انیمیشن گوی نورانی و مکالمه مستمر صوتی.

#### ۵. تب حساب کاربری و همگام‌سازی (Google Sync):
- کارت وضعیت حساب با نمایش تصویر و نام کاربر.
- دکمه‌های ورود با Credential Manager و خروج ایمن.
- تنظیمات محل ذخیره‌سازی و دکمه‌های فوری بکاپ و ریستور.

#### ۶. تب راهنمای جامع صفرها و ترفندهای مالی (Guide):
- مرجع سریع تفاوت صفرهای ریال و تومان (حذف یک صفر در پایانه فروشگاه‌ها).
- راهنمای استاندارد چک صیادی و رفع ابهام در صفرهای میلیاردی و همت.
```

---

## ۲. وابستگی‌های Gradle (`app/build.gradle.kts`)

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.devtools.ksp)
    alias(libs.plugins.secrets)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aistudio.rialtoman.kwznep"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    // Jetpack Compose & Material 3
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // ML Kit Text Recognition (OCR)
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Room Database
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Auth & Credential Manager
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)

    // Image loading & Networking
    implementation(libs.coil.compose)
    implementation(libs.okhttp)
    implementation(libs.logging.interceptor)

    // Testing
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
```

---

## ۳. مجوزهای برنامه (`AndroidManifest.xml`)

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-feature android:name="android.hardware.camera" android:required="false" />
    <uses-feature android:name="android.hardware.microphone" android:required="false" />

    <uses-permission android:name="android.permission.CAMERA" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <uses-permission android:name="android.permission.GET_ACCOUNTS" />

    <application
        android:allowBackup="true"
        android:dataExtractionRules="@xml/data_extraction_rules"
        android:fullBackupContent="@xml/backup_rules"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.MyApplication">
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:theme="@style/Theme.MyApplication">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
```

---

## ۴. ساختار پوشه‌ها و پکیج‌های پیشنهادی (Project Structure)

```text
com.example/
├── MainActivity.kt
├── auth/
│   ├── GoogleSignInLauncher.kt
│   ├── GoogleDriveTokenSource.kt
│   ├── DriveTokenSource.kt
│   ├── CloudBackupEngine.kt
│   └── GoogleDriveSyncManager.kt
├── data/
│   ├── AppDatabase.kt
│   ├── HistoryEntity.kt
│   ├── HistoryDao.kt
│   ├── HistoryRepository.kt
│   ├── ChatMessageEntity.kt
│   ├── ChatDao.kt
│   └── GoogleDriveSyncManager.kt
├── ocr/
│   ├── CandidateAmount.kt
│   └── ReceiptOcrScanner.kt
├── ui/
│   ├── MainViewModel.kt
│   ├── components/
│   │   ├── CurrencyHighlightCard.kt
│   │   ├── GeminiLiveDialog.kt
│   │   └── GoogleSignInDialog.kt
│   ├── screens/
│   │   ├── ScanReceiptScreen.kt
│   │   ├── ManualConvertScreen.kt
│   │   ├── HistoryScreen.kt
│   │   ├── GeminiAssistantScreen.kt
│   │   ├── SyncAccountScreen.kt
│   │   └── GuideScreen.kt
│   └── theme/
│       ├── Color.kt
│       ├── Theme.kt
│       └── Type.kt
└── util/
    ├── PersianNumberUtil.kt
    ├── GeminiChatService.kt
    ├── LiveVoiceManager.kt
    └── SpeechHelper.kt
```
