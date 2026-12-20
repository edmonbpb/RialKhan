package com.rialkhan.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.ui.account.AccountController
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.screens.AssistantScreen
import com.rialkhan.app.ui.screens.HistoryScreen
import com.rialkhan.app.ui.screens.ManualInputScreen
import com.rialkhan.app.ui.screens.NetworkSettingsScreen
import com.rialkhan.app.ui.screens.ScanScreen
import com.rialkhan.app.ui.screens.SettingsScreen
import com.rialkhan.app.ui.screens.account.AccountStrings
import com.rialkhan.app.ui.screens.account.LoginScreen
import com.rialkhan.app.ui.screens.account.VerifyPendingScreen
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.OledDarkBackground
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.RialKhanTheme
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.AppLockManager
import com.rialkhan.app.util.LockChoice
import com.rialkhan.app.util.lockChoiceOf
import com.rialkhan.app.util.showsAccountGate

/**
 * Root activity: single-task by manifest (SPEC.md §6), RTL by composition, and the only place
 * that publishes the theme, day/night and typography configuration to the tree.
 *
 * The account gate (docs/contracts/account-lane-contract.md) is read HERE, above the shell, and it is
 * the only door: the app is one activity with an internal screen enum, so a gate that wrapped each tab
 * separately would be a gate with six ways past it. The state comes from [MainViewModel.accountState],
 * which is refreshed once at start from the real session, so what the gate reads is a reloaded answer
 * rather than the last thing a screen happened to publish.
 *
 * The three states that open the shell, and the one that does not:
 *  - [AccountState.SignedIn] — a verified address; the shell opens;
 *  - [AccountState.Unavailable] — no `google-services.json` in this build, so no account can exist at
 *    all. The shell opens, because locking a person out of an app that has worked without an account
 *    would be a defect the contract explicitly forbids, not a security win;
 *  - [AccountState.EmailSent] and [AccountState.Failed] — transient answers to a button, never a
 *    session, so they hold the sign-in screen rather than opening the shell on them;
 *  - [AccountState.NeedsVerification] with a non-blank address — the pending screen;
 *  - [AccountState.NeedsVerification] with a BLANK address — «no account is named», which is how this
 *    lane spells signed-out (the frozen state set has no member for it), so it shows the sign-in screen.
 */
class MainActivity : FragmentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private fun showBiometricPrompt(choice: LockChoice) {
        if (!AppLockManager.choiceUsable(this, choice)) return
        val executor = ContextCompat.getMainExecutor(this)
        val biometricPrompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                viewModel.unlockApp()
            }
        })
        biometricPrompt.authenticate(AppLockManager.buildPromptInfo(choice))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // S-02 — the app-switcher thumbnail and any screenshot would show amounts and receipt text.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        setContent {
            val themeMode by viewModel.currentTheme.collectAsStateWithLifecycle()
            val dayNight by viewModel.dayNight.collectAsStateWithLifecycle()
            val typography by viewModel.typography.collectAsStateWithLifecycle()
            val isAppLocked by viewModel.isAppLocked.collectAsStateWithLifecycle()
            // The lock the owner picked, and whether this phone can actually satisfy it. A choice
            // the device cannot fulfil (e.g. device-credential on a phone with no screen lock) must
            // never trap the owner behind a prompt that cannot be answered, so the lock screen is
            // gated on `choiceUsable` as well as `isAppLocked`.
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val context = LocalContext.current
            val choice = remember(prefs.appLockMethod) { lockChoiceOf(prefs.appLockMethod) }
            val choiceUsable = remember(choice) { AppLockManager.choiceUsable(context, choice) }
            val locked = isAppLocked && choiceUsable

            LaunchedEffect(locked) {
                if (locked) {
                    showBiometricPrompt(choice)
                }
            }

            // One session read at start; the gate below reads the answer it publishes.
            LaunchedEffect(Unit) {
                viewModel.refreshAccountState()
            }

            RialKhanTheme(
                themeMode = themeMode,
                dayNight = dayNight,
                typographyConfig = typography,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Owner feedback 2026-12-20 — the status/notification bar is excluded from the
                    // day palette: a dedicated dark strip sits above every screen so the white
                    // system icons stay legible in both Day and Night modes.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(OledDarkBackground),
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            if (locked) {
                                LockScreen(onUnlockClick = { showBiometricPrompt(choice) })
                            } else if (showsAccountGate()) {
                                AccountGate(viewModel = viewModel)
                            } else {
                                RialKhanMainApp(viewModel = viewModel)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Coming back to the foreground means the picker interaction is over, so the flag must not
        // outlive it; a picker that never returned would otherwise keep the app unlocked for good.
        AppLockManager.endExternalPicker()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations &&
            !AppLockManager.isWaitingForExternalPicker() &&
            viewModel.preferences.value.appLockEnabled
        ) {
            viewModel.lockApp()
        }
    }
}

/**
 * The account gate: decides between the sign-in screen, the «waiting for verification» screen and the
 * shell, and it is the ONLY place that decision is made (docs/contracts/account-lane-contract.md).
 *
 * Holding [MainViewModel.accountResolved] false first is what keeps the gate from guessing: the session
 * read is asynchronous, and a gate that treated «not read yet» as «signed in» would flash the shell for
 * one frame to somebody who is about to be asked to sign in. A neutral empty frame is drawn instead.
 *
 * The routing is total — every [AccountState] member is placed — because a `when` with a hole is exactly
 * the shape a future state could fall through and open the shell by omission. The blank-address rule for
 * [AccountState.NeedsVerification] is the lane's own spelling of «signed out», documented where
 * `AccountController.checkVerification` produces it.
 */
@Composable
fun AccountGate(viewModel: MainViewModel) {
    val state by viewModel.accountState.collectAsStateWithLifecycle()
    val resolved by viewModel.accountResolved.collectAsStateWithLifecycle()
    val controller = viewModel.accountController
    var pendingEmail by remember { mutableStateOf("") }

    if (!resolved) {
        // Nothing is known yet: draw an empty frame rather than a guess in either direction.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(LocalThemeColors.current.backgroundGradient),
        )
        return
    }

    when (val current = state) {
        // The two states that open the shell. A SignedIn carries a verified address; Unavailable is
        // this build having no account service at all, which the contract forbids locking anyone out of.
        is AccountState.SignedIn, AccountState.Unavailable ->
            RialKhanMainApp(viewModel = viewModel)

        // A pending address and every transient answer hold the sign-in screen. `Failed` and `EmailSent`
        // are answers to a button, not sessions: opening the shell on one of them is exactly the shape
        // that would let a half session (a verified flag with no address, which `checkVerification`
        // reports as Failed) become a way in. They are placed with the blank-address pending state.
        is AccountState.NeedsVerification, is AccountState.Failed, AccountState.EmailSent ->
            if (current is AccountState.NeedsVerification && current.email.isNotBlank()) {
                PendingVerificationGate(
                    viewModel = viewModel,
                    controller = controller,
                    email = current.email.ifBlank { pendingEmail },
                )
            } else {
                LoginScreen(
                    controller = controller,
                    // A successful sign-in speaks for itself: the session is re-read so the shell opens
                    // on the real uid and address rather than on one this composable invented.
                    onSignedIn = { viewModel.refreshAccountState() },
                    onNeedsVerification = { email ->
                        pendingEmail = email
                        viewModel.onAccountStateChanged(AccountState.NeedsVerification(email))
                    },
                )
            }
    }
}

/**
 * The «waiting for e-mail verification» screen, with its three actions wired to the controller.
 *
 * It owns the busy flag and the notice locally: both are answers to a tap, and neither is a session the
 * gate or the shell needs to know about. [onBackToSignIn] signs the session out through the controller
 * and re-reads it, so the gate lands on the blank-address pending state that renders the sign-in screen.
 */
@Composable
private fun PendingVerificationGate(
    viewModel: MainViewModel,
    controller: AccountController,
    email: String,
) {
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    fun run(block: (onResult: (AccountState) -> Unit) -> Unit) {
        if (busy) return
        notice = null
        busy = true
        block { state ->
            busy = false
            when (state) {
                is AccountState.SignedIn -> viewModel.onAccountStateChanged(state)
                is AccountState.NeedsVerification -> notice = AccountStrings.VERIFY_STILL_UNVERIFIED_FA
                AccountState.EmailSent -> notice = AccountStrings.VERIFY_EMAIL_SENT_FA
                is AccountState.Failed -> notice = state.messageFa
                AccountState.Unavailable -> notice = AccountStrings.ACCOUNT_UNAVAILABLE_FA
            }
        }
    }

    VerifyPendingScreen(
        email = email,
        onCheckStatus = { run { done -> controller.checkVerification(done) } },
        onResendEmail = { run { done -> controller.sendVerification(done) } },
        onBackToSignIn = {
            controller.signOut()
            viewModel.onAccountStateChanged(AccountState.NeedsVerification(""))
            viewModel.refreshAccountState()
        },
        busy = busy,
        notice = notice,
    )
}

@Composable
fun LockScreen(onUnlockClick: () -> Unit) {
    val palette = LocalThemeColors.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.backgroundGradient),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.Medium),
            modifier = Modifier
                .padding(Space.Large)
                .widthIn(max = ContentMaxWidth),
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = "ریال‌خوان قفل است",
                tint = palette.primary,
                modifier = Modifier.size(64.dp),
            )
            Text(
                text = "ریال‌خوان قفل است",
                fontSize = fs(22),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
            )
            Text(
                text = "برای دسترسی، هویت خود را تأیید کنید",
                fontSize = fs(14),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(Space.Small))
            Button(
                onClick = onUnlockClick,
                modifier = Modifier.heightIn(min = MinTouchTarget),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary,
                ),
                shape = RoundedCornerShape(Radius.Medium),
            ) {
                Text(
                    text = AppLockManager.UNLOCK_BUTTON_TEXT,
                    fontSize = fs(14),
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun RialKhanMainApp(viewModel: MainViewModel) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    // B-53 -- the automatic Drive lane is a `WhileSubscribed` flow on purpose: it runs exactly while
    // this composition is alive. A composition survives `onStop`, so a bare collector here kept the
    // tick firing in the background; collecting only in `STARTED` is what actually stops it when the
    // app leaves the foreground. Without a collector the tick never runs at all and the switch in the
    // backup tab would be a control that does nothing -- so the subscription lives at app scope, not
    // inside one tab.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.autoBackupTick.collect { }
        }
    }
    val palette = LocalThemeColors.current

    // Read from the same inset `imePadding()` consumes, so the strip below and the composer cannot
    // disagree about whether the keyboard is up.
    val imeIsVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    // One-time security suggestion: shown once when the lock is off, never suggested before, and at
    // least one auth method is usable on this device. Both buttons set the flag, so it appears at
    // most once (first launch or first Google login, whichever comes first).
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val anyMethod = remember {
        AppLockManager.methodsAvailable(context).values.any { it == BiometricManager.BIOMETRIC_SUCCESS }
    }
    if (!prefs.appLockEnabled && !prefs.appLockSuggestionShown && anyMethod) {
        AlertDialog(
            onDismissRequest = { viewModel.markAppLockSuggestionShown() },
            title = { Text("قفلِ برنامه را فعال کنید") },
            text = { Text("برای محافظت از اطلاعات شما و خودِ برنامه، قفلِ ورود را روشن کنید.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setAppLockEnabled(true)
                        viewModel.markAppLockSuggestionShown()
                    },
                ) {
                    Text("فعال کن")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.markAppLockSuggestionShown() }) {
                    Text("بعداً")
                }
            },
        )
    }

    Scaffold(
        topBar = { RialKhanTopBar() },
        // The keyboard covers the bottom system inset, so reserving it a second time under the
        // composer left 135px of nothing between the input box and the keyboard (measured on the
        // SM-A155F: composer bottom y=1048, keyboard top y=1186). Only while the keyboard is up.
        contentWindowInsets =
            if (imeIsVisible) WindowInsets(0.dp, 0.dp, 0.dp, 0.dp)
            else WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
        bottomBar = {
            // The keyboard is measured at 1152px of the 2340px screen and the navigation strip is a
            // further 360px that the keyboard now covers. Reserving both leaves the chat list 63px
            // tall (measured on the SM-A155F: header, search box and composer filled the window and
            // every stored message fell out of view), so the strip is put away while typing.
            if (!imeIsVisible) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    RialKhanBottomBar(
                        currentScreen = currentScreen,
                        onScreenSelected = { screen -> viewModel.setScreen(screen) },
                    )
                }
            }
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(palette.backgroundGradient),
            contentAlignment = Alignment.TopCenter,
        ) {
            // SPEC.md §4.1 / DESIGN_SYSTEM.md §1 — the body stops at 760.dp and is centred. A
            // 412.dp phone sits under the cap, so nothing moves until the screen gets wide.
            Box(
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth(),
            ) {
                Crossfade(targetState = currentScreen, label = "screenCrossfade") { screen ->
                    // The six below are the whole of `AppScreen`. It used to carry a seventh, gated
                    // entry whose branch drew nothing at all because the lock owned the screen; with
                    // the gate removed (docs/reports/raw/no-login-gate-contract-2026-10-17.md) no
                    // destination here is allowed to leave the body empty.
                    when (screen) {
                        AppScreen.SCAN -> ScanScreen(viewModel = viewModel)
                        AppScreen.MANUAL -> ManualInputScreen(viewModel = viewModel)
                        AppScreen.ASSISTANT -> AssistantScreen(viewModel = viewModel)
                        AppScreen.HISTORY -> HistoryScreen(viewModel = viewModel)
                        AppScreen.NETWORK -> NetworkSettingsScreen(viewModel = viewModel)
                        AppScreen.SETTINGS -> SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}

@Composable
fun RialKhanBottomBar(
    currentScreen: AppScreen,
    onScreenSelected: (AppScreen) -> Unit,
) {
    val palette = LocalThemeColors.current

    NavigationBar(
        modifier = Modifier
            .widthIn(max = BottomBarMaxWidth)
            .fillMaxWidth()
            // DEFECT 2 — no height is pinned here on purpose; the bar is Material's own minimum and
            // nothing less. Verified in the material3 1.3.0 sources: NavigationBar floors its Row at
            // NavigationBarHeight = 80.dp *after* windowInsetsPadding, every item re-floors itself at
            // the same 80.dp *after* the caller's modifier, and the item's inner layout places
            // icon (24.dp) + 4.dp + 4.dp + label at that height whatever box it is handed. So the old
            // `height(76.dp)` clamped the row to 76 - 48 = 28.dp and let the label hang out of its
            // own clickable box (measured on the phone: item box [0,2126][198,2205] = 79px, label at
            // y=2187..2236) — the icon answered taps, the label did not. 80.dp is the shortest height
            // whose item box still contains icon *and* label (DESIGN_SYSTEM.md §6).
            .clip(RoundedCornerShape(topStart = Radius.Large, topEnd = Radius.Large)),
        containerColor = palette.surfaceVariant.copy(alpha = 0.96f),
        contentColor = palette.onSurface,
        // Spelled out because it is load-bearing, not decoration: Scaffold's paddingValues.bottom is
        // the bar's own measured height and nothing else (`bottom = bottomBarHeight` whenever a
        // bottomBar exists), so this is the *only* place the navigation-strip is paid for. Passing
        // WindowInsets(0.dp) would not remove a double count — it would drop the row onto the
        // Back/Home/Recents buttons (nav.xml: navigationBarBackground [0,2205][1080,2340]) and kill
        // label taps again, which is what main-01.png shows.
        windowInsets = NavigationBarDefaults.windowInsets,
    ) {
        AppScreen.bottomBarEntries.forEach { screen ->
            val isSelected = currentScreen == screen
            NavigationBarItem(
                // DEFECT 2 — inert today, and kept anyway. Material applies its own
                // `defaultMinSize(80.dp)` to the item *after* this modifier, so the 80.dp floor wins
                // and 48.dp never bites. It stays as the guard for what DESIGN_SYSTEM.md §6 and
                // TEST_PLAN.md §4.2 promise: 80.dp is a library constant, 48.dp is this app's, and if
                // a future Material lowers that constant the clickable box still holds icon *and*
                // label rather than repeating the overflow the 76.dp pin caused.
                modifier = Modifier.heightIn(min = MinTouchTarget),
                selected = isSelected,
                onClick = { onScreenSelected(screen) },
                icon = {
                    Icon(
                        imageVector = screen.icon,
                        contentDescription = screen.titleFa,
                        modifier = Modifier.size(24.dp),
                    )
                },
                label = {
                    Text(
                        text = screen.titleFa,
                        fontSize = fs(11),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = palette.primary,
                    unselectedIconColor = palette.onSurfaceVariant,
                    selectedTextColor = palette.primary,
                    unselectedTextColor = palette.onSurfaceVariant,
                    indicatorColor = palette.primary.copy(alpha = 0.15f),
                ),
            )
        }
    }
}

/**
 * The app bar is the word mark and nothing else. It used to hold the logout control, painted in the
 * theme's error colour, but signing out moved into the Settings backup card on 2026-10-17
 * (docs/reports/raw/no-login-gate-contract-2026-10-17.md) and a top-bar door back to a sign-in screen
 * that no longer exists is the defect that report was written about. The bar keeps Material's own row
 * height so the word mark never clips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RialKhanTopBar() {
    val palette = LocalThemeColors.current

    // expandedHeight is spelled out because the library keeps a deprecated, shorter overload
    // beside it; the value named here is that newer overload's own default.
    TopAppBar(
        expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight,
        // The dark status-bar strip already reserves the top inset; letting the app bar add it a
        // second time would push the word mark down by the status bar height on edge-to-edge builds.
        windowInsets = WindowInsets(0.dp),
        title = {
            Text(
                text = "ریال‌خوان",
                fontSize = fs(20),
                fontWeight = FontWeight.Bold,
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = palette.surfaceVariant.copy(alpha = 0.96f),
            titleContentColor = palette.onSurface,
        ),
    )
}

/**
 * SPEC.md §4.1 / DESIGN_SYSTEM.md §1 — the two wide-screen limits. A 412.dp phone is under both,
 * so they only bite on tablets and foldables and the phone layout is pixel-for-pixel what it was.
 */
private val ContentMaxWidth = 760.dp
private val BottomBarMaxWidth = 640.dp
