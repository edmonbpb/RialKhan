package com.rialkhan.app.auth

import com.google.gson.Gson
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shapes the v2 cloud route depends on: one scoped listing for a whole folder of files, the id
 * Drive hands back for a stored file, and the manifest document that names the receipt pictures
 * without carrying them.
 *
 * Each test pins a failure the account would otherwise never show: a listing that quietly reads the
 * user's My Drive, a "success" for a file whose id was never returned, and a schema-1 copy that a
 * v2 build refuses to open.
 */
class CloudBackupProtocolTest {

    private val gson = Gson()

    // ---- the one listing that covers the whole space -----------------------------------------

    @Test
    fun theWholeSpaceListingIsStillScopedToAppDataFolder() {
        val url = DriveBackupProtocol.listAllUrl()

        assertTrue("a listing without spaces=appDataFolder reads the user's My Drive",
            url.contains("?spaces=appDataFolder&"))
        assertTrue(url.startsWith(DriveBackupProtocol.FILES_BASE))
        assertTrue("trashed files are not backup", url.contains(DriveBackupProtocol.percentEncode("trashed = false")))
        assertFalse("the unscoped endpoint must not be reachable", url.contains("&q=name"))
    }

    @Test
    fun indexMapsEveryNamedFileAndIgnoresWhatHasNoId() {
        val listing = """
            {"files":[
              {"id":"DOC","name":"rialkhan_backup.rkb"},
              {"id":"KEY","name":"rialkhan_key.rkk"},
              {"id":"IMG","name":"receipt_7.jpg"},
              {"name":"no-id-here"},
              {"id":"","name":"receipt_8.jpg"},
              {"id":"NULLNAME","name":null}
            ]}
        """.trimIndent()

        val index = DriveBackupProtocol.indexFiles(listing)

        assertEquals(3, index.size)
        assertEquals("DOC", index[DriveBackupProtocol.BACKUP_FILE_NAME])
        assertEquals("KEY", index[CLOUD_KEY_FILE_NAME])
        assertEquals("IMG", index[ReceiptMediaEntity.fileNameFor(7L)])
        assertFalse("a file with no id cannot be patched or fetched", index.containsKey("no-id-here"))
    }

    @Test
    fun anEmptyOrForeignBodyIndexesAsNothingRatherThanThrowing() {
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles(null))
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles(""))
        assertEquals("a Drive error body is not a listing", emptyMap<String, String>(),
            DriveBackupProtocol.indexFiles("""{"error":{"code":403}}"""))
        assertEquals(emptyMap<String, String>(), DriveBackupProtocol.indexFiles("""{"files":[]}"""))
    }

    // ---- a listing with more than one page --------------------------------------------------

    /**
     * One page exactly as Drive prints it: the files, each as (id, name, modifiedTime), and the token
     * for the page after when Drive has one.
     *
     * This is the only HTTP stand-in these tests need: the paging logic is a loop over bodies
     * ([readListingPages]) feeding a pure fold ([accumulateListingPages]), so a real socket would
     * test OkHttp rather than the thing that was broken — a listing that stopped after one page and
     * called itself whole.
     */
    private fun page(
        files: List<Triple<String, String, String?>> = emptyList(),
        nextPageToken: String? = null,
    ): String {
        val rows = files.joinToString(",") { (id, name, modifiedTime) ->
            val stamp = if (modifiedTime == null) "" else ""","modifiedTime":"$modifiedTime""""
            """{"id":"$id","name":"$name"$stamp}"""
        }
        val token = if (nextPageToken == null) "" else ""","nextPageToken":"$nextPageToken""""
        return """{"files":[$rows]$token}"""
    }

    private fun body(
        files: List<Triple<String, String, String?>> = emptyList(),
        nextPageToken: String? = null,
    ): ListingPage = ListingPage.Body(page(files, nextPageToken))

    @Test
    fun aTwoPageListingIsAccumulatedWholeAndNotTruncatedAtTheFirstPage() {
        val accumulated = accumulateListingPages(
            listOf(
                body(
                    listOf(
                        Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                        Triple("KEY", CLOUD_KEY_FILE_NAME, null),
                    ),
                    nextPageToken = "page-2",
                ),
                body(
                    listOf(
                        Triple("IMG7", ReceiptMediaEntity.fileNameFor(7L), null),
                        Triple("IMG8", ReceiptMediaEntity.fileNameFor(8L), null),
                    ),
                ),
            ),
        )

        assertTrue(
            "the second page carries no token, so the folder is finished and this is a whole listing",
            accumulated is AccumulatedListing.Complete,
        )
        val complete = accumulated as AccumulatedListing.Complete
        assertEquals(2, complete.pagesRead)
        assertEquals(4, complete.byName.size)
        assertEquals("the first page's files", "DOC", complete.byName[DriveBackupProtocol.BACKUP_FILE_NAME])
        assertEquals("KEY", complete.byName[CLOUD_KEY_FILE_NAME])
        assertEquals("the second page's files must be in the index too — a truncated index is what let " +
            "one handset's backup be overwritten by another's",
        "IMG7", complete.byName[ReceiptMediaEntity.fileNameFor(7L)])
        assertEquals("IMG8", complete.byName[ReceiptMediaEntity.fileNameFor(8L)])
    }

    /** The control: the common case is one page, and it must come out exactly as it always has. */
    @Test
    fun aSinglePageListingIsUnchangedByAllOfThisPaging() {
        val only = page(
            listOf(
                Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                Triple("IMG7", ReceiptMediaEntity.fileNameFor(7L), null),
            ),
        )

        val accumulated = accumulateListingPages(listOf(ListingPage.Body(only)))

        assertTrue("one page and no token is the ordinary folder, not a truncated one",
            accumulated is AccumulatedListing.Complete)
        val complete = accumulated as AccumulatedListing.Complete
        assertEquals(1, complete.pagesRead)
        assertEquals(2, complete.byName.size)
        assertEquals("DOC", complete.byName[DriveBackupProtocol.BACKUP_FILE_NAME])
        assertEquals("IMG7", complete.byName[ReceiptMediaEntity.fileNameFor(7L)])
        assertEquals("the index of one page is exactly indexFiles of that body",
            DriveBackupProtocol.indexFiles(only), complete.byName)
        assertNull("no token on the last page is what stops the loop",
            DriveBackupProtocol.nextPageToken(only))
    }

    @Test
    fun theListingAsksForTheNextPageTokenAndSendsOnlyTheTokenItIsGiven() {
        val firstPage = DriveBackupProtocol.listAllUrl(null)

        assertTrue(
            "LIST_FIELDS must name nextPageToken: a listing that is not asked for it can never be paged",
            firstPage.contains(
                DriveBackupProtocol.percentEncode("files(id,name,modifiedTime,size),nextPageToken"),
            ),
        )
        assertEquals(
            "the page size is a named constant now, and it is Drive's own maximum",
            1000,
            DriveBackupProtocol.LIST_PAGE_SIZE,
        )
        assertTrue(firstPage.contains("&pageSize=" + DriveBackupProtocol.LIST_PAGE_SIZE))
        assertEquals("a caller that passes nothing is the caller from before this change",
            firstPage, DriveBackupProtocol.listAllUrl())
        assertEquals(
            "the second page is the first page plus the token and nothing else, so no part of the " +
                "query can drift between pages",
            firstPage + "&pageToken=tok",
            DriveBackupProtocol.listAllUrl("tok"),
        )
        assertEquals(
            "a blank token asks Drive for a page it cannot name, so it is not sent at all",
            firstPage,
            DriveBackupProtocol.listAllUrl(""),
        )
        assertTrue(
            "the token lands in a query string and must be percent-encoded, not pasted raw",
            DriveBackupProtocol.listAllUrl("a b/c+d=e&f").endsWith("&pageToken=a%20b%2Fc%2Bd%3De%26f"),
        )
    }

    @Test
    fun aFinishedListingNamesNoNextPage() {
        assertEquals("page-2", DriveBackupProtocol.nextPageToken(page(nextPageToken = "page-2")))
        assertNull("the last page carries no token, and that null is what ends the listing",
            DriveBackupProtocol.nextPageToken(page(listOf(Triple("DOC", "d.rkb", null)))))
        assertNull("an empty token is not a next page",
            DriveBackupProtocol.nextPageToken("""{"files":[],"nextPageToken":""}"""))
        assertNull("a Drive error body is not a listing", DriveBackupProtocol.nextPageToken("""{"error":{"code":403}}"""))
        assertNull(DriveBackupProtocol.nextPageToken("""{"files":[]}"""))
        assertNull(DriveBackupProtocol.nextPageToken(""))
        assertNull(DriveBackupProtocol.nextPageToken(null))
        assertNull(DriveBackupProtocol.nextPageToken("not json"))
    }

    @Test
    fun theBackupDocumentsStampIsTakenFromWhicheverPageCarriesIt() {
        val older = "2026-10-07T14:03:21.597Z"
        val newer = "2026-10-09T09:15:00.100Z"
        val secondPage = page(listOf(Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, newer)))
        val expected = DriveBackupProtocol.modifiedTimeMillis(secondPage, DriveBackupProtocol.BACKUP_FILE_NAME)

        val accumulated = accumulateListingPages(
            listOf(
                body(listOf(Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, older)), nextPageToken = "page-2"),
                ListingPage.Body(secondPage),
            ),
        )

        assertTrue("the stamp in this fixture must parse, or the assertion below proves nothing",
            expected != null)
        val complete = accumulated as AccumulatedListing.Complete
        assertEquals(
            "the document may sit on any page, so the newest stamp wins rather than the last one read",
            expected,
            complete.documentModifiedAtEpochMs,
        )
    }

    @Test
    fun hittingThePageCapReportsAnIncompleteListingInsteadOfAWholeOne() {
        // A server that always has one more page: every body carries a token, so only the cap stops it.
        val endless = List(LIST_PAGE_CAP + 3) { index ->
            body(
                listOf(Triple("ID$index", ReceiptMediaEntity.fileNameFor(index.toLong()), null)),
                nextPageToken = "page-${index + 2}",
            )
        }

        val accumulated = accumulateListingPages(endless)

        assertTrue(
            "the pages stopped while Drive still held a token, so this listing is not the whole folder " +
                "and must not be handed over as if it were",
            accumulated is AccumulatedListing.Incomplete,
        )
        val incomplete = accumulated as AccumulatedListing.Incomplete
        assertEquals(LIST_PAGE_CAP, incomplete.pagesRead)
        assertEquals(LIST_PAGE_CAP, incomplete.byName.size)
        assertTrue(
            "the cap must be a real stop and not an off-by-one past the last page",
            incomplete.byName.containsKey(ReceiptMediaEntity.fileNameFor((LIST_PAGE_CAP - 1).toLong())),
        )
    }

    @Test
    fun pagesThatAllCarryATokenButRunOutAreAlsoIncomplete() {
        val accumulated = accumulateListingPages(
            List(3) { index -> body(nextPageToken = "page-${index + 2}") },
        )

        assertTrue("the pages ran out while a token was still in hand — unfinished, not whole",
            accumulated is AccumulatedListing.Incomplete)
        assertEquals(3, (accumulated as AccumulatedListing.Incomplete).pagesRead)
    }

    @Test
    fun aPageThatRefusesMidListingYieldsNoPartialListDressedAsWhole() {
        val firstPageBody = page(
            listOf(
                Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                Triple("KEY", CLOUD_KEY_FILE_NAME, null),
            ),
            nextPageToken = "page-2",
        )

        val accumulated = accumulateListingPages(
            listOf(
                ListingPage.Body(firstPageBody),
                ListingPage.Refused(DriveBackupProtocol.listRefusedFa(503), 503),
            ),
        )

        assertTrue(
            "a good first page followed by a refusal is a refusal: the pages already read cannot be " +
                "known to be the whole folder, and a restore would replace rows from half a folder",
            accumulated is AccumulatedListing.Refused,
        )
        val refused = accumulated as AccumulatedListing.Refused
        assertEquals(503, refused.httpCode)
        assertTrue("the reason Drive gave is carried through", refused.reasonFa.isNotBlank())
        assertFalse(
            "the files from before the refusal are not handed on in any form; the refusal case carries " +
                "no index field at all, and a test that only checked the type would not prove that",
            AccumulatedListing.Refused::class.java.declaredFields.any { it.type == Map::class.java },
        )
    }

    @Test
    fun anEmptyRunOfPagesIsAWholeListingOfNothingRatherThanATruncatedOne() {
        val accumulated = accumulateListingPages(emptyList())

        assertTrue(accumulated is AccumulatedListing.Complete)
        val complete = accumulated as AccumulatedListing.Complete
        assertEquals(0, complete.pagesRead)
        assertTrue(complete.byName.isEmpty())
        assertNull(complete.documentModifiedAtEpochMs)
    }

    // ---- the loop that actually asks Drive for the pages ---------------------------------------

    /**
     * A fetcher that answers from a list of pages, one call per token, and counts its calls.
     *
     * This is the only stand-in the loop tests need: [readListingPages] takes "give me the page for
     * this token" as a parameter, so no socket and no Android are involved, and what is under test
     * is the loop rather than OkHttp.
     */
    private class FakePageSource(private val answers: List<(String?) -> ListingPage>) {
        val askedTokens = ArrayList<String?>()
        var calls: Int = 0
            private set

        fun fetch(token: String?): ListingPage {
            askedTokens += token
            val answer = answers.getOrNull(calls)
                ?: throw AssertionError("the loop asked for page number ${calls + 1}, which nobody handed out")
            calls += 1
            return answer(token)
        }
    }

    /**
     * The case that used to be unguarded: pages handed to the fold by hand prove nothing about the
     * loop, so a token read that was thrown away left every one of them green.
     */
    @Test
    fun theLoopItselfReadsTheSecondPageWhenTheFirstHandsOutAToken() {
        val source = FakePageSource(
            listOf(
                {
                    body(
                        listOf(
                            Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                            Triple("KEY", CLOUD_KEY_FILE_NAME, null),
                        ),
                        nextPageToken = "page-2",
                    )
                },
                {
                    body(
                        listOf(
                            Triple("IMG7", ReceiptMediaEntity.fileNameFor(7L), null),
                            Triple("IMG8", ReceiptMediaEntity.fileNameFor(8L), null),
                        ),
                    )
                },
            ),
        )

        val pages = readListingPages { token -> source.fetch(token) }

        assertEquals(
            "the loop must ask twice: the first page, then the page the first page's token names",
            2,
            source.calls,
        )
        assertNull("the very first request carries no token at all", source.askedTokens[0])
        assertEquals(
            "the second request carries exactly the token the first page handed out",
            "page-2",
            source.askedTokens[1],
        )
        assertEquals("both pages must be kept, not just the last one", 2, pages.size)

        val accumulated = accumulateListingPages(pages)
        assertTrue(
            "the second page carries no token, so the folder is finished and this is a whole listing",
            accumulated is AccumulatedListing.Complete,
        )
        val complete = accumulated as AccumulatedListing.Complete
        assertEquals(2, complete.pagesRead)
        assertEquals(4, complete.byName.size)
        assertEquals("IMG7", complete.byName[ReceiptMediaEntity.fileNameFor(7L)])
        assertEquals(
            "the second page's files must be in the index — a truncated index is what let one " +
                "handset's backup be overwritten by another's",
            "IMG8",
            complete.byName[ReceiptMediaEntity.fileNameFor(8L)],
        )
    }

    @Test
    fun aServerThatAlwaysHasAnotherPageStopsTheLoopAtTheCapAndAnswersIncomplete() {
        val cap = 3
        val source = FakePageSource(
            List(200) { index ->
                {
                    body(
                        listOf(Triple("ID$index", ReceiptMediaEntity.fileNameFor(index.toLong()), null)),
                        nextPageToken = "page-${index + 2}",
                    )
                }
            },
        )

        val pages = readListingPages(pageCap = cap) { token -> source.fetch(token) }

        assertEquals(
            "the cap is what ends this run; a loop that ignored it would keep asking until the test " +
                "source ran out, and on a real account it would never end at all",
            cap,
            source.calls,
        )
        assertEquals(cap, pages.size)

        val accumulated = accumulateListingPages(pages)
        assertTrue(
            "the pages were read while Drive still held a token for another one, so this is not the " +
                "whole folder and must not be handed over as if it were",
            accumulated is AccumulatedListing.Incomplete,
        )
        val incomplete = accumulated as AccumulatedListing.Incomplete
        assertEquals(cap, incomplete.pagesRead)
        assertEquals(cap, incomplete.byName.size)
    }

    @Test
    fun aRefusalOnTheSecondPageReachesTheCallerWithItsReasonAndNoPartialIndex() {
        val reason = DriveBackupProtocol.listRefusedFa(503)
        val source = FakePageSource(
            listOf(
                {
                    body(
                        listOf(
                            Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                            Triple("KEY", CLOUD_KEY_FILE_NAME, null),
                        ),
                        nextPageToken = "page-2",
                    )
                },
                { ListingPage.Refused(reason, 503) },
            ),
        )

        val pages = readListingPages { token -> source.fetch(token) }

        assertEquals("the run stops on the refusal instead of asking a third time", 2, source.calls)
        assertEquals("the refused page is kept, so the fold is what can throw it away", 2, pages.size)

        val accumulated = accumulateListingPages(pages)
        assertTrue(
            "a good first page followed by a refusal is a refusal: the pages already read cannot be " +
                "known to be the whole folder, and a restore would replace rows from half a folder",
            accumulated is AccumulatedListing.Refused,
        )
        val refused = accumulated as AccumulatedListing.Refused
        assertEquals("the code Drive gave is carried through", 503, refused.httpCode)
        assertEquals("the reason Drive gave is carried through word for word", reason, refused.reasonFa)
        assertFalse(
            "nothing read before the refusal is handed on in any form; the refusal case carries no " +
                "index field at all, and a test that only checked the type would not prove that",
            AccumulatedListing.Refused::class.java.declaredFields.any { it.type == Map::class.java },
        )
    }

    /** The control: the common case is one page, and it must still cost exactly one request. */
    @Test
    fun aFinishedFirstPageCostsExactlyOneFetchAndIsNeverReAsked() {
        val source = FakePageSource(
            listOf(
                {
                    body(
                        listOf(
                            Triple("DOC", DriveBackupProtocol.BACKUP_FILE_NAME, null),
                            Triple("IMG7", ReceiptMediaEntity.fileNameFor(7L), null),
                        ),
                    )
                },
            ),
        )

        val pages = readListingPages { token -> source.fetch(token) }

        assertEquals(
            "an ordinary one-page folder is asked once and never re-asked — no retry, no second " +
                "request for a page that already said it was the last one",
            1,
            source.calls,
        )
        assertEquals(1, pages.size)

        val accumulated = accumulateListingPages(pages)
        assertTrue("one page and no token is the ordinary folder, not a truncated one",
            accumulated is AccumulatedListing.Complete)
        assertEquals(1, (accumulated as AccumulatedListing.Complete).pagesRead)
    }

    // ---- the refusal a listing that is not whole must produce ---------------------------------

    /**
     * The consequence the paging change exists for: a listing that stopped early is refused, and the
     * sentence it refuses with is the one the user is shown. Without this the fold and loop tests are
     * all green while nothing proves the *caller* ever turns a half listing into a refusal.
     */
    @Test
    fun anIncompleteListingRefusesWithTheIncompleteSentenceRatherThanPassingAsWhole() {
        val outcome = listingRefusalOf(Listing.Incomplete(byName = emptyMap(), pagesRead = LIST_PAGE_CAP))

        assertNotNull("half a folder must be refused, not accepted as if it were whole", outcome)
        val failed = outcome as SyncOutcome.Failed
        assertEquals(
            "the sentence the settings screen shows is exactly the one this refusal must carry",
            DriveBackupProtocol.listingIncompleteFa(),
            failed.reasonFa,
        )
    }

    @Test
    fun anAuthorizationRefusalIsMarkedAsATokenRejection() {
        val unauthorized = listingRefusalOf(Listing.Refused("no", 401)) as SyncOutcome.Failed
        val forbidden = listingRefusalOf(Listing.Refused("no", 403)) as SyncOutcome.Failed

        assertTrue("401 is Google saying the bearer token itself was refused", unauthorized.tokenRejected)
        assertTrue("403 on this endpoint is the same authorization answer", forbidden.tokenRejected)
    }

    @Test
    fun anOrdinaryRefusalIsNotMarkedAsATokenRejection() {
        val failed = listingRefusalOf(Listing.Refused("listing unavailable", 503)) as SyncOutcome.Failed

        assertEquals("the reason Drive gave is carried through word for word",
            "listing unavailable", failed.reasonFa)
        assertFalse(
            "a 503 is the account being unavailable, not the token being rejected, so no " +
                "re-authorisation may be offered for it",
            failed.tokenRejected,
        )
    }

    /** The control: without this a function that refused every listing would pass every case above. */
    @Test
    fun aWholeListingYieldsNoRefusal() {
        assertNull(
            "a folder read to its end is the one case with nothing to refuse",
            listingRefusalOf(Listing.Ok(emptyMap())),
        )
    }

    // ---- the id Drive returns ----------------------------------------------------------------

    @Test
    fun aStoredFileIsOnlyNamedWhenTheResponseSaysSo() {
        assertEquals("NEW-1", DriveBackupProtocol.storedFileId("""{"id":"NEW-1","name":"receipt_7.jpg"}"""))
        assertNull("a 2xx that named no file is not a confirmed write",
            DriveBackupProtocol.storedFileId("{}"))
        assertNull(DriveBackupProtocol.storedFileId("""{"id":"","name":"x"}"""))
        assertNull(DriveBackupProtocol.storedFileId("""{"id":null}"""))
        assertNull(DriveBackupProtocol.storedFileId(null))
        assertNull(DriveBackupProtocol.storedFileId("not json"))
    }

    // ---- the manifest document ----------------------------------------------------------------

    private fun row(id: Long) = HistoryItemEntity(
        id = id,
        rawAmount = "125000",
        rialAmount = 125_000L,
        tomanAmount = 12_500L,
        tomanWords = "twelve thousand five hundred toman",
        timestamp = 1_700_000_000_000L + id,
        type = HistoryItemEntity.TYPE_SCAN,
        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
        notes = null,
    )

    @Test
    fun theManifestTravelsWithTheRowsAndKeepsItsRemoteIds() {
        val payload = BackupPayload(
            exportedAtEpochMs = 1_700_000_000_000L,
            history = listOf(row(7L), row(8L)),
            chat = listOf(
                ChatMessageEntity(
                    id = 2L,
                    role = ChatMessageEntity.ROLE_USER,
                    messageText = "how much is 125000 rial in toman",
                    timestamp = 1_700_000_000_001L,
                    referencedAmount = 125_000L,
                ),
            ),
            media = listOf(
                ReceiptMediaEntity(
                    historyId = 7L,
                    fileName = ReceiptMediaEntity.fileNameFor(7L),
                    bytes = 90_000L,
                    width = 1_200,
                    height = 900,
                    createdAt = 1_700_000_000_000L,
                    remoteId = "IMG",
                    uploadedAt = 1_700_000_000_500L,
                ),
            ),
        )

        val restored = gson.fromJson(gson.toJson(payload), BackupPayload::class.java)

        assertEquals(BackupPayload.CURRENT_SCHEMA, restored.schemaVersion)
        assertEquals(payload.history, restored.history)
        assertEquals(1, restored.media.size)
        assertEquals("IMG", restored.media.single().remoteId)
        assertEquals(90_000L, restored.media.single().bytes)
    }

    /** A copy written before pictures existed must still open, or an upgrade would lock the user out. */
    @Test
    fun aSchemaOneDocumentStillParsesWithAnEmptyManifest() {
        val legacy = """{"schemaVersion":1,"exportedAtEpochMs":1700000000000,"history":[{""" +
            """"rawAmount":"125000","rialAmount":125000,"tomanAmount":12500,""" +
            """"tomanWords":"x","timestamp":1700000000000,"type":"SCAN"}],"chat":[]}"""

        val payload = gson.fromJson(legacy, BackupPayload::class.java)

        assertEquals(1, payload.schemaVersion)
        assertEquals(1, payload.history.size)
        assertEquals(125_000L, payload.history.single().rialAmount)
        assertTrue(payload.chat.isEmpty())
        assertTrue(payload.media.isEmpty())
    }

    @Test
    fun theKeyDocumentNameIsTheOneTheEngineWritesAndReads() {
        assertEquals("rialkhan_key.rkk", CLOUD_KEY_FILE_NAME)
        assertFalse("the key must not share a name with the backup document",
            CLOUD_KEY_FILE_NAME == DriveBackupProtocol.BACKUP_FILE_NAME)
    }
}
