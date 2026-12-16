package com.rialkhan.app.util

/**
 * The single switch for the Google Drive + Firebase lane. `false` ships a local-only app:
 * no sign-in gate, no cloud backup. The lane's code and dependencies stay in the tree; flip this
 * to `true` to bring it back. See docs/superpowers/plans/2026-12-16-local-only-backup.md.
 */
object CloudFeatures {
    const val ENABLED: Boolean = false
}

/** The entry composable opens the shell without a gate whenever the cloud lane is off. */
fun showsAccountGate(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled
