package com.rialkhan.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
    val palette = LocalThemeColors.current

    Scaffold(
        bottomBar = {
            RialKhanBottomBar(
                currentScreen = currentScreen,
                onScreenSelected = { viewModel.setScreen(it) },
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(palette.backgroundGradient),
        ) {
            Crossfade(targetState = currentScreen, label = "screenCrossfade") { screen ->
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

@Composable
fun RialKhanBottomBar(
    currentScreen: AppScreen,
    onScreenSelected: (AppScreen) -> Unit,
) {
    val palette = LocalThemeColors.current

    NavigationBar(
        modifier = Modifier
            .height(76.dp)
            .clip(RoundedCornerShape(topStart = Radius.Large, topEnd = Radius.Large)),
        containerColor = palette.surfaceVariant.copy(alpha = 0.96f),
        contentColor = palette.onSurface,
    ) {
        AppScreen.bottomBarEntries.forEach { screen ->
            val isSelected = currentScreen == screen
            NavigationBarItem(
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
