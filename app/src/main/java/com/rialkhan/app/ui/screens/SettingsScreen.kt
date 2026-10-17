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
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import android.app.Activity
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.auth.messageFa
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.RadioDot
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.components.SelectChip
import com.rialkhan.app.ui.components.VoiceCustomizationSheet
import com.rialkhan.app.ui.components.formatVoiceValue
import com.rialkhan.app.ui.components.persianAmount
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
import com.rialkhan.app.util.SpeechHelper
import com.rialkhan.app.util.UserApiKeyManager
import kotlinx.coroutines.launch

private val SettingsTabs = listOf("ظاهر", "شبکه", "هوش مصنوعی", "پشتیبان‌گیری")

/**
 * TASKS.md §5.5 — the four documented settings tabs: appearance, anti-sanction network,
 * assistant/API key, and cloud backup with Google authentication.
 *
 * The voice sheet is owned here rather than by the assistant tab: `MainViewModel` decides when it
 * is visible, and a bottom sheet rendered inside the tab's `verticalScroll` would be measured by
 * that scroll before Material gets to place it in its own layer.
 */
@Composable
fun SettingsScreen(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val voiceSheetVisible by viewModel.voiceSheetVisible.collectAsStateWithLifecycle()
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
                2 -> AssistantTab(
                    prefs = prefs,
                    viewModel = viewModel,
                    onOpenVoiceSheet = viewModel::showVoiceSheet,
                )
                else -> BackupTab(viewModel = viewModel)
            }
        }
    }

    // PRD.md §4.4 — the voice panel, mounted the moment the ViewModel asks for it. Every callback
    // goes straight to the ViewModel, which persists the value and hands it to SpeechHelper in the
    // same step; the two sliders therefore cannot offer anything the engine would clamp away.
    if (voiceSheetVisible) {
        VoiceCustomizationSheet(
            pitch = prefs.voicePitch,
            rate = prefs.voiceRate,
            onPitchChange = viewModel::setVoicePitch,
            onRateChange = viewModel::setVoiceRate,
            onPlayChime = { viewModel.speechHelper.playChime() },
            onSpeakSample = { viewModel.speechHelper.speakWithChime(it) },
            onDismiss = viewModel::hideVoiceSheet,
        )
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
            // B-37 — this row probes the ROUTE, so it stays keyless on purpose (SPEC.md §5.3).
            onClick = { viewModel.testActiveGeminiConnection(requireKey = false) },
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

        // B-41 — the refusal carries its own wording instead of borrowing `Idle`'s history claim.
        is GeminiHealthStatus.NoKeyToTest -> health.message to NoticeTone.Idle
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
private fun AssistantTab(
    prefs: com.rialkhan.app.util.AppPreferences,
    viewModel: MainViewModel,
    onOpenVoiceSheet: () -> Unit,
) {
    val palette = LocalThemeColors.current
    val context = LocalContext.current
    val apiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
    val validation by viewModel.apiKeyValidation.collectAsStateWithLifecycle()
    // B-4 — the live-probe button below writes into `geminiHealth`, and only the network tab used to
    // read it. Pressing «آزمایش کلید با پروب زنده» here therefore looked like a dead control: the
    // measurement ran and landed a screen away. The same banner is rendered where the button is.
    val health by viewModel.geminiHealth.collectAsStateWithLifecycle()
    var revealed by remember { mutableStateOf(false) }

    // The same store the ViewModel writes through, consulted here for the only two facts this copy
    // needs: whether anything was typed on this device, and whether the active key is the packaged
    // default. Neither is derivable from MainViewModel.geminiApiKey — that flow is `readKey()`, which
    // has already merged the packaged value into it — and comparing it against BuildConfig by hand
    // would be a guess about what the store actually holds.
    val keyStore = remember { UserApiKeyManager(context.applicationContext) }
    val hasUserKey = remember(apiKey) { keyStore.hasUserStoredKey() }
    val packagedDefaultInUse = remember(apiKey) { keyStore.isUsingPackagedDefault }
    // B-2 left a consequence here: the store no longer advances on every keystroke, so a screen that
    // decides what to show from the *store* would blank the field on each character typed while a
    // packaged default is in use — typing would look impossible (pasting still worked). The field now
    // also listens to the user's own first touch, which is the fact the blanking was meant to express.
    var fieldTouched by remember { mutableStateOf(false) }
    val fieldMatchesStore by viewModel.isGeminiApiKeyFieldStored.collectAsStateWithLifecycle()

    SectionCard(
        title = "کلید API جِمینای",
        subtitle = "مدل gemini-2.5-flash با کلید خود شما؛ روی همین دستگاه رمزنگاری و ذخیره می‌شود.",
    ) {
        OutlinedTextField(
            // Never seeded with the packaged key: readKey() falls back to BuildConfig.GEMINI_API_KEY,
            // so showing that here would put the owner's key in the field and the first keystroke
            // would re-save it as a key this device's user had typed. Blank means "nothing typed
            // on this device yet", which is exactly what the field is for.
            value = if (packagedDefaultInUse && !fieldTouched) "" else apiKey,
            onValueChange = {
                fieldTouched = true
                viewModel.setGeminiApiKey(it)
            },
            // Masked by the visual transformation, never by writing a masked string into the value:
            // a field holding "AIza…Kx9" would hand that broken text to saveKey() on any edit.
            visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
            label = { Text("کلید API") },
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

        // The hint is the format GeminiKeyFormat actually enforces: two accepted shapes, not one
        // prefix. Saying only "starts with AIza" rejects the newer dotted keys Google now issues.
        Text(
            text = "قالب‌های پذیرفته‌شده: «AIza» با ۳۹ نویسه، یا کلید تازهٔ «AQ» نقطه‌دار با ۴۰ تا ۵۳ نویسه.",
            fontSize = fs(11),
            color = palette.onSurfaceVariant,
            lineHeight = fs(17),
            modifier = Modifier.fillMaxWidth(),
        )

        SettingLine(
            label = "کلید فعال",
            // B-2 again, from the other side: the mask used to be printed from whatever the field
            // held, and since the field can now legitimately differ from the store, an unsaved
            // half-key would have been shown as the active one. The row states which of the two it is.
            value = when {
                hasUserKey && fieldMatchesStore -> "کلید خود شما (${GeminiKeyFormat.mask(apiKey)})"
                hasUserKey && !fieldMatchesStore -> "کلید ذخیره‌شده (${GeminiKeyFormat.mask(keyStore.readKey())}) — متن این فیلد هنوز ذخیره نشده"
                packagedDefaultInUse -> "پیش‌فرض برنامه"
                else -> "بدون کلید"
            },
        )

        if (packagedDefaultInUse) {
            NoticeBanner(
                text = "کلید فعال، پیش‌فرض بستهٔ برنامه است و روی این دستگاه ذخیره نشده است. فیلد " +
                    "عمداً خالی نشان داده می‌شود تا کلید صاحب بسته دوباره به نام شما ذخیره نشود.",
                tone = NoticeTone.Idle,
            )
        }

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
                // B-37 — this button says it tests the KEY, so requireKey = true: with no key stored
                // the press must not open a socket and must not answer with a network verdict.
                onClick = { viewModel.testActiveGeminiConnection(requireKey = true) },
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

        HealthSummary(health)
    }

    SectionCard(title = "صدای دستیار") {
        var rate by remember(prefs.voiceRate) { mutableStateOf(prefs.voiceRate) }
        Text("سرعت بیان: ${formatVoiceValue(rate, decimals = 1)} برابر", fontSize = fs(13), color = palette.onSurface)
        SliderRow(value = rate, onValueChange = { rate = it }, onCommit = { viewModel.setVoiceRate(it) })

        VoiceSheetRow(
            pitch = prefs.voicePitch,
            rate = prefs.voiceRate,
            onOpen = onOpenVoiceSheet,
        )
    }
}

/**
 * The range is [SpeechHelper]'s own, not a hand-picked window. A slider offering 0.6f..1.6f while
 * the engine clamps to [SpeechHelper.MinRate]..[SpeechHelper.MaxRate] could display a value the
 * engine then silently rewrote, and could never reach the fast end at all. The same reasoning gives
 * the row its 48dp floor: Material's slider track is far thinner than a thumb.
 */
@Composable
private fun SliderRow(value: Float, onValueChange: (Float) -> Unit, onCommit: (Float) -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Slider(
            value = value.coerceIn(SpeechHelper.MinRate, SpeechHelper.MaxRate),
            onValueChange = onValueChange,
            valueRange = SpeechHelper.MinRate..SpeechHelper.MaxRate,
            onValueChangeFinished = { onCommit(value) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * PRD.md §4.4 — the door to the voice panel. The two live numbers are printed on the row itself, so
 * the current setting is readable without opening anything.
 */
@Composable
private fun VoiceSheetRow(
    pitch: Float,
    rate: Float,
    onOpen: () -> Unit,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        accentBorderColor = palette.primary,
        onClick = onOpen,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(Space.Medium))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "صدای گوینده",
                    fontSize = fs(14),
                    fontWeight = FontWeight.Bold,
                    color = palette.onSurface,
                )
                Text(
                    text = "زیروبمی ${formatVoiceValue(pitch, decimals = 1)} و سرعت ${formatVoiceValue(rate, decimals = 1)} — زنگ آزمایش و خوانش نمونه",
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                    lineHeight = fs(16),
                )
            }
            Text(
                text = "باز کردن",
                fontSize = fs(12),
                fontWeight = FontWeight.Bold,
                color = palette.primary,
            )
        }
    }
}

/* ------------------------------ tab 4: backup ----------------------------- */

@Composable
private fun BackupTab(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val outcome by viewModel.backupOutcome.collectAsStateWithLifecycle()
    val busy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    // Collected, not merely read: the account below is a plain getter over the stored session, and
    // nothing else this screen observes moves when someone signs in or out of Google. Bare, it left
    // the banner printing the address of a session that had just been let go, with both Drive rows
    // still enabled beside it.
    val accessState by viewModel.accessState.collectAsStateWithLifecycle()
    // The address the live Google session holds, or null. Read rather than picked: the platform
    // account list this card used to show is not what a backup goes to any more, and choosing an
    // address the app holds no token for would only send one sync to the wrong place.
    val driveAccount = remember(accessState) { viewModel.driveAccountName }
    val openLink = LocalUriHandler.current
    var confirmRestore by remember { mutableStateOf(false) }
    // T-38 — Google hands the app-folder consent over as a PendingIntent, which only a visible
    // component may start. The ViewModel publishes it and this screen is the one that opens it, then
    // presses send again so a backup that was waiting on permission finishes without a second tap.
    val activity = LocalContext.current as? Activity
    val driveConsent by viewModel.driveConsent.collectAsStateWithLifecycle()
    val launchConsent =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            viewModel.pushBackupToDrive(activity)
        }
    LaunchedEffect(driveConsent) {
        driveConsent?.let { consent ->
            viewModel.driveConsentShown()
            launchConsent.launch(IntentSenderRequest.Builder(consent.intentSender).build())
        }
    }

    SectionCard(
        title = "پشتیبان‌گیری محلی",
        // The envelope is binary and sealed, not a JSON document: BackupEnvelopeCodec writes an
        // "RKB" magic plus an AES-GCM IV and ciphertext, and the JSON only exists inside it.
        // Promising «یک فایل JSON» advertised a readable document that no file here ever is.
        // The second sentence is the new one that matters: this file lists the receipt pictures but
        // does not carry them, so calling it a whole backup would be the old lie in a newer wrapper.
        subtitle = "یک فایل باینری رمزنگاری‌شده با پسوند rkb در حافظهٔ خصوصی برنامه، مهرشده با کلید Keystore همین دستگاه. عکسِ فیش‌ها در این فایل نیست؛ فقط فهرستشان می‌آید و خودِ عکس‌ها روی همین گوشی می‌مانند.",
    ) {
        BackupButton("ساخت فایل پشتیبان", busy) { viewModel.exportBackupLocally() }
        BackupButton("بازیابی از آخرین فایل", busy) { viewModel.restoreBackupLocally() }
    }

    // B-38 — the register asks for this banner directly under the card whose two buttons set it.
    // The defect was that it was the last node in the column, so on a 1080x1920 screen it landed
    // below the fold while the press that produced it was already off the visible area.
    // LocalBackupBannerStaysWithItsCardTest reddens if it drifts away from this card again.
    outcome?.let { result ->
        NoticeBanner(result.describe(), result.tone())
        TextButton(onClick = { viewModel.clearBackupMessage() }) {
            Text("بستن پیام", color = palette.onSurfaceVariant, fontSize = fs(12))
        }
    }

    SectionCard(
        title = "حساب گوگل و Drive",
        // The wording has to carry the key's location, not just the folder. A data key stored in the
        // same appDataFolder as the backup cannot defend against someone who holds that account, and
        // promising more than the design delivers is the exact dishonesty this screen keeps fixing.
        subtitle = "مبلغ‌ها، گفت‌وگو و نسخهٔ کوچکِ عکسِ هر فیش در پوشهٔ App Directory حساب شما می‌ماند. " +
            "کلیدِ بازکردن هم در همان Drive نگه داشته می‌شود تا روی گوشیِ دوم بدون رمز باز شود؛ پس این " +
            "رمزنگاری فایل‌ها را از دیدنِ شخصِ ثالث و از دیدنِ درِ گوگل می‌گیرد، نه از کسی که خودِ حساب " +
            "Drive تو را در دست دارد. اگر می‌خواهی کلید دستِ هیچ‌کس جز تو نباشد، باید رمزِ جدا " +
            "انتخاب کنی و خودت نگهش داری.\n" +
            "سقفِ عکس‌ها ۶۰ مگابایت یا ۸۰۰ فیش است؛ وقتی پر شود عکسِ فیش‌های قدیمی‌تر پاک می‌شود و " +
            "خودِ مبلغ و متن در تاریخچه می‌ماند.",
    ) {
        // B-53 -- the owner asked for a Drive backup that fires on a change instead of on a press.
        // Off is the default, and off is what an install that never asked for this gets: the app
        // cannot push without a press unless this line has been switched on by a person.
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "پشتیبان خودکار",
                fontSize = fs(14),
                color = palette.onSurface,
            )
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = prefs.autoDriveBackupEnabled,
                onCheckedChange = { viewModel.setAutoDriveBackupEnabled(it) },
            )
        }
        Text(
            text = "هر ۳۰ ثانیه یک بار، فقط اگر داده‌ای تغییر کرده باشد",
            fontSize = fs(11),
            color = palette.onSurfaceVariant,
        )
        NoticeBanner(
            text = driveAccountLabelFa(driveAccount),
            // Idle and not Ok: a live address says who a backup belongs to, it does not say a
            // `drive.appdata` token was granted, and this card must not pre-announce a green result.
            tone = if (driveBackupEnabled(driveAccount)) NoticeTone.Idle else NoticeTone.Warn,
        )
        // The sign-in that buys the session the two rows below need. It sits directly under the banner
        // because that banner names this very button as what is missing (see `DriveNoSessionFa`); the
        // sentence and the control it points at have to be one gesture apart, or the card tells a
        // person to go looking for something it has not shown them.
        GoogleSignInControl(viewModel = viewModel, host = activity, accountEmail = driveAccount)
        BackupButton(
            label = "ارسال به Drive",
            busy = busy,
            enabled = driveBackupEnabled(driveAccount),
        ) { viewModel.pushBackupToDrive(activity) }
        BackupButton(
            label = "بازیابی از Drive",
            busy = busy,
            enabled = driveBackupEnabled(driveAccount),
        ) { confirmRestore = true }

        // The consent screen Google shows names these two pages as the app's own; a link here is what
        // makes that naming true instead of a promise about a screen that does not exist.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TextButton(onClick = { openLink.openUri(PRIVACY_POLICY_URL) }) {
                Text(PRIVACY_POLICY_LABEL_FA, fontSize = fs(12), color = palette.primary)
            }
            TextButton(onClick = { openLink.openUri(TERMS_OF_SERVICE_URL) }) {
                Text(TERMS_OF_SERVICE_LABEL_FA, fontSize = fs(12), color = palette.primary)
            }
        }
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = {
                Text(
                    text = "بازیابی از Drive؟",
                    fontSize = fs(17),
                    fontWeight = FontWeight.Bold,
                    color = palette.onSurface,
                )
            },
            text = {
                Text(
                    text = "تراکنش‌ها، گفت‌وگو و عکس‌های این گوشی با نسخهٔ Drive جایگزین می‌شوند. " +
                        "پیش از نوشتن، یک کپی از داده‌های فعلی در حافظهٔ خصوصی برنامه نوشته می‌شود؛ " +
                        "هرچه روی این گوشی تازه‌تر از آخرین ارسال باشد، با این کار از دست می‌رود.",
                    fontSize = fs(14),
                    color = palette.onSurfaceVariant,
                    lineHeight = fs(22),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRestore = false
                        viewModel.restoreBackupFromDrive()
                    },
                ) {
                    Text("بله، بازیابی کن", fontWeight = FontWeight.Bold, color = palette.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmRestore = false }) {
                    Text("انصراف", color = palette.onSurfaceVariant)
                }
            },
        )
    }

}

/**
 * `busy` is the spinner and [enabled] is the caller's own gate, kept apart because a Drive row can
 * be idle and still not be usable: without a session there is nothing to push to, and a press that
 * could only end in a skip should not be offered as if it could work.
 */
@Composable
private fun BackupButton(
    label: String,
    busy: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalThemeColors.current
    TextButton(
        modifier = Modifier.heightIn(min = MinTouchTarget),
        enabled = enabled && !busy,
        onClick = onClick,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = palette.primary)
            Spacer(modifier = Modifier.width(Space.Small))
        }
        Text(label, color = palette.primary, fontSize = fs(13))
    }
}

/**
 * The Google session control for this card, ported from the screen that used to gate the app
 * (`ui/screens/LoginScreen.kt`, deleted with the gate on 2026-10-17). Everything that screen did is
 * reproduced here; only where it lives moved.
 *
 * One call to `requestIdentity` both shows Google's account page and waits for it, so the ring goes up
 * before the coroutine and comes down on every way out of it — a session, a refusal, a cancellation —
 * and it never goes up on a request this build cannot make: the unconfigured branch is answered before
 * anything is awaited, so the reason reaches the person without a dead tap first.
 *
 * [host] is read during composition by the caller, never inside the click: a CompositionLocal has no
 * reader once the tap has happened, and Credential Manager starts its own page from that Activity, so
 * without one the request reports a failure and never a session. No account state is written in the
 * refusal or the cancellation branch, and nothing here waits on an Activity result.
 *
 * The outcome sentence is the launcher's own — [messageFa] — so "why this did not work" keeps exactly
 * one owner. Deliberately absent, as on the screen this replaced: an email field. Nothing on any path
 * here accepts a typed address and then announces a signed-in account.
 *
 * Once a session is held the card offers the way out instead, because [accountEmail] is that session.
 * Signing out clears it and runs the real Google/Firebase sign-out; it navigates nothing, since holding
 * no session has not been a reason to hide any part of the app since the gate was removed.
 */
@Composable
private fun GoogleSignInControl(
    viewModel: MainViewModel,
    host: Activity?,
    accountEmail: String?,
) {
    val palette = LocalThemeColors.current
    val scope = rememberCoroutineScope()
    val isConfigured = viewModel.googleIdentityLauncher.isConfigured
    var isRequesting by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<GoogleIdentityOutcome?>(null) }

    if (accountEmail.isNullOrBlank()) {
        Button(
            onClick = {
                if (isRequesting) return@Button
                outcome = null
                // An unconfigured button is answered before anything is awaited, so the ring never
                // goes up on a request that cannot be made at all.
                if (!isConfigured) {
                    outcome = GoogleIdentityOutcome.NotConfigured
                    return@Button
                }
                isRequesting = true
                scope.launch {
                    // The ring comes down on every way out: a session, a refusal, a cancellation.
                    val settled = viewModel.googleIdentityLauncher.requestIdentity(host)
                    isRequesting = false
                    outcome = settled
                    if (settled is GoogleIdentityOutcome.SignedIn) viewModel.onGoogleSignedIn(settled.email)
                }
            },
            enabled = !isRequesting,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MinTouchTarget),
            shape = RoundedCornerShape(Radius.Medium),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = palette.onPrimary,
                disabledContainerColor = palette.primary.copy(alpha = 0.25f),
                disabledContentColor = palette.onSurfaceVariant,
            ),
        ) {
            if (isRequesting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = palette.onPrimary,
                )
            } else {
                // The Persian label is the accessible name, so the glyph stays silent.
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = palette.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(Space.Small))
            Text(
                text = "ورود با حساب گوگل",
                fontSize = fs(15),
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        // Rendered as a row of this card, not as a filled button: signing out is not the headline
        // action here, and the two Drive actions directly below it already use this shape.
        BackupButton(label = "خروج از حساب", busy = false) { viewModel.signOutOfGoogle() }
    }

    val notice = outcome ?: GoogleIdentityOutcome.NotConfigured.takeIf { !isConfigured }
    notice?.let { shown ->
        NoticeBanner(text = shown.messageFa, tone = shown.toneFa())
        if (shown is GoogleIdentityOutcome.Cancelled || shown is GoogleIdentityOutcome.Failed) {
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = { outcome = null },
            ) {
                Text("بستن پیام", color = palette.onSurfaceVariant, fontSize = fs(12))
            }
        }
    }
}

/** The notice colour for each identity outcome — the table the deleted sign-in screen carried. */
private fun GoogleIdentityOutcome.toneFa(): NoticeTone = when (this) {
    GoogleIdentityOutcome.NotConfigured -> NoticeTone.Warn
    GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle
    is GoogleIdentityOutcome.SignedIn -> NoticeTone.Ok
    is GoogleIdentityOutcome.Failed -> NoticeTone.Blocked
}

/**
 * The Drive half of the backup card, as one pure decision with no Android in it.
 *
 * The account list this replaced could name a Google account the device happened to hold while the
 * app signed in to none of it, which is how a settings screen once promised «درایو فعال» to somebody
 * with no session at all. What a backup genuinely belongs to is the address the live session holds,
 * so that single fact is what both the sentence and the buttons are derived from here.
 */
internal fun driveAccountLabelFa(accountEmail: String?): String =
    if (accountEmail.isNullOrBlank()) DriveNoSessionFa
    else "نشست گوگل با نشانی $accountEmail باز است؛ فرستادن و بازیابی تنها در پوشهٔ پنهانِ همین " +
        "حساب انجام می‌شود. توکنِ این پوشه پرسشِ جدایی است و تا آن گرفته نشود «ارسال به Drive» " +
        "دلیلش را خودش می‌گوید."

/** Whether the two Drive rows can honestly do anything: a session must exist to belong to. */
internal fun driveBackupEnabled(accountEmail: String?): Boolean = !accountEmail.isNullOrBlank()

/**
 * The not-signed-in line. Deliberately no instruction to go hunting in the Android accounts
 * settings — the button that buys a session is in this same card, rendered by [GoogleSignInControl]
 * directly under this banner, and naming it is the whole fix. The label this sentence quotes and that
 * button carries are the same bytes, so the card cannot name a control it no longer shows.
 */
private const val DriveNoSessionFa =
    "هنوز با هیچ حساب گوگلی وارد نشده‌اید؛ تا «ورود با حساب گوگل» انجام نشود پشتیبان ابری باز " +
        "نمی‌شود و هیچ فایلی به درایو فرستاده یا از آن خوانده نمی‌شود. پشتیبان محلی در همین " +
        "بخش کار می‌کند."

// The same two addresses the Google consent screen shows for this app (read back from the Branding
// page), so the document a user reaches from inside the app is the one Google introduced them to.
internal const val PRIVACY_POLICY_URL = "https://rialkhan.pages.dev/privacy"
internal const val TERMS_OF_SERVICE_URL = "https://rialkhan.pages.dev/terms"

private const val PRIVACY_POLICY_LABEL_FA = "سیاست حریم خصوصی"
private const val TERMS_OF_SERVICE_LABEL_FA = "شرایط استفاده"

private fun SyncOutcome.tone(): NoticeTone = when (this) {
    is SyncOutcome.Restored -> NoticeTone.Ok
    is SyncOutcome.LocalFileWritten -> NoticeTone.Ok
    is SyncOutcome.Failed -> NoticeTone.Blocked
    is SyncOutcome.Skipped -> NoticeTone.Warn
    // A push that lost pictures is a warning, not a success: the box must not go green over files
    // the account does not hold.
    is SyncOutcome.CloudPushed -> if (imagesFailed == 0) NoticeTone.Ok else NoticeTone.Warn
    is SyncOutcome.CloudRestored -> if (imagesMissing == 0) NoticeTone.Ok else NoticeTone.Warn
}

/**
 * B-15 — every number the user *reads* on this screen is Persian. Measured on the SM-A155F the push
 * banner printed "4 تراکنش و 1 تصویر … 2694 بایت" in latin digits while the sentence directly above
 * it printed "۶۰ مگابایت یا ۸۰۰ فیش" in Persian ones. Sizes and counts go through here; file names,
 * paths and Google's own status codes stay as they are, because the bytes on disk really are named
 * with latin digits and a persianised path is something the user cannot type back.
 */
private fun fa(v: Number): String = persianAmount(v.toLong())

private fun SyncOutcome.describe(): String = when (this) {
    is SyncOutcome.Restored -> "بازیابی انجام شد: ${fa(historyCount)} تراکنش و ${fa(chatCount)} پیام."
    is SyncOutcome.LocalFileWritten -> "فایل پشتیبان محلی ساخته شد.\n$path"
    is SyncOutcome.Failed -> reasonFa
    is SyncOutcome.Skipped -> reasonFa
    is SyncOutcome.CloudPushed -> buildString {
        append("${fa(historyCount)} تراکنش و ${fa(imagesSent)} تصویر به Drive فرستاده شد (حجم فایل ${fa(bytes)} بایت).")
        if (imagesFailed > 0) {
            append(" ${fa(imagesFailed)} تصویر فرستاده نشد و در این حساب نیست؛ برای همین این ارسال کامل نبود.")
        }
    }

    is SyncOutcome.CloudRestored -> buildString {
        append("بازیابی انجام شد: ${fa(historyCount)} تراکنش، ${fa(chatCount)} پیام و ${fa(imagesRestored)} تصویر.")
        if (imagesMissing > 0) {
            append(" ${fa(imagesMissing)} تصویر در حساب پیدا نشد یا اندازه‌اش با فهرست نمی‌خواند.")
        }
        append("\nکپی داده‌های پیش از بازیابی: $snapshotPath")
    }
}
