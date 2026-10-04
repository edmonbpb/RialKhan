package com.rialkhan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.RadioDot
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.components.SelectChip
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.AppFontColorPreference
import com.rialkhan.app.ui.theme.AppFontFamily
import com.rialkhan.app.ui.theme.AppFontSize
import com.rialkhan.app.ui.theme.AppThemeMode
import com.rialkhan.app.ui.theme.DayNightMode
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.theme.resolve
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.GeminiKeyFormat

private val SettingsTabs = listOf("ظاهر", "شبکه", "هوش مصنوعی", "پشتیبان‌گیری")

/**
 * TASKS.md §5.5 — the four documented settings tabs: appearance, anti-sanction network,
 * assistant/API key, and cloud backup with Google authentication.
 */
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = Space.Large),
    ) {
        Text(
            text = "تنظیمات",
            fontSize = fs(22),
            fontWeight = FontWeight.Bold,
            color = palette.onSurface,
            modifier = Modifier.padding(horizontal = Space.Large, vertical = Space.XL),
        )

        TabRow(
            selectedTabIndex = selectedTab,
            containerColor = palette.surface.copy(alpha = 0.4f),
            contentColor = palette.primary,
        ) {
            SettingsTabs.forEachIndexed { index, title ->
                Tab(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    text = {
                        Text(
                            text = title,
                            fontSize = fs(12),
                            fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Normal,
                        )
                    },
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Space.Large),
            verticalArrangement = Arrangement.spacedBy(Space.XL),
        ) {
            when (selectedTab) {
                0 -> AppearanceTab(prefs = prefs, viewModel = viewModel)
                1 -> NetworkTab(viewModel = viewModel)
                2 -> AssistantTab(viewModel = viewModel, voiceRate = prefs.voiceRate)
                else -> BackupTab(viewModel = viewModel)
            }
        }
    }
}

/* ------------------------------- tab 1: look ------------------------------ */

@Composable
private fun AppearanceTab(
    prefs: com.rialkhan.app.util.AppPreferences,
    viewModel: MainViewModel,
) {
    val palette = LocalThemeColors.current

    SectionCard(title = "حالت روز و شب", subtitle = "مستقل از پوسته؛ سه‌حالته و خودکار") {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            DayNightMode.entries.forEach { mode ->
                SelectChip(
                    label = mode.titleFa,
                    selected = prefs.dayNight == mode,
                    onClick = { viewModel.setDayNight(mode) },
                )
            }
        }
        Text(prefs.dayNight.subtitleFa, fontSize = fs(11), color = palette.onSurfaceVariant)
    }

    SectionCard(title = "پوستهٔ ظاهری", subtitle = "هشت پوسته، هرکدام با طرح شب و روز") {
        AppThemeMode.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.Medium)) {
                row.forEach { theme ->
                    ThemeCell(
                        theme = theme,
                        dark = prefs.dayNight.resolve(systemIsDark = androidx.compose.foundation.isSystemInDarkTheme()),
                        isSelected = prefs.themeMode == theme,
                        onClick = { viewModel.setTheme(theme) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }

    SectionCard(title = "قلم متن", subtitle = "با تغییر قلم، همهٔ نوشته‌ها بی‌درنگ عوض می‌شوند") {
        AppFontFamily.entries.forEach { family ->
            FontOptionRow(
                title = family.titleFa,
                subtitle = family.subtitleFa,
                selected = prefs.font.family == family,
                onClick = { viewModel.setTypography { it.copy(family = family) } },
            )
        }
    }

    SectionCard(title = "اندازهٔ قلم") {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            AppFontSize.entries.forEach { size ->
                SelectChip(
                    label = "${size.titleFa} ${size.labelFa}",
                    selected = prefs.font.size == size,
                    onClick = { viewModel.setTypography { it.copy(size = size) } },
                )
            }
        }
    }

    SectionCard(title = "رنگ متن") {
        AppFontColorPreference.entries.forEach { preference ->
            FontOptionRow(
                title = preference.titleFa,
                subtitle = null,
                selected = prefs.font.colorPreference == preference,
                onClick = { viewModel.setTypography { it.copy(colorPreference = preference) } },
            )
        }
    }

    SectionCard(title = "پیش‌نمایش زنده") {
        LiveTypePreview()
    }
}

@Composable
private fun ThemeCell(
    theme: AppThemeMode,
    dark: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val preview = theme.paletteFor(dark)
    GlassCard(
        modifier = modifier.heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        accentBorderColor = if (isSelected) palette.primary else preview.cardBorder,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(Radius.Small))
                    .background(preview.backgroundGradient),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Space.Small),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(preview.primary),
                    )
                    Spacer(modifier = Modifier.width(Space.Micro))
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(preview.secondary),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (dark) "شب" else "روز",
                        fontSize = fs(10),
                        color = preview.onSurface,
                    )
                }
            }
            Text(
                text = theme.titleFa,
                fontSize = fs(12),
                fontWeight = FontWeight.Bold,
                color = if (isSelected) palette.primary else palette.onSurface,
                maxLines = 1,
            )
            Text(
                text = theme.subtitleFa,
                fontSize = fs(10),
                color = palette.onSurfaceVariant,
                lineHeight = fs(14),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun FontOptionRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        subtle = !selected,
        accentBorderColor = if (selected) palette.primary else palette.outline,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioDot(selected = selected)
            Spacer(modifier = Modifier.width(Space.Medium))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontSize = fs(14), fontWeight = FontWeight.Bold, color = palette.onSurface)
                if (subtitle != null) {
                    Text(subtitle, fontSize = fs(11), color = palette.onSurfaceVariant, lineHeight = fs(15))
                }
            }
        }
    }
}

/** TEST_PLAN.md §4.2 — the live box that must reflect family, size and colour instantly. */
@Composable
private fun LiveTypePreview() {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.Medium),
        tintColor = palette.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Large),
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            Text(
                text = "۱۲۵٬۰۰۰٬۰۰۰ ریال",
                fontSize = fs(24),
                fontWeight = FontWeight.Black,
                color = palette.primary,
            )
            Text(
                text = "معادل دوازده میلیون و پانصد هزار تومان",
                fontSize = fs(14),
                color = palette.onSurface,
                lineHeight = fs(21),
            )
            Text(
                text = "سریع، دقیق و بدون اینترنت",
                fontSize = fs(11),
                color = palette.onSurfaceVariant,
            )
        }
    }
}

/* ------------------------------ tab 2: network ---------------------------- */

@Composable
private fun NetworkTab(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val health by viewModel.geminiHealth.collectAsStateWithLifecycle()

    SectionCard(
        title = "سامانهٔ ضدتحریم",
        subtitle = "وضعیت فعلی و دسترسی به تنظیمات پیشرفته",
    ) {
        SettingLine(label = "روش عبور", value = prefs.dnsMode.titleFa)
        SettingLine(
            label = "پروکسی",
            value = if (prefs.proxyEnabled) "${prefs.proxyType.titleFa} ${prefs.proxyHost}:${prefs.proxyPort}" else "غیرفعال",
        )
        HealthSummary(health)
        TextButton(
            modifier = Modifier.heightIn(min = MinTouchTarget),
            onClick = { viewModel.setScreen(AppScreen.NETWORK) },
        ) {
            Text("تنظیمات پیشرفتهٔ شبکه و DNS", color = palette.primary, fontSize = fs(13))
        }
        TextButton(
            modifier = Modifier.heightIn(min = MinTouchTarget),
            onClick = { viewModel.testActiveGeminiConnection() },
        ) {
            Text("اجرای تست پینگ زنده", color = palette.primary, fontSize = fs(13))
        }
    }
}

@Composable
private fun HealthSummary(health: GeminiHealthStatus) {
    val (text, tone) = when (health) {
        is GeminiHealthStatus.Connected ->
            "${health.message} — تأخیر ${health.latencyMs}ms" to NoticeTone.Ok

        is GeminiHealthStatus.SanctionBlocked -> health.message to NoticeTone.Blocked
        is GeminiHealthStatus.Error -> health.message to NoticeTone.Blocked
        GeminiHealthStatus.Checking -> "در حال سنجش…" to NoticeTone.Idle
        GeminiHealthStatus.Idle -> "هنوز آزمایی انجام نشده." to NoticeTone.Idle
    }
    NoticeBanner(text = text, tone = tone)
}

@Composable
private fun SettingLine(label: String, value: String) {
    val palette = LocalThemeColors.current
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = fs(13), color = palette.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, fontSize = fs(13), fontWeight = FontWeight.Bold, color = palette.onSurface)
    }
}

/* ----------------------------- tab 3: assistant --------------------------- */

@Composable
private fun AssistantTab(viewModel: MainViewModel, voiceRate: Float) {
    val palette = LocalThemeColors.current
    val apiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val validation by viewModel.apiKeyValidation.collectAsStateWithLifecycle()
    var revealed by remember { mutableStateOf(false) }

    SectionCard(
        title = "کلید API جِمینای",
        subtitle = "مدل gemini-2.5-flash با کلید خود شما؛ روی همین دستگاه رمزنگاری و ذخیره می‌شود.",
    ) {
        OutlinedTextField(
            value = if (revealed) apiKey else GeminiKeyFormat.mask(apiKey),
            onValueChange = { viewModel.setGeminiApiKey(it) },
            label = { Text("کلید (با AIza آغاز می‌شود)") },
            singleLine = true,
            trailingIcon = {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        imageVector = if (revealed) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "نمایش یا پنهان‌سازی کلید",
                        tint = palette.onSurfaceVariant,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        when (validation) {
            is ApiKeyValidation.Invalid -> NoticeBanner((validation as ApiKeyValidation.Invalid).reasonFa, NoticeTone.Blocked)
            ApiKeyValidation.Valid -> NoticeBanner("قالب کلید معتبر است.", NoticeTone.Ok)
            ApiKeyValidation.Empty -> NoticeBanner("بدون کلید، دستیار پاسخ نمی‌دهد.", NoticeTone.Idle)
        }

        if (viewModel.apiKeyStoredInPlaintext && apiKey.isNotBlank()) {
            NoticeBanner(
                "Keystore این دستگاه در دسترس نبود؛ کلید به‌صورت ساده ذخیره شد. در صورت امکان از کلید محدود استفاده کنید.",
                NoticeTone.Warn,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = { viewModel.testActiveGeminiConnection() },
            ) {
                Text("آزمایش کلید با پروب زنده", color = palette.primary, fontSize = fs(13))
            }
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = { viewModel.clearGeminiApiKey() },
            ) {
                Text("حذف کلید", color = palette.errorColor, fontSize = fs(13))
            }
        }
    }

    SectionCard(title = "صدای دستیار") {
        var rate by remember(voiceRate) { mutableStateOf(voiceRate) }
        Text("سرعت بیان: ${"%.1f".format(rate)} برابر", fontSize = fs(13), color = palette.onSurface)
        SliderRow(value = rate, onValueChange = { rate = it }, onCommit = { viewModel.setVoiceRate(it) })
    }
}

@Composable
private fun SliderRow(value: Float, onValueChange: (Float) -> Unit, onCommit: (Float) -> Unit) {
    androidx.compose.material3.Slider(
        value = value,
        onValueChange = onValueChange,
        valueRange = 0.6f..1.6f,
        onValueChangeFinished = { onCommit(value) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/* ------------------------------ tab 4: backup ----------------------------- */

@Composable
private fun BackupTab(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val outcome by viewModel.backupOutcome.collectAsStateWithLifecycle()
    val busy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val accounts = viewModel.googleAccounts
    var chosen by remember { mutableStateOf(accounts.firstOrNull()?.name) }

    SectionCard(title = "پشتیبان‌گیری محلی", subtitle = "یک فایل JSON رمزنگاری‌شده در حافظهٔ خصوصی برنامه") {
        BackupButton("ساخت فایل پشتیبان", busy) { viewModel.exportBackupLocally() }
        BackupButton("بازیابی از آخرین فایل", busy) { viewModel.restoreBackupLocally() }
    }

    SectionCard(
        title = "گوگل درایو",
        subtitle = "فایل در پوشهٔ App Directory حساب شما نگهداری می‌شود.",
    ) {
        if (accounts.isEmpty()) {
            NoticeBanner(
                "هیچ حساب گوگلی روی این دستگاه ثبت نشده است؛ برای همگام‌سازی ابری یک حساب در تنظیمات اندروید اضافه کنید.",
                NoticeTone.Warn,
            )
        } else {
            accounts.forEach { account ->
                FontOptionRow(
                    title = account.name,
                    subtitle = account.type,
                    selected = chosen == account.name,
                    onClick = { chosen = account.name },
                )
            }
            chosen?.let { name ->
                BackupButton("بارگذاری در Drive", busy) { viewModel.uploadBackupToDrive(name) }
                BackupButton("دریافت و بازیابی از Drive", busy) { viewModel.downloadBackupFromDrive(name) }
            }
        }
    }

    outcome?.let { result ->
        NoticeBanner(result.describe(), result.tone())
        TextButton(onClick = { viewModel.clearBackupMessage() }) {
            Text("بستن پیام", color = palette.onSurfaceVariant, fontSize = fs(12))
        }
    }
}

@Composable
private fun BackupButton(label: String, busy: Boolean, onClick: () -> Unit) {
    val palette = LocalThemeColors.current
    TextButton(
        modifier = Modifier.heightIn(min = MinTouchTarget),
        enabled = !busy,
        onClick = onClick,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.primary)
            Spacer(modifier = Modifier.width(Space.Small))
        }
        Text(label, color = palette.primary, fontSize = fs(13))
    }
}

private fun SyncOutcome.tone(): NoticeTone = when (this) {
    is SyncOutcome.Uploaded -> NoticeTone.Ok
    is SyncOutcome.Restored -> NoticeTone.Ok
    is SyncOutcome.LocalFileWritten -> NoticeTone.Ok
    is SyncOutcome.Failed -> NoticeTone.Blocked
    is SyncOutcome.Skipped -> NoticeTone.Warn
}

private fun SyncOutcome.describe(): String = when (this) {
    is SyncOutcome.Uploaded -> "فایل «$fileName» با حجم $bytes بایت در Drive بارگذاری شد."
    is SyncOutcome.Restored -> "بازیابی انجام شد: $historyCount تراکنش و $chatCount پیام."
    is SyncOutcome.LocalFileWritten -> "فایل پشتیبان محلی ساخته شد.\n$path"
    is SyncOutcome.Failed -> reasonFa
    is SyncOutcome.Skipped -> reasonFa
}
