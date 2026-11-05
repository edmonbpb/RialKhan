package com.rialkhan.app.ui.components

import android.app.Activity
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.messageFa
import com.rialkhan.app.ui.screens.BackupButton
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch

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
 * Signing out clears it and runs the real Google/Firebase sign-out; it navigates nothing, because this
 * card holds the DRIVE session, which is not the account gate: the gate reads the account lane's own
 * gateway (docs/contracts/account-lane-contract.md, 2026-11-05), so dropping the backup session leaves
 * the person signed in to their account and on the screen they were on.
 */
@Composable
internal fun GoogleSignInControl(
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
