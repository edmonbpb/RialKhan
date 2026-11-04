# Wave 3 contract — remove the anti-sanction DNS methods from the app entirely

Owner instruction, 2026-11-05: «روشهای ضد تحریم دی‌ان‌اس را به کل از برنامه حذف کن چون کار نمیکنند».
Measured on his own handset the same evening, with a working Germany tunnel already up: the app still
failed with «سرورهای دی‌ان‌اسِ ضدتحریم پاسخ ندادند» because its OkHttp client is built with
`.dns(antiSanctionDns)` and the default mode is `DnsMode.SHECAN`. A tunnel that works is broken by our
own resolver. Removing the resolver is therefore the fix, not a workaround.

Binding for every agent. NO Gradle, NO adb, NO git, NO device work. Only edit the files your dispatch
names. Persian strings: ی U+06CC, ک U+06A9, ZWNJ U+200C — the controller runs `tools/rtl_integrity.py`.

## Decision frozen for this wave (controller's call, reversible by the owner)

1. **The in-app proxy settings STAY** (HTTP/SOCKS5, host/port/credentials). They are a different
   mechanism from DNS and were not what the owner rejected.
2. **Name change, done properly:** `data/network/DnsConfig.kt` is deleted and replaced by
   `data/network/NetworkConfig.kt`. No deprecated aliases, no compatibility shims.
3. Everything DNS-resolver-related is deleted, including the wording that blames or defends the
   anti-sanction resolvers.

## Frozen target API (all agents code against this, nobody invents a variant)

```kotlin
// app/src/main/java/com/rialkhan/app/data/network/NetworkConfig.kt
package com.rialkhan.app.data.network

enum class ProxyType(val titleFa: String, val defaultPort: Int) {
    HTTP("پروکسی HTTP", 8080),
    SOCKS5("پروکسی SOCKS5", 10808),
}

data class NetworkConfig(
    val proxyEnabled: Boolean = false,
    val proxyHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val proxyType: ProxyType = ProxyType.SOCKS5,
    val proxyUser: String = "",
    val proxyPass: String = "",
) {
    val hasProxyCredentials: Boolean
        get() = proxyEnabled && proxyUser.isNotBlank() && proxyPass.isNotBlank()
}
```

```kotlin
// AppNetworkManager
class AppNetworkManager(private var networkConfig: NetworkConfig = NetworkConfig()) {
    fun getClient(): OkHttpClient                  // built with NO .dns(...) — OkHttp uses Dns.SYSTEM
    fun updateConfig(newConfig: NetworkConfig)
    fun getCurrentConfig(): NetworkConfig
    fun proxyCredentialsUnsupported(): Boolean
    suspend fun checkGeminiConnectivity(apiKey: String = ""): GeminiHealthStatus   // unchanged surface
}
```

```kotlin
// ThemePreferencesManager / AppPreferences
val AppPreferences.networkConfig: NetworkConfig    // replaces dnsConfig
// AppPreferences loses: dnsMode, customDnsPrimary, customDnsSecondary
// the stored keys KEY_DNS_MODE / KEY_DNS_CUSTOM_1 / KEY_DNS_CUSTOM_2 stop being read AND written
```

Deleted outright: `AntiSanctionDns.kt`, `DnsConfig.kt`, `DnsMode`, `DnsLatencyResult`,
`AppNetworkManager.testDnsLatency`, `MainViewModel.selectDnsMode`, the custom-DNS setter,
`MainViewModel._dnsLatencies`/`dnsLatencies`, the DNS measurement launcher, and the `DnsBlocked`
vision bucket.

## File ownership (disjoint sets)

- **Agent A — network core**
  - DELETE `app/src/main/java/com/rialkhan/app/data/network/AntiSanctionDns.kt`
  - DELETE `app/src/main/java/com/rialkhan/app/data/network/DnsConfig.kt`
  - CREATE `app/src/main/java/com/rialkhan/app/data/network/NetworkConfig.kt`
  - EDIT `app/src/main/java/com/rialkhan/app/data/network/AppNetworkManager.kt` (drop `.dns(...)`,
    drop the resolver field/injection, drop `DnsLatencyResult` at line ~437 and `testDnsLatency`;
    keep `GeminiProbeVerdict`, `GeminiHealthStatus`, `checkGeminiConnectivity`, proxy wiring)
  - EDIT `app/src/main/java/com/rialkhan/app/util/ThemePreferencesManager.kt`
  - DELETE `app/src/test/java/com/rialkhan/app/data/network/AntiSanctionDnsTest.kt`
  - REWRITE `app/src/test/java/com/rialkhan/app/data/network/AntiSanctionConfigTest.kt` into
    `NoAntiSanctionResolverTest.kt` (same directory): prove by reading production source that the
    client sets no custom resolver (needle `.dns(` must be absent from `AppNetworkManager.kt`
    outside comments), that `AntiSanctionDns.kt` and `DnsConfig.kt` do not exist on disk, and that
    the proxy half still compiles in. Use the module-dir + repo-root `sourceOf` pattern, throw when
    unresolved.
- **Agent B — UI and view model**
  - EDIT `app/src/main/java/com/rialkhan/app/ui/viewmodel/MainViewModel.kt` (remove the DNS imports
    at lines ~31-32, `_dnsLatencies`/`dnsLatencies` ~285-286, `selectDnsMode` ~743, the custom-DNS
    update ~750-760, the DNS measurement block ~795-815, and switch `dnsConfig` → `networkConfig`
    at ~436 and ~783)
  - EDIT `app/src/main/java/com/rialkhan/app/ui/screens/NetworkSettingsScreen.kt` (remove the DNS
    mode list `DnsMode.entries.forEach`, the manual-DNS card, `DnsRow`, latency display and imports;
    keep `ProxySection` and `HealthPanel`)
  - EDIT `app/src/main/java/com/rialkhan/app/ui/screens/SettingsScreen.kt` line ~567: the
    `SettingLine(label = "روش عبور", value = prefs.dnsMode.titleFa)` row goes away.
  - EDIT `app/src/test/java/com/rialkhan/app/ui/viewmodel/GeminiProbeNoKeyGuardTest.kt` (it imports
    `DnsMode`; re-pin it without DNS)
  - CREATE `app/src/test/java/com/rialkhan/app/ui/NoDnsRouteUiTest.kt`: source-reading guards that
    `NetworkSettingsScreen.kt` contains no `DnsMode`/`DnsRow`/latency needles, that the network tab
    still offers the proxy section, and that `SettingsScreen.kt` no longer prints «روش عبور».
- **Agent C — vision scanner wording and buckets**
  - EDIT `app/src/main/java/com/rialkhan/app/domain/vision/ReceiptVisionScanner.kt`: drop the seven
    `AntiSanctionDns` references and the `DnsBlocked` machinery (the enum value in
    `VisionUnavailableReason`, its `UNAVAILABLE_MESSAGES_FA` entry, `DNS_BLOCKED_MARKERS`,
    `RESOLVER_SILENCE_MARKER_EN`, and the DNS branch inside `classifyVisionFailure`). Keep every
    other bucket and its honesty notes.
  - EDIT `app/src/test/java/com/rialkhan/app/data/network/GeminiProbeHonestyTest.kt` and
    `app/src/test/java/com/rialkhan/app/domain/vision/ReceiptVisionScannerTest.kt`: any case that
    pinned the DNS bucket or its sentence is deleted, not weakened; cases about the other buckets
    stay.
- **Agent D — speech client**
  - EDIT `app/src/main/java/com/rialkhan/app/data/network/GeminiSpeechClient.kt` (two `AntiSanctionDns`
    references and two `DnsBlocked` ones; the resolver-needle list must lose the DNS headlines)
  - EDIT `app/src/test/java/com/rialkhan/app/data/network/GeminiSpeechClientTest.kt` accordingly.

## Invariants nobody may break

- A failed read still never becomes a zero amount or a made-up figure. Every remaining failure keeps
  its own bucket and its own Persian sentence.
- Do not replace one accusation with another: after this wave a name-lookup failure is reported as
  what we can actually say — the request did not reach Google — and nothing more.
- Do not touch S-05 (dual witness), the key wizard, backup, or app lock files.
- No new dependency, no new module, no renamed package.
- If an existing test pins something you must delete, delete that test and say so in your report —
  never soften an assertion to keep it green.

Report back: files touched with line ranges, files deleted, tests removed and why, and any place you
found the DNS wording still leaking through another file you do not own (name it, do not edit it).
