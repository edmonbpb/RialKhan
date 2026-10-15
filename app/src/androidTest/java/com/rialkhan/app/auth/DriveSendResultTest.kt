package com.rialkhan.app.auth

import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rialkhan.app.MainActivity
import com.rialkhan.app.scrollStep
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * B-31 — does one tap on «ارسال به Drive» answer on screen, or is the send silent?
 *
 * Measured on the SM-A155F (docs/reports/raw/t37-01-credential-manager-door-on-phone.txt): a tap at the
 * coordinates read out of a uiautomator dump produced no banner at 5 s and no banner at 13 s, and the
 * app's own logcat lines for that pid carried only input and graphics events. Two explanations fit and
 * the controller cannot separate them from outside: the tap never reached the node, or the send ran and
 * said nothing. This class drives the same button through semantics instead of pixels and logs the whole
 * window after the press, so the log — not a pass/fail — carries the verdict.
 *
 * **What is asserted and what is not.** Existence, uniqueness and the enabled state of the send node,
 * that the press was issued, and that every poll emitted its line. Nothing is asserted about *which*
 * outcome appeared, because the register's question is whether any outcome appears at all; picking the
 * winner from a table of strings would turn a measurement into an opinion. The one thing this class will
 * not report as a product failure is the handset's own precondition: a shut gate aborts it as skipped,
 * with a message saying in plain English that it is waiting for the owner's Google session.
 *
 * **Why everything leaves through** `Log.i("DriveSend", ...)`: instrumented-test stdout is absent from
 * AGP's result XML, so a poll that is not logged is a poll that never happened. The controller captures
 * the run with `adb logcat -c` before and `adb logcat -d -s DriveSend:V` after.
 *
 * **Why the post-click reads are bounded.** `fetchSemanticsNodes()` pumps the test clock until Compose is
 * idle, and the backup card puts an indeterminate `CircularProgressIndicator` on screen while
 * `MainViewModel.runBackup` (MainViewModel.kt:1070-1096) holds `isBackupBusy` true — an infinite animation
 * has no idle state to reach. A push that never returns would therefore take the probe down with it,
 * which is the exact failure this probe is meant to witness. So each read is submitted to a worker and
 * waited on for [READ_TIMEOUT_MS]; a read that does not come back is logged as such, once retried, and
 * the remaining budget is spent logging elapsed time without a tree read. "reads stopped completing" is
 * itself evidence that the UI is busy, which "no banner appeared" alone cannot say.
 *
 * **What this class must not do.** The handset is the owner's, already signed in through the Credential
 * Manager door. So: no `resetSignedInState()` and no sign-out, no clearing `rialkhan_auth_prefs`, no
 * `AppStateReset`, no database access, no file deletion, and `«بازیابی از Drive»` (SettingsScreen.kt:778)
 * is never touched — a restore replaces local data, a send only writes the account's own hidden folder.
 * If the gate turns out to be shut, the assumption below aborts the run as skipped rather than opening a
 * door, because choosing the guest door would itself end the owner's session (B-32).
 *
 * **How to run it, and why not in the whole suite.** `AccessGateTest` calls `resetSignedInState()`
 * (AppStateReset.kt:18-27), which signs Firebase out and deletes its store, so a session-dependent probe
 * that runs in the same pass finds the gate shut. Run this class alone, after the owner has opened the
 * Google door: `adb shell am instrument -w -e class com.rialkhan.app.auth.DriveSendResultTest ...`.
 *
 * **What it measured on SM-A155F (2026-10-07), and where this file was wrong.** The probe reported
 * `marker=none` for 20 reads over 40.6s, and a controller reading of later real taps agreed -- but the
 * banner does arrive, about 35s after a press on the same node: «۴ تراکنش و ۱ تصویر به Drive فرستاده شد
 * (حجم فایل ۴٬۴۴۳ بایت).» See docs/reports/raw/b31-05-banner-timeline.txt. The one flaw here that caused
 * the miss is that the semantics press never reached the click handler: the node this class finds reports
 * `Rect(0,0,0,0)` for its bounds, so `performAction(Click)` is accepted and does nothing. A claim of mine
 * that blamed the marker list was wrong -- MARKERS below does carry the success phrase
 * ("به Drive فرستاده شد", SettingsScreen.kt:927), so `marker=none` was a true observation about a press
 * that never happened. So the press below is aimed at the centre of a node that reports a real
 * rectangle, a run whose press was never confirmed is logged as inconclusive rather than as a missing
 * banner, and the dismiss button the screen draws only with a result is the primary marker with the
 * sentence kept as the secondary one.
 */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class DriveSendResultTest {

    // ---- every literal this probe reads, with the file:line that declares it -----------------
    private companion object {
        const val TAG = "DriveSend"

        /**
         * AppScreen.kt's `SETTINGS` entry — the bottom-bar destination, matched as exact text plus a click action because
         * the settings screen prints the same word as its own header `Text` (SettingsScreen.kt:109).
         */
        const val TAB_SETTINGS = "تنظیمات"

        /**
         * SettingsScreen.kt's SettingsTabs — the fourth settings tab, `SettingsTabs[3]`. The only app
         * `testTag` is a keypad key (ManualInputScreen.kt:781), so every selector this class has is a label.
         */
        const val TAB_BACKUP = "پشتیبان‌گیری"

        /** SettingsScreen.kt:773 — the button under test, the `label` argument of `BackupButton`. */
        const val DRIVE_SEND = "ارسال به Drive"

        /**
         * SettingsScreen.kt:725 — the dismiss TextButton, composed only inside `outcome?.let { } `, so its
         * presence is the structural proof that a `SyncOutcome` reached the screen whatever its wording.
         * LoginScreen.kt:204's dismiss Text carries the same words on a different screen, which the precondition below
         * rules out; the count is of nodes whose text is exactly this label, not of a substring.
         */
        const val BANNER_DISMISS = "بستن پیام"

        /** SettingsScreen.kt:706 — the local card, logged as the landmark that the backup section is really on screen. */
        const val SECTION_LOCAL = "پشتیبان‌گیری محلی"

        /**
         * One semantics read gives every text-bearing node, so marker matching is done over that list in
         * Kotlin instead of one tree walk per phrase.
         */
        val TEXT_NODE: SemanticsMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text)

        /**
         * The strings a send can put on screen, as the literal substring each one carries plus the
         * `file:line` that spells it. Every phrase is copied from the source, never paraphrased. The
         * restore-path strings (`CloudBackupEngine.kt`'s `readCloudPayload` throws) are deliberately absent: this probe
         * only ever presses send.
         */
        val MARKERS: List<Pair<String, String>> = listOf(
            // SettingsScreen.kt:926 — the success line of SyncOutcome.CloudPushed.
            "SettingsScreen.kt:891.CloudPushed" to "به Drive فرستاده شد",
            // SettingsScreen.kt:929 — the same banner's `imagesFailed` arm: pictures the account does not hold.
            "SettingsScreen.kt:893.CloudPushed.partial" to "این ارسال کامل نبود",
            // SettingsScreen.kt:921 — the older Uploaded line, kept in case the push routes through it.
            "SettingsScreen.kt:885.Uploaded" to "در Drive بارگذاری شد",
            // MainViewModel.kt's twice-then-stop consent branch — Skipped, Google asked for the folder consent again.
            "MainViewModel.kt:1270.consent.asked" to "یک بارِ دیگر اجازه می‌خواهد",
            // MainViewModel.kt:1638 — Skipped, the consent page was closed twice.
            "MainViewModel.kt:1275.consent.declined" to "پنجرهٔ اجازهٔ گوگل بسته شد",
            // MainViewModel.kt:1642 — Skipped, no session to send to.
            "MainViewModel.kt:1279.no.session" to "نشست گوگل بسته نیست",
            // GoogleDriveSyncManager.kt:417 — Skipped through noTokenOutcome(), which CloudBackupEngine.kt:56 calls with no token.
            "GoogleDriveSyncManager.kt:325.no.token" to "توکن دسترسی Drive برای این حساب صادر نشد",
            // GoogleDriveTokenSource.kt:173 — Refused before a request was even built.
            "GoogleDriveTokenSource.kt:175.scope.refused" to "درخواستِ دامنهٔ دیگری رد شده است",
            // GoogleDriveTokenSource.kt:178 — Refused, Google answered with a blank token.
            "GoogleDriveTokenSource.kt:179.no.issued.token" to "گوگل توکنی برنگرداند",
            // NO_CONSENT_FA at GoogleDriveTokenSource.kt:182 — Refused, a resolution with no page to show.
            "GoogleDriveTokenSource.kt:183.no.consent.page" to "صفحهٔ اجازهٔ گوگل در دسترس نبود",
            // GoogleDriveTokenSource.kt:193 — Refused, authorize() threw.
            "GoogleDriveTokenSource.kt:187.authorize.failed" to "توکن Drive از گوگل گرفته نشد",
            // GoogleDriveTokenSource.kt:197 — Refused once Google passed the AUTHORIZE_WAIT_MS of GoogleDriveTokenSource.kt:136.
            "GoogleDriveTokenSource.kt:191.authorize.timeout" to "توکن Drive را نداد",
            // NO_KEY_YET_FA at CloudBackupEngine.kt:482 — Failed, the account has no data key yet.
            "CloudBackupEngine.kt:442.no.key.yet" to "هنوز کلیدِ پشتیبان ندارد",
            // CloudDataKey.kt:119 — Failed, a key document that does not parse; nothing is re-minted.
            "CloudDataKey.kt:120.corrupt.key" to "فایل کلید این حساب در گوگل درایو خوانده نشد",
            // CloudBackupEngine.kt's BackupEnvelopeCodec.seal call site — Failed, the envelope could not be sealed.
            "CloudBackupEngine.kt:65.seal.failed" to "پوششِ پشتیبان بسته نشد",
            // GoogleDriveSyncManager.kt's listRefusedFa — Failed, Drive refused the listing.
            "GoogleDriveSyncManager.kt:317.list.refused" to "دریافت فهرست فایل‌ها با کد",
            // CloudBackupEngine.kt:300 — Failed, the listing never reached Drive at all.
            "CloudBackupEngine.kt:259.list.io" to "ارتباط با Drive برقرار نشد",
            // uploadRefusedFa at GoogleDriveSyncManager.kt:443 — Failed, 401/403 against the bearer token.
            "GoogleDriveSyncManager.kt:292.upload.401.403" to "توکن دسترسی Drive این درخواست را نپذیرفت",
            // GoogleDriveSyncManager.kt:452 — Failed, any other upload code.
            "GoogleDriveSyncManager.kt:295.upload.refused" to "آپلود در Drive با کد",
            // GoogleDriveSyncManager.kt:478 — Failed, a 2xx that named no file id.
            "GoogleDriveSyncManager.kt:322.no.file.id" to "شناسهٔ فایل را برنگرداند",
            // CloudBackupEngine.kt:344 — Failed, the upload threw an IOException.
            "CloudBackupEngine.kt:304.send.io" to "ارسال «",
            // CloudBackupEngine.kt:368 — Failed, the key document could not be fetched.
            "CloudBackupEngine.kt:327.fetch.io" to "دریافت فایل انجام نشد",
            // uploadRefusedFa (GoogleDriveSyncManager.kt:443), DRIVE_CONSENT_DECLINED_FA (MainViewModel.kt:1638) and
            // authorizeFailedFa (GoogleDriveTokenSource.kt:193) all end with this clause, so it names the refusal family rather than one site.
            "refusal.family.nothing.changed" to "هیچ فایلی در ابر ساخته یا عوض نشد",
        )

        const val LAUNCH_TIMEOUT_MS = 20_000L
        const val TIMEOUT_MS = 10_000L

        /** The settings screen and the backup tab are long `verticalScroll` columns; this is how far one is walked at most. */
        const val MAX_SWIPES = 14

        /**
         * The poll budget. It has to exceed the 25 s a token request may legitimately take
         * (AUTHORIZE_WAIT_MS, GoogleDriveTokenSource.kt:136) plus the upload after it, which is why
         * 5 s and 13 s — the two dumps B-31 was filed from — prove nothing on their own.
         */
        const val POLL_BUDGET_MS = 40_000L

        /** The first sample is taken immediately; after it the tree is read once every 2 s. */
        const val POLL_INTERVAL_MS = 2_000L

        /** How long one semantics read or one press is waited on before it is called stuck. */
        const val READ_TIMEOUT_MS = 5_000L

        /** Two stuck reads are reported; after that only elapsed time is logged, so no more workers pile up. */
        const val MAX_STUCK_READS = 2

        /** Logcat truncates a long line, and Persian costs three bytes a character, so texts are chunked. */
        const val LOG_CHUNK_CHARS = 700
    }

    @get:Rule
    val rule: ComposeTestRule = createEmptyComposeRule()

    private lateinit var scenario: ActivityScenario<MainActivity>

    /** Kept apart on purpose: a press that never returns must not be able to block the reads. */
    private val clickWorker: ExecutorService = Executors.newSingleThreadExecutor()
    private val readWorker: ExecutorService = Executors.newSingleThreadExecutor()

    private var readerStuck = false

    @Before
    fun launchWithTheOwnersSessionIntact() {
        // No resetSignedInState(): the premise of this measurement is a signed-in handset.
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun releaseTheActivityAndNothingElse() {
        clickWorker.shutdownNow()
        readWorker.shutdownNow()
        if (readerStuck) {
            // `ActivityScenario.close()` may only run on the instrumentation thread and it waits for the
            // app's main thread, which here never came back. Leaving the activity up is the cheaper loss.
            Log.i(TAG, "scenario.close() skipped: a semantics read never returned; the activity is left running on purpose")
            return
        }
        scenario.close()
    }

    @Test
    fun theSendNodeIsPressedThroughSemanticsAndItsOutcomeIsLoggedNotJudged() {
        openBackupSection()

        val send = hasText(DRIVE_SEND, substring = false) and hasClickAction()
        ensureVisible(send)

        val baseline = readScreen()
        logRead(
            0L, 0, baseline,
            markerFresh = null,
            markerAnywhere = null,
            freshCount = 0,
            stuckReads = 0,
            readToken = baseline.errorToken,
            dismissSeen = false,
        )
        val baselineTexts = baseline.texts.toSet()

        val nodes = rule.onAllNodes(send).fetchSemanticsNodes()
        assertTrue(
            "no node carries the exact label «$DRIVE_SEND» with a click action; on screen instead: ${baseline.texts}",
            nodes.isNotEmpty(),
        )
        assertTrue(
            "«$DRIVE_SEND» matched ${nodes.size} nodes, so a semantic press would be ambiguous",
            nodes.size == 1,
        )
        // The enabled reading is logged *before* it is asserted, so a disabled button still reaches the log.
        assertTrue(
            "the send node reported ${baseline.sendEnabledCount} enabled of ${baseline.sendCount}, " +
                "${baseline.sendClickableCount} with an OnClick action — see the node= line above",
            baseline.sendEnabledCount == baseline.sendCount && baseline.sendCount > 0,
        )
        rule.onAllNodes(send)[0].assertIsEnabled()

        // The press is the step that silently did nothing: a node reporting Rect(0,0,0,0) accepts
        // performClick() and taps the top-left corner, so the press is accepted and delivered nowhere.
        // The target's own bounds decide whether anything is pressed at all.
        val target = findPressTarget(send)
        val press = pressTheRealButton(target)
        Log.i(TAG, "press=${press.token} on \"$DRIVE_SEND\"")

        val log = pollForOutcome(baselineTexts, baseline.bannerCount)
        assertTrue(
            "every poll must emit its line: announced=${log.pollsAnnounced} logged=${log.pollsLogged}",
            log.pollsAnnounced == log.pollsLogged && log.pollsLogged > 0,
        )
        assertTrue(
            "the poll gave up after ${log.lastElapsedMs}ms of a ${POLL_BUDGET_MS}ms budget without finding anything",
            log.markerLabel != null || log.dismissSeen || log.lastElapsedMs >= POLL_BUDGET_MS / 2,
        )
        Log.i(
            TAG,
            "end polls=${log.pollsLogged} elapsed=${log.lastElapsedMs}ms " +
                "dismiss=${log.dismissSeen} marker=${log.markerLabel ?: "none"} stuckReads=${log.stuckReads}",
        )
        Log.i(TAG, "verdict=${verdict(press, log)}")
    }

    // ---- navigation ---------------------------------------------------------------------------

    /**
     * Settings tab, then the fourth of its own tabs, then the Drive card. Every wait is on a
     * click-bearing node: «تنظیمات» is also the screen header and «شبکه» is also a tab, so a bare text
     * match would be refused as ambiguous.
     */
    private fun openBackupSection() {
        val settingsTab = hasText(TAB_SETTINGS, substring = false) and hasClickAction()
        val reached = runCatching { rule.waitUntilExactlyOneExists(settingsTab, LAUNCH_TIMEOUT_MS) }.isSuccess
        if (!reached) {
            val texts = boundedRead()?.texts ?: listOf("<no read>")
            Log.i(TAG, "precondition failed: no \"$TAB_SETTINGS\" tab within ${LAUNCH_TIMEOUT_MS}ms; on screen: $texts")
        }
        // B-32 — a shut gate is a fact about the handset, not about the product this class measures,
        // so the run is aborted as skipped instead of failed. The gate stays shut on purpose: opening it
        // here would mean walking through the guest door, which ends the owner's own session.
        assumeTrue(
            "the gate is shut: no \"$TAB_SETTINGS\" tab within ${LAUNCH_TIMEOUT_MS}ms, so this device holds no " +
                "signed-in Google session and the probe cannot reach the Drive button. Skipped, waiting for " +
                "the owner to sign in on their own handset — this is not a product failure, and the probe " +
                "will not take the guest door to get past it.",
            reached,
        )
        ensureVisible(settingsTab)
        rule.onAllNodes(settingsTab)[0].performClick()

        val backupTab = hasText(TAB_BACKUP, substring = false) and hasClickAction()
        rule.waitUntilExactlyOneExists(backupTab, TIMEOUT_MS)
        ensureVisible(backupTab)
        rule.onAllNodes(backupTab)[0].performClick()

        rule.waitUntilExactlyOneExists(hasText(SECTION_LOCAL, substring = true), TIMEOUT_MS)
    }

    // ---- reading ------------------------------------------------------------------------------

    /** One walk of the merged semantics tree, flattened so a poll costs a single read. */
    private fun readScreen(): ScreenRead {
        val texts = ArrayList<String>()
        var sendCount = 0
        var sendEnabled = 0
        var sendClickable = 0
        var banner = 0
        var bounds = "none"
        val failure = runCatching {
            rule.onAllNodes(TEXT_NODE).fetchSemanticsNodes().forEach { node ->
                val config = node.config
                val nodeTexts =
                    if (config.contains(SemanticsProperties.Text)) config.get(SemanticsProperties.Text).map { it.text }
                    else emptyList()
                texts.addAll(nodeTexts)
                if (nodeTexts.any { it == DRIVE_SEND }) {
                    sendCount++
                    // A disabled clickable node carries `Disabled` and loses its OnClick action; both are
                    // read rather than inferred, and the banner's dismiss button is counted the same way.
                    if (!config.contains(SemanticsProperties.Disabled)) sendEnabled++
                    if (config.contains(SemanticsActions.OnClick)) sendClickable++
                    bounds = node.boundsInRoot.toString()
                }
                if (nodeTexts.any { it == BANNER_DISMISS }) banner++
            }
        }.exceptionOrNull()
        // `simpleName` is blank for an anonymous throwable, so the full name is the fallback; a read that
        // completed carries "none" because the absence of a banner is not the same fact as an exception.
        val failureName = failure?.let { it.javaClass.simpleName.ifBlank { it.javaClass.name } } ?: "none"
        return ScreenRead(
            errorToken = failureName,
            texts = texts,
            sendCount = sendCount,
            sendEnabledCount = sendEnabled,
            sendClickableCount = sendClickable,
            bannerCount = banner,
            boundsToken = bounds,
        )
    }

    /** [readScreen] on the read worker, or null when it did not come back within [READ_TIMEOUT_MS]. */
    private fun boundedRead(): ScreenRead? = runCatching {
        readWorker.submit(Callable { readScreen() }).get(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }.getOrNull()

    /**
     * Picks the node to tap by its own rectangle, never by its position in a list.
     *
     * The clickable node this class has always matched reports `Rect(0,0,0,0)` on this handset, and the
     * centre of that rectangle is (0,0): the press is accepted and lands at the top-left corner. So
     * every candidate is measured and only a rectangle with a real width and height may become the tap
     * point. The unmerged label is a legitimate candidate rather than a guess — it is the `Text` inside
     * the very `TextButton` that carries the click action (SettingsScreen.kt:852-862), so its centre is
     * inside that button.
     */
    private fun findPressTarget(clickable: SemanticsMatcher): PressTarget? {
        val labelled = hasText(DRIVE_SEND, substring = false)
        val candidates = listOf(
            Triple("merged clickable", clickable, false),
            Triple("unmerged clickable", clickable, true),
            Triple("merged label", labelled, false),
            Triple("unmerged label", labelled, true),
        )
        val seen = StringBuilder()
        candidates.forEach { (from, matcher, unmerged) ->
            val nodes = runCatching {
                rule.onAllNodes(matcher, useUnmergedTree = unmerged).fetchSemanticsNodes()
            }.getOrElse { emptyList<SemanticsNode>() }
            nodes.forEach { seen.append(" $from=").append(it.boundsInRoot) }
            val node = nodes.firstOrNull { hasArea(it.boundsInRoot) }
            if (node != null) {
                Log.i(TAG, "press target=$from bounds=${node.boundsInRoot} candidates=${seen.toString().trim()}")
                return PressTarget(node.boundsInRoot.center, from)
            }
        }
        Log.i(TAG, "press target=none; every candidate reported an unusable bounds ->${seen.toString().trim()}")
        return null
    }

    /** A rectangle a tap can land on; Compose reports `Rect(0,0,0,0)` for a node that was never placed. */
    private fun hasArea(bounds: Rect): Boolean = bounds.width > 0f && bounds.height > 0f

    /**
     * Taps that centre through the root, whose local coordinates are the ones `boundsInRoot` is measured
     * in. No target means no press at all: the log then says the send was never asked, which is a
     * different fact from the banner not appearing.
     */
    private fun pressTheRealButton(target: PressTarget?): Press {
        if (target == null) {
            return Press("refused: no node carrying \"$DRIVE_SEND\" reports a usable bounds", false)
        }
        val point = target.center
        val future = clickWorker.submit(Callable { rule.onRoot().performTouchInput { click(point) } })
        return runCatching {
            future.get(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            Press("done at (${point.x.toInt()},${point.y.toInt()}) on the ${target.from} node", true)
        }.getOrElse { error ->
            future.cancel(true)
            // The gesture is injected before the wait for idleness that follows it, so a timeout here
            // does not prove the tap was lost: it says the tap was issued and the UI never went idle.
            Press(
                "issued at (${point.x.toInt()},${point.y.toInt()}) on the ${target.from} node, " +
                    "unconfirmed: ${error.javaClass.simpleName.ifBlank { error.javaClass.name }}",
                false,
            )
        }
    }

    /**
     * What the log is allowed to conclude. A run that delivered no confirmed press says nothing about
     * the send: it is not "no banner", it is "nothing was asked", so it is named inconclusive and keeps
     * its reason.
     */
    private fun verdict(press: Press, log: PollLog): String = when {
        log.dismissSeen ->
            "banner: the screen drew the dismiss button, so an outcome reached the UI"
        log.markerLabel != null ->
            "banner: an outcome sentence reached the screen without its dismiss button"
        !press.confirmed ->
            "inconclusive: ${press.token}"
        else ->
            "press confirmed but no dismiss button and no outcome sentence in ${log.lastElapsedMs}ms"
    }

    // ---- polling ------------------------------------------------------------------------------

    private fun pollForOutcome(baselineTexts: Set<String>, baselineDismiss: Int): PollLog {
        val startedAt = System.currentTimeMillis()
        var announced = 0
        var logged = 0
        var stuck = 0
        var elapsed = 0L
        var marker: String? = null
        var dismiss = false

        while (true) {
            elapsed = System.currentTimeMillis() - startedAt
            if (elapsed >= POLL_BUDGET_MS) return PollLog(announced, logged, elapsed, marker, stuck, dismiss)
            announced++

            // Once two reads could not complete, the app's main thread is provably busy; further submits
            // would only queue behind a blocked worker, so the rest of the budget is logged without a read.
            val attempted = stuck < MAX_STUCK_READS
            val read = if (attempted) boundedRead() else null
            val readToken = read?.errorToken ?: if (attempted) "timeout" else "not-attempted"
            if (read == null && attempted) stuck++
            val texts = read?.texts ?: emptyList()
            val fresh = texts.filterNot { it in baselineTexts }
            // The dismiss button is composed only inside `outcome?.let { }` (SettingsScreen.kt:723-728),
            // so its presence is the structural proof that a SyncOutcome reached the screen whatever its
            // wording; the outcome sentences stay as the secondary marker under it.
            if (read != null && read.bannerCount > baselineDismiss) dismiss = true
            val freshMarker = firstMarker(fresh)
            val anyMarker = firstMarker(texts)
            logRead(elapsed, announced, read, freshMarker, anyMarker, fresh.size, stuck, readToken, dismiss)
            logged++
            // The last read is what @After acts on, so one timeout that a later read recovers from does
            // not leave the activity running.
            readerStuck = read == null
            if (dismiss || freshMarker != null) return PollLog(announced, logged, elapsed, freshMarker, stuck, dismiss)
            Thread.sleep(POLL_INTERVAL_MS)
        }
    }

    private fun firstMarker(texts: List<String>): String? =
        MARKERS.firstOrNull { (_, phrase) -> texts.any { line -> line.contains(phrase) } }?.first

    private fun logRead(
        elapsedMs: Long,
        poll: Int,
        read: ScreenRead?,
        markerFresh: String?,
        markerAnywhere: String?,
        freshCount: Int,
        stuckReads: Int,
        readToken: String,
        dismissSeen: Boolean,
    ) {
        Log.i(
            TAG,
            "poll#$poll elapsed=${elapsedMs}ms " +
                "node=${read?.sendCount ?: -1} enabled=${read?.sendEnabledCount ?: -1} " +
                "click=${read?.sendClickableCount ?: -1} bounds=${read?.boundsToken ?: "unreadable"} " +
                "dismiss=${read?.bannerCount ?: -1} dismissSeen=$dismissSeen fresh=$freshCount " +
                "marker=${markerFresh ?: "none"} markerAny=${markerAnywhere ?: "none"} " +
                "read=$readToken stuckReads=$stuckReads",
        )
        val joined = read?.texts?.joinToString(" || ") ?: ""
        if (joined.isEmpty()) {
            Log.i(TAG, "poll#$poll texts=<empty>")
            return
        }
        var part = 0
        var index = 0
        while (index < joined.length) {
            val end = minOf(index + LOG_CHUNK_CHARS, joined.length)
            Log.i(TAG, "poll#$poll texts[$part]=${joined.substring(index, end)}")
            part++
            index = end
        }
    }

    // ---- visibility -----------------------------------------------------------------------------

    /**
     * The backup tab is one long `verticalScroll` Column, so a node can exist in semantics while sitting
     * below the fold — and `performClick()` is a tap at the node's own centre. Swiped into view, bounded
     * so a broken layout fails the run instead of spinning.
     */
    private fun ensureVisible(matcher: SemanticsMatcher) {
        if (isDisplayed(matcher)) return
        runCatching { rule.onAllNodes(matcher)[0].performScrollTo() }
        var swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = true)
            swipes++
        }
        swipes = 0
        while (!isDisplayed(matcher) && swipes < MAX_SWIPES) {
            rule.scrollStep(forward = false)
            swipes++
        }
        assertTrue("the node never came on screen: $matcher", isDisplayed(matcher))
    }

    /** Read off the node's own bounds, because `assertIsDisplayed` refuses an ambiguous matcher. */
    private fun isDisplayed(matcher: SemanticsMatcher): Boolean {
        val viewport = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return rule.onAllNodes(matcher).fetchSemanticsNodes().any { node ->
            val b = node.boundsInRoot
            b.top >= 0f && b.bottom <= viewport.height && b.left >= 0f && b.right <= viewport.width
        }
    }

    private class ScreenRead(
        val errorToken: String,
        val texts: List<String>,
        val sendCount: Int,
        val sendEnabledCount: Int,
        val sendClickableCount: Int,
        val bannerCount: Int,
        val boundsToken: String,
    )

    private class PollLog(
        val pollsAnnounced: Int,
        val pollsLogged: Int,
        val lastElapsedMs: Long,
        val markerLabel: String?,
        val stuckReads: Int,
        val dismissSeen: Boolean,
    )

    /** A node with a rectangle a tap can land on, and which of the candidate matchers it came from. */
    private class PressTarget(val center: Offset, val from: String)

    /** What a press attempt did, as opposed to what was asked of it: the reason is what the log keeps. */
    private class Press(val token: String, val confirmed: Boolean)
}
