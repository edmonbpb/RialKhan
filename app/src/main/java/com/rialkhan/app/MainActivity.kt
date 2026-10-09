package com.rialkhan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.screens.AssistantScreen
import com.rialkhan.app.ui.screens.HistoryScreen
import com.rialkhan.app.ui.screens.LoginScreen
import com.rialkhan.app.ui.screens.ManualInputScreen
import com.rialkhan.app.ui.screens.NetworkSettingsScreen
import com.rialkhan.app.ui.screens.ScanScreen
import com.rialkhan.app.ui.screens.SettingsScreen
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.RialKhanTheme
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel

/**
 * Root activity: single-task by manifest (SPEC.md §6), RTL by composition, and the only place
 * that publishes the theme, day/night and typography configuration to the tree.
 *
 * It also owns the access gate (SPEC.md §3): while the state is locked, `LoginScreen` is the whole
 * UI, and no screen composable is even reached.
 */
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val themeMode by viewModel.currentTheme.collectAsStateWithLifecycle()
            val dayNight by viewModel.dayNight.collectAsStateWithLifecycle()
            val typography by viewModel.typography.collectAsStateWithLifecycle()

            RialKhanTheme(
                themeMode = themeMode,
                dayNight = dayNight,
                typographyConfig = typography,
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    RialKhanMainApp(viewModel = viewModel)
                }
            }
        }
    }
}

@Composable
fun RialKhanMainApp(viewModel: MainViewModel) {
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val accessState by viewModel.accessState.collectAsStateWithLifecycle()
    // B-53 -- the automatic Drive lane is a `WhileSubscribed` flow on purpose: it runs exactly while
    // this composition is alive and stops when the app leaves the foreground, which is the only
    // lifecycle reach this screen has without adding a scheduling dependency. Without a collector
    // here the tick never runs at all and the switch in the backup tab would be a control that does
    // nothing -- so the subscription lives at app scope, not inside one tab.
    LaunchedEffect(Unit) {
        viewModel.autoBackupTick.collect { }
    }
    val palette = LocalThemeColors.current
    var logoutRequested by remember { mutableStateOf(false) }

    // SPEC.md §3.2 step 3 / TEST_PLAN.md §3.2 step 4 — while the gate is shut this *is* the
    // composition: no Scaffold, no bars, no destination to navigate to, so nothing routes around
    // LoginScreen. Choosing a door is the only way any code below ever runs.
    if (accessState.isLocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.backgroundGradient),
            contentAlignment = Alignment.TopCenter,
        ) {
            LoginScreen(
                viewModel = viewModel,
                onSignedIn = { email -> viewModel.onGoogleSignedIn(email) },
                onGuestContinued = { viewModel.continueAsGuest() },
                modifier = Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxWidth(),
            )
        }
        return
    }

    Scaffold(
        topBar = {
            RialKhanTopBar(onLogoutRequested = { logoutRequested = true })
        },
        bottomBar = {
            // SPEC.md §4.1 — the bar carries its own, narrower limit and stays centred, so it is
            // still reachable with one thumb on a tablet rather than stretched edge to edge.
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                RialKhanBottomBar(
                    currentScreen = currentScreen,
                    onScreenSelected = { screen -> viewModel.setScreen(screen) },
                )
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
                    when (screen) {
                        // The gate above owns LOGIN, and an unlocked composition never settles
                        // here: logoutUser() locks and routes to LOGIN in the same step.
                        AppScreen.LOGIN -> Unit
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

    if (logoutRequested) {
        RialKhanLogoutDialog(
            onDismiss = { logoutRequested = false },
            onConfirm = {
                logoutRequested = false
                viewModel.logoutUser()
            },
        )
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
 * SPEC.md §3.2 step 1 — the logout control sits in the top bar and wears the theme's error colour.
 * The bar keeps Material's own row height so the word mark never clips, while the control is
 * never smaller than the target TEST_PLAN.md §4.2 requires.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RialKhanTopBar(onLogoutRequested: () -> Unit) {
    val palette = LocalThemeColors.current

    // expandedHeight is spelled out because the library keeps a deprecated, shorter overload
    // beside it; the value named here is that newer overload's own default.
    TopAppBar(
        expandedHeight = TopAppBarDefaults.TopAppBarExpandedHeight,
        title = {
            Text(
                text = "ریال‌خوان",
                fontSize = fs(20),
                fontWeight = FontWeight.Bold,
            )
        },
        actions = {
            IconButton(
                onClick = onLogoutRequested,
                modifier = Modifier.sizeIn(
                    minWidth = MinTouchTarget,
                    minHeight = MinTouchTarget,
                ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Logout,
                    contentDescription = "خروج از حساب",
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = palette.surfaceVariant.copy(alpha = 0.96f),
            titleContentColor = palette.onSurface,
            actionIconContentColor = palette.errorColor,
            navigationIconContentColor = palette.onSurfaceVariant,
        ),
    )
}

/** TEST_PLAN.md §3.2 step 1 — logout is never one tap, and the copy says what survives it. */
@Composable
private fun RialKhanLogoutDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val palette = LocalThemeColors.current

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(Radius.Card),
        containerColor = palette.surface,
        titleContentColor = palette.onSurface,
        textContentColor = palette.onSurfaceVariant,
        iconContentColor = palette.errorColor,
        icon = {
            Icon(imageVector = Icons.AutoMirrored.Rounded.Logout, contentDescription = null)
        },
        title = {
            Text(text = "خروج از برنامه", fontSize = fs(18), fontWeight = FontWeight.Bold)
        },
        text = {
            Text(
                text = "با خروج، هم حالت مهمان و هم نشست گوگل پاک می‌شود و برنامه دوباره قفل " +
                    "می‌گردد. تاریخچهٔ محلی دست‌نخورده می‌ماند.",
                fontSize = fs(13),
                lineHeight = fs(21),
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Text(
                    text = "خروج",
                    color = palette.errorColor,
                    fontSize = fs(14),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = MinTouchTarget),
            ) {
                Text(
                    text = "انصراف",
                    color = palette.onSurfaceVariant,
                    fontSize = fs(14),
                )
            }
        },
    )
}

/**
 * SPEC.md §4.1 / DESIGN_SYSTEM.md §1 — the two wide-screen limits. A 412.dp phone is under both,
 * so they only bite on tablets and foldables and the phone layout is pixel-for-pixel what it was.
 */
private val ContentMaxWidth = 760.dp
private val BottomBarMaxWidth = 640.dp
