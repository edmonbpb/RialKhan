package com.rialkhan.app.data.media

import android.content.Context
import com.rialkhan.app.data.local.dao.ReceiptMediaDao
import com.rialkhan.app.data.local.entity.ReceiptMediaEntity
import com.rialkhan.app.domain.engine.PersianNumberUtil
import java.io.File
import kotlinx.coroutines.flow.first

/**
 * Keeps the receipt's picture beside its history row, under one total budget, and deletes file and row
 * together so neither can outlive the other.
 *
 * What "the picture" means is changed by `receipt-photo-quality-contract-2026-10-18.md`: it used to be
 * the small JPEG the vision pipeline made on the way to the model (measured at 145,187 bytes for
 * 900x1200, which a second AI read back with the amount right and the printed date wrong). It is now the capture's
 * own bytes whenever they are inside `ImageEncoder.ARCHIVE_MAX_BYTES`, and a bigger encode of the same
 * frame when they are not. This class stores whatever bytes it is handed, verbatim, so the change lands
 * in the caller (`MainViewModel.persistHistoryItem`) and not here - nothing in this class compresses,
 * rescales or rewrites a byte of what it is given.
 *
 * Nothing here uploads: `remoteId` and `uploadedAt` stay null until the Drive lane fills them.
 *
 * The `(dao, dir)` primary constructor is what a plain JVM test uses. The `Context` overload exists
 * only to name the app's own private folder, because Robolectric cannot run on this host (its
 * android-all sandbox jar is fetched over a network this machine does not have), so an Android
 * context would make every store test a device test.
 */
class ReceiptMediaStore(
    private val dao: ReceiptMediaDao,
    private val dir: File,
    private val maxBytes: Long = MAX_MEDIA_BYTES,
    private val maxCount: Int = MAX_MEDIA_COUNT,
) {

    constructor(
        context: Context,
        dao: ReceiptMediaDao,
        maxBytes: Long = MAX_MEDIA_BYTES,
        maxCount: Int = MAX_MEDIA_COUNT,
    ) : this(dao, File(context.filesDir, "receipts"), maxBytes, maxCount)

    /**
     * Stores [jpeg] for [historyId]. Those bytes are chosen by the caller:
     * [com.rialkhan.app.util.ImageEncoder.archiveBytes] for a capture that came off the sensor, or
     * [com.rialkhan.app.util.ImageEncoder.bitmapToJpegBytes] where there are no capture bytes to keep.
     * Whatever arrives is what lands on disk - this method never re-encodes, so the stored picture is
     * the same frame the reading was made from.
     *
     * Null when the bytes never reached the disk — and the row is rolled back with the file when the
     * insert fails, so a row whose picture does not exist cannot be produced here.
     */
    suspend fun attach(historyId: Long, jpeg: ByteArray, width: Int, height: Int): ReceiptMediaEntity? {
        if (!dir.exists() && !dir.mkdirs()) return null
        val fileName = ReceiptMediaEntity.fileNameFor(historyId)
        val target = File(dir, fileName)
        val staging = File(dir, "$fileName.tmp")
        val written = runCatching {
            staging.outputStream().use { stream ->
                stream.write(jpeg)
                stream.flush()
                // Without this, a power cut can leave a renamed file whose tail the OS never wrote —
                // and the backup lane would upload that truncated JPEG as if it were the receipt.
                stream.fd.sync()
            }
            renameOver(staging, target)
        }.getOrDefault(false)
        if (!written) {
            staging.delete()
            return null
        }
        val entity = ReceiptMediaEntity(
            historyId = historyId,
            fileName = fileName,
            bytes = jpeg.size.toLong(),
            width = width,
            height = height
        )
        if (runCatching { dao.insert(entity) }.isFailure) {
            // A row that was refused (no owning history row, or the disk full) must not leave its
            // picture behind: an orphan file is invisible to every later budget pass.
            target.delete()
            return null
        }
        prune()
        // The fresh picture can itself be over budget, in which case it is already gone; report the
        // row that actually survived rather than the one that was asked for.
        return dao.getByIdSync(historyId)
    }

    /** The picture's bytes, or null when either the row or its file is gone — the UI says so plainly. */
    suspend fun readBytes(historyId: Long): ByteArray? {
        val file = fileFor(historyId) ?: return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    /** The stored file, or null when there is nothing readable to hand over. */
    suspend fun fileFor(historyId: Long): File? {
        val entity = dao.getByIdSync(historyId) ?: return null
        val file = File(dir, entity.fileName)
        return if (file.isFile) file else null
    }

    suspend fun remove(historyId: Long) {
        // The name is a pure function of the id, so the picture is dropped even when the FK cascade
        // already took the row — the one case where nothing else could ever find that file again.
        deletePicturesOf(ReceiptMediaEntity.fileNameFor(historyId))
        dao.deleteByHistoryId(historyId)
    }

    /**
     * Notes which Drive file this picture became, so the next sync patches that file instead of
     * posting a second copy of the same receipt. Null-safe by contract: a row that no longer exists —
     * evicted by the budget while the upload was in flight — is left alone rather than resurrected.
     */
    suspend fun recordRemoteId(historyId: Long, remoteId: String?) {
        if (remoteId.isNullOrBlank()) return
        val row = dao.getByIdSync(historyId) ?: return
        dao.insert(row.copy(remoteId = remoteId, uploadedAt = System.currentTimeMillis()))
    }

    /**
     * Drops every picture that is not one of [allowedHistoryIds], row and file together, and sweeps
     * files whose row is already gone.
     *
     * This is what a restore must do after it replaces `history_items`: a stored picture is keyed by
     * the history row it came from, so leaving the table alone would let yesterday's photo of receipt
     * 7 sit under whatever new row 7 now is — a real amount wearing the wrong paper. Nothing here
     * deletes a picture that still belongs to a surviving row.
     */
    suspend fun reconcileWith(allowedHistoryIds: Set<Long>): Int {
        var dropped = 0
        dao.getAll().first().forEach { row ->
            if (row.historyId !in allowedHistoryIds) {
                deletePicturesOf(row.fileName)
                dao.deleteByHistoryId(row.historyId)
                dropped += 1
            }
        }
        dir.listFiles()?.forEach { file ->
            val id = ReceiptMediaEntity.parseHistoryId(file.name)
            when {
                // A half-written rename is this store's own debris and never anything else's.
                file.name.endsWith(".tmp") -> file.delete()
                // An unrecognised name is not this store's file; it is left exactly where it is.
                id == null -> Unit
                id !in allowedHistoryIds -> {
                    file.delete()
                    dropped += 1
                }
            }
        }
        return dropped
    }

    suspend fun clearAll() {
        dao.clearAll()
        dir.listFiles()?.forEach { file -> file.delete() }
    }

    /**
     * One budget pass: evicts the oldest pictures until both budgets hold, file and row together.
     * Returns the evicted history ids, so a caller can name the reason (`prunedFa`).
     *
     * Rows whose file is already missing stay: they are what [readBytes] reports as gone, and the
     * money itself is in `history_items`, not here.
     */
    suspend fun prune(): List<Long> {
        val rows = dao.getAll().first()
        if (rows.isEmpty()) return emptyList()
        val keptIds = survivors(
            rows.map { it.historyId to MediaRecord(it.bytes, it.createdAt) },
            maxBytes = maxBytes,
            maxCount = maxCount
        ).toSet()
        val evicted = rows.filter { it.historyId !in keptIds }
        evicted.forEach { row ->
            deletePicturesOf(row.fileName)
            dao.deleteByHistoryId(row.historyId)
        }
        return evicted.map { it.historyId }
    }

    /** Rename over an existing picture; a filesystem that refuses the overwrite needs the target gone. */
    private fun renameOver(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        if (!to.delete()) return false
        return from.renameTo(to)
    }

    private fun deletePicturesOf(fileName: String) {
        File(dir, fileName).delete()
        File(dir, "$fileName.tmp").delete()
    }

    internal companion object {

        // ---- what the archive does to this budget -------------------------------------------
        //
        // Both figures were sized for pictures of about 145 KB, the thumbnail the old path stored. An
        // archived receipt can now be as large as `ImageEncoder.ARCHIVE_MAX_BYTES` (2,500,000 bytes,
        // itself still a proposal awaiting the handset measurement named in the contract), so the SAME
        // numbers now mean something different. They are deliberately left alone here: picking a
        // storage budget is the owner's call, and the contract's Design 5 asks for these to be
        // re-derived from a measured size, not quietly raised.
        //
        // Arithmetic on the constants, labelled as an ESTIMATE because the device number does not
        // exist yet:
        //   MAX_MEDIA_BYTES / ARCHIVE_MAX_BYTES = 60,000,000 / 2,500,000 = 24 receipts, worst case.
        //   At the measured 145,187 bytes the same budget held about 413 (60,000,000 / 145,187).
        //   MAX_MEDIA_COUNT (800) does not bind in either case: 800 x 145,187 is already ~116 MB, so
        //   the byte budget has always been the one that evicts first, and the archive only moves the
        //   number of receipts that fit under it from roughly 413 down to between 24 and 413.
        // When the SM-A155F figure is measured, re-derive both constants and this comment together;
        // `ReceiptArchiveTest` pins this division so the text cannot drift from the numbers.
        const val MAX_MEDIA_BYTES = 60_000_000L
        const val MAX_MEDIA_COUNT = 800

        /**
         * Say why a picture disappeared: the amount and its text stay in history, only the photo
         * went. Reachable from any screen that just called [prune].
         */
        fun prunedFa(count: Int): String =
            "عکس ${PersianNumberUtil.toPersianDisplay(count.toString())} فیش قدیمی به‌خاطر پرشدن سقف فضا پاک شد؛ خودِ مبلغ در تاریخچه مانده‌است."

        /**
         * The whole budget rule, Android-free and file-free so a plain JUnit test can pin it.
         *
         * Newest receipts always stay: the pass drops anything that alone exceeds [maxBytes] (it can
         * never fit, so keeping it in the loop would evict the entire store one file at a time and
         * still be over budget), then evicts oldest-first and stops the moment both budgets hold.
         * Ties on `createdAt` break by id, because two receipts saved in the same millisecond would
         * otherwise be evicted in whichever order SQLite handed them over.
         *
         * Returns the surviving ids, oldest first.
         */
        fun survivors(
            entries: List<Pair<Long, MediaRecord>>,
            maxBytes: Long = MAX_MEDIA_BYTES,
            maxCount: Int = MAX_MEDIA_COUNT
        ): List<Long> {
            // `sortedBy` is stable, so the id order survives inside one millisecond: oldest first,
            // and within the same timestamp the lower (older) id first.
            val kept = entries
                .filter { (_, record) -> record.bytes <= maxBytes }
                .sortedBy { it.first }
                .sortedBy { it.second.createdAt }
                .toMutableList()
            var used = kept.sumOf { it.second.bytes }
            while ((used > maxBytes || kept.size > maxCount) && kept.isNotEmpty()) {
                used -= kept.removeAt(0).second.bytes
            }
            return kept.map { it.first }
        }
    }
}

/** The two numbers the budget rule needs about a stored picture; the id comes along in the pair. */
internal data class MediaRecord(val bytes: Long, val createdAt: Long)
