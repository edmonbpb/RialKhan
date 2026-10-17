package com.rialkhan.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class AppScreen(
    val titleFa: String,
    val icon: ImageVector,
    /** The advanced network page is opened from Settings, so it is not a bottom-bar destination. */
    val inBottomBar: Boolean = true,
) {
    // There used to be a seventh entry, LOGIN, and it was the launch gate: while no session and no
    // guest choice were on record `MainActivity` rendered `LoginScreen` alone, with no Scaffold and
    // no navigation around it. The gate was removed on 2026-10-17
    // (docs/reports/raw/no-login-gate-contract-2026-10-17.md) — the six below are every destination
    // there has ever been, and the app opens on one of them.
    SCAN("اسکن فیش", Icons.Rounded.DocumentScanner),
    MANUAL("تبدیل دستی", Icons.Rounded.Calculate),
    ASSISTANT("دستیار هوشمند", Icons.Rounded.AutoAwesome),
    HISTORY("تاریخچه", Icons.Rounded.History),
    NETWORK("شبکه و تحریم", Icons.Rounded.Settings, inBottomBar = false),
    SETTINGS("تنظیمات", Icons.Rounded.Settings);

    companion object {
        val bottomBarEntries: List<AppScreen> = entries.filter { it.inBottomBar }
    }
}
