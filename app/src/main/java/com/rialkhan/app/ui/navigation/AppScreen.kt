package com.rialkhan.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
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
    /**
     * SPEC.md §3.1 — the gate destination. It is never a bottom-bar entry: while the gate is shut
     * `MainActivity` renders `LoginScreen` on its own, with no Scaffold and no navigation around it.
     */
    LOGIN("ورود", Icons.AutoMirrored.Rounded.Login, inBottomBar = false),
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
