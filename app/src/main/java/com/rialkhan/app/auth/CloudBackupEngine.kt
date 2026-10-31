package com.rialkhan.app.auth

import android.content.Context
import androidx.room.withTransaction
import com.google.gson.Gson
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import com.rialkhan.app.data.media.ReceiptMediaStore
import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.io.File
import java.io.IOException
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * The v2 cloud route: one document, one key, and one file per receipt picture, all inside the
 * caller's own `appDataFolder`.
 *
 * It reads and writes through [DriveBackupProtocol] — the same `multipart/related` + `PATCH` shapes
 * the older route proved — and through [DriveTokenSource], so it does not care whether the bearer
 * token came from Firebase or from a test stub.
 *
 * What it deliberately does not do is call a partial sync a sync. A receipt whose picture the account
 * refused to store is counted and reported, because a backup that silently lacks half the user's
 * paper is worse than no backup at all: it is a backup nobody can trust.
 */
class CloudBackupEngine(
    context: Context,
    private val database: AppDatabase,
    private val networkManager: AppNetworkManager,
    private val tokenSource: DriveTokenSource,
    private val mediaStore: ReceiptMediaStore,
    private val gson: Gson = Gson(),
) {

    private val appContext = context.applicationContext
    private val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }

    /**
     * Pushes the amounts, the chat and every picture this app holds. A second press replaces; it never
     * doubles.
     *
     * B-53 — [refuseIfCloudNewerThanEpochMs] is the one thing the automatic lane asks that a press
     * does not: the instant this device last wrote its own copy. Drive's answer for the document's
     * `modifiedTime` is read off the listing this function already makes — no extra round trip — and
     * if it lands later than that bound, a second handset signed into the same account has written
     * since, and silently replacing its backup is not a thing the manual button ever did either.
     * Zero, the default, means "no bound": every press the user made himself keeps the behaviour it
     * had.
     */
    suspend fun push(refuseIfCloudNewerThanEpochMs: Long = 0L): SyncOutcome = withContext(Dispatchers.IO) {
        val token = tokenSource.accessToken(DriveBackupProtocol.APP_DATA_SCOPE)
        if (token.isNullOrBlank()) return@withContext DriveBackupProtocol.noTokenOutcome()

        val listing = listFiles(token)
        // The one refusal, built once: a null here is the whole folder, anything else is the answer.
        // A listing that stopped early cannot answer the question this push opened with — the backup
        // document may be on a page that was never read, so its `modifiedTime` is missing and "is the
        // cloud copy newer than mine" silently answers no. Pushing from that is how a second handset's
        // backup gets replaced, which is the one thing this lane exists to stop.
        val refusal = listingRefusalOf(listing)
        if (refusal != null) return@withContext refusal
        // The cast is safe because listingRefusalOf answers null only for a whole listing, and
        // aWholeListingYieldsNoRefusal pins that half; a fourth Listing case added later would
        // have to be handled there before this line can throw.
        val ok = listing as Listing.Ok
        if (cloudCopyIsNewerThanMyLastPush(ok.documentModifiedAtEpochMs, refuseIfCloudNewerThanEpochMs)) {
            return@withContext SyncOutcome.Skipped(CLOUD_COPY_IS_NEWER_FA)
        }
        val index = ok.byName

        val key = when (val keyOutcome = obtainKey(token, index)) {
            is KeyOutcome.Held -> keyOutcome.key
            KeyOutcome.Missing -> return@withContext SyncOutcome.Failed(NO_KEY_YET_FA)
            is KeyOutcome.Failed -> return@withContext SyncOutcome.Failed(keyOutcome.reasonFa)
        }

        val payload = readPayload()
        val document = runCatching {
            BackupEnvelopeCodec.seal(key, gson.toJson(payload).toByteArray(Charsets.UTF_8))
        }.getOrElse {
            return@withContext SyncOutcome.Failed("پوششِ پشتیبان بسته نشد: ${it.localizedMessage}")
        }

        val documentName = DriveBackupProtocol.BACKUP_FILE_NAME
        when (
            val stored = upsert(
                token = token,
                name = documentName,
                body = document,
                existingId = index[documentName],
                gson = gson,
            )
        ) {
            is Stored.Ok -> Unit
            is Stored.Refused -> return@withContext SyncOutcome.Failed(
                stored.reasonFa,
                stored.httpCode == 401 || stored.httpCode == 403,
            )
        }

        var sent = 0
        var failed = 0
        payload.media.forEach { media ->
            val jpeg = mediaStore.readBytes(media.historyId)
            if (jpeg == null) {
                // The manifest lists a picture this device no longer has — evicted by the storage
                // budget, or lost. The entry still travels so the account's manifest stays complete.
                failed += 1
                return@forEach
            }
            val name = ReceiptMediaEntity.fileNameFor(media.historyId)
            val sealedPicture = runCatching { BackupEnvelopeCodec.seal(key, jpeg) }.getOrNull()
            val outcome = if (sealedPicture == null) {
                Stored.Refused(PICTURE_SEAL_FAILED_FA)
            } else {
                upsert(
                    token = token,
                    name = name,
                    body = sealedPicture,
                    existingId = index[name] ?: media.remoteId,
                    gson = gson,
                )
            }
            when (outcome) {
                is Stored.Ok -> {
                    sent += 1
                    // Remembering the id is what lets the next press PATCH this file instead of POSTing
                    // a second copy of the same receipt into the account.
                    mediaStore.recordRemoteId(media.historyId, outcome.fileId)
                }

                is Stored.Refused -> failed += 1
            }
        }

        SyncOutcome.CloudPushed(
            fileName = documentName,
            bytes = document.size.toLong(),
            historyCount = payload.history.size,
            imagesSent = sent,
            imagesFailed = failed,
            documentFingerprint = backupFingerprintOf(payload.history, payload.chat, payload.media),
        )
    }

    /**
     * Pulls the account's copy and replaces the local tables with it.
     *
     * A copy of what was here is written *before* anything is dropped, so a wrong press is a
     * recoverable mistake rather than the end of today's receipts. The caller owns the confirmation
     * dialog: this function runs only once the user has said yes.
     */
    suspend fun restore(): SyncOutcome = withContext(Dispatchers.IO) {
        val token = tokenSource.accessToken(DriveBackupProtocol.APP_DATA_SCOPE)
        if (token.isNullOrBlank()) return@withContext DriveBackupProtocol.noTokenOutcome()

        val listing = listFiles(token)
        // Half a folder is not something to restore from: a receipt picture whose id sits on an unread
        // page counts as missing and is reported as lost, while the rows are replaced anyway. This is
        // the very refusal the push lane builds, so the two lanes cannot drift apart.
        val refusal = listingRefusalOf(listing)
        if (refusal != null) return@withContext refusal
        // The cast is safe because listingRefusalOf answers null only for a whole listing, and
        // aWholeListingYieldsNoRefusal pins that half; a fourth Listing case added later would
        // have to be handled there before this line can throw.
        val index = (listing as Listing.Ok).byName

        val documentId = index[DriveBackupProtocol.BACKUP_FILE_NAME]
            ?: return@withContext SyncOutcome.Skipped(NO_BACKUP_IN_ACCOUNT_FA)

        val key = when (val keyOutcome = obtainKey(token, index)) {
            is KeyOutcome.Held -> keyOutcome.key
            KeyOutcome.Missing -> return@withContext SyncOutcome.Failed(NO_KEY_YET_FA)
            is KeyOutcome.Failed -> return@withContext SyncOutcome.Failed(keyOutcome.reasonFa)
        }

        val documentBytes = when (val fetched = fetch(token, documentId)) {
            is Fetched.Ok -> fetched.bytes
            is Fetched.Refused -> return@withContext SyncOutcome.Failed(
                fetched.reasonFa,
                fetched.httpCode == 401 || fetched.httpCode == 403,
            )
        }
        val payload = try {
            readCloudPayload(key, documentBytes)
        } catch (error: BackupSealMismatchException) {
            return@withContext SyncOutcome.Failed(CLOUD_KEY_MISMATCH_FA)
        } catch (error: Exception) {
            return@withContext SyncOutcome.Failed("فایل پشتیبان این حساب خوانده نشد: ${error.localizedMessage}")
        }
        if (payload.schemaVersion > BackupPayload.CURRENT_SCHEMA) {
            return@withContext SyncOutcome.Skipped(
                "این فایل برای نسخهٔ جدیدتری از برنامه ساخته شده است (اسکیم ${payload.schemaVersion}).",
            )
        }

        val snapshot = snapshotLocalFile()
            ?: return@withContext SyncOutcome.Failed(SNAPSHOT_FAILED_FA)

        val downloaded = ArrayList<Triple<ReceiptMediaEntity, ByteArray, String>>()
        var missing = 0
        payload.media.forEach { media ->
            val name = ReceiptMediaEntity.fileNameFor(media.historyId)
            val fileId = index[name]
            if (fileId == null) {
                missing += 1
                return@forEach
            }
            val bytes = when (val fetched = fetch(token, fileId)) {
                is Fetched.Ok -> fetched.bytes
                is Fetched.Refused -> {
                    missing += 1
                    return@forEach
                }
            }
            val jpeg = runCatching { BackupEnvelopeCodec.open(key, bytes) }.getOrNull()
            // The manifest says how large this picture is. A file that opens to a different number of
            // bytes is not that picture, and filing it under this row would be a lie about a receipt.
            if (jpeg == null || jpeg.size.toLong() != media.bytes) {
                missing += 1
            } else {
                downloaded += Triple(media, jpeg, fileId)
            }
        }

        if (missing > 0) {
            return@withContext SyncOutcome.Failed(
                "بازیابی انجام نشد: ${PersianNumberUtil.toPersianDisplay(missing.toString())} عکس در پشتیبان نیست؛ چیزی روی این گوشی تغییر نکرد."
            )
        }

        // The commit of this transaction is the point of no return: until it closes the tables still
        // hold what this device had, and once it closes the rows are the incoming ones, so a throw
        // from either side of that line is a different promise to the user.
        try {
            database.withTransaction {
                database.historyDao().clearAll()
                database.chatDao().clearAll()
                database.receiptMediaDao().clearAll()
                database.historyDao().insertAll(payload.history)
                database.chatDao().insertAll(payload.chat)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return@withContext SyncOutcome.Failed("$RESTORE_FAILED_DATA_KEPT_FA: ${error.localizedMessage}")
        }

        return@withContext try {
            // A restore may add a picture, never delete one it did not bring back: a file whose own
            // row is gone is left on disk for the housekeeping path instead of being destroyed here.
            var images = 0
            downloaded.forEach { (media, jpeg, driveId) ->
                if (mediaStore.attach(media.historyId, jpeg, media.width, media.height) != null) {
                    // The id comes from this listing, not from the manifest: the sealed document is
                    // built before a single picture is uploaded, so a picture that was new at push
                    // time carries no id in it. Measured on the SM-A155F — after a restore the row
                    // claimed the picture had never been sent, while Drive held it all along.
                    mediaStore.recordRemoteId(media.historyId, driveId)
                    images += 1
                } else {
                    // A picture this device would not store is a *missing* picture, not a picture
                    // that was restored: `attach` answers null when the bytes never reached the disk
                    // or when the row was refused, and the table it belonged to was already cleared
                    // above. Counting it here is what keeps the failure tone and the missing line
                    // on the settings screen true instead of printing a success over a lost picture.
                    missing += 1
                }
            }
            SyncOutcome.CloudRestored(
                historyCount = payload.history.size,
                chatCount = payload.chat.size,
                imagesRestored = images,
                imagesMissing = missing,
                snapshotPath = snapshot.absolutePath,
                // B-53 — the baseline of a restore is what this device holds *now*, not what the
                // document said. The manifest rows are rebuilt here by `attach`, under a fresh
                // `createdAt` and with the Drive id recorded, so fingerprinting the cloud's own list
                // would disagree with the table the next tick reads and push the copy it just
                // received straight back into the same account.
                documentFingerprint = backupFingerprintOf(
                    history = payload.history,
                    chat = payload.chat,
                    media = database.receiptMediaDao().getAll().first(),
                ),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            SyncOutcome.Failed("$RESTORE_FAILED_DATA_REPLACED_FA: ${error.localizedMessage}")
        }
    }

    // ---- the wire ---------------------------------------------------------

    /**
     * Reads the whole space, one page at a time, until Drive stops handing out a next-page token.
     *
     * The loop is bounded by [LIST_PAGE_CAP] on purpose — see the note on that constant. When the cap
     * is what stopped it, the caller is handed [Listing.Incomplete] and not [Listing.Ok], because a
     * listing that stopped early is the one case where a map looks exactly like a whole folder while
     * not being one, and acting on that is how a second handset's backup gets overwritten.
     *
     * Nothing is decided here: the pages are read, then [accumulateListingPages] turns them into the
     * index, so the part that can be wrong in a hundred ways is a plain function over strings.
     */
    private fun listFiles(token: String): Listing {
        // Thin caller: the run of pages is decided by [readListingPages], and the index by
        // [accumulateListingPages]. Nothing here touches a socket, which is why the tests can
        // exercise the loop itself and not only the fold.
        val pages = readListingPages { pageToken -> readListingPage(token, pageToken) }
        return when (val accumulated = accumulateListingPages(pages)) {
            is AccumulatedListing.Complete ->
                Listing.Ok(accumulated.byName, accumulated.documentModifiedAtEpochMs)

            is AccumulatedListing.Incomplete -> Listing.Incomplete(
                byName = accumulated.byName,
                documentModifiedAtEpochMs = accumulated.documentModifiedAtEpochMs,
                pagesRead = accumulated.pagesRead,
            )

            is AccumulatedListing.Refused -> Listing.Refused(accumulated.reasonFa, accumulated.httpCode)
        }
    }

    /**
     * Exactly one request, for exactly one page: the token it was given, or none for the first page.
     *
     * A failure here is a page, not a listing — [listFiles] decides what a failure in the middle of
     * several pages means, and it must not be this function quietly answering with half an index.
     */
    private fun readListingPage(token: String, pageToken: String?): ListingPage {
        val request = Request.Builder()
            .url(DriveBackupProtocol.listAllUrl(pageToken))
            .header("Authorization", "Bearer $token")
            .build()
        return try {
            networkManager.getClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    ListingPage.Refused(DriveBackupProtocol.listRefusedFa(response.code), response.code)
                } else {
                    // The body is kept whole: the id index, the document's `modifiedTime` that B-53
                    // asks before it overwrites anything, and the next-page token all live in it.
                    ListingPage.Body(response.body?.string())
                }
            }
        } catch (error: IOException) {
            return ListingPage.Refused("ارتباط با Drive برقرار نشد: ${error.localizedMessage}")
        }
    }

    private sealed class Stored {
        data class Ok(val fileId: String) : Stored()
        data class Refused(val reasonFa: String, val httpCode: Int = 0) : Stored()
    }

    /** Create when the space holds no file of this name, patch the id it does hold — never a duplicate. */
    private fun upsert(
        token: String,
        name: String,
        body: ByteArray,
        existingId: String?,
        gson: Gson,
    ): Stored {
        val plan = DriveBackupProtocol.uploadPlan(existingId)
        val metadataJson = DriveBackupProtocol.metadataJson(name, gson, plan.createsNewFile)
        val request = Request.Builder()
            .url(plan.url)
            .header("Authorization", "Bearer $token")
            .method(plan.method, DriveBackupProtocol.relatedMultipartBody(metadataJson, body))
            .build()
        return try {
            networkManager.getClient().newCall(request).execute().use { response ->
                val bodyText = runCatching { response.body?.string() }.getOrNull()
                val fileId = if (response.isSuccessful) {
                    DriveBackupProtocol.storedFileId(bodyText)
                } else {
                    null
                }
                if (fileId.isNullOrBlank()) {
                    Stored.Refused(
                        DriveBackupProtocol.uploadRefusedFa(
                            response.code,
                            DriveBackupProtocol.googleErrorReason(bodyText),
                        ),
                        response.code,
                    )
                } else {
                    Stored.Ok(fileId)
                }
            }
        } catch (error: IOException) {
            Stored.Refused("ارسال «$name» انجام نشد: ${error.localizedMessage}")
        }
    }

    private sealed class Fetched {
        data class Ok(val bytes: ByteArray) : Fetched()
        data class Refused(val reasonFa: String, val httpCode: Int = 0) : Fetched()
    }

    private fun fetch(token: String, fileId: String): Fetched {
        val request = Request.Builder()
            .url(DriveBackupProtocol.downloadUrl(fileId))
            .header("Authorization", "Bearer $token")
            .build()
        return try {
            networkManager.getClient().newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Fetched.Refused(DriveBackupProtocol.contentRefusedFa(response.code), response.code)
                } else {
                    Fetched.Ok(response.body?.bytes() ?: ByteArray(0))
                }
            }
        } catch (error: IOException) {
            Fetched.Refused("دریافت فایل انجام نشد: ${error.localizedMessage}")
        }
    }

    // ---- the account's own key -------------------------------------------

    private sealed class KeyOutcome {
        /** No key document in this account, so nothing this app sealed can be opened here. */
        object Missing : KeyOutcome()

        data class Held(val key: SecretKey) : KeyOutcome()
        data class Failed(val reasonFa: String) : KeyOutcome()
    }

    /**
     * Reads the account's data key, minting and storing it on the first ever backup.
     *
     * The rule that shapes this function: a key document that exists but cannot be parsed is
     * [KeyOutcome.Failed], never a licence to mint a new one — replacing it would leave every backup
     * already in the account permanently unopenable. [DriveKeyRing] is what enforces that distinction.
     */
    private suspend fun obtainKey(token: String, index: Map<String, String>): KeyOutcome {
        val existingId = index[CLOUD_KEY_FILE_NAME]
        val body = if (existingId == null) {
            null
        } else {
            when (val fetched = fetch(token, existingId)) {
                is Fetched.Ok -> fetched.bytes
                is Fetched.Refused -> return KeyOutcome.Failed(fetched.reasonFa)
            }
        }
        return when (val decision = DriveKeyRing.classify(body)) {
            is KeyResult.NeedsCreate -> {
                val fresh = DriveKeyRing.createFresh()
                val stored = upsert(
                    token = token,
                    name = CLOUD_KEY_FILE_NAME,
                    body = CloudKeyCodec.encode(CloudDataKey.toBase64String(fresh.key)),
                    existingId = null,
                    gson = gson,
                )
                when (stored) {
                    // Nothing reached Drive, so the fresh key is dropped rather than kept in memory:
                    // a key with no document behind it unlocks nothing and would be re-minted anyway.
                    is Stored.Ok -> KeyOutcome.Held(fresh.key)
                    is Stored.Refused -> KeyOutcome.Failed(stored.reasonFa)
                }
            }

            is KeyResult.Ready -> KeyOutcome.Held(decision.key)
            is KeyResult.Corrupt -> KeyOutcome.Failed(decision.reasonFa)
        }
    }

    // ---- payload ----------------------------------------------------------

    private suspend fun readPayload(): BackupPayload = BackupPayload(
        history = database.historyDao().getAllHistory().first(),
        chat = database.chatDao().getAllMessages().first(),
        media = database.receiptMediaDao().getAll().first(),
    )

    private fun readCloudPayload(key: SecretKey, envelope: ByteArray): BackupPayload {
        val plain = try {
            BackupEnvelopeCodec.open(key, envelope)
        } catch (error: Exception) {
            throw BackupSealMismatchException(error)
        }
        val text = String(plain, Charsets.UTF_8)
        if (text.isBlank()) throw IOException("فایل پشتیبان خالی است.")
        return gson.fromJson(text, BackupPayload::class.java)
            ?: throw IOException("ساختار فایل پشتیبان قابل خواندن نیست.")
    }

    /**
     * The data exactly as it stands now, sealed with this *device's* key — the cloud key stays off it.
     *
     * The write is the whole job here; the reap beside it is housekeeping and cannot refuse the
     * restore on its behalf.
     */
    private suspend fun snapshotLocalFile(): File? {
        val json = runCatching { gson.toJson(readPayload()) }.getOrNull() ?: return null
        val key = runCatching { BackupDeviceKey.obtain() }.getOrNull() ?: return null
        val envelope = runCatching {
            BackupEnvelopeCodec.seal(key, json.toByteArray(Charsets.UTF_8))
        }.getOrNull() ?: return null
        val target = File(backupDir, "$SNAPSHOT_PREFIX${System.currentTimeMillis()}$SNAPSHOT_SUFFIX")
        val written = runCatching { target.writeBytes(envelope); target }
            .getOrElse {
                target.delete()
                null
            } ?: return null
        pruneOlderSnapshots(justWritten = target.name)
        return written
    }

    /**
     * Reaps every snapshot except the newest [SNAPSHOT_KEEP] and the copy this restore is about to
     * name in its outcome.
     *
     * The leftovers [pruneStaleSnapshots] reports are dropped rather than surfaced: a snapshot that
     * will not go costs a few kilobytes of the user's own storage, while an error raised from here
     * would cost them the restore they already confirmed. This lane has no logger to hand the count
     * to, so the rule is pinned by a plain JVM test over the two pure functions below.
     */
    private fun pruneOlderSnapshots(justWritten: String) {
        pruneStaleSnapshots(
            listNames = { backupDir.listFiles()?.map { file: File -> file.name } ?: emptyList() },
            deleteName = { name -> File(backupDir, name).delete() },
            keepName = justWritten,
        )
    }

    private companion object {
        const val NO_KEY_YET_FA =
            "این حساب هنوز کلیدِ پشتیبان ندارد؛ کلید با نخستین «ارسال به Drive» در همان درایو ساخته " +
                "می‌شود و تا آن زمان هیچ فایلی باز نمی‌شود."

        const val NO_BACKUP_IN_ACCOUNT_FA =
            "در این حساب Drive فایلی به نام «rialkhan_backup.rkb» نیست؛ اول «ارسال به Drive» را بزنید."

        const val PICTURE_SEAL_FAILED_FA = "تصویر فیش رمزنگاری نشد؛ این فایل فرستاده نشد."

        const val CLOUD_KEY_MISMATCH_FA =
            "این پشتیبان با کلیدِ حسابِ دیگری بسته شده است و با کلیدِ این حساب باز نمی‌شود."

        const val SNAPSHOT_FAILED_FA =
            "از داده‌های فعلی نسخهٔ احتیاطی ساخته نشد؛ بازیابی پیش از نوشتن به این کپی نیاز دارد، " +
                "پس هیچ چیزی عوض نشد."

        const val CLOUD_COPY_IS_NEWER_FA =
            "نسخهٔ این حساب در Drive از آخرین بکاپِ این گوشی تازه‌تر است؛ برای نگه‌داشتنِ فایلِ " +
                "گوشیِ دیگر، هیچ چیزی فرستاده نشد."

        const val RESTORE_FAILED_DATA_KEPT_FA =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u0646\u0627\u0645\u0648\u0641\u0642\u0020\u0628\u0648\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062d\u0641\u0638\u0020\u0634\u062f\u0646\u062f"

        const val RESTORE_FAILED_DATA_REPLACED_FA =
            "\u0628\u0627\u0632\u06cc\u0627\u0628\u06cc\u0020\u06a9\u0627\u0645\u0644\u0020\u0646\u0634\u062f\u0020\u0648\u0020\u062f\u0627\u062f\u0647\u200c\u0647\u0627\u06cc\u0020\u0641\u0639\u0644\u06cc\u0020\u062c\u0627\u06cc\u06af\u0632\u06cc\u0646\u0020\u0634\u062f\u0647\u200c\u0627\u0646\u062f"
    }
}

/**
 * B-53 — the "another handset got there first" rule, with no Android, no socket and no clock in it.
 *
 * [cloudModifiedAtEpochMs] is Drive's own `modifiedTime` for the backup document, read off the
 * listing the push already makes; [myLastPushAtEpochMs] is the instant this device last completed a
 * write of its own, as kept in the preferences. Anything later than that plus [CLOCK_SKEW_MARGIN_MS]
 * cannot have been this handset, because a phone cannot write a file before it finished writing it.
 *
 * The margin is not politeness. One handset's clock is its own: NITZ corrections and a manual edit
 * can put it a minute off Drive's, and a rule that fired on one millisecond of difference would
 * report "the cloud is newer" for the device's own last upload and stop backing up forever, in
 * silence.
 *
 * A null cloud stamp and a non-positive bound both answer `false` — push. That is deliberate: with
 * nothing to compare against, the automatic lane must behave exactly like the press it stands in for,
 * and a manual «ارسال به Drive» has always overwritten the account's copy. Refusing every push whose
 * listing Drive formatted unexpectedly would be the automatic route doing something the manual one
 * never does, only in the direction of not backing anything up.
 */
internal fun cloudCopyIsNewerThanMyLastPush(cloudModifiedAtEpochMs: Long?, myLastPushAtEpochMs: Long): Boolean {
    if (cloudModifiedAtEpochMs == null || myLastPushAtEpochMs <= 0L) return false
    return cloudModifiedAtEpochMs > myLastPushAtEpochMs + CLOCK_SKEW_MARGIN_MS
}

/**
 * The one refusal both cloud lanes owe a listing that is not whole: null when the folder was read to
 * its end, otherwise the [SyncOutcome.Failed] the push and the restore must both produce.
 *
 * Spelled once because the two lanes used to write this refusal out by hand, twice, and a case only
 * one of them remembered is a lane that acts on half a folder while the other refuses. A listing that
 * stopped early cannot answer what either lane opened with: the backup document may sit on a page that
 * was never read, so its `modifiedTime` is missing and the id index is half a folder — and acting on
 * that is how a second handset's backup gets replaced, which is the one thing this refusal stops.
 *
 * [SyncOutcome.Failed.tokenRejected] is true only for 401 and 403 — Google's answer that the bearer
 * token itself, not the request, was refused — because the settings screen offers a re-authorisation
 * only for those.
 */
internal fun listingRefusalOf(listing: Listing): SyncOutcome? = when (listing) {
    is Listing.Ok -> null
    is Listing.Incomplete -> SyncOutcome.Failed(DriveBackupProtocol.listingIncompleteFa())
    is Listing.Refused -> SyncOutcome.Failed(
        listing.reasonFa,
        listing.httpCode == 401 || listing.httpCode == 403,
    )
}

/** How far a handset clock is allowed to disagree with Drive's timestamp before it stops being trustable. */
internal const val CLOCK_SKEW_MARGIN_MS = 120_000L

/**
 * How many pages of [DriveBackupProtocol.LIST_PAGE_SIZE] files this app will read before it stops
 * asking for a whole-space listing.
 *
 * WHY THERE IS A CAP: the loop follows a token the *server* hands out, so an endpoint that keeps
 * answering "there is more" would keep this device asking questions forever — on a background tick,
 * on the user's own data. A loop that cannot end is worse than a truncated list, because the truncated
 * list at least gets reported as truncated ([AccumulatedListing.Incomplete]) while the endless one
 * looks like work and never finishes.
 *
 * 25 pages is 25,000 files in the hidden app-data space of one account — far past any honest folder,
 * several handsets' worth of receipts many times over. The number is a stop for a broken or hostile
 * endpoint, not a budget, and it is in ASCII digits because that is how this register counts.
 */
internal const val LIST_PAGE_CAP = 25

/** One page as it came off the wire: a body, or a refusal that ends the listing where it stands. */
internal sealed class ListingPage {
    data class Body(val body: String?) : ListingPage()
    data class Refused(val reasonFa: String, val httpCode: Int = 0) : ListingPage()
}

/**
 * What a whole-space listing produced, and — when it did not finish — what it left unsaid.
 *
 * [Incomplete] is a case of its own rather than a flag on [Ok] on purpose: a truncated listing and a
 * whole one are the same map, and nothing in the map itself says which was read. Callers that `when`
 * exhaustively over this type are therefore forced to decide what to do about a listing that stopped
 * early, instead of inheriting the whole-looking one by accident.
 */
internal sealed class Listing {
    data class Ok(
        val byName: Map<String, String>,
        val documentModifiedAtEpochMs: Long? = null,
    ) : Listing()

    /**
     * Pages were read until [pagesRead] and Drive still offered another.
     *
     * The index is kept because it is true of what was read, but it must never be used as if it
     * were the whole folder — see [LIST_PAGE_CAP].
     */
    data class Incomplete(
        val byName: Map<String, String>,
        val documentModifiedAtEpochMs: Long? = null,
        val pagesRead: Int = 0,
    ) : Listing()

    data class Refused(val reasonFa: String, val httpCode: Int = 0) : Listing()
}

/**
 * The three answers a run of pages can produce.
 *
 * [Refused] carries no index on purpose. A page that refused in the middle has already invalidated
 * every page before it, and handing those pages' files back would be half a folder dressed as a whole
 * one — the exact shape of the bug this paging change exists to remove.
 */
internal sealed class AccumulatedListing {
    /** The last page carried no token: these pages are the whole space. */
    data class Complete(
        val byName: Map<String, String>,
        val documentModifiedAtEpochMs: Long?,
        val pagesRead: Int,
    ) : AccumulatedListing()

    /** The cap stopped it while Drive still held a token for another page. */
    data class Incomplete(
        val byName: Map<String, String>,
        val documentModifiedAtEpochMs: Long?,
        val pagesRead: Int,
    ) : AccumulatedListing()

    data class Refused(val reasonFa: String, val httpCode: Int = 0) : AccumulatedListing()
}

/**
 * Folds the pages of a whole-space listing into one index: strings in, one of three answers out, no
 * socket and no Android — which is why the tests drive this as well as the loop that feeds it,
 * [readListingPages].
 *
 * Three rules, each one a way a listing has lied:
 *  1. a page with **no** next-page token ends the listing, whatever the page count — so a folder that
 *     fits in one page comes out byte-identical to what it was before paging existed;
 *  2. a refusal anywhere discards the index built so far and answers
 *     [AccumulatedListing.Refused] — nothing partial is ever dressed as whole;
 *  3. still holding a token at [pageCap] pages answers [AccumulatedListing.Incomplete], never
 *     [AccumulatedListing.Complete], because "the pages I read" and "the folder" are the same thing
 *     only in case 1.
 *
 * On a name seen twice the later page wins, as it did when a single body held both files: Drive lists
 * newest first, and the newest is the one a `PATCH` must hit.
 */
internal fun accumulateListingPages(
    pages: List<ListingPage>,
    documentName: String = DriveBackupProtocol.BACKUP_FILE_NAME,
    pageCap: Int = LIST_PAGE_CAP,
): AccumulatedListing {
    // No page was even asked for, so nothing was cut short: an empty run is a whole listing of an
    // empty folder, not a truncated one.
    if (pages.isEmpty()) return AccumulatedListing.Complete(emptyMap(), null, 0)

    val byName = LinkedHashMap<String, String>()
    var documentModifiedAtEpochMs: Long? = null
    var pagesRead = 0
    for (page in pages) {
        // The same dispatch as the reader, on the same two cases: a refused page leaves here with
        // its own reason and code, a body page hands on its own body.
        val body = when (page) {
            is ListingPage.Refused -> return AccumulatedListing.Refused(page.reasonFa, page.httpCode)
            is ListingPage.Body -> page.body
        }
        byName.putAll(DriveBackupProtocol.indexFiles(body))
        // The document may sit on any page, so the stamp is the newest one seen, not the last one.
        val stamp = DriveBackupProtocol.modifiedTimeMillis(body, documentName)
        if (stamp != null) documentModifiedAtEpochMs = maxOf(documentModifiedAtEpochMs ?: stamp, stamp)
        pagesRead += 1
        if (DriveBackupProtocol.nextPageToken(body) == null) {
            return AccumulatedListing.Complete(byName, documentModifiedAtEpochMs, pagesRead)
        }
        if (pagesRead >= pageCap) {
            return AccumulatedListing.Incomplete(byName, documentModifiedAtEpochMs, pagesRead)
        }
    }
    // Every page handed back a token and the pages still ran out — unfinished in exactly the way the
    // cap is unfinished, so it is reported the same way rather than called complete.
    return AccumulatedListing.Incomplete(byName, documentModifiedAtEpochMs, pagesRead)
}

/**
 * Runs the paging loop and hands back the pages it read: a fetcher in, a list of [ListingPage] out,
 * no socket and no Android.
 *
 * This is the half of a listing that [accumulateListingPages] cannot check, which is why it used to
 * be the half with no guard at all. A fold over pages handed in by hand is only ever as good as the
 * hand that built the list — and when the token read was dropped from this loop, every fold test
 * stayed green while the app listed one page and called it the whole folder.
 *
 * The rules, unchanged from the loop this was cut out of:
 *  1. it asks for the first page with no token, then asks again with exactly the token the previous
 *     page handed out, until a page carries none;
 *  2. a refused page ends the run at once and is *kept* in the answer, so the fold — and not this
 *     function — is what decides that a refusal throws away the pages read before it;
 *  3. it never asks for more than [pageCap] pages, so an endpoint that keeps saying "there is more"
 *     cannot keep this device waiting; the cap then shows up as [AccumulatedListing.Incomplete].
 */
internal fun readListingPages(
    pageCap: Int = LIST_PAGE_CAP,
    fetchPage: (String?) -> ListingPage,
): List<ListingPage> {
    val pages = ArrayList<ListingPage>()
    var pageToken: String? = null
    while (pages.size < pageCap) {
        val page = fetchPage(pageToken)
        pages += page
        // Dispatched, not tested-and-then-read: every case answers from its own fields, so no read
        // here depends on a narrowing that the reader has to infer.
        pageToken = when (page) {
            is ListingPage.Refused -> return pages
            is ListingPage.Body -> DriveBackupProtocol.nextPageToken(page.body)
        }
        if (pageToken == null) break
    }
    return pages
}

/** A pre-restore snapshot's name: this constant, the write millisecond, then [SNAPSHOT_SUFFIX]. */
const val SNAPSHOT_PREFIX = "pre_restore_"

/** The extension a snapshot shares with the backup document, because both live in the same folder. */
const val SNAPSHOT_SUFFIX = ".rkb"

/**
 * How many of the newest snapshots a handset keeps. Each one is a whole sealed copy of the user's
 * financial history, so the count is a ceiling on duplicated history, not on file names: three
 * leaves a mistaken restore more than the single previous state to go back to.
 */
internal const val SNAPSHOT_KEEP = 3

/**
 * The names a pruning pass may delete, oldest first. No Android, no files, no clock: the keep-N rule
 * is the only place a snapshot is ever destroyed, so it lives where a plain JUnit test can reach it.
 *
 * Only a name made of [SNAPSHOT_PREFIX] + digits + [SNAPSHOT_SUFFIX] is a candidate, so the backup
 * document, a receipt picture and anything this app did not name are never returned. The newest
 * [keep] stay, ordered by the millisecond *in the name* and never by modification time — the sealed
 * bytes need this handset's Keystore key to open, so a date the name does not carry is a date
 * nothing has. A name whose millisecond cannot be read is kept: a file the app cannot date is not a
 * file it may delete. A negative [keep] asks for less than nothing and reaps nothing.
 */
internal fun snapshotsToPrune(names: List<String>, keep: Int = SNAPSHOT_KEEP): List<String> {
    if (keep < 0) return emptyList()
    val dated: List<Pair<String, Long>> = names.distinct()
        .mapNotNull { name: String -> snapshotTimestampOf(name)?.let { millis: Long -> name to millis } }
    val oldestFirst = dated.sortedBy { entry: Pair<String, Long> -> entry.second }
    // kotlin-stdlib 2.2.10 carries no `dropRight`: the newest `keep` are held back by counting from
    // the front of the name-ordered list instead.
    return oldestFirst.take(maxOf(0, oldestFirst.size - keep))
        .map { entry: Pair<String, Long> -> entry.first }
}

/**
 * The millisecond a snapshot name claims, or null for every name this pass must not act on: not a
 * snapshot at all, or a timestamp too garbled, too wide for a `Long`, or too negative to be a date.
 */
private fun snapshotTimestampOf(name: String): Long? {
    if (!name.startsWith(SNAPSHOT_PREFIX) || !name.endsWith(SNAPSHOT_SUFFIX)) return null
    val digits = name.removePrefix(SNAPSHOT_PREFIX).removeSuffix(SNAPSHOT_SUFFIX)
    return digits.toLongOrNull()?.takeIf { it >= 0L }
}

/**
 * Deletes what [snapshotsToPrune] names and returns the names that survived: a refusal from the
 * listing, a throw from either side of it, and a `delete()` that answered false are all reported and
 * none of them is raised. The snapshot is a safety net for the restore, so cleanup must never be
 * able to turn a working restore into an error.
 *
 * [keepName] names the copy the caller just wrote. A clock the user moved backwards can date it
 * older than a snapshot already on the disk, and the file the outcome hands the user has to exist.
 */
internal fun pruneStaleSnapshots(
    listNames: () -> List<String>,
    deleteName: (String) -> Boolean,
    keepName: String? = null,
    keep: Int = SNAPSHOT_KEEP,
): List<String> {
    val names = runCatching(listNames).getOrNull() ?: return emptyList()
    val leftovers = mutableListOf<String>()
    snapshotsToPrune(names, keep).forEach { name ->
        if (name == keepName) return@forEach
        val gone = runCatching { deleteName(name) }.getOrDefault(false)
        if (!gone) leftovers += name
    }
    return leftovers
}
