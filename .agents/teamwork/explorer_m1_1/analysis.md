# تحلیل فنی و راهنمای جامع معماری بیلد Gradle پروژه ریال‌خوان (Milestone 1 Analysis)

## ۱. خلاصه اجرایی و ارزیابی محیط توسعه (Executive Summary & Host Assessment)

پس از بررسی جامع محیط سیستم‌عامل میزبان (Windows)، ابزارهای SDK و فایل‌های مرجع محلی در `C:\Users\edmon\Desktop\azangoo v2.1` و پوشه کاربری Gradle، وضعیت زیرساخت جهت راه‌اندازی بدون خطا تأیید گردید:

1. **نسخه جاوا (JDK):** کامپایلر جاوا `OpenJDK 17.0.20.1` روی سیستم فعال بوده و خروجی `java -version` پشتیبانی کامل از جاوا ۱۷ (پیش‌نیاز AGP 8.7.0) را تایید می‌کند.
2. **اندروید SDK:** مسیر SDK در `C:\Users\edmon\AppData\Local\Android\Sdk` مستقر است. پلتفرم هدف `android-35` و Build-Tools نسخه `34.0.0` و `36.0.0` به صورت نصب‌شده موجود می‌باشند.
3. **متغیرهای محیطی:** متغیرهای `ANDROID_HOME` و `ANDROID_SDK_ROOT` در محیط ویندوز ست نشده‌اند. بنابراین ایجاد فایل `local.properties` با مقدار `sdk.dir=C\:\\Users\\edmon\\AppData\\Local\\Android\\Sdk` برای بیلد Gradle کاملاً حیاتی و الزامی است.
4. **توزیع گریدل (Gradle 8.7):** بسته `gradle-8.7-bin` قبلاً در مسیر کش محلی `C:\Users\edmon\.gradle\wrapper\dists\gradle-8.7-bin` دانلود و کش شده است و گریدل نیازی به دانلود مجدد ندارد.
5. **ارتباط شبکه:** اتصال مستقیم به `dl.google.com` و `repo.maven.apache.org` روی پورت ۴۴۳ تست شده و بدون تحریم یا خطا متصل است.
6. **دستگاه فیزیکی متصل:** یک دستگاه با شناسه `6517e41c` از طریق ADB شناسایی و متصل است.

---

## ۲. مشخصات و محتوای دقیق فایل‌های ریشه (Root Build Configuration)

### ۲.۱. فایل `settings.gradle.kts`
این فایل مخازن پلاگین‌ها و وابستگی‌ها را مدیریت کرده و ماژول `:app` را در پروژه ثبت می‌نماید:

```kotlin
pluginManagement {
    repositories {
        google()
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

### ۲.۲. فایل ریشه `build.gradle.kts`
در ساختار نوین Gradle Kotlin DSL، پلاگین‌ها در سطح ریشه به همراه نسخه‌های مشخص با دستور `apply false` تعریف می‌شوند تا تمام ماژول‌ها از نسخه‌های هماهنگ استفاده نمایند:

```kotlin
// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    id("com.android.application") version "8.7.0" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
    id("com.google.devtools.ksp") version "2.0.20-1.0.25" apply false
}
```

### ۲.۳. فایل `gradle.properties`
تنظیمات حافظه JVM، پردازش موازی، فعال‌سازی کامل AndroidX و بهینه‌سازی کامپایلر کاتلین:

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
kotlin.incremental=true
```

### ۲.۴. فایل `local.properties` (حیاتی برای محیط ویندوز)
با توجه به اینکه متغیر محیطی `ANDROID_HOME` در سطح سیستم‌عامل ست نشده است، این فایل باید در ریشه پروژه قرار گیرد:

```properties
sdk.dir=C\:\\Users\\edmon\\AppData\\Local\\Android\\Sdk
```

---

## ۳. راه‌اندازی Gradle Wrapper و انتقال اسکریپت‌ها (Gradle Wrapper Setup)

### ۳.۱. فایل `gradle/wrapper/gradle-wrapper.properties`
پیکربندی گریدل رپر ۸.۷:

```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.7-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
```

### ۳.۲. روش انتقال باینری‌ها و اسکریپت‌های اجرایی
فایل باینری `gradle-wrapper.jar` و اسکریپت‌های `gradlew` و `gradlew.bat` در پروژه مجاور `C:\Users\edmon\Desktop\azangoo v2.1` موجود و سالم هستند. دستورات پاورشل برای کپی دقیق آن‌ها:

```powershell
# ایجاد پوشه گریدل رپر در صورت عدم وجود
New-Item -ItemType Directory -Force -Path "c:\Users\edmon\Desktop\rial kahn repo\gradle\wrapper"

# کپی فایل باینری gradle-wrapper.jar (۴۳,۴۵۳ بایت)
Copy-Item -Path "C:\Users\edmon\Desktop\azangoo v2.1\gradle\wrapper\gradle-wrapper.jar" -Destination "c:\Users\edmon\Desktop\rial kahn repo\gradle\wrapper\gradle-wrapper.jar" -Force

# کپی اسکریپت‌های اجرای گریدل
Copy-Item -Path "C:\Users\edmon\Desktop\azangoo v2.1\gradlew" -Destination "c:\Users\edmon\Desktop\rial kahn repo\gradlew" -Force
Copy-Item -Path "C:\Users\edmon\Desktop\azangoo v2.1\gradlew.bat" -Destination "c:\Users\edmon\Desktop\rial kahn repo\gradlew.bat" -Force
```

---

## ۴. پیکربندی کامل ماژول `app/build.gradle.kts`

### ۴.۱. نکات کلیدی معماری و سازگاری نسخه‌ها
1. **پلاگین جدید کامپایلر کامپوز در کاتلین ۲ (`org.jetbrains.kotlin.plugin.compose`):**  
   در کاتلین 2.0.20، کامپایلر کامپوز به صورت رسمی با کاتلین ادغام شده است. بنابراین **نباید** از تنظیم منسوخ‌شده `composeOptions { kotlinCompilerExtensionVersion = ... }` استفاده شود، زیرا این کار باعث ایجاد خطای تداخل یا نادیده گرفته شدن می‌شود. فعال‌سازی `buildFeatures { compose = true }` همراه با این پلاگین کافی است.
2. **تطابق KSP و Kotlin:**  
   نسخه `2.0.20-1.0.25` دقیقاً نسخه رسمی KSP برای کاتلین `2.0.20` است و با Room `2.6.1` به طور ۱۰۰٪ سازگار است.
3. **تطابق جاوا ۱۷ و jvmTarget:**  
   هر دو بخش `compileOptions` و `kotlinOptions` روی Java 17 تنظیم شده‌اند.

### ۴.۲. محتوای کامل `app/build.gradle.kts`

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.rialkhan.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.rialkhan.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi"
        )
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/licenses/**",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST"
            )
        }
    }
}

dependencies {
    // AndroidX Core & Lifecycle
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.2")

    // Jetpack Compose (BOM 2024.09.02)
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Room Database 2.6.1 + KSP
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Coroutines 1.8.1
    val coroutinesVersion = "1.8.1"
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutinesVersion")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:$coroutinesVersion")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutinesVersion")

    // OkHttp 4.12.0
    val okHttpVersion = "4.12.0"
    implementation("com.squareup.okhttp3:okhttp:$okHttpVersion")
    implementation("com.squareup.okhttp3:logging-interceptor:$okHttpVersion")

    // Gson 2.10.1
    implementation("com.google.code.gson:gson:2.10.1")

    // CameraX 1.3.4
    val cameraXVersion = "1.3.4"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")

    // Google ML Kit Text Recognition 16.0.1
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.arch.core:core-testing:2.2.0")
    testImplementation("androidx.room:room-testing:$roomVersion")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
```

### ۴.۳. فایل کمکی `app/proguard-rules.pro`
برای جلوگیری از هرگونه ارور در بیلد Release، ایجاد فایل `app/proguard-rules.pro` با محتوای زیر توصیه می‌شود:

```proguard
# RialKhan Proguard Rules
-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.room.Entity *;
    @androidx.room.Dao *;
}
-keep class com.google.mlkit.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
```

---

## ۵. چک‌لیست اعتبارسنجی بیلد (Verification Runbook)

پس از ایجاد فایل‌های فوق توسط ایجنت پیاده‌ساز، اعتبارسنجی از طریق دستورات زیر انجام خواهد شد:

1. **بررسی صحت نسخه گریدل و رپر:**
   ```powershell
   .\gradlew.bat -v
   ```
   *خروجی مورد انتظار:* نمایش نسخه Gradle 8.7 و JVM 17.0.20.1 بدون ارور.

2. **بررسی حل وابستگی‌ها و پیکربندی پروژه:**
   ```powershell
   .\gradlew.bat tasks --dry-run
   ```
   *خروجی مورد انتظار:* اجرای موفق ارزیابی تسک‌ها بدون خطای `ResolutionException` یا `PluginNotFoundException`.

3. **بررسی کامپایل اولیه و پردازش کدها با KSP:**
   ```powershell
   .\gradlew.bat :app:compileDebugKotlin
   ```
   *خروجی مورد انتظار:* کامپایل کدهای پروژه و تولید سورس‌های Room توسط KSP با موفقیت `BUILD SUCCESSFUL`.
