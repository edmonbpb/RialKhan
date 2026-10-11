package com.rialkhan.app.ui.screens

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.messageFa
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.RecogniserRoute
import com.rialkhan.app.util.currentRecogniserRoute
import com.rialkhan.app.util.recogniserRouteFa
import kotlinx.coroutines.launch

/**
 * PRD.md §4.5 / SPEC.md §3 — the gate that locks the app until a door is chosen
 * (TASKS.md فاز ۶، وظیفه ۶.۲ و ۶.۳؛ TEST_PLAN.md §3.1).
 *
 * Two doors, no third way in:
 * - «ورود با حساب گوگل» calls `googleIdentityLauncher.requestIdentity` with the hosting Activity, which
 *   runs Google's account page inside Credential Manager and answers with the outcome the screen
 *   renders through the Persian sentence [com.rialkhan.app.auth.messageFa] owns. A page the person walked
 *   out of answers as a cancellation, which is read as their choice — never as a session, never as a
 *   crash. When the build has no web client id the reason is shown up front instead of making the person
 *   tap a dead button to discover it, and no account state is written in any of these branches.
 * - «ورود به عنوان مهمان» is a single tap that calls [onGuestContinued], so TEST_PLAN.md §3.1
 *   holds without a confirmation dialog in the way.
 *
 * Nothing here waits on an Activity result any more. The `rememberLauncherForActivityResult` this screen
 * registered was the picker's other half — an Intent out, a result Intent back — and Credential Manager
 * delivers the same answer to the calling coroutine, so the launcher and the `Intent` it carried are
 * gone rather than kept beside a path no screen uses.
 *
 * The busy ring is cleared on every way out of the picker — a session, a refusal, a cancellation —
 * and it never goes up on a door this build cannot open.
 *
 * Deliberately absent: an email field. The previous build typed any address into one and then
 * announced a signed-in account, and nothing here reintroduces that path.
 *
 * The host owns the paint: pass this into the same `Box` that fills with
 * `palette.backgroundGradient`, inside `RialKhanTheme`. RTL is re-published here so the gate
 * stays right-to-left even if it is ever hosted outside the app's usual provider.
 */
@Composable
fun LoginScreen(
    viewModel: MainViewModel,
    onSignedIn: (email: String) -> Unit,
    onGuestContinued: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val scope = rememberCoroutineScope()
    val isConfigured = viewModel.googleIdentityLauncher.isConfigured
    // Read during composition, not inside the click: a CompositionLocal has no reader once the tap has
    // happened. Credential Manager starts its own page from this host, so without one the door reports a
    // failure and never a session.
    val host = LocalContext.current as? Activity
    var isRequesting by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<GoogleIdentityOutcome?>(null) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = LoginContentMaxWidth)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(Space.Large),
                verticalArrangement = Arrangement.spacedBy(Space.X2L),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIdentityBlock()

                // An unconfigured launcher already knows its reason, so the gate states it up
                // front instead of making the person tap a dead button to discover it.
                val notice = outcome ?: GoogleIdentityOutcome.NotConfigured.takeIf { !isConfigured }

                SectionCard(
                    title = "برای ادامه یکی از دو در را انتخاب کنید",
                    subtitle = "هیچ نشانی ایمیلی در این صفحه وارد نمی‌شود؛ درِ گوگل فقط با یک " +
                        "هویت تأییدشده باز می‌شود و درِ مهمان بی‌درنگ همه‌چیز را می‌گشاید.",
                ) {
                    Button(
                        onClick = {
                            if (isRequesting) return@Button
                            outcome = null
                            // An unconfigured door is answered before anything is awaited, so the ring
                            // never goes up on a request that cannot be made at all.
                            if (!isConfigured) {
                                outcome = GoogleIdentityOutcome.NotConfigured
                                return@Button
                            }
                            isRequesting = true
                            scope.launch {
                                // One call both shows Google's page and waits for it. The ring comes down
                                // on every way out: a session, a refusal, a cancellation.
                                val settled = viewModel.googleIdentityLauncher.requestIdentity(host)
                                isRequesting = false
                                outcome = settled
                                if (settled is GoogleIdentityOutcome.SignedIn) onSignedIn(settled.email)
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

                    OrDivider()

                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = MinTouchTarget),
                        shape = RoundedCornerShape(Radius.Medium),
                        accentBorderColor = palette.primary.copy(alpha = 0.45f),
                        onClick = onGuestContinued,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(Space.Large),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = null,
                                tint = palette.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(Space.Medium))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ورود به عنوان مهمان",
                                    fontSize = fs(15),
                                    fontWeight = FontWeight.Bold,
                                    color = palette.onSurface,
                                )
                                Text(
                                    text = "یک لمس کافی است: اسکن، تبدیل، تاریخچه و دستیار باز می‌شوند.",
                                    fontSize = fs(11),
                                    color = palette.onSurfaceVariant,
                                    lineHeight = fs(15),
                                )
                            }
                        }
                    }
                }

                GuestScopeNote()
            }
        }
    }
}

/** SPEC.md §4.1 — the main content container limit, so the gate does not stretch on a tablet. */
private val LoginContentMaxWidth = 760.dp

/** The word mark. Text carries the name for TalkBack, so the glyph is decorative. */
@Composable
private fun AppIdentityBlock() {
    val palette = LocalThemeColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(palette.primary.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Calculate,
                contentDescription = null,
                tint = palette.primary,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = "ریال‌خوان",
            fontSize = fs(28),
            fontWeight = FontWeight.Black,
            color = palette.onSurface,
        )
        Text(
            text = "دستیار تبدیل ریال به تومان",
            fontSize = fs(13),
            color = palette.onSurfaceVariant,
            lineHeight = fs(19),
            textAlign = TextAlign.Center,
        )
    }
}

/** The «یا» divider between the two doors, drawn with the theme's own outline colour. */
@Composable
private fun OrDivider() {
    val palette = LocalThemeColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.Medium),
    ) {
        Hairline(palette.outline.copy(alpha = 0.35f))
        Text(
            text = "یا",
            fontSize = fs(12),
            fontWeight = FontWeight.Medium,
            color = palette.onSurfaceVariant,
        )
        Hairline(palette.outline.copy(alpha = 0.35f))
    }
}

/** Needs the `RowScope` receiver for `weight`, which is why it is not a plain composable. */
@Composable
private fun RowScope.Hairline(color: Color) {
    Box(
        modifier = Modifier
            .weight(1f)
            .height(1.dp)
            .background(color),
    )
}

/**
 * TEST_PLAN.md §3.1 asks for "everything, no limits" — this says what genuinely still needs a
 * Google session, so the guest promise is not overstated either.
 *
 * B-39 — the promise used to say «no data goes to Google», and the handset said otherwise: with no
 * offline Persian package the sheet's audio is transcribed over the network
 * (`docs/reports/raw/qa-48-device-second-pass.txt`: `NetworkSpeechRecognizer: Online recognizer -
 * start listening`, next to `Failed to get language pack of required locale: error 12`).
 *
 * B-59 — that reading belongs to one handset on one day, so the door asks the platform for itself through
 * [currentRecogniserRoute] and says only what those answers support: where the app cannot settle which
 * engine will run, it says that in words and warns that the audio may leave the phone. The line is not
 * the only place a person learns this — the microphone
 * surfaces carry the same sentence, because a guest passes this door once and never returns to it before
 * touching the microphone.
 */
@Composable
private fun GuestScopeNote() {
    val palette = LocalThemeColors.current
    // B-39 — the door asks the device, so it needs the context the package query runs on.
    val context = LocalContext.current
    SectionCard(title = "تفاوت دو مسیر") {
        Text(
            text = guestScopeNoteFa(currentRecogniserRoute(context)),
            fontSize = fs(12),
            color = palette.onSurfaceVariant,
            lineHeight = fs(19),
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * B-39 — the guest promise, built from the route state the app actually holds.
 *
 * B-59 — the state comes from [currentRecogniserRoute], which now asks the device which recognition
 * services it offers and whether the framework reports a device-local engine. Where those two answers do
 * not agree on one route, the door says the limit instead of naming an engine: an unmeasured sentence
 * about where the audio goes is the same class of defect as the "no data goes to Google" promise this
 * door used to carry.
 *
 * The two measured branches keep their wording in `util/SpeechHelper.kt`, the one table the microphone
 * surfaces read too, so the door and the sheet cannot tell two different stories about the same audio.
 */
internal fun guestScopeNoteFa(route: RecogniserRoute): String =
    GUEST_SCOPE_LEAD_FA + recogniserRouteFa(route) + GUEST_DRIVE_NEEDS_SESSION_FA

/**
 * B-59 — the older boolean form, kept so the wording of a *measured* route stays pinnable while no
 * production path is allowed to claim one. `false` means "measured: the online engine answered", which
 * is what `docs/reports/raw/qa-48-device-second-pass.txt` recorded on the owner's handset — a report of
 * a reading, not a default the app may assume. Nothing on this screen calls it; the door goes through
 * [currentRecogniserRoute] instead.
 */
internal fun guestScopeNoteFa(offlineSpeechPackageInstalled: Boolean): String =
    guestScopeNoteFa(
        if (offlineSpeechPackageInstalled) RecogniserRoute.OfflineModelPresent
        else RecogniserRoute.OnlineEngineAnswered,
    )

private const val GUEST_SCOPE_LEAD_FA = "حالت مهمان هیچ بخشی را نمی‌بندد. "
private const val GUEST_DRIVE_NEEDS_SESSION_FA =
    "بارگذاری در گوگل درایو تنها چیزی است که به نشست گوگل نیاز دارد؛ تا درِ گوگل " +
        "پیکربندی نشده، همان پشتیبان را با «ساخت فایل پشتیبان» در تنظیمات می‌گیرید."

private fun GoogleIdentityOutcome.toneFa(): NoticeTone = when (this) {
    GoogleIdentityOutcome.NotConfigured -> NoticeTone.Warn
    GoogleIdentityOutcome.Cancelled -> NoticeTone.Idle
    is GoogleIdentityOutcome.SignedIn -> NoticeTone.Ok
    is GoogleIdentityOutcome.Failed -> NoticeTone.Blocked
}
