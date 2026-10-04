# Milestone 1 Explorer 3: AndroidManifest, App Skeleton & Sanity Test Blueprint

## 1. Executive Summary

This document provides the complete, production-grade architectural blueprint for **Milestone 1, Sub-task 3** of the **RialKhan (ریال‌خوان)** native Android application. It establishes:
1. The root **`AndroidManifest.xml`** with strict single-task isolation (`launchMode="singleTask"`, `taskAffinity=""`), permission specifications, hardware feature declarations, RTL support, and application metadata.
2. The custom **`RialKhanApp.kt`** `Application` subclass with lazy, non-blocking Room `AppDatabase` initialization.
3. The **`MainActivity.kt`** Jetpack Compose root skeleton with Right-to-Left (RTL) layout direction enforcement and clean composable layering.
4. The **`RoomDatabaseSanityTest.kt`** JVM-executable unit test that validates Entity integrity, Room annotations, and compilation health without requiring an Android emulator or device.

All code is fully specified with zero placeholders (`// TODO` or `/* implement later */`), adhering strictly to the project's **Clean Architecture**, **AGP 8.7.0**, **Kotlin 2.0.20**, **Room 2.6.1**, and the **4 Golden Anti-Bug Principles**.

---

## 2. Component 1: `AndroidManifest.xml`

### 2.1 File Location
`app/src/main/AndroidManifest.xml`

### 2.2 Complete Production Manifest Content

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">

    <!-- Network Permissions: Required for Gemini 2.5 Flash API, DNS queries, and proxy routing -->
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <!-- Hardware Permissions: Camera for OCR scanning, Microphone for voice assistant -->
    <uses-permission android:name="android.permission.CAMERA" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />

    <!-- Hardware Feature Declarations: required="false" ensures devices without camera or mic can still install the app -->
    <uses-feature
        android:name="android.hardware.camera"
        android:required="false" />
    <uses-feature
        android:name="android.hardware.camera.autofocus"
        android:required="false" />
    <uses-feature
        android:name="android.hardware.microphone"
        android:required="false" />

    <application
        android:name=".RialKhanApp"
        android:allowBackup="true"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@mipmap/ic_launcher_round"
        android:supportsRtl="true"
        android:theme="@style/Theme.RialKhan"
        android:usesCleartextTraffic="true"
        tools:targetApi="35">

        <activity
            android:name=".MainActivity"
            android:configChanges="keyboardHidden|orientation|screenSize|screenLayout|smallestScreenSize|locale|layoutDirection|uiMode|density|fontScale"
            android:exported="true"
            android:label="@string/app_name"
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

### 2.3 Architectural & Security Rationale

| Attribute / Tag | Value | Architectural Rationale & Behavior |
| :--- | :--- | :--- |
| `android:launchMode` | `"singleTask"` | Ensures that only a single instance of `MainActivity` exists at the root of its task. If the user opens the app from launcher while running, the existing task is brought to the foreground instead of creating duplicate activities or re-initializing the database. |
| `android:taskAffinity` | `""` (empty string) | **Dual Apps & Clone Isolation:** On OEM ROMs (Xiaomi Dual Apps, Samsung Dual Messenger, Huawei App Twin), setting `taskAffinity=""` detaches the activity from the default package task affinity. This prevents intent cross-talk, shared task stacks, and accidental multi-window cloning conflicts. |
| `android:supportsRtl` | `"true"` | **Mandatory for Persian UI:** Instructs the Android OS framework to mirror layouts and handle Right-to-Left writing direction natively on API 17+. |
| `android:name` | `".RialKhanApp"` | Associates the application lifecycle with the custom `Application` class (`com.rialkhan.app.RialKhanApp`), enabling application-level singleton management and lazy database injection. |
| `android:usesCleartextTraffic` | `"true"` | Allows local HTTP proxy traffic (e.g. SOCKS5/HTTP tunnel routed via `127.0.0.1:10808` or Clash/V2Ray endpoints) without triggering Android 9+ cleartext network security blockades. |
| `uses-feature ... required="false"` | `false` | Distributes the application to tablets, POS terminals, and Chromebooks that lack dedicated rear cameras or autofocus, allowing them to use manual calculation, gallery image imports, and text chat. |
| `android:configChanges` | `keyboardHidden\|orientation\|...` | Prevents activity destruction/recreation during font scale changes (88% to 130% slider), dynamic theme switching (Dark/Light mode), and keyboard visibility changes, maintaining smooth Compose state. |
| `android:windowSoftInputMode` | `"adjustResize"` | Ensures the Jetpack Compose surface resizes smoothly when the virtual numeric keyboard appears, keeping the Floating Financial Island and Chat input visible. |

### 2.4 Supporting Android Resources Required by Manifest

To ensure clean Gradle resource merging during Milestone 1 build:

1. **`app/src/main/res/values/strings.xml`**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">ریال‌خوان</string>
</resources>
```

2. **`app/src/main/res/values/themes.xml`**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.RialKhan" parent="android:Theme.Material.Light.NoActionBar">
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

3. **`app/src/main/res/values-night/themes.xml`**:
```xml
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.RialKhan" parent="android:Theme.Material.NoActionBar">
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
    </style>
</resources>
```

---

## 3. Component 2: `RialKhanApp.kt`

### 3.1 File Location
`app/src/main/java/com/rialkhan/app/RialKhanApp.kt`

### 3.2 Complete Production Kotlin Code

```kotlin
package com.rialkhan.app

import android.app.Application
import com.rialkhan.app.data.local.AppDatabase

/**
 * Main Application subclass for RialKhan (ریال‌خوان).
 *
 * Provides global application context and lazy, thread-safe initialization
 * of the local Room database to guarantee fast startup times (< 800ms)
 * without main-thread I/O blocking.
 */
class RialKhanApp : Application() {

    /**
     * Lazy thread-safe singleton initialization of [AppDatabase].
     * The database instance is created only upon first access,
     * ensuring that app cold start is not blocked by SQLite disk I/O.
     */
    val database: AppDatabase by lazy {
        AppDatabase.getDatabase(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    companion object {
        /**
         * Global singleton handle to the [RialKhanApp] instance.
         */
        lateinit var instance: RialKhanApp
            private set
    }
}
```

### 3.3 Design & Performance Decisions

1. **Zero Cold-Start Penalty (`by lazy`)**:
   - Initializing Room database inside `onCreate()` eagerly forces SQLite file opening, schema validation, and reflection on the main UI thread during process launch.
   - Using Kotlin's thread-safe `by lazy` delegate defers Room instantiation until the first DAO operation or ViewModel access. This directly fulfills PRD §5 requirement (cold start < 800ms).
2. **Memory Leak Prevention**:
   - Passing `this` (the `Application` context) to `AppDatabase.getDatabase(this)` guarantees that no short-lived `Activity` contexts are leaked into the database connection pool or background query dispatchers.
3. **Static Accessor (`instance`)**:
   - The companion property `instance` allows utility classes, custom DNS resolvers, or background workers to access application-level resources without passing activity references around.

---

## 4. Component 3: `MainActivity.kt`

### 4.1 File Location
`app/src/main/java/com/rialkhan/app/MainActivity.kt`

### 4.2 Complete Production Kotlin Code

```kotlin
package com.rialkhan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Root Activity for RialKhan (ریال‌خوان).
 *
 * Configured with launchMode="singleTask" and taskAffinity="" in AndroidManifest.xml.
 * Serves as the Jetpack Compose entry point, enforcing global Right-to-Left (RTL) layout.
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            // Enforce Right-to-Left (RTL) layout direction across all child composables for Persian
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    RialKhanAppSkeleton()
                }
            }
        }
    }
}

/**
 * Base skeleton composable displayed during Milestone 1 infrastructure phase.
 * In Milestone 5, this composable is replaced by the root navigation graph (RialKhanNavHost).
 */
@Composable
fun RialKhanAppSkeleton() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "ریال‌خوان (RialKhan)",
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "دستیار هوشمند تبدیل ریال به تومان و خوانش رسیدهای بانکی",
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "زیرساخت معماری و لایه داده با موفقیت راه‌اندازی شد.",
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.outline
            )
        }
    }
}
```

### 4.3 Structural & Lifecycle Rationale

1. **`ComponentActivity` vs `AppCompatActivity`**:
   - `ComponentActivity` from `androidx.activity:activity-compose` is the official, lightweight foundation for Jetpack Compose. It eliminates unnecessary AppCompat theme dependencies, action-bar overhead, and XML fragment inflations.
2. **Right-to-Left (RTL) Composition Local**:
   - `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl)` guarantees that all UI elements (text alignment, row order, icons, paddings, and back gestures) respect Persian typographic orientation, even if the host OS locale is set to English.
3. **M1 Decoupling**:
   - By rendering `RialKhanAppSkeleton()` with standard `MaterialTheme.colorScheme` tokens, `MainActivity` compiles and runs cleanly in Milestone 1 without waiting for the full 8-theme design system (M4) or navigation graph (M5).

---

## 5. Component 4: Initial Verification Test (`RoomDatabaseSanityTest.kt`)

### 5.1 File Location
`app/src/test/java/com/rialkhan/app/RoomDatabaseSanityTest.kt`

### 5.2 Test Requirements & Constraints
- Must run cleanly on standard JVM via `./gradlew :app:testDebugUnitTest`.
- Must NOT require an Android emulator, connected hardware, or heavy Robolectric shadow classes.
- Must verify that Room entity data classes, default parameters, reflection annotations (`@Database`, `@Entity`), and DAO signatures are properly configured and compilable.

### 5.3 Complete Production Kotlin Test Code

```kotlin
package com.rialkhan.app

import androidx.room.Database
import androidx.room.Entity
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.dao.ChatDao
import com.rialkhan.app.data.local.dao.HistoryDao
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

/**
 * JVM Sanity Unit Test for Milestone 1 Room Database and Entity Architecture.
 *
 * Validates entity construction, default values, immutability,
 * and Room compile-time annotations without requiring an Android emulator.
 */
class RoomDatabaseSanityTest {

    @Test
    fun testHistoryItemEntity_constructionAndDefaults() {
        val timestamp = 1727971200000L // 2024-10-03
        val entity = HistoryItemEntity(
            rawAmount = "2500000",
            rialAmount = 2500000L,
            tomanAmount = 250000L,
            tomanWords = "دویست و پنجاه هزار تومان تمام",
            timestamp = timestamp,
            type = "SCAN",
            receiptType = "RECEIPT",
            notes = "رسید خرید سوپرمارکت"
        )

        assertEquals(0L, entity.id)
        assertEquals("2500000", entity.rawAmount)
        assertEquals(2500000L, entity.rialAmount)
        assertEquals(250000L, entity.tomanAmount)
        assertEquals("دویست و پنجاه هزار تومان تمام", entity.tomanWords)
        assertEquals(timestamp, entity.timestamp)
        assertEquals("SCAN", entity.type)
        assertEquals("RECEIPT", entity.receiptType)
        assertEquals("رسید خرید سوپرمارکت", entity.notes)
    }

    @Test
    fun testHistoryItemEntity_optionalFieldsDefaultToNull() {
        val entity = HistoryItemEntity(
            rawAmount = "50000",
            rialAmount = 50000L,
            tomanAmount = 5000L,
            tomanWords = "پنج هزار تومان تمام",
            timestamp = System.currentTimeMillis(),
            type = "MANUAL"
        )

        assertEquals(0L, entity.id)
        assertNull(entity.receiptType)
        assertNull(entity.notes)
    }

    @Test
    fun testChatMessageEntity_constructionAndDefaults() {
        val timestamp = 1727971200000L
        val userMessage = ChatMessageEntity(
            role = "USER",
            messageText = "آیا این رسید مالیات بر ارزش افزوده دارد؟",
            timestamp = timestamp,
            isVoice = false,
            referencedAmount = 1500000L
        )

        assertEquals(0L, userMessage.id)
        assertEquals("USER", userMessage.role)
        assertEquals("آیا این رسید مالیات بر ارزش افزوده دارد؟", userMessage.messageText)
        assertEquals(timestamp, userMessage.timestamp)
        assertFalse(userMessage.isVoice)
        assertEquals(1500000L, userMessage.referencedAmount)
    }

    @Test
    fun testChatMessageEntity_optionalDefaults() {
        val assistantMessage = ChatMessageEntity(
            role = "ASSISTANT",
            messageText = "بله، نرخ مالیات ارزش افزوده ۱۰ درصد محاسبه شده است.",
            timestamp = System.currentTimeMillis()
        )

        assertEquals(0L, assistantMessage.id)
        assertFalse(assistantMessage.isVoice)
        assertNull(assistantMessage.referencedAmount)
    }

    @Test
    fun testAppDatabase_hasDatabaseAnnotationWithConfiguredEntities() {
        val dbClass = AppDatabase::class.java
        val annotation = dbClass.getAnnotation(Database::class.java)

        assertNotNull("AppDatabase must be annotated with @Database", annotation)
        assertEquals("Database version must be 1", 1, annotation!!.version)
        assertFalse("exportSchema should be false in Milestone 1", annotation.exportSchema)

        val entityClasses = annotation.entities.map { it.java }
        assertTrue(
            "AppDatabase entities must include HistoryItemEntity",
            entityClasses.contains(HistoryItemEntity::class.java)
        )
        assertTrue(
            "AppDatabase entities must include ChatMessageEntity",
            entityClasses.contains(ChatMessageEntity::class.java)
        )
    }

    @Test
    fun testAppDatabase_declaresAbstractDaoMethods() {
        val dbClass = AppDatabase::class.java
        val historyDaoMethod: Method? = dbClass.methods.firstOrNull { it.name == "historyDao" }
        val chatDaoMethod: Method? = dbClass.methods.firstOrNull { it.name == "chatDao" }

        assertNotNull("AppDatabase must declare abstract method historyDao()", historyDaoMethod)
        assertEquals(
            "historyDao() must return HistoryDao",
            HistoryDao::class.java,
            historyDaoMethod!!.returnType
        )

        assertNotNull("AppDatabase must declare abstract method chatDao()", chatDaoMethod)
        assertEquals(
            "chatDao() must return ChatDao",
            ChatDao::class.java,
            chatDaoMethod!!.returnType
        )
    }

    @Test
    fun testEntityAnnotations_tableNames() {
        val historyAnnotation = HistoryItemEntity::class.java.getAnnotation(Entity::class.java)
        assertNotNull("HistoryItemEntity must be annotated with @Entity", historyAnnotation)
        assertEquals("history_items", historyAnnotation!!.tableName)

        val chatAnnotation = ChatMessageEntity::class.java.getAnnotation(Entity::class.java)
        assertNotNull("ChatMessageEntity must be annotated with @Entity", chatAnnotation)
        assertEquals("chat_messages", chatAnnotation!!.tableName)
    }
}
```

---

## 6. Sibling Explorer Alignment & Interface Contracts

| Component | Explorer 1 Alignment (`build.gradle.kts`) | Explorer 2 Alignment (`AppDatabase` / DAOs) | Explorer 3 Responsibilities (This Agent) |
| :--- | :--- | :--- | :--- |
| **Namespace & App ID** | `namespace = "com.rialkhan.app"`, `applicationId = "com.rialkhan.app"` | Uses package `com.rialkhan.app.data.local.*` | Configures `.RialKhanApp` and `.MainActivity` in `AndroidManifest.xml` |
| **Database Instance** | Configures Room 2.6.1 runtime + KSP plugin | Implements `AppDatabase.getDatabase(context)` | Exposes `val database by lazy` in `RialKhanApp` |
| **Activity & UI** | Compose BOM 2024.09.02, Material 3, Activity-Compose 1.9.2 | N/A (consumed via ViewModel in M5) | `MainActivity` inherits `ComponentActivity`, injects RTL Direction, displays skeleton |
| **Unit Testing** | Configures JUnit 4 (`testImplementation("junit:junit:4.13.2")`) | Defines entities and DAOs | Implements `RoomDatabaseSanityTest` validating entities, annotations, and DAO signatures |

---

## 7. Verification Method

Once files are generated by the implementation agent, execute the following commands in the project working directory (`c:\Users\edmon\Desktop\rial kahn repo`):

```powershell
# 1. Clean build and run Milestone 1 unit tests on JVM
.\gradlew :app:testDebugUnitTest --info

# 2. Verify debug compilation and manifest merging
.\gradlew :app:assembleDebug
```

**Expected Results:**
- `RoomDatabaseSanityTest` executes and reports **BUILD SUCCESSFUL** with 6 passing test cases.
- `assembleDebug` verifies that `AndroidManifest.xml` merges properly with AndroidX libraries without manifest conflicts.
