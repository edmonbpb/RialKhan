package com.rialkhan.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.network.DnsLatencyResult
import com.rialkhan.app.data.network.DnsMode
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.data.network.ProxyType
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.RadioDot
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.components.SelectChip
import com.rialkhan.app.ui.components.StatusBadge
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel

/**
 * SPEC.md §1 — the dedicated advanced network page (TASKS.md §5.5 tab 2), opened from Settings
 * so the anti-sanction controls get a full screen instead of competing with appearance options.
 */
@Composable
fun NetworkSettingsScreen(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val latencies by viewModel.dnsLatencies.collectAsStateWithLifecycle()
    val health by viewModel.geminiHealth.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(Space.Large),
        verticalArrangement = Arrangement.spacedBy(Space.XL),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                modifier = Modifier.size(MinTouchTarget),
                onClick = { viewModel.setScreen(AppScreen.SETTINGS) },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "بازگشت به تنظیمات",
                    tint = palette.onSurface,
                )
            }
            Spacer(modifier = Modifier.width(Space.Small))
            Text(
                text = "سامانه ضدتحریم و شبکه",
                fontSize = fs(20),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
            )
        }

        SectionCard(
            title = "انتخاب سرور دی‌ان‌اس",
            subtitle = "با انتخاب هر سرور، یک پروب زنده به جِمینای ارسال می‌شود.",
        ) {
            DnsMode.entries.forEach { mode ->
                DnsRow(
                    mode = mode,
                    isSelected = prefs.dnsMode == mode,
                    latency = latencies[mode],
                    onSelect = { viewModel.selectDnsMode(mode) },
                )
            }
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = { viewModel.benchmarkDnsServers() },
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = palette.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(Space.Small))
                Text("سنجش مجدد تأخیر همهٔ سرورها", color = palette.primary, fontSize = fs(13))
            }
        }

        if (prefs.dnsMode == DnsMode.CUSTOM) {
            var primary by remember { mutableStateOf(prefs.customDnsPrimary) }
            var secondary by remember { mutableStateOf(prefs.customDnsSecondary) }
            SectionCard(title = "دی‌ان‌اس دستی") {
                OutlinedTextField(
                    value = primary,
                    onValueChange = { primary = it },
                    label = { Text("IP سرور اصلی") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = secondary,
                    onValueChange = { secondary = it },
                    label = { Text("IP سرور ذخیره") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                    onClick = { viewModel.setCustomDns(primary, secondary) },
                ) {
                    Text("ذخیره و اعمال", color = palette.primary, fontSize = fs(13))
                }
            }
        }

        ProxySection(
            proxyEnabled = prefs.proxyEnabled,
            host = prefs.proxyHost,
            port = prefs.proxyPort,
            type = prefs.proxyType,
            user = prefs.proxyUser,
            pass = prefs.proxyPass,
            socksAuthUnsupported = viewModel.proxySocksAuthUnsupported(),
            onSave = { enabled, h, p, t, u, w ->
                viewModel.updateProxy(enabled, h, p, t)
                viewModel.updateProxyCredentials(u, w)
            },
        )

        SectionCard(title = "تست اتصال زنده به جِمینای") {
            HealthPanel(health = health)
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = { viewModel.testActiveGeminiConnection() },
            ) {
                Icon(Icons.Rounded.Refresh, null, tint = palette.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(Space.Small))
                Text("اجرای پروب واقعی", color = palette.primary, fontSize = fs(13))
            }
        }
    }
}

@Composable
private fun DnsRow(
    mode: DnsMode,
    isSelected: Boolean,
    latency: DnsLatencyResult?,
    onSelect: () -> Unit,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        subtle = !isSelected,
        accentBorderColor = if (isSelected) palette.primary else palette.outline,
        onClick = onSelect,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioDot(selected = isSelected)
            Spacer(modifier = Modifier.width(Space.Medium))
            Column(modifier = Modifier.weight(1f)) {
                Text(mode.titleFa, fontSize = fs(14), fontWeight = FontWeight.Bold, color = palette.onSurface)
                Text(
                    text = mode.descriptionFa,
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                    lineHeight = fs(15),
                )
            }
            latency?.let { result ->
                if (result.isSuccess) {
                    StatusBadge(
                        title = "${persianDigits(result.latencyMs.toString())} میلی‌ثانیه",
                        isActive = result.latencyMs < 900,
                        activeColor = palette.successColor
                    )
                } else {
                    // X1.2 — a probe that ran and failed used to render nothing, which looked
                    // exactly like a server nobody had measured yet.
                    StatusBadge(
                        title = "ناموفق",
                        isActive = false,
                        activeColor = palette.errorColor,
                        inactiveColor = palette.errorColor
                    )
                }
            }
        }
    }
}

@Composable
private fun ProxySection(
    proxyEnabled: Boolean,
    host: String,
    port: Int,
    type: ProxyType,
    user: String,
    pass: String,
    socksAuthUnsupported: Boolean,
    onSave: (Boolean, String, Int, ProxyType, String, String) -> Unit,
) {
    val palette = LocalThemeColors.current
    var enabled by remember(proxyEnabled) { mutableStateOf(proxyEnabled) }
    var hostText by remember(host) { mutableStateOf(host) }
    var portText by remember(port) { mutableStateOf(port.toString()) }
    var userText by remember(user) { mutableStateOf(user) }
    var passText by remember(pass) { mutableStateOf(pass) }
    var proxyType by remember(type) { mutableStateOf(type) }

    SectionCard(title = "پروکسی اختصاصی", subtitle = "سازگار با V2Ray و Clash روی پورت محلی") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("فعال‌سازی پروکسی", fontSize = fs(14), color = palette.onSurface)
            Spacer(modifier = Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = { enabled = it })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            ProxyType.entries.forEach { candidate ->
                SelectChip(
                    label = candidate.titleFa,
                    selected = proxyType == candidate,
                    onClick = {
                        proxyType = candidate
                        portText = candidate.defaultPort.toString()
                    },
                )
            }
        }

        OutlinedTextField(
            value = hostText,
            onValueChange = { hostText = it },
            label = { Text("آدرس میزبان (مثلاً 127.0.0.1)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = portText,
            onValueChange = { portText = it.filter(Char::isDigit).take(5) },
            label = { Text("پورت") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            OutlinedTextField(
                value = userText,
                onValueChange = { userText = it },
                label = { Text("نام کاربری (اختیاری)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = passText,
                onValueChange = { passText = it },
                label = { Text("رمز (اختیاری)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        if (socksAuthUnsupported) {
            NoticeBanner(
                text = "پروتکل SOCKS5 در سطح سوکت جایی برای نام‌کاربری و رمز ندارد؛ " +
                    "احراز هویت را در کلاینت محلی انجام دهید یا پروکسی HTTP را انتخاب کنید.",
                tone = NoticeTone.Warn,
            )
        }

        TextButton(
            modifier = Modifier.heightIn(min = MinTouchTarget),
            onClick = {
                onSave(
                    enabled,
                    hostText.trim(),
                    portText.toIntOrNull() ?: proxyType.defaultPort,
                    proxyType,
                    userText.trim(),
                    passText,
                )
            },
        ) {
            Text("ذخیره تنظیمات پروکسی", color = palette.primary, fontSize = fs(13))
        }
    }
}

@Composable
private fun HealthPanel(health: GeminiHealthStatus) {
    val (text, tone) = when (health) {
        is GeminiHealthStatus.Connected ->
            "${health.message} — تأخیر ${persianDigits(health.latencyMs.toString())} میلی‌ثانیه" to NoticeTone.Ok

        is GeminiHealthStatus.SanctionBlocked -> health.message to NoticeTone.Blocked
        is GeminiHealthStatus.Error -> health.message to NoticeTone.Blocked
        GeminiHealthStatus.Checking ->
            "در حال ارسال پروب واقعی به اندپوینت رسمی مدل‌های جِمینای…" to NoticeTone.Idle

        GeminiHealthStatus.Idle -> "هنوز آزمایشی انجام نشده است." to NoticeTone.Idle

        // B-41 — the refusal speaks for itself instead of borrowing the `Idle` sentence above, which
        // denied a route measurement this panel had really taken. Its wording comes with the state.
        is GeminiHealthStatus.NoKeyToTest -> health.message to NoticeTone.Idle
    }
    NoticeBanner(text = text, tone = tone)
}
