package com.rialkhan.app.auth

import com.google.gson.Gson
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import com.rialkhan.app.ui.viewmodel.AUTO_BACKUP_TICK_MS
import com.rialkhan.app.ui.viewmodel.AutoBackupBlock
import com.rialkhan.app.ui.viewmodel.AutoBackupGate
import com.rialkhan.app.ui.viewmodel.autoBackupBlockFor
import com.rialkhan.app.ui.viewmodel.autoBackupDataChanged
import com.rialkhan.app.ui.viewmodel.autoBackupFollowUpFor
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B-53 — plain JUnit over the fingerprint the automatic Drive backup compares between two ticks.
 *
 * The whole «فقط وقتی داده عوض شده» promise of that register row lives in one question: does the
 * value a tick computes for unchanged data equal the value the last successful backup recorded? If
 * it does not, the tick re-uploads the entire document and every receipt picture on it — on the
 * owner's own API budget, with no press behind it. So the ways this function could be wrong are
 * pinned here rather than discovered on a handset:
 *
 *  * folding in a wall clock (the payload's own `exportedAtEpochMs`, or the seal's random IV) makes
 *    every tick look changed — the failure the register predicts and the one the brief names as the
 *    single deliberate break for this guard;
 *  * folding in [ReceiptMediaEntity.remoteId] or [ReceiptMediaEntity.uploadedAt] makes the tick
 *    *after* a successful push look changed, which loops forever;
 *  * ignoring an in-place edit (a note on an existing row) hides a change the user did make.
 *
 * No Android, no Room, no socket and no Robolectric: [backupFingerprintOf] is a function over three
 * row lists, which is exactly why the feature has a testable core at all.
 *
 * The same file then holds the lane's other two decisions — [autoBackupBlockFor]'s gates and
 * [autoBackupFollowUpFor]'s reading of one cloud answer — both called directly here, plus
 * [cloudCopyIsNewerThanMyLastPush], which is what stops this handset overwriting a backup a second
 * handset made. Only the tick itself needs a handset, and the three structural cases at the bottom
 * are the promises a JVM test cannot reach by calling: that the automatic route never writes the
 * surfaces a press owns.
 */
class AutoBackupChangedOnlyGuardTest {

    private val epoch = 1_791_300_000_000L

    private fun historyRow(
        id: Long = 1L,
        timestamp: Long = epoch,
        rialAmount: Long = 500_000L,
        notes: String? = null,
    ) = HistoryItemEntity(
        id = id,
        rawAmount = "۵۰۰٬۰۰۰",
        rialAmount = rialAmount,
        tomanAmount = rialAmount / 10L,
        tomanWords = "پانصد هزار تومان",
        timestamp = timestamp,
        type = HistoryItemEntity.TYPE_SCAN,
        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
        notes = notes,
    )

    private fun chatRow(id: Long = 1L, timestamp: Long = epoch) = ChatMessageEntity(
        id = id,
        role = ChatMessageEntity.ROLE_USER,
        messageText = "چقدر مانده؟",
        timestamp = timestamp,
    )

    private fun mediaRow(historyId: Long = 1L, createdAt: Long = epoch) = ReceiptMediaEntity(
        historyId = historyId,
        fileName = ReceiptMediaEntity.fileNameFor(historyId),
        bytes = 41_000L,
        width = 800,
        height = 1_200,
        createdAt = createdAt,
    )

    private fun fingerprint(
        history: List<HistoryItemEntity> = listOf(historyRow()),
        chat: List<ChatMessageEntity> = listOf(chatRow()),
        media: List<ReceiptMediaEntity> = listOf(mediaRow()),
    ) = backupFingerprintOf(history, chat, media)

    @Test
    fun theSameRowsAlwaysFingerprintTheSame() {
        val first = fingerprint()
        val second = fingerprint(
            history = listOf(historyRow()),
            chat = listOf(chatRow()),
            media = listOf(mediaRow()),
        )

        assertEquals(
            "reading the very same rows again must not invent a change: that is a push with no press behind it",
            first,
            second,
        )
    }

    @Test
    fun everyTableContributesItsOwnCountAndItsOwnNewestChangeStamp() {
        val empty = backupFingerprintOf(emptyList(), emptyList(), emptyList())

        assertTrue(
            "an empty history must read as a count of 0 with a stamp of 0, not as a missing section: $empty",
            empty.startsWith("h:0:0:"),
        )
        assertEquals(
            "the three sections are the three tables the backup carries, in the payload's order",
            3,
            empty.split(";").size,
        )

        val oneRow = fingerprint(
            history = listOf(historyRow(timestamp = 1_700_000_000_000L)),
            chat = listOf(chatRow(timestamp = 1_600_000_000_000L)),
            media = listOf(mediaRow(createdAt = 1_500_000_000_000L)),
        )
        val sections = oneRow.split(";")

        assertEquals("h:1:1700000000000", sections[0].substringBeforeLast(":"))
        assertEquals("c:1:1600000000000", sections[1].substringBeforeLast(":"))
        assertEquals("m:1:1500000000000", sections[2].substringBeforeLast(":"))
    }

    @Test
    fun oneNewHistoryRowChangesTheFingerprint() {
        assertNotEquals(
            "a row the account has never seen has to be worth a push, or the backup quietly stops covering new spending",
            fingerprint(history = listOf(historyRow(id = 1L))),
            fingerprint(history = listOf(historyRow(id = 1L), historyRow(id = 2L, timestamp = epoch + 1L))),
        )
    }

    @Test
    fun anEditInsideAnExistingRowChangesTheFingerprint() {
        assertNotEquals(
            "HistoryDao.update writes a row in place, so count and newest stamp stay put — only the " +
                "per-row digest can see an edited note, and without it the edit is never backed up",
            fingerprint(history = listOf(historyRow(notes = null))),
            fingerprint(history = listOf(historyRow(notes = "اجاره آپارتمان"))),
        )
    }

    @Test
    fun aRowMovedBetweenTwoExistingRowsChangesTheFingerprint() {
        val before = listOf(historyRow(id = 1L, rialAmount = 100L), historyRow(id = 2L, rialAmount = 200L))
        val after = listOf(historyRow(id = 1L, rialAmount = 200L), historyRow(id = 2L, rialAmount = 100L))

        assertNotEquals(
            "a commutative digest still sees an amount swapped between two ids, because each row is " +
                "hashed together with its own id",
            backupFingerprintOf(before, listOf(chatRow()), listOf(mediaRow())),
            backupFingerprintOf(after, listOf(chatRow()), listOf(mediaRow())),
        )
    }

    @Test
    fun deletingTheNewestRowStillCountsAsAChange() {
        val twoRows = listOf(historyRow(id = 1L), historyRow(id = 2L, timestamp = epoch + 5L))
        val oneRow = listOf(historyRow(id = 1L))

        assertNotEquals(
            "a row the user deleted is data the account must be told about, not an unchanged table",
            fingerprint(history = twoRows),
            fingerprint(history = oneRow),
        )
    }

    @Test
    fun theOrderTheDaoHandsRowsBackInDoesNotMoveTheFingerprint() {
        val newestFirst = listOf(historyRow(id = 2L), historyRow(id = 1L))
        val oldestFirst = listOf(historyRow(id = 1L), historyRow(id = 2L))

        assertEquals(
            "history is read ORDER BY timestamp DESC and chat ORDER BY timestamp ASC: a fingerprint that " +
                "cared about position would report a change on every read of one of the two",
            backupFingerprintOf(newestFirst, listOf(chatRow()), listOf(mediaRow())),
            backupFingerprintOf(oldestFirst, listOf(chatRow()), listOf(mediaRow())),
        )
    }

    @Test
    fun theWallClockStampTheDocumentCarriesIsNotPartOfTheFingerprint() {
        val rows = listOf(historyRow())
        val chat = listOf(chatRow())
        val media = listOf(mediaRow())
        val gson = Gson()

        // This is the case that would otherwise make the feature fire on every tick: `BackupPayload`
        // defaults `exportedAtEpochMs` to System.currentTimeMillis() and neither payload reader ever
        // passes a value, so two serialisations of identical rows are two different documents.
        val earlier = BackupPayload(exportedAtEpochMs = 1_000L, history = rows, chat = chat, media = media)
        val later = BackupPayload(exportedAtEpochMs = 2_000L, history = rows, chat = chat, media = media)

        assertNotEquals(
            "if the serialised document were equal here, the register's warning about a content hash " +
                "would be wrong and hashing the file would have been the cheaper design",
            gson.toJson(earlier),
            gson.toJson(later),
        )
        assertEquals(
            "the fingerprint is built from the rows, so the same data with a different export time has " +
                "to compare equal — making this line read the payload's clock instead is the break that " +
                "turns this test red",
            backupFingerprintOf(earlier.history, earlier.chat, earlier.media),
            backupFingerprintOf(later.history, later.chat, later.media),
        )
    }

    @Test
    fun theDriveIdsAPushWritesBackDoNotChangeTheFingerprint() {
        val neverSent = listOf(mediaRow())
        val justPushed = listOf(
            mediaRow().copy(
                remoteId = "1AbCdEfGhIjKlMnOpQrStUvWxYz",
                uploadedAt = System.currentTimeMillis(),
            ),
        )

        assertEquals(
            "recordRemoteId stamps the media rows *as a push finishes*, so a fingerprint that read " +
                "remoteId or uploadedAt would look changed right after every successful backup and " +
                "push again on the next tick, forever",
            backupFingerprintOf(listOf(historyRow()), listOf(chatRow()), neverSent),
            backupFingerprintOf(listOf(historyRow()), listOf(chatRow()), justPushed),
        )
    }

    @Test
    fun aReceiptPictureArrivingAllOnItsOwnChangesTheFingerprint() {
        assertNotEquals(
            "a picture can land beside a row that was already backed up (the media store writes after " +
                "the history insert), so the media table gets its own count, stamp and digest",
            fingerprint(media = listOf(mediaRow(historyId = 1L, createdAt = epoch))),
            fingerprint(media = listOf(mediaRow(historyId = 2L, createdAt = epoch + 60_000L))),
        )
    }

    // ---- the decision table: which tick sends, which tick holds ----------------

    private val openGate = AutoBackupGate(
        switchOn = true,
        signedIn = true,
        guestMode = false,
        halted = false,
        sendInFlight = false,
        receiptScanInFlight = false,
    )

    @Test
    fun theChangeDetectorWakesEveryThirtySeconds() {
        assertEquals(
            "the register's «هر 30 ثانیه» and this constant have to be the same number of milliseconds, " +
                "in ASCII digits — a tick slowed to 15 minutes is what WorkManager would have given",
            30_000L,
            AUTO_BACKUP_TICK_MS,
        )
    }

    @Test
    fun aSwitchNobodyTurnedOnSendsNothing() {
        assertEquals(
            "an automatic push that starts on its own spends the owner's Drive quota for a feature " +
                "nobody asked for — off is the only honest default",
            AutoBackupBlock.SwitchOff,
            autoBackupBlockFor(openGate.copy(switchOn = false)),
        )
    }

    @Test
    fun aRefusalNobodyHasAnsweredYetHoldsTheLaneEvenWithNewData() {
        assertEquals(
            "after Drive answers 401/403, a tick that fires again 30 seconds later is hammering a token " +
                "Google has already refused",
            AutoBackupBlock.HaltedAfterCloudRefusal,
            autoBackupBlockFor(openGate.copy(halted = true)),
        )
    }

    @Test
    fun theGuestDoorIsSilentForTheAutomaticLane() {
        assertEquals(
            "B-53's own words are «در حالتِ مهمان خاموش باشد»: a guest has no account to receive a backup",
            AutoBackupBlock.GuestMode,
            autoBackupBlockFor(openGate.copy(guestMode = true, signedIn = false)),
        )
    }

    @Test
    fun noLiveSessionStopsTheTickBeforeARowIsRead() {
        assertEquals(
            "with no signed-in address there is no appDataFolder this could go into, and the tick should " +
                "not have read three tables to find that out",
            AutoBackupBlock.NoSignedInSession,
            autoBackupBlockFor(openGate.copy(signedIn = false)),
        )
    }

    @Test
    fun aSendOrRestoreAlreadyRunningIsSkippedNotQueued() {
        assertEquals(
            "the register says «رد کند نه صف» — a queue would fire the backup the user is doing right now, " +
                "a second time, minutes later",
            AutoBackupBlock.SendInFlight,
            autoBackupBlockFor(openGate.copy(sendInFlight = true)),
        )
    }

    @Test
    fun aReceiptScanInTheWayStopsTheTick() {
        assertEquals(
            "a push beside a scan competes with the reading the user is looking at, on the same rows and " +
                "the same socket",
            AutoBackupBlock.ReceiptScanInFlight,
            autoBackupBlockFor(openGate.copy(receiptScanInFlight = true)),
        )
    }

    @Test
    fun nothingBlockingIsTheOnlyAnswerThatJustifiesReadingTheRows() {
        assertEquals(
            "every gate above is cheap and comes first; a `null` here is what makes the tick pay for three " +
                "Room reads",
            null,
            autoBackupBlockFor(openGate),
        )
    }

    @Test
    fun unchangedDataIsNeverPushedAndChangedDataAlwaysIs() {
        val baseline = fingerprint()

        assertFalse(
            "the same rows read twice must not be a push — this one line is the whole «فقط وقتی داده عوض " +
                "شده» promise",
            autoBackupDataChanged(baseline = baseline, current = baseline),
        )
        assertTrue(
            "a device that has never written this account has data that is not backed up, and the first " +
                "tick is what puts it there",
            autoBackupDataChanged(baseline = "", current = baseline),
        )
        assertTrue(
            "a different fingerprint is the only thing that may spend a push",
            autoBackupDataChanged(baseline = baseline, current = fingerprint(chat = listOf(chatRow(id = 9L)))),
        )
    }

    @Test
    fun aSuccessfulPushHandsBackTheBaselineOfTheRowsItSent() {
        val pushed = SyncOutcome.CloudPushed(
            fileName = DriveBackupProtocol.BACKUP_FILE_NAME,
            bytes = 4_096L,
            historyCount = 1,
            imagesSent = 1,
            imagesFailed = 0,
            documentFingerprint = fingerprint(),
        )

        val followUp = autoBackupFollowUpFor(pushed)

        assertEquals("a write that succeeded must not stop the lane", false, followUp.haltsTheLane)
        assertEquals(
            "the baseline has to be the fingerprint of what went up, or the next tick re-reads the tables " +
                "and calls them changed",
            fingerprint(),
            followUp.newBaseline,
        )
    }

    @Test
    fun noTokenStopsTheLaneAndOpensNothing() {
        val followUp = autoBackupFollowUpFor(DriveBackupProtocol.noTokenOutcome())

        assertTrue(
            "with no token every later tick gets the same answer, so the lane holds until a press; the " +
                "consent page is a press's business and this outcome carries none",
            followUp.haltsTheLane,
        )
        assertEquals("a skipped push wrote nothing, so the baseline cannot move", null, followUp.newBaseline)
    }

    @Test
    fun aRejectedTokenStopsTheLaneButAParallelNetworkFaultDoesNot() {
        assertTrue(
            "Drive said no to the bearer token: this is not something a retry can fix",
            autoBackupFollowUpFor(SyncOutcome.Failed("no", tokenRejected = true)).haltsTheLane,
        )
        assertFalse(
            "a socket that died is transient — stopping the lane here is how a backup silently never " +
                "comes back",
            autoBackupFollowUpFor(SyncOutcome.Failed("no", tokenRejected = false)).haltsTheLane,
        )
    }

    @Test
    fun aRestoreFromTheAccountDoesNotPushItsOwnCopyStraightBack() {
        val restored = SyncOutcome.CloudRestored(
            historyCount = 3,
            chatCount = 2,
            imagesRestored = 1,
            imagesMissing = 0,
            snapshotPath = "/data/user/0/com.rialkhan.app/files/backups/pre_restore_1.rkb",
            documentFingerprint = fingerprint(),
        )

        val followUp = autoBackupFollowUpFor(restored)

        assertEquals("a restore is not a refusal", false, followUp.haltsTheLane)
        assertEquals(
            "the rows the account just handed over are now this device's data, so they are the baseline — " +
                "otherwise the next tick pushes them back into the same account",
            fingerprint(),
            followUp.newBaseline,
        )
    }

    @Test
    fun aLocalFileOrAFailedUploadMovesNothing() {
        assertEquals(
            "writing rialkhan_latest.rkb proves nothing about the account, so it cannot move the cloud baseline",
            null,
            autoBackupFollowUpFor(SyncOutcome.LocalFileWritten("/data/user/0/com.rialkhan.app/files/backups/rialkhan_latest.rkb")).newBaseline,
        )
        assertEquals(
            "a push that was refused wrote nothing",
            null,
            autoBackupFollowUpFor(SyncOutcome.Failed("no", tokenRejected = true)).newBaseline,
        )
    }

    // ---- the cloud is newer than me: the free `modifiedTime` ------------------

    private fun listingOf(modifiedTime: String?, name: String = DriveBackupProtocol.BACKUP_FILE_NAME): String {
        val stamp = if (modifiedTime == null) "" else """"modifiedTime":"$modifiedTime","""
        return """{"files":[{"id":"file-1","name":"$name",${stamp}"size":"4096"}]}"""
    }

    @Test
    fun theListingThePushAlreadyMakesCarriesTheDocumentsModifiedTime() {
        val body = listingOf("2026-10-07T14:03:21.597Z")

        assertEquals(
            "LIST_FIELDS has asked Drive for modifiedTime since the v2 protocol and indexFiles dropped it; " +
                "read here it says when the account's copy was last written",
            RFC_WITH_MILLIS,
            DriveBackupProtocol.modifiedTimeMillis(body, DriveBackupProtocol.BACKUP_FILE_NAME),
        )

        assertEquals(
            "the same instant printed without its millisecond is the same instant — a stamp this parser " +
                "cannot read is a stamp that stops every automatic backup",
            RFC_WITHOUT_MILLIS,
            DriveBackupProtocol.modifiedTimeMillis(listingOf("2026-10-07T14:03:21Z"), DriveBackupProtocol.BACKUP_FILE_NAME),
        )
    }

    @Test
    fun aListingWithNoBackupDocumentHasNothingToCompare() {
        assertEquals(
            "no file, no timestamp — and an unknown cloud must not be called newer than me",
            null,
            DriveBackupProtocol.modifiedTimeMillis(listingOf("2026-10-07T14:03:21.597Z", name = "receipt_9.jpg"), DriveBackupProtocol.BACKUP_FILE_NAME),
        )
        assertEquals(
            "a body that is not the listing this app expects answers null, never a guess",
            null,
            DriveBackupProtocol.modifiedTimeMillis("""{"error":{"code":403}}""", DriveBackupProtocol.BACKUP_FILE_NAME),
        )
    }

    @Test
    fun aCopyWrittenByAnotherHandsetIsNotOverwritten() {
        val myLastPush = 1_791_300_000_000L

        assertTrue(
            "a document Drive says was modified beyond the skew margin after my own last write cannot " +
                "have been written by me, so this tick must not replace it",
            cloudCopyIsNewerThanMyLastPush(myLastPush + CLOCK_SKEW_MARGIN_MS + 1L, myLastPush),
        )
        assertFalse(
            "one handset's clock can be a hundred seconds off Drive's; reading that as a second phone " +
                "would stop this device backing itself up at all, in silence",
            cloudCopyIsNewerThanMyLastPush(myLastPush + 100_000L, myLastPush),
        )
        assertEquals(
            "the margin is the skew allowance, stated in ASCII digits",
            120_000L,
            CLOCK_SKEW_MARGIN_MS,
        )
    }

    @Test
    fun theManualRouteAndAnUnreadableCloudStampBothPush() {
        assertFalse(
            "a bound of zero is the manual press: it has always overwritten the account's copy, and the " +
                "automatic route may not do something the manual one would not — only the other way round",
            cloudCopyIsNewerThanMyLastPush(RFC_WITH_MILLIS, 0L),
        )
        assertFalse(
            "no evidence the cloud is newer is not the same as evidence that it is",
            cloudCopyIsNewerThanMyLastPush(null, 1_791_300_000_000L),
        )
    }

    // ---- what the tick is not allowed to touch (structural, because it needs Android) --

    @Test
    fun theAutomaticTickNeverTouchesTheSurfacesAPressOwns() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "private suspend fun runOneAutoBackupTick")

        for (forbidden in listOf("_driveConsent", "publishDriveSend", "_backupOutcome", "_isBackupBusy.value =", "pushBackupToDrive")) {
            assertFalse(
                "a tick that writes $forbidden does something the manual route reserves for a press: an " +
                    "unasked-for consent page, or a banner that keeps popping up",
                body.contains(forbidden),
            )
        }
        assertTrue(
            "the lane must reuse the existing skip outcome rather than invent a third state, and the only " +
                "way to reach it is the engine's own push",
            body.contains("cloudBackup.push("),
        )
        assertTrue(
            "the comparison comes before the send — this is a change detector, not a push interval",
            body.indexOf("autoBackupDataChanged") in 0 until body.indexOf("cloudBackup.push("),
        )
    }

    @Test
    fun aPressStillPushesWithNoCloudBoundAtAll() {
        val code = sourceOf("ui/viewmodel/MainViewModel.kt").readText()

        assertEquals(
            "the two manual call sites must keep calling push() with no bound, so an automatic guard can " +
                "never change what a press does",
            2,
            code.split("cloudBackup.push()").size - 1,
        )
    }

    @Test
    fun aPressThatWroteToTheAccountMovesTheBaselineToo() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "private fun runBackup(action: suspend () -> SyncOutcome)")

        assertTrue(
            "a manual «ارسال به Drive» that succeeded has to record what it sent, or the next automatic " +
                "tick calls the same data changed and uploads it again",
            body.contains("recordCloudBackup"),
        )
        assertTrue(
            "a restore from the account is the same case in the other direction",
            body.contains("CloudRestored") && body.contains("CloudPushed"),
        )
    }

    /**
     * One production function's body, comment lines dropped and braces matched, so none of the
     * structural promises above can be satisfied by the prose that describes them. Mirrors
     * `ReceiptAnswerTruncationTest.bodyOf`, which is private to that class and not this agent's file.
     */
    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the first match could " +
                "be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        assertTrue("no $signature in $relativePath", start >= 0 && open >= 0 && cursor < code.length)
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /**
     * A production source file, tried from the module directory a test task runs in and from the
     * repository root. A path that resolves to nothing throws, so a source check cannot pass by
     * reading nothing.
     */
    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would otherwise " +
                    "pass by reading nothing",
            )
        }
    }

    private companion object {

        /** `2026-10-07T14:03:21.597Z` as epoch milliseconds — 1970-01-01 + the seconds Drive prints. */
        const val RFC_WITH_MILLIS = 1_791_381_801_597L

        /** The same instant printed without its fractional part: `2026-10-07T14:03:21Z`. */
        const val RFC_WITHOUT_MILLIS = 1_791_381_801_000L
    }
}

