package com.rialkhan.app.ui.screens.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import java.util.Locale

/**
 * PRD.md §4.5 / the account-lane contract — the «waiting for e-mail verification» screen, shown by
 * the gate while [com.rialkhan.app.auth.account.AccountState] holds `NeedsVerification`.
 *
 * Registering does not open the app: the service mails a link and the account is unverified until
 * that link is opened. So this screen offers the three things a person in that state can actually
 * do, and nothing else:
 *  - [AccountStrings.VERIFY_CHECK_STATUS_FA] ([onCheckStatus]) asks the service again, because the
 *    person may have opened the link in another app while this screen sat on top;
 *  - [AccountStrings.VERIFY_RESEND_EMAIL_FA] ([onResendEmail]) asks for a fresh link, for a mail
 *    that never arrived or landed in spam;
 *  - [AccountStrings.VERIFY_BACK_TO_SIGN_IN_FA] ([onBackToSignIn]) is the way out, since an account
 *    that cannot be verified yet is not a reason to trap anybody on one page.
 *
 * While an action is in flight the caller passes [busy] as true, and all three buttons disable
 * together with one small ring shown. They go together on purpose: each of these three calls is a
 * round trip to the same service, so letting a second one start while the first is unanswered would
 * either race the answers or spend a second request on a decision the person is still making. The
 * ring is the visible half of that rule, and the disabled buttons are the half that cannot be
 * misread.
 *
 * Every visible sentence comes from [AccountStrings]; this file holds no wording of its own. The
 * [notice] line is whatever the caller was handed — the gateway keeps ownership of its own failure
 * text — and it is drawn through [NoticeBanner] with the neutral [NoticeTone.Idle] because a passed
 * string may be a success, a wait or a fault and this screen holds no field that says which.
 *
 * RTL is re-published here the way every screen in this app does it, so the page stays right-to-left
 * even if it is ever hosted outside the usual provider. [email] is printed as the service received
 * it and is never reformatted.
 */
@Composable
fun VerifyPendingScreen(
    email: String,
    onCheckStatus: () -> Unit,
    onResendEmail: () -> Unit,
    onBackToSignIn: () -> Unit,
    busy: Boolean,
    notice: String?,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(Space.Large),
            verticalArrangement = Arrangement.spacedBy(Space.XL),
        ) {
            SectionCard(
                title = AccountStrings.VERIFY_TITLE_FA,
                subtitle = String.format(Locale.US, AccountStrings.VERIFY_BODY_FA, email),
            ) {
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .size(18.dp)
                                .semantics { contentDescription = AccountStrings.BUSY_LABEL_FA },
                            strokeWidth = 2.dp,
                            color = palette.primary,
                        )
                        Spacer(modifier = Modifier.width(Space.Small))
                        Text(
                            text = AccountStrings.BUSY_LABEL_FA,
                            fontSize = fs(12),
                            color = palette.onSurfaceVariant,
                        )
                    }
                }

                notice?.let { shown ->
                    NoticeBanner(text = shown, tone = NoticeTone.Idle)
                }

                Button(
                    onClick = onCheckStatus,
                    enabled = !busy,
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
                    Text(
                        text = AccountStrings.VERIFY_CHECK_STATUS_FA,
                        fontSize = fs(15),
                        fontWeight = FontWeight.Bold,
                    )
                }

                TextButton(
                    onClick = onResendEmail,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) {
                    Text(
                        text = AccountStrings.VERIFY_RESEND_EMAIL_FA,
                        color = palette.primary,
                        fontSize = fs(14),
                    )
                }

                TextButton(
                    onClick = onBackToSignIn,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) {
                    Text(
                        text = AccountStrings.VERIFY_BACK_TO_SIGN_IN_FA,
                        color = palette.onSurfaceVariant,
                        fontSize = fs(14),
                    )
                }
            }
        }
    }
}
