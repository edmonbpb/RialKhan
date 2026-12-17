plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  // Reads `app/google-services.json` and generates the OAuth/string resources the Google sign-in
  // classes ask for (`R.string.default_web_client_id` among them). Without it the Firebase route
  // cannot be configured at all, and the debug variant fails when its applicationId has no client.
  alias(libs.plugins.google.services)
}

// C-1 — the owner's Gemini key is a test key. It stays readable for debug installs (that is what
// it was handed over for) and is never packaged into a release again: measured before this line,
// `app-release-unsigned.apk` carried the live key once in its dex, so anyone who installed the
// shipped build could read it off the device and spend the owner's quota. The product decision is
// that every user brings their own key, so a release build must ship with no key at all rather than
// with somebody else's.
val packagedGeminiKey: String = rootProject.file(".env").takeIf { it.isFile }
    ?.readLines()
    ?.firstOrNull { it.startsWith("GEMINI_API_KEY=") }
    ?.substringAfter('=')
    ?.trim()
    ?.trim('"')
    .orEmpty()

// The account lane's Google door reads its web client id from `BuildConfig`, so the id is build
// configuration rather than a literal in a Kotlin file. It is derived from the very
// `app/google-services.json` the `com.google.gms.google-services` plugin reads to generate
// `R.string.default_web_client_id`, so the two Google doors in this app are configured from one file and
// cannot disagree about which client id they speak for. With no file, or one naming no client, the field is
// empty — and an empty field is what makes the lane's door report itself unconfigured instead of tapping
// into nothing. Read here, not from `R`, because a build script cannot see generated resources.
val googleWebClientId: String = project.file("google-services.json")
    .takeIf { it.isFile }
    ?.let { file ->
        runCatching {
            // Anchored to the `oauth_client` array, not "the first client_id in the file": this file
            // is edited by hand in the Google console, and a bare first-match would start returning an
            // unrelated client's id the day another one is added above this block — a wrong id here
            // disables the door silently or, worse, points it at somebody else's client. With no
            // `oauth_client` block at all the field stays empty and the door reports itself unconfigured.
            Regex("\"oauth_client\"\\s*:\\s*\\[\\s*\\{[^}]*?\"client_id\"\\s*:\\s*\"([^\"]+)\"")
                .find(file.readText())?.groupValues?.get(1)
        }.getOrNull()
    }
    ?.takeIf { it.isNotBlank() }
    .orEmpty()

android {
  namespace = "com.rialkhan.app"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.rialkhan.app"
    minSdk = 24
    targetSdk = 36
    // B-1 — PRD/SPEC name ۲.۱.۰ for the feature set this tree actually carries (vision scan,
    // sign-in gate, invoice card, chime), so the package now says the same as the docs. `dumpsys
    // package` on the phone is the check.
    versionCode = 2
    versionName = "2.1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // B-8 — this tree never contained an upload key: `my-upload-key.jks` was pointed at but never
  // existed, so `assembleRelease` died inside `validateSigningRelease` over a missing file, which read
  // like a broken build rather than a missing credential. Minting and keeping a release identity is
  // the owner's act, not something a build script may invent, so the release config is only created
  // when the keystore and both passwords are really present. Without them the release variant still
  // assembles — unsigned and therefore uninstallable — instead of failing with an unrelated error.
  val releaseKeystore = System.getenv("KEYSTORE_PATH")?.let { path -> file(path) }?.takeIf { it.exists() }
  // B-28 — the owner's credential file names the store password `KEYSTORE_PASSWORD` and the key
  // password `KEY_PASSWORD`, while this script read only `STORE_PASSWORD`/`KEY_PASSWORD`: one secret
  // under two names. Either name now fills its slot, and nothing is ever defaulted or invented here.
  val releaseStorePassword = System.getenv("STORE_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
  val releaseKeyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("KEYSTORE_KEY_PASSWORD")
  // The alias is not part of the app's identity: a key minted elsewhere (Android Studio, Play's own
  // upload-key wizard) names its entry whatever it likes, and a hardcoded «upload» would then make
  // this build die over a name rather than over a missing credential.
  val releaseKeyAlias = System.getenv("KEYSTORE_ALIAS") ?: "upload"

  // B-28 — a clone with no KEYSTORE_PATH stays unsigned-but-green, which is B-8's documented path; a
  // keystore that is on disk and cannot be unlocked is a knotted credential instead, and that state is
  // what produced BUILD SUCCESSFUL in 4s over nothing but `app-release-unsigned.apk`. The message names
  // variables only: a value, a length or a masked prefix would put the secret into the build log.
  val absentReleaseCredentials = listOfNotNull(
    if (releaseStorePassword == null) "STORE_PASSWORD (or KEYSTORE_PASSWORD)" else null,
    if (releaseKeyPassword == null) "KEY_PASSWORD (or KEYSTORE_KEY_PASSWORD)" else null,
  )
  val releaseSigningBlocked: String? =
    if (releaseKeystore != null && absentReleaseCredentials.isNotEmpty())
      "Release signing blocked, absent variables: ${absentReleaseCredentials.joinToString(", ")}"
    else null

  // Deferred into a task action on purpose, and not raised here at configuration time: the same message
  // stopped `:app:help`, `:app:assembleDebug` and `:app:testDebugUnitTest` — tasks that sign nothing —
  // so a half-sourced credential file blocked the project's whole verification path. Neither is a
  // `gradle.taskGraph.whenReady` listener enough: that listener exists only in the build that runs this
  // script, and `org.gradle.configuration-cache=true` here, so a reused cache entry replays the graph
  // without it and an unsigned release could go green again. An action travels inside the task, so it
  // fires exactly when the graph really runs release-signing work, on a stored and a loaded entry alike.
  // Do not move this check back up, and do not replace it with a build listener.
  // AGP names a variant task `<action><Variant>` with `<Variant>` the flavour plus the capitalised build
  // type, so the release artefacts are the tasks built from these actions over the `release` build type:
  // the two lifecycle entry points, the APK packager, the AAB packager (`packageReleaseBundle`), the
  // signing validator and the installer. Nothing else in the graph signs: `testReleaseUnitTest` and
  // `compileReleaseKotlin` carry the same build-type word but consume no credential.
  if (releaseSigningBlocked != null) {
    val blockedMessage = releaseSigningBlocked
    val releaseSigningActions = setOf("assemble", "bundle", "package", "validateSigning", "install")
    tasks.matching { task ->
      releaseSigningActions.any { action -> task.name.startsWith(action) } &&
        (task.name.endsWith("Release") || task.name.endsWith("ReleaseBundle"))
    }.configureEach {
      // Captures one String, so the action stays serializable into the configuration-cache entry.
      doFirst { error(blockedMessage) }
    }
  }

  signingConfigs {
    if (releaseKeystore != null && releaseStorePassword != null && releaseKeyPassword != null) {
      create("release") {
        storeFile = releaseKeystore
        storePassword = releaseStorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
      }
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/rk-debug.keystore")
      storePassword = "android"
      keyAlias = "rialkhan-debug"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      // W5 — the shipped APK is shrunk: the keep rules for this app's two reflective edges (Gson for
      // the Drive document and the Gemini JSON, Room for the local tables) live in
      // `proguard-rules.pro`, and resource shrinking drops what the kept code no longer references.
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.findByName("release")
      // An empty field is what makes «no key ships» true rather than a claim: the app falls back to
      // whatever the person typed in Settings, and with nothing typed the AI sections say so.
      buildConfigField("String", "GEMINI_API_KEY", "\"\"")
      buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
    }
    debug {
      // Keeps this build beside any other RialKhan install on a test phone: a distinct package,
      // a distinct launcher label (src/debug/res) and a distinct signing key.
      applicationIdSuffix = ".rkdev"
      signingConfig = signingConfigs.getByName("debugConfig")
      buildConfigField("String", "GEMINI_API_KEY", "\"$packagedGeminiKey\"")
      buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"$googleWebClientId\"")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  lint {
    // B-14 — measured, not assumed: with the configuration cache on, Gradle tries to serialize
    // `lintVitalAnalyzeRelease`, and that task's lint classpath resolves `*-desktop` variant
    // artifacts which do not exist in either repository (curl on
    // `.../material-icons-core-desktop/1.7.0/….pom` → HTTP 404 from dl.google.com and from Central).
    // That configuration-cache incompatibility is avoided by running release builds with
    // `--no-configuration-cache`, so the pre-release lint gate stays on.
    checkReleaseBuilds = true
    abortOnError = true
  }
  packaging {
    resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Secrets plugin reads .env / .env.example and exposes them through BuildConfig.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  // Declared per build type above. Left to the plugin, the same field would be generated for every
  // variant — which is exactly how the owner's test key reached a release package.
  ignoreList.add("GEMINI_API_KEY")
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

// LiteRT-LM (litert-api 2.4.1) brings androidx.lifecycle 2.10.0, whose Compose artifacts require
// Compose 1.9.0. The Compose BOM 2024.09.00 still constrains the core Compose groups to 1.7.0 on
// the compile classpath while the debug runtime resolves them to 1.9.0 (via ui-tooling), which
// crashes with NoSuchMethodError on FlowRow. Pin the four core groups to 1.9.0 everywhere;
// material3 and the icon artifacts stay on the BOM.
val composeCoreGroups = setOf(
    "androidx.compose.ui",
    "androidx.compose.foundation",
    "androidx.compose.animation",
    "androidx.compose.runtime",
)
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group in composeCoreGroups) {
            useVersion(libs.versions.composeCore.get())
        }
    }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))

  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)

  // Live receipt camera preview.
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)

  implementation(libs.gson)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.okhttp)

  // Offline Gemma — LiteRT-LM runs downloaded `.litertlm` models on device, and WorkManager keeps
  // those multi-gigabyte downloads resumable in the background. The runtime and downloader that use
  // these land in this feature; the entries here only put them on the classpath.
  implementation(libs.litertlm.android)
  implementation(libs.androidx.work.runtime.ktx)

  // Sign-in and the `drive.appdata` bearer token. Firebase's BoM keeps the auth library aligned
  // with whatever `google-services.json` describes; Play Services carries the account picker and the
  // Authorization API, which is the only supported way to get an app-folder token on device.
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.auth)
  implementation(libs.play.services.auth)

  // T-37 — Credential Manager owns the picker now: `GetSignInWithGoogleOption` asks Google for an id
  // token for this web client id, and `googleid` is the module that carries it. `credentials:1.5.0` has
  // no sign-in request type of its own (measured: no class whose name contains "SignIn" in its
  // `classes.jar`), and `credentials-play-services-auth` puts googleid at `<scope>runtime</scope>` in its
  // own POM, so the option classes are only on this module's compile path when declared here.
  // `play-services-auth` above is still not removable: `GoogleSignInLauncher.revokeGrants` and `signOut`
  // revoke and clear the legacy record through `GoogleSignIn`, and `GoogleDriveTokenSource` calls the
  // Authorization API inside it. Every transitive these three ask for is already in
  // `~/.gradle/caches/modules-2/files-2.1/` (biometric 1.1.0, annotation 1.8.1, googleid 1.1.0 and 1.1.1,
  // play-services-identity-credentials 16.0.0-alpha02, -auth-blockstore 16.4.0, -fido 21.0.0), which is
  // why this resolves with no network.
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.androidx.biometric)

  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)

  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)

  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)

  "ksp"(libs.androidx.room.compiler)
}
