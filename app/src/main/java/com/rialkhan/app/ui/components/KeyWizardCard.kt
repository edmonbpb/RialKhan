package com.rialkhan.app.ui.components

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.util.AppLockManager
import kotlinx.coroutines.delay

private const val KeyPageUrl = "https://aistudio.google.com/apikey"

/** How long the return trip waits for input focus, in 200 ms steps: about two seconds in total. */
private const val ClipboardPickupAttempts = 10
private const val ClipboardPickupDelayMs = 200L

// The approved plan's section 3, copied character-for-character; the codepoint check in the
// wave-1 contract guards the Persian yeh/kaf and forbids the Arabic teh marbuta.
private const val GetKeyFreeFa = "گرفتن کلید گوگل (رایگان)"
private const val GetNewKeyFa = "گرفتن کلید تازه"
private const val StepOneFa = "۱. صفحهٔ کلید را در مرورگر باز کن."
private const val OpenKeyPageFa = "باز کردن صفحهٔ کلید"
private const val StepTwoFa = "۲. با حساب گوگل خودت وارد شو."
private const val StepThreeFa = "۳. دکمهٔ Create API key را بزن. اگر پروژه خواست، ساختِ پروژهٔ تازه را انتخاب کن."
private const val StepFourFa = "۴. کنارِ کلید دکمهٔ Copy را بزن و به همین برنامه برگرد."
private const val TakeFromClipboardFa = "کلید را از حافظهٔ کپی بردار"
private const val VpnLineFa = "اگر از ایران وصل می‌شوی، فیلترشکن باید روشن باشد؛ بدونِ آن گوگل درخواست را رد می‌کند."

/** The VIEW intent had no answering activity; the person gets the address to type instead. */
private const val NoBrowserFa = "مرورگری روی این گوشی پیدا نشد. آدرس aistudio.google.com/apikey را در مرورگر خودت باز کن."
private const val ClipboardEmptyFa = "چیزی در حافظهٔ کپی نبود. در صفحهٔ گوگل دکمهٔ Copy را بزن یا کلید را در فیلد پایین وارد کن."

/**
 * The free-key walkthrough for the API-key card: four steps, a button that opens the AI Studio key
 * page, and a button that takes the key back out of the clipboard.
 *
 * The card is collapsed until asked, and it never reads the clipboard on its own: Android 12+
 * shows a toast for every read, so a read is earned either by the person pressing the second
 * button or by the app coming back to the foreground after the key page was opened from here.
 *
 * Opening the page goes through [AppLockManager.beginExternalPicker] for the same reason the
 * gallery path does: the browser puts this activity through onStop, and without the gate the lock
 * would rise over the return trip. `resolveActivity` is deliberately not called — package
 * visibility on Android 11+ hides installed browsers and makes the check itself throw — so the
 * try/catch is the only detection of "no browser".
 *
 * The status line is the view model's; a busy state is one of its strings, not a spinner here.
 * [expandSignal] is the banner elsewhere: when the counter grows past the value this card first
 * saw, the card opens in place.
 */
@Composable
fun KeyWizardCard(
    hasStoredKey: Boolean,
    expandSignal: Int,
    statusText: String?,
    statusIsError: Boolean,
    onCandidate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val context = LocalContext.current

    var expanded by remember { mutableStateOf(false) }
    // Deliberately session-local: a rotation drops the wait, so the card cannot read the clipboard
    // on a composition the person did not ask for.
    var awaitingBrowser by remember { mutableStateOf(false) }
    var browserError by remember { mutableStateOf<String?>(null) }
    // Seeded at zero, not at the value this composition first sees: a banner bumps the signal and
    // navigates in the same breath, so Settings composes after the bump and a baseline taken here
    // would swallow the one request that opened the card.
    var lastSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(expandSignal) {
        if (expandSignal > lastSignal) expanded = true
        lastSignal = expandSignal
    }

    fun takeFromClipboard() {
        awaitingBrowser = false
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = manager?.primaryClip ?: return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context).toString().trim()
        if (text.isNotBlank()) onCandidate(text)
    }

    // The one automatic read: the browser trip this card started has just ended.
    //
    // Not read on the event itself: measured on the phone on 2026-10-31, ON_RESUME fires before the
    // window holds input focus, and a clipboard read from an unfocused app answers null on Android
    // 13+, so the first version silently picked up nothing and the person had to press the manual
    // button. The read is retried for about two seconds, which is how long the focus takes to land.
    var pendingReturnPickup by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaitingBrowser) {
            awaitingBrowser = false
            pendingReturnPickup = true
        }
    }
    LaunchedEffect(pendingReturnPickup) {
        if (!pendingReturnPickup) return@LaunchedEffect
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        repeat(ClipboardPickupAttempts) {
            val clip = manager?.primaryClip
            val text = if (clip != null && clip.itemCount > 0) {
                clip.getItemAt(0).coerceToText(context).toString().trim()
            } else {
                ""
            }
            if (text.isNotBlank()) {
                pendingReturnPickup = false
                onCandidate(text)
                return@LaunchedEffect
            }
            delay(ClipboardPickupDelayMs)
        }
        pendingReturnPickup = false
        browserError = ClipboardEmptyFa
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        if (!expanded) {
            if (hasStoredKey) {
                TextButton(
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                    onClick = { expanded = true },
                ) {
                    Text(GetNewKeyFa, color = palette.primary, fontSize = fs(13))
                }
            } else {
                Button(
                    onClick = { expanded = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget),
                    shape = RoundedCornerShape(Radius.Medium),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.primary,
                        contentColor = palette.onPrimary,
                    ),
                ) {
                    Text(GetKeyFreeFa, fontSize = fs(15), fontWeight = FontWeight.Bold)
                }
            }
        } else {
            StepLine(StepOneFa)
            StepLine(StepTwoFa)
            StepLine(StepThreeFa)
            StepLine(StepFourFa)

            Button(
                onClick = {
                    browserError = null
                    AppLockManager.beginExternalPicker()
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KeyPageUrl)))
                        awaitingBrowser = true
                    } catch (_: Exception) {
                        AppLockManager.endExternalPicker()
                        awaitingBrowser = false
                        browserError = NoBrowserFa
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = MinTouchTarget),
                shape = RoundedCornerShape(Radius.Medium),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary,
                ),
            ) {
                Text(OpenKeyPageFa, fontSize = fs(15), fontWeight = FontWeight.Bold)
            }

            TextButton(
                modifier = Modifier.heightIn(min = MinTouchTarget),
                onClick = {
                    browserError = null
                    takeFromClipboard()
                },
            ) {
                Text(TakeFromClipboardFa, color = palette.primary, fontSize = fs(13))
            }
        }

        // The view model's status, when it has one. The card's own "no browser" sentence is a second,
        // independent line so a stale status cannot hide the reason the page did not open.
        if (statusText != null) {
            Text(
                text = statusText,
                fontSize = fs(12),
                fontWeight = FontWeight.Medium,
                color = if (statusIsError) palette.errorColor else palette.primary,
                lineHeight = fs(17),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        browserError?.let { message ->
            Text(
                text = message,
                fontSize = fs(12),
                fontWeight = FontWeight.Medium,
                color = palette.errorColor,
                lineHeight = fs(17),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (expanded) {
            // The plan's closing line: the card cannot fix the network, only name what it needs.
            Text(
                text = VpnLineFa,
                fontSize = fs(11),
                color = palette.onSurfaceVariant,
                lineHeight = fs(17),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** One numbered step, plain text: a numbered list would number itself apart from the plan's digits. */
@Composable
private fun StepLine(text: String) {
    val palette = LocalThemeColors.current
    Text(
        text = text,
        fontSize = fs(13),
        color = palette.onSurface,
        lineHeight = fs(20),
        modifier = Modifier.fillMaxWidth(),
    )
}
