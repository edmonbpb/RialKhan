package com.rialkhan.app.ui.screens.account

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.messageFa
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.auth.account.PASSWORD_RESET_ACCEPTED_FA
import com.rialkhan.app.ui.account.AccountController
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs

/**
 * docs/contracts/account-lane-contract.md — the account screen: sign-in and registration on two tabs,
 * with the Google door beside them.
 *
 * The screen is deliberately thin, and the split is the lane's point. Everything a person reads is a
 * sentence this file did not write: the two tab labels and the field labels come from [AccountStrings];
 * a refusal comes inside [AccountState.Failed] or [GoogleIdentityOutcome], whose wording the gateway and
 * the launcher each own. This file holds no Persian of its own beyond what it reads out of
 * [AccountStrings], so a failure can never be re-worded on its way to the screen.
 *
 * What each tab does, and why the two are not one form:
 *
 *  - the SIGN-IN tab sends an existing credential ([AccountController.signIn]) and carries the
 *    remember-me tick and the forgot-password link, because both are things only an existing account
 *    needs;
 *  - the REGISTER tab creates an account ([AccountController.register]) and carries the Google door,
 *    because Google is the one path that both signs in and registers and its label says so;
 *  - switching tabs clears the password and any notice ([selectTab]): the two tabs send the same two
 *    fields to different calls, so a half-typed credential is never carried from one to the other where
 *    it would mean something the person did not ask for.
 *
 * The remember-me tick writes the ADDRESS only ([AccountController] and `RememberedEmailStore` own that,
 * and neither can hold a password), and the field is prefilled from it on the next launch. It is display
 * data: it authorises nothing and it is not read by the gate.
 *
 * Honesty rules this screen keeps, each the same rule the lane already holds elsewhere:
 *
 *  - [busy] guards every action, and the guard is checked at the top of each handler rather than only
 *    disabling a button, so a double tap cannot start two round trips. Every callback clears [busy] on
 *    every way out — a session, a refusal, a cancellation — so no path leaves the screen spinning;
 *  - an unusable build is answered BEFORE the first tap ([AccountController.isAvailable]): the notice
 *    and the disabled submits are shown up front instead of making the person fill in a form whose
 *    submit can only answer the same nothing. The Google door follows the same rule through
 *    [AccountController.signInWithGoogle], which reports [GoogleIdentityOutcome.NotConfigured] without
 *    touching the picker;
 *  - a state that names an account ([AccountState.SignedIn] with a verified address, or
 *    [GoogleIdentityOutcome.SignedIn]) is handed to the host through [onSignedIn]. This screen does not
 *    open the shell itself and holds no gate state: it reports, and the host decides;
 *  - [AccountState.NeedsVerification] goes to the host through [onNeedsVerification], because the
 *    «waiting for e-mail verification» screen is the gate's to show and not this screen's to draw.
 *
 * The host owns the paint and the Activity: [LocalContext] is read during composition for the Google
 * picker's host, exactly as `GoogleSignInControl` reads it, because a CompositionLocal has no reader once
 * the tap has happened. RTL is re-published here so the page stays right-to-left even if it is ever
 * hosted outside the app's usual provider.
 */
@Composable
fun LoginScreen(
    controller: AccountController,
    onSignedIn: (email: String) -> Unit,
    onNeedsVerification: (email: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val host = LocalContext.current as? Activity

    // Read once, during composition: the remembered address prefills the sign-in field and sets the tick
    // to match, so a person who asked to be remembered does not have to re-tick the box to stay so.
    val remembered = remember { controller.rememberedEmail() }
    var email by remember { mutableStateOf(remembered.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var rememberMe by remember { mutableStateOf(remembered != null) }
    var revealed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Notice?>(null) }
    var selectedTab by remember { mutableIntStateOf(SIGN_IN_TAB) }

    val available = controller.isAvailable

    /**
     * The one place a tab change happens, so the two rules that ride on it — drop the password, drop the
     * notice — cannot be applied on one tab's click and forgotten on the other's.
     */
    fun selectTab(index: Int) {
        if (index == selectedTab) return
        selectedTab = index
        password = ""
        notice = null
    }

    /** Every action clears the notice it is about to replace, so a stale reason never outlives its tap. */
    fun act(block: (done: (String?, NoticeTone) -> Unit) -> Unit) {
        if (busy) return
        notice = null
        busy = true
        block { text, tone ->
            busy = false
            if (text != null) notice = Notice(text, tone)
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(Space.Large),
            verticalArrangement = Arrangement.spacedBy(Space.XL),
        ) {
            SectionCard(title = AccountStrings.LOGIN_SCREEN_TITLE_FA) {
                if (!available) {
                    // Named before the first tap, and the submits below are disabled to match: a form
                    // whose every submit answers the same nothing is not an invitation to fill it.
                    NoticeBanner(
                        text = AccountStrings.ACCOUNT_UNAVAILABLE_FA,
                        tone = NoticeTone.Warn,
                    )
                }

                TabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = palette.surface.copy(alpha = 0.4f),
                    contentColor = palette.primary,
                ) {
                    Tab(
                        selected = selectedTab == SIGN_IN_TAB,
                        onClick = { selectTab(SIGN_IN_TAB) },
                        text = {
                            Text(
                                text = AccountStrings.SIGN_IN_TAB_FA,
                                fontSize = fs(13),
                                fontWeight = if (selectedTab == SIGN_IN_TAB) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                            )
                        },
                    )
                    Tab(
                        selected = selectedTab == REGISTER_TAB,
                        onClick = { selectTab(REGISTER_TAB) },
                        text = {
                            Text(
                                text = AccountStrings.REGISTER_TAB_FA,
                                fontSize = fs(13),
                                fontWeight = if (selectedTab == REGISTER_TAB) {
                                    FontWeight.Bold
                                } else {
                                    FontWeight.Normal
                                },
                            )
                        },
                    )
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(AccountStrings.EMAIL_FIELD_LABEL_FA) },
                    placeholder = { Text(AccountStrings.EMAIL_FIELD_HINT_FA) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(AccountStrings.PASSWORD_FIELD_LABEL_FA) },
                    // Masked by the visual transformation, never by rewriting the value: a field holding
                    // dots would hand that broken text to the gateway on the next edit. Same choice
                    // SettingsScreen makes for the API key field.
                    visualTransformation = if (revealed) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    supportingText = { Text(AccountStrings.PASSWORD_FIELD_HINT_FA) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { revealed = !revealed }) {
                            Icon(
                                imageVector = if (revealed) {
                                    Icons.Rounded.VisibilityOff
                                } else {
                                    Icons.Rounded.Visibility
                                },
                                contentDescription = if (revealed) {
                                    AccountStrings.HIDE_PASSWORD_FA
                                } else {
                                    AccountStrings.SHOW_PASSWORD_FA
                                },
                                tint = palette.onSurfaceVariant,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (selectedTab == SIGN_IN_TAB) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = rememberMe,
                            onCheckedChange = { rememberMe = it },
                            enabled = !busy,
                        )
                        Spacer(modifier = Modifier.width(Space.Small))
                        Text(
                            text = AccountStrings.REMEMBER_ME_FA,
                            fontSize = fs(13),
                            color = palette.onSurfaceVariant,
                        )
                    }
                }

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
                    NoticeBanner(text = shown.text, tone = shown.tone)
                }

                Button(
                    onClick = {
                        if (selectedTab == SIGN_IN_TAB) {
                            act { done ->
                                controller.signIn(email, password, rememberMe) { state ->
                                    when (state) {
                                        is AccountState.SignedIn -> {
                                            done(null, NoticeTone.Ok)
                                            onSignedIn(state.email)
                                        }
                                        is AccountState.NeedsVerification -> {
                                            done(null, NoticeTone.Ok)
                                            onNeedsVerification(state.email)
                                        }
                                        else -> done(noticeFor(state), toneFor(state))
                                    }
                                }
                            }
                        } else {
                            act { done ->
                                controller.register(email, password) { state ->
                                    when (state) {
                                        is AccountState.SignedIn -> {
                                            done(null, NoticeTone.Ok)
                                            onSignedIn(state.email)
                                        }
                                        is AccountState.NeedsVerification -> {
                                            done(null, NoticeTone.Ok)
                                            onNeedsVerification(state.email)
                                        }
                                        else -> done(noticeFor(state), toneFor(state))
                                    }
                                }
                            }
                        }
                    },
                    enabled = !busy && available,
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
                        text = if (selectedTab == SIGN_IN_TAB) {
                            AccountStrings.SIGN_IN_SUBMIT_FA
                        } else {
                            AccountStrings.REGISTER_SUBMIT_FA
                        },
                        fontSize = fs(15),
                        fontWeight = FontWeight.Bold,
                    )
                }

                if (selectedTab == SIGN_IN_TAB) {
                    TextButton(
                        onClick = {
                            // The blank field is NOT special-cased here: the gateway's own shape rule
                            // answers a blank address with its own sentence, so a person gets the same
                            // reason whether the field is empty or malformed, and this screen owns no
                            // wording that could drift from that rule.
                            act { done ->
                                controller.sendPasswordReset(email) { state ->
                                    done(noticeFor(state), toneFor(state))
                                }
                            }
                        },
                        enabled = !busy && available,
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                    ) {
                        Text(
                            text = AccountStrings.FORGOT_PASSWORD_FA,
                            color = palette.primary,
                            fontSize = fs(14),
                        )
                    }
                }

                if (selectedTab == REGISTER_TAB) {
                    if (!controller.isGoogleConfigured) {
                        // Named before the tap, the same way GoogleSignInControl in Settings names it:
                        // an unconfigured door is a fact about this build, not something a person should
                        // discover by tapping a button that cannot answer.
                        NoticeBanner(
                            text = GoogleIdentityOutcome.NotConfigured.messageFa,
                            tone = NoticeTone.Warn,
                        )
                    }
                    Button(
                        onClick = {
                            act { done ->
                                controller.signInWithGoogle(host) { outcome ->
                                    when (outcome) {
                                        is GoogleIdentityOutcome.SignedIn -> {
                                            done(null, NoticeTone.Ok)
                                            onSignedIn(outcome.email)
                                        }
                                        // The launcher's own sentence, through its own mapping: this
                                        // screen re-words nothing about why the door stayed shut.
                                        else -> done(outcome.messageFa, outcome.toneFa())
                                    }
                                }
                            }
                        },
                        enabled = !busy && controller.isGoogleConfigured,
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
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            // The Persian label is the accessible name, so the glyph stays silent.
                            contentDescription = null,
                            tint = palette.onPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(Space.Small))
                        Text(
                            text = AccountStrings.GOOGLE_BUTTON_FA,
                            fontSize = fs(15),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

/** The two tab indices, named so no call site has to remember which number is which. */
private const val SIGN_IN_TAB = 0
private const val REGISTER_TAB = 1

/** One sentence and how loudly it is drawn. The text is always one handed down, never written here. */
private data class Notice(val text: String, val tone: NoticeTone)

/**
 * The sentence a non-account state carries, from the state itself.
 *
 * [AccountState.EmailSent] is the reset answer — «the service accepted a mail for sending» — and its
 * wording is byte-for-byte the one constant the lane already owns
 * ([com.rialkhan.app.auth.account.PASSWORD_RESET_ACCEPTED_FA]), so the same acceptance is one sentence
 * in the app rather than one per screen. [AccountState.Unavailable] is the whole-form reason the
 * `AccountStrings` object names, because the gateway's own `Unavailable` carries no sentence by design —
 * it is a state, not a fault.
 *
 * [AccountState.SignedIn] and [AccountState.NeedsVerification] never reach here: both are routed to the
 * host by the caller, so a null return from this function is not a branch any of them take.
 */
private fun noticeFor(state: AccountState): String? = when (state) {
    // A refusal with no sentence would otherwise draw no banner at all and leave the tap looking like
    // it did nothing, which is the one shape this lane may not have; the generic line is the fallback
    // the object's own KDoc promises, and it is reached only when nothing handed a sentence down.
    is AccountState.Failed -> state.messageFa.ifBlank { AccountStrings.GENERIC_ERROR_FA }
    AccountState.EmailSent -> PASSWORD_RESET_ACCEPTED_FA
    AccountState.Unavailable -> AccountStrings.ACCOUNT_UNAVAILABLE_FA
    is AccountState.SignedIn -> null
    is AccountState.NeedsVerification -> null
}

/** How loudly each state is drawn; a fault is red, an acceptance is green, an unusable build is a warning. */
private fun toneFor(state: AccountState): NoticeTone = when (state) {
    is AccountState.Failed -> NoticeTone.Blocked
    AccountState.EmailSent -> NoticeTone.Ok
    AccountState.Unavailable -> NoticeTone.Warn
    is AccountState.SignedIn -> NoticeTone.Ok
    is AccountState.NeedsVerification -> NoticeTone.Idle
}

/** The notice colour for each Google outcome, the same table `GoogleSignInControl` carries in Settings. */
private fun GoogleIdentityOutcome.toneFa(): NoticeTone = when (this) {
    GoogleIdentityOutcome.NotConfigured -> NoticeTone.Warn
    GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle
    is GoogleIdentityOutcome.SignedIn -> NoticeTone.Ok
    is GoogleIdentityOutcome.Failed -> NoticeTone.Blocked
}
