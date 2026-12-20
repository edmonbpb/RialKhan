package com.rialkhan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import android.content.IntentSender
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.biometric.BiometricManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.auth.messageFa
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.offline.AiMode
import com.rialkhan.app.domain.offline.DeviceAdvisory
import com.rialkhan.app.domain.offline.DeviceHardwareProfile
import com.rialkhan.app.domain.offline.DownloadStatus
import com.rialkhan.app.domain.offline.ModelRecommendation
import com.rialkhan.app.domain.offline.OfflineModelUi
import com.rialkhan.app.domain.offline.ScanEnginePreference
import com.rialkhan.app.domain.offline.downloadSpeedEn
import com.rialkhan.app.domain.offline.modelSizeGbEn
import com.rialkhan.app.domain.offline.modelSizeGiBFa
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.GoogleSignInControl
import com.rialkhan.app.ui.components.KeyWizardCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.RadioDot
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.components.SelectChip
import com.rialkhan.app.ui.components.VoiceCustomizationSheet
import com.rialkhan.app.ui.components.formatVoiceValue
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.screens.account.AccountStrings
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
import com.rialkhan.app.ui.viewmodel.BackupAction
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.AppLockManager
import com.rialkhan.app.util.AuthMethod
import com.rialkhan.app.util.CloudFeatures
import com.rialkhan.app.util.GeminiKeyFormat
import com.rialkhan.app.util.LockChoice
import com.rialkhan.app.util.SpeechHelper
import com.rialkhan.app.util.UserApiKeyManager
import com.rialkhan.app.util.lockChoiceOf
import kotlinx.coroutines.launch

private val SettingsTabs = listOf("ظاهر", "شبکه", "هوش مصنوعی", "پشتیبان‌گیری", "امنیت")

internal const val SETTINGS_TAB_ASSISTANT = 2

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
    val requestedTab by viewModel.requestedSettingsTab.collectAsStateWithLifecycle()
    LaunchedEffect(requestedTab) {
        val tab = requestedTab ?: return@LaunchedEffect
        if (tab in SettingsTabs.indices) selectedTab = tab
        viewModel.consumeRequestedSettingsTab()
    }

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
                )
                3 -> BackupTab(viewModel = viewModel)
                else -> SecurityTab(prefs = prefs, viewModel = viewModel)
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

/* ------------------------------ tab 5: security --------------------------- */

@Composable
private fun SecurityTab(
    prefs: com.rialkhan.app.util.AppPreferences,
    viewModel: MainViewModel,
) {
    val palette = LocalThemeColors.current
    val context = LocalContext.current
    // The same test the app's real lock gate uses (MainActivity), so this switch cannot promise an
    // unlocked app that the gate would still refuse.
    val lockAvailable = remember(prefs.appLockMethod) {
        AppLockManager.choiceUsable(context, lockChoiceOf(prefs.appLockMethod))
    }

    SectionCard(
        title = "امنیت و قفل برنامه",
        subtitle = "قفل ورود به برنامه با اثر انگشت یا رمز گوشی",
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "قفل برنامه با اثر انگشت یا رمز",
                fontSize = fs(14),
                color = palette.onSurface,
            )
            Spacer(modifier = Modifier.weight(1f))
            Switch(
                checked = prefs.appLockEnabled && lockAvailable,
                enabled = lockAvailable,
                onCheckedChange = { viewModel.setAppLockEnabled(it) },
            )
        }
        Text(
            text = if (prefs.appLockEnabled && !lockAvailable)
                "روشِ انتخابیِ قفل روی این گوشی کار نمی‌کند؛ قفل فعلاً اعمال نمی‌شود. روش را عوض کنید یا قفل صفحهٔ گوشی را تنظیم کنید."
            else if (!lockAvailable)
                "هیچ قفل یا اثر انگشتی روی گوشی تنظیم نشده است؛ ابتدا در تنظیمات اندروید قفل صفحه را فعال کنید"
            else if (prefs.appLockEnabled)
                "هنگام باز شدن برنامه، تأیید هویت بیومتریک یا رمز گوشی خواسته می‌شود"
            else
                "برنامه بدون قفل باز می‌شود",
            fontSize = fs(11),
            color = palette.onSurfaceVariant,
        )
    }

    val methods = remember(context) { AppLockManager.methodsAvailable(context) }
    // The choice the app actually locks with, read once. Both the selected tick and the stored
    // preference come from the same `prefs.appLockMethod` string, so they cannot drift apart.
    val selectedChoice = lockChoiceOf(prefs.appLockMethod)
    SectionCard(
        title = "روش‌های تأیید هویت",
        subtitle = "یکی را برای باز کردن قفل انتخاب کنید؛ فقط روش‌های در دسترس کار می‌کنند",
    ) {
        // The default row: accept whichever method the phone offers. It is selectable exactly when
        // at least one of the rows below is, which keeps it from being a choice that can strand the
        // owner (see MainActivity's choiceUsable gate).
        LockChoiceRow(
            label = "هر روش در دسترس",
            available = methods.values.any { it == BiometricManager.BIOMETRIC_SUCCESS },
            selected = selectedChoice == LockChoice.AnyAvailable,
            onClick = { viewModel.setAppLockMethod(LockChoice.AnyAvailable.name) },
        )
        methods.forEach { (method, code) ->
            // AuthMethod and LockChoice share these three names, so the contract's own parser maps
            // one to the other without a second table to keep in sync.
            val choice = lockChoiceOf(method.name)
            LockChoiceRow(
                label = method.titleFa,
                available = code == BiometricManager.BIOMETRIC_SUCCESS,
                selected = selectedChoice == choice,
                onClick = { viewModel.setAppLockMethod(choice.name) },
            )
        }
    }
}

/** The Persian name of each authenticator row — the labels the «امنیت» tab prints. */
private val AuthMethod.titleFa: String
    get() = when (this) {
        AuthMethod.StrongBiometric -> "اثر انگشت یا چهرهٔ امن"
        AuthMethod.WeakBiometric -> "تشخیصِ چهره"
        AuthMethod.DeviceCredential -> "رمز/الگو/پینِ دستگاه"
    }

/**
 * One selectable lock row. [onClick] is null when the method is unavailable, so the card is not
 * clickable at all and a tap on it can only do nothing; the «در دسترس نیست» line still prints, so
 * the reason the row is inert stays on screen. The tick carries a contentDescription, so the
 * selected state is readable aloud instead of being signalled by colour alone.
 */
@Composable
private fun LockChoiceRow(
    label: String,
    available: Boolean,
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
        onClick = if (available) onClick else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = "انتخاب‌شده",
                    tint = palette.primary,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                Spacer(modifier = Modifier.width(20.dp))
            }
            Spacer(modifier = Modifier.width(Space.Medium))
            Text(
                text = label,
                fontSize = fs(13),
                color = if (available) palette.onSurface else palette.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (!available) {
                Text(
                    text = "در دسترس نیست",
                    fontSize = fs(12),
                    color = palette.onSurfaceVariant,
                )
            }
        }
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
                text = "آنلاین با Gemini، آفلاین با مدل Gemma",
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
        title = "شبکه و پروکسی",
        subtitle = "وضعیت اتصال و تنظیمات پروکسی",
    ) {
        SettingLine(
            label = "پروکسی",
            value = if (prefs.proxyEnabled) "${prefs.proxyType.titleFa} ${prefs.proxyHost}:${prefs.proxyPort}" else "غیرفعال",
        )
        HealthSummary(health)
        TextButton(
            modifier = Modifier.heightIn(min = MinTouchTarget),
            onClick = { viewModel.setScreen(AppScreen.NETWORK) },
        ) {
            Text("تنظیمات پیشرفتهٔ شبکه و پروکسی", color = palette.primary, fontSize = fs(13))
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
private fun SettingLine(label: String, value: String, ltrValue: Boolean = false) {
    val palette = LocalThemeColors.current
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = fs(13), color = palette.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (ltrValue) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(value, fontSize = fs(13), fontWeight = FontWeight.Bold, color = palette.onSurface)
            }
        } else {
            Text(value, fontSize = fs(13), fontWeight = FontWeight.Bold, color = palette.onSurface)
        }
    }
}

/* ----------------------------- tab 3: assistant --------------------------- */

@Composable
private fun AssistantTab(
    prefs: com.rialkhan.app.util.AppPreferences,
    viewModel: MainViewModel,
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
        // Wave 1 — the free-key walkthrough sits above the manual field: a person with no key should
        // meet "get one" before "paste one". The field's own behaviour is untouched.
        val keyWizardText by viewModel.keyWizardStatusText.collectAsStateWithLifecycle()
        val keyWizardError by viewModel.keyWizardStatusIsError.collectAsStateWithLifecycle()
        val keyWizardSignal by viewModel.keyWizardExpandSignal.collectAsStateWithLifecycle()
        KeyWizardCard(
            hasStoredKey = hasUserKey,
            expandSignal = keyWizardSignal,
            statusText = keyWizardText,
            statusIsError = keyWizardError,
            onCandidate = { viewModel.checkAndSaveGeminiKey(it) },
        )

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

    val offlineModels by viewModel.offlineModels.collectAsStateWithLifecycle()
    val enginePreference by viewModel.scanEnginePreference.collectAsStateWithLifecycle()
    val activeAiMode by viewModel.activeAiMode.collectAsStateWithLifecycle()
    val offlineNotice by viewModel.offlineModelNotice.collectAsStateWithLifecycle()
    val deviceProfile by viewModel.deviceHardwareProfile.collectAsStateWithLifecycle()
    val recommendation by viewModel.modelRecommendation.collectAsStateWithLifecycle()

    SectionCard(
        title = "مدل‌های آفلاین (Gemma)",
        subtitle = "اجرای خوانش رسید و دستیار روی خود گوشی، بدون اینترنت",
    ) {
        Text(
            text = "حالت هوش مصنوعی",
            fontSize = fs(13),
            color = palette.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.Small)) {
            ScanEnginePreference.entries.forEach { pref ->
                SelectChip(
                    label = pref.labelFa,
                    selected = enginePreference == pref,
                    onClick = { viewModel.setScanEnginePreference(pref) },
                )
            }
        }
        SettingLine(
            label = "موتور فعال",
            value = when (activeAiMode) {
                AiMode.OnlineGemini -> "بینایی ماشین گوگل (آنلاین)"
                AiMode.OfflineGemma -> "مدل آفلاین Gemma"
            },
        )
        offlineNotice?.let { notice ->
            NoticeBanner(text = notice, tone = NoticeTone.Warn)
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = viewModel::clearOfflineModelNotice,
            ) {
                Text("متوجه شدم", fontSize = fs(13))
            }
        }
        DeviceHardwareAdvisorCard(
            profile = deviceProfile,
            recommendation = recommendation,
            onRefresh = { viewModel.refreshDeviceCapability() },
        )
        offlineModels.forEach { model ->
            OfflineModelCard(model, viewModel)
        }
    }
}

/** کارت مشاور سخت‌افزار: مشخصات گوشی، دلیل پیشنهاد و هشدارهای نرم را نشان می‌دهد. */
@Composable
private fun DeviceHardwareAdvisorCard(
    profile: DeviceHardwareProfile,
    recommendation: ModelRecommendation,
    onRefresh: () -> Unit,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.Medium),
        tintColor = palette.surfaceVariant,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            Text(
                text = "کدام مدل آفلاین برای گوشی من مناسب است؟",
                fontWeight = FontWeight.Bold,
                fontSize = fs(13),
                color = palette.onSurface,
            )
            SettingLine(
                label = "رم کل",
                value = modelSizeGbEn(profile.totalRamBytes),
                ltrValue = true,
            )
            SettingLine(
                label = "رم در دسترس",
                value = modelSizeGbEn(profile.availableRamBytes),
                ltrValue = true,
            )
            SettingLine(
                label = "فضای ذخیره‌سازی",
                value = "${modelSizeGbEn(profile.freeStorageBytes)} / ${modelSizeGbEn(profile.totalStorageBytes)}",
                ltrValue = true,
            )
            SettingLine(
                label = "هسته‌های پردازنده",
                value = PersianNumberUtil.toPersianDisplay(profile.cpuCores.toString()),
            )
            SettingLine(
                label = "معماری پردازنده",
                value = profile.primaryAbi.ifBlank { "نامشخص" },
                ltrValue = true,
            )
            Text(
                text = recommendation.summaryReasonFa,
                fontSize = fs(12),
                color = palette.onSurface,
                lineHeight = fs(18),
            )
            recommendation.warningsFa.forEach { warning ->
                NoticeBanner(text = warning, tone = NoticeTone.Warn)
            }
            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = onRefresh,
            ) {
                Text("بررسی مجدد سخت‌افزار", color = palette.primary, fontSize = fs(13))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineModelCard(
    model: OfflineModelUi,
    viewModel: MainViewModel,
) {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(Radius.Medium),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.Medium),
            verticalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            Text(
                text = model.spec.displayNameFa,
                fontWeight = FontWeight.Bold,
                fontSize = fs(14),
                color = palette.onSurface,
            )
            Text(
                text = model.spec.familyLabel,
                fontSize = fs(11),
                color = palette.onSurfaceVariant,
            )
            if (model.isRecommended) {
                Text(
                    text = "پیشنهاد‌شده برای گوشی شما",
                    fontWeight = FontWeight.Bold,
                    fontSize = fs(12),
                    color = palette.primary,
                )
            }
            Text(
                text = "حجم دانلود: ${modelSizeGiBFa(model.spec.sizeBytes)}",
                fontSize = fs(12),
                color = palette.onSurface,
            )
            if (model.advisory == DeviceAdvisory.Recommended) {
                Text(
                    text = model.advisory.labelFa,
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                )
            } else {
                NoticeBanner(text = model.advisory.labelFa, tone = NoticeTone.Warn)
            }
            if (model.installed) {
                Text(
                    text = if (model.active) "مدل فعال" else "نصب‌شده",
                    fontSize = fs(12),
                    color = palette.successColor,
                )
                if (!model.active) {
                    TextButton(
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                        onClick = { viewModel.setActiveOfflineModel(model.spec.id) },
                    ) {
                        Text("انتخاب به‌عنوان مدل فعال")
                    }
                }
                TextButton(
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                    onClick = { viewModel.deleteOfflineModel(model.spec.id) },
                ) {
                    Text("حذف", color = palette.errorColor)
                }
            } else {
                val download = model.download
                val status = download?.status
                val hasSavedBytes = (download?.bytesDownloaded ?: 0L) > 0L
                when {
                    status == DownloadStatus.Running -> {
                        ModelDownloadProgress(
                            percent = download.percent,
                            text = "در حال دانلود: ${modelSizeGiBFa(download.bytesDownloaded)} از " +
                                "${modelSizeGiBFa(model.spec.sizeBytes)} " +
                                "(${PersianNumberUtil.toPersianDisplay(download.percent.toString())}٪)",
                            speedText = downloadSpeedEn(download.speedBytesPerSecond),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Space.Small),
                            verticalArrangement = Arrangement.spacedBy(Space.Small),
                        ) {
                            Button(
                                onClick = { viewModel.pauseModelDownload(model.spec.id) },
                                modifier = Modifier.heightIn(min = MinTouchTarget),
                                shape = RoundedCornerShape(Radius.Medium),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primary,
                                    contentColor = palette.onPrimary,
                                ),
                            ) {
                                Text("توقف موقت", fontWeight = FontWeight.Bold)
                            }
                            TextButton(
                                modifier = Modifier.heightIn(min = MinTouchTarget),
                                onClick = { viewModel.cancelModelDownload(model.spec.id) },
                            ) {
                                Text("لغو و پاک‌کردن", color = palette.errorColor, fontSize = fs(13))
                            }
                        }
                    }
                    status == DownloadStatus.Paused && hasSavedBytes -> {
                        ModelDownloadProgress(
                            percent = download.percent,
                            text = "ذخیره‌شده: ${modelSizeGiBFa(download.bytesDownloaded)} از " +
                                "${modelSizeGiBFa(model.spec.sizeBytes)} " +
                                "(${PersianNumberUtil.toPersianDisplay(download.percent.toString())}٪)",
                        )
                        SavedDownloadActions(
                            onResume = { viewModel.requestModelDownload(model.spec.id) },
                            onDiscard = { viewModel.cancelModelDownload(model.spec.id) },
                        )
                    }
                    status == DownloadStatus.Failed -> {
                        NoticeBanner(
                            text = download.errorFa ?: "دانلود ناتمام ماند.",
                            tone = NoticeTone.Blocked,
                        )
                        if (hasSavedBytes) {
                            ModelDownloadProgress(
                                percent = download.percent,
                                text = "ذخیره‌شده: ${modelSizeGiBFa(download.bytesDownloaded)} از " +
                                    "${modelSizeGiBFa(model.spec.sizeBytes)} " +
                                    "(${PersianNumberUtil.toPersianDisplay(download.percent.toString())}٪)",
                            )
                            SavedDownloadActions(
                                onResume = { viewModel.requestModelDownload(model.spec.id) },
                                onDiscard = { viewModel.cancelModelDownload(model.spec.id) },
                            )
                        } else {
                            Button(
                                onClick = { viewModel.requestModelDownload(model.spec.id) },
                                modifier = Modifier.heightIn(min = MinTouchTarget),
                                shape = RoundedCornerShape(Radius.Medium),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.primary,
                                    contentColor = palette.onPrimary,
                                ),
                            ) {
                                Text("تلاش دوباره", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    else -> {
                        val errorFa = download?.errorFa
                        if (errorFa != null) {
                            NoticeBanner(text = errorFa, tone = NoticeTone.Blocked)
                        }
                        Button(
                            onClick = { viewModel.requestModelDownload(model.spec.id) },
                            modifier = Modifier.heightIn(min = MinTouchTarget),
                            shape = RoundedCornerShape(Radius.Medium),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primary,
                                contentColor = palette.onPrimary,
                            ),
                        ) {
                            Text("دانلود", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

/** نوار پیشرفت به‌همراه متن بایت‌های دانلودشده و سرعت زندهٔ دانلود برای کارت مدل آفلاین. */
@Composable
private fun ModelDownloadProgress(percent: Int, text: String, speedText: String? = null) {
    val palette = LocalThemeColors.current
    LinearProgressIndicator(
        progress = { percent.coerceIn(0, 100) / 100f },
        modifier = Modifier.fillMaxWidth(),
        color = palette.primary,
        trackColor = palette.outline.copy(alpha = 0.2f),
    )
    Text(
        text = text,
        fontSize = fs(12),
        color = palette.onSurface,
    )
    if (speedText != null) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = speedText,
                fontSize = fs(12),
                fontWeight = FontWeight.Bold,
                color = palette.primary,
            )
        }
    }
}

/** دکمه‌های «ادامه دانلود» و «پاک‌کردن فایل ناقص» برای دانلود نیمه‌کارهٔ ذخیره‌شده روی دیسک. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SavedDownloadActions(
    onResume: () -> Unit,
    onDiscard: () -> Unit,
) {
    val palette = LocalThemeColors.current
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        Button(
            onClick = onResume,
            modifier = Modifier.heightIn(min = MinTouchTarget),
            shape = RoundedCornerShape(Radius.Medium),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = palette.onPrimary,
            ),
        ) {
            Text("ادامه دانلود", fontWeight = FontWeight.Bold)
        }
        TextButton(
            modifier = Modifier.heightIn(min = MinTouchTarget),
            onClick = onDiscard,
        ) {
            Text("پاک‌کردن فایل ناقص", color = palette.errorColor, fontSize = fs(13))
        }
    }
}

/* ------------------------------ tab 4: backup ----------------------------- */

/**
 * The 2026-10-18 voice contract, item A3 -- the voice-sheet row's own tail.
 *
 * Two facts, in that order, and nothing else: the test chime is rendered by [ChimePlayer] through
 * `AudioTrack` on this device, while a spoken figure goes out through
 * [SpeechHelper.speakCloudFirst] over the internet. The sheet's sample-read button was deleted, so
 * there is no control left in the sheet that can voice an amount through the handset's own engine,
 * and the row no longer has to name one. No document in this repository records a decision that the
 * sheet keeps an on-device sample, and the register says the opposite: no amount, anywhere, may be
 * voiced by the handset's own engine.
 *
 * Written as codepoint escapes so the line stays pure ASCII: this repository's tooling has been
 * measured corrupting Persian on write, the same reason `CloudVoicePlayer.kt` (`CloudReadingLabelFa`)
 * is escapes, and `ManualScreenVoiceRouteTest` judges these bytes rather than trusting them. Every
 * fragment is spliced from a file that already owns it and none is retyped --
 * "test chime" and "plays" and "is read" from `VoiceCustomizationSheet.kt` (the chime button's label,
 * its banner, its preview card), "on this device" from `SpeechHelper.kt` (`voiceAvailabilityMessage`),
 * "amount" from `CloudReadingLabelFa`, "over the internet" and the separating semicolon from
 * `SpeechHelper.kt` (`RecogniserRouteUnknownFa`).
 */
internal const val VoiceSheetRowTailFa =
    "\u0632\u0646\u06af\u0020\u0622\u0632\u0645\u0627\u06cc\u0634\u0020\u0631\u0648\u06cc\u0020\u0627\u06cc\u0646\u0020\u062f\u0633\u062a\u06af\u0627\u0647\u0020\u067e\u062e\u0634\u0020\u0645\u06cc\u200c\u0634\u0648\u062f\u061b\u0020\u0645\u0628\u0644\u063a\u0020\u0627\u0632\u0020\u0631\u0627\u0647\u0650\u0020\u0627\u06cc\u0646\u062a\u0631\u0646\u062a\u0020\u062e\u0648\u0627\u0646\u062f\u0647\u0020\u0645\u06cc\u200c\u0634\u0648\u062f."

enum class BackupCard { Local, GoogleDrive }

/** Which backup cards the tab draws. The local card is always drawn; the Google card is the lane. */
fun visibleBackupCards(cloudEnabled: Boolean = CloudFeatures.ENABLED): List<BackupCard> =
    if (cloudEnabled) listOf(BackupCard.Local, BackupCard.GoogleDrive) else listOf(BackupCard.Local)

@Composable
private fun BackupTab(viewModel: MainViewModel) {
    val palette = LocalThemeColors.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val outcome by viewModel.backupOutcome.collectAsStateWithLifecycle()
    val running by viewModel.runningBackup.collectAsStateWithLifecycle()
    // Collected, not merely read: the account below is a plain getter over the stored session, and
    // nothing else this screen observes moves when someone signs in or out of Google. Bare, it left
    // the banner printing the address of a session that had just been let go, with both Drive rows
    // still enabled beside it.
    val accessState by viewModel.accessState.collectAsStateWithLifecycle()
    // The ACCOUNT session, collected beside the Drive one and answering a different question: the
    // account lane's own gateway decides whether a signed-in account exists, while `accessState` only
    // says whether a Google identity is held FOR THE BACKUP. The sign-out row below is drawn off this
    // one, so a Drive session alone never offers to sign out of an account.
    val accountState by viewModel.accountState.collectAsStateWithLifecycle()
    // The address the live Google session holds, or null. Read rather than picked: the platform
    // account list this card used to show is not what a backup goes to any more, and choosing an
    // address the app holds no token for would only send one sync to the wrong place.
    val driveAccount = remember(accessState) { viewModel.driveAccountName }
    val openLink = LocalUriHandler.current
    var confirmRestore by remember { mutableStateOf(false) }
    // T-38 — Google hands the app-folder consent over as a PendingIntent, which only a visible
    // component may start. The ViewModel publishes it and this screen is the one that opens it, then
    // presses send again so a backup that was waiting on permission finishes without a second tap.
    val activity = LocalActivity.current
    val driveConsent by viewModel.driveConsent.collectAsStateWithLifecycle()
    val launchConsent =
        rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            viewModel.pushBackupToDrive(activity)
        }
    if (BackupCard.GoogleDrive in visibleBackupCards()) {
    LaunchedEffect(driveConsent) {
        driveConsent?.let { consent ->
            viewModel.driveConsentShown()
            launchConsent.launch(IntentSenderRequest.Builder(consent.intentSender).build())
        }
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
        BackupButton("ساخت فایل پشتیبان", busy = running == BackupAction.LocalWrite) { viewModel.exportBackupLocally() }
        BackupButton("بازیابی از آخرین فایل", busy = running == BackupAction.LocalRestore) { viewModel.restoreBackupLocally() }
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

    if (BackupCard.GoogleDrive in visibleBackupCards()) {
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
            busy = running == BackupAction.DriveSend,
            enabled = driveBackupEnabled(driveAccount),
        ) { viewModel.pushBackupToDrive(activity) }
        BackupButton(
            label = "بازیابی از Drive",
            busy = running == BackupAction.DriveRestore,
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
    }

    // The ACCOUNT sign-out and the DRIVE sign-out are two separate controls on purpose: the row inside
    // the card above ends the Google session the backup needs (`signOutOfGoogle`), while this one ends
    // the signed-in account (`signOutOfAccount`) — two different questions about the same person, and
    // the card must not conflate them. So this row is drawn only while the ACCOUNT is signed in, never
    // merely because a Drive session exists, and it carries its own label beside the Drive one.
    if (accountState is AccountState.SignedIn) {
        BackupButton(label = AccountStrings.ACCOUNT_SIGN_OUT_FA, busy = false) {
            viewModel.signOutOfAccount()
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
internal fun BackupButton(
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
