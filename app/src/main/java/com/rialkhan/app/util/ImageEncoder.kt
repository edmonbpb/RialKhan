package com.rialkhan.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/**
 * PRD.md §4.3 — turns a picked receipt photo into the inline image part the Gemini request needs.
 *
 * Long-edge capped at 1568 px: above that the API downsamples anyway while the request body and
 * the encode time both grow, and a 12 MP camera roll shot is otherwise several megabytes.
 */
object ImageEncoder {

    private const val MAX_EDGE = 1568

    /** SPEC.md §2.1 caps the vision-pipeline image at 1200 px; the picker path above stays at 1568. */
    const val VISION_MAX_EDGE = 1200

    // internal, not private: [bitmapToJpegBytes] publishes it as the default quality so the stored
    // receipt and the bytes sent to the model are one encoding, not two that happen to look alike.
    internal const val JPEG_QUALITY = 85

    fun uriToBase64(context: Context, uri: Uri): String? = try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        encodeToBase64(decoded)
    } catch (error: Exception) {
        null
    }

    /**
     * SPEC.md §2.1 — the frame the camera just took goes to the vision model at max 1200 px,
     * JPEG quality 85, Base64 with no line breaks. Returns null instead of a blank string when
     * the bitmap is recycled or the encoder fails, so the caller can say so honestly.
     */
    fun bitmapToBase64(bitmap: Bitmap, maxEdge: Int = VISION_MAX_EDGE): String? = try {
        encodeToBase64(bitmap, maxEdge)
    } catch (error: Exception) {
        null
    }

    /**
     * The exact JPEG bytes [bitmapToBase64] encodes — same [scaleToFit], same quality — so saving a
     * receipt's picture beside its history row can never produce a second, different encoding of
     * the one capture. Null when the bitmap is recycled or the encoder fails.
     */
    fun bitmapToJpegBytes(
        bitmap: Bitmap,
        maxEdge: Int = VISION_MAX_EDGE,
        quality: Int = JPEG_QUALITY,
    ): ByteArray? = try {
        encodeToJpeg(bitmap, maxEdge, quality)
    } catch (error: Exception) {
        null
    }

    // ---- the stored archive ---------------------------------------------------------------
    //
    // receipt-photo-quality-contract-2026-10-18.md, Design 1 and 2: the picture saved beside a history
    // row is NOT the picture sent to the model. The owner's rule is that a DIFFERENT AI must be able to
    // read the stored file, and the encode above (1200 px / quality 85) is measured at that floor: the
    // stored `receipt_55.jpg` is 145,187 bytes at 900x1200, and a fresh reader given that file got the
    // amount and the tracking code right but the printed date wrong in three different ways. Re-scaling
    // what is left of that file adds zero information, so the archive keeps the bytes that came off the
    // sensor whenever they are small enough to keep.
    //
    // THE THREE NUMBERS BELOW ARE A PROPOSAL, NOT A MEASUREMENT. The contract's "What must be measured"
    // section still owes two figures from the SM-A155F for the same receipt - the size of a raw CameraX
    // still, and the size at 2560/92 - plus the second-reader run that would show whether the bigger
    // archive actually returns the printed date. Until that run exists these are the best available
    // bound and must not be quoted as proven; the count the Drive budget then holds is an estimate too
    // (see `ReceiptMediaStore.MAX_MEDIA_BYTES`).

    /** Long edge the archive is re-encoded to when the capture's own bytes are too big to keep. */
    const val ARCHIVE_MAX_EDGE = 2560

    /** Quality that goes with [ARCHIVE_MAX_EDGE]; deliberately above [JPEG_QUALITY], and it never
     * reaches the vision request: the model keeps getting [VISION_MAX_EDGE] at [JPEG_QUALITY]. */
    const val ARCHIVE_QUALITY = 92

    /** At most this many bytes of a capture are kept exactly as the camera wrote them. */
    const val ARCHIVE_MAX_BYTES = 2_500_000

    /**
     * What the archive for one capture turns out to be: the capture's own bytes, or a bigger encode
     * of the bitmap decoded from it. [Archive.Original] is the whole point of the lane; [Archive.Reencoded]
     * only exists because a 50 MP sensor can hand back several megabytes per receipt (CameraX is bound
     * with no resolution selector, so the still size is the device's choice).
     */
    sealed class Archive {

        /** The capture exactly as the camera wrote it: no rescale, no second compression, EXIF kept. */
        class Original(val bytes: ByteArray) : Archive()

        /** The capture was over [ARCHIVE_MAX_BYTES]; [bitmap] is its full-detail decode, uprighted. */
        class Reencoded(val bitmap: Bitmap, val maxEdge: Int, val quality: Int) : Archive()
    }

    /**
     * The bound, decided on [rawJpeg]'s length alone - the pure half, with no pixels in it, because
     * this host cannot run Robolectric (measured in `ReceiptMediaStoreTest`), so a test that needs a
     * [Bitmap] here would be a device test rather than a unit test.
     *
     * Empty bytes are NOT "small enough to keep": a capture file that read back as nothing would
     * otherwise be filed as the receipt's picture, so an empty array keeps no archive and the caller
     * falls back to the encode made from the decoded frame.
     */
    internal fun archiveKeepsOriginal(rawJpeg: ByteArray): Boolean =
        rawJpeg.size > 0 && rawJpeg.size <= ARCHIVE_MAX_BYTES

    /**
     * The contract's decision for one capture: keep [rawJpeg] as it is when it is inside
     * [ARCHIVE_MAX_BYTES], otherwise re-encode [bitmap] - which is the full-detail decode of that same
     * capture, never an upscale of the 1200 px copy.
     *
     * A caller that only wants the bytes uses [archiveBytes], which branches on the same
     * [archiveKeepsOriginal] bound; this one is for a caller that has to say WHICH archive it got.
     * The contract names this signature, so it is here as written - and said plainly: nothing in the
     * app calls it yet, so if the wiring the controller lands does not need it, it should be deleted
     * rather than left as a second door onto the same decision.
     */
    fun archiveFor(rawJpeg: ByteArray, bitmap: Bitmap): Archive =
        if (archiveKeepsOriginal(rawJpeg)) {
            Archive.Original(rawJpeg)
        } else {
            Archive.Reencoded(bitmap, ARCHIVE_MAX_EDGE, ARCHIVE_QUALITY)
        }

    /**
     * The bytes stored beside one history row, from the capture's own [rawJpeg] and the [bitmap] the
     * vision pipeline was handed. Bytes in, bytes out: inside the bound this returns the very array the
     * camera wrote, so the stored picture is the frame that produced the number and nothing is
     * re-compressed.
     *
     * [rawJpeg] null means the lane has no capture file to keep (the gallery pick today, and every call
     * site not yet wired for the archive) and falls back to exactly the encode [bitmapToJpegBytes]
     * produces today at its own defaults, so those paths cannot regress while the camera lane is landed.
     */
    fun archiveBytes(rawJpeg: ByteArray?, bitmap: Bitmap): ByteArray? =
        chooseArchiveBytes(rawJpeg) { maxEdge, quality -> bitmapToJpegBytes(bitmap, maxEdge, quality) }

    /**
     * [archiveBytes] with the encoder handed in, so the bound and the limits it picks are reachable from
     * a bare JVM test. Internal, not a second public door: the only production caller is [archiveBytes].
     */
    internal fun chooseArchiveBytes(
        rawJpeg: ByteArray?,
        encode: (maxEdge: Int, quality: Int) -> ByteArray?,
    ): ByteArray? {
        // No capture bytes, or a capture file that read back as nothing: today's encode, at today's
        // limits, so neither case changes those lanes or files an empty picture.
        if (rawJpeg == null || rawJpeg.size == 0) return encode(VISION_MAX_EDGE, JPEG_QUALITY)
        // Inside the bound: the very array the camera wrote - no scale step, no second compression.
        if (archiveKeepsOriginal(rawJpeg)) return rawJpeg
        return encode(ARCHIVE_MAX_EDGE, ARCHIVE_QUALITY)
    }

    private fun encodeToBase64(bitmap: Bitmap, maxEdge: Int = MAX_EDGE): String? {
        val jpeg = encodeToJpeg(bitmap, maxEdge, JPEG_QUALITY) ?: return null
        return Base64.encodeToString(jpeg, Base64.NO_WRAP)
    }

    /** The single scaling+compress path both encoders share. */
    private fun encodeToJpeg(bitmap: Bitmap, maxEdge: Int, quality: Int): ByteArray? {
        val scaled = scaleToFit(bitmap, maxEdge)
        val out = ByteArrayOutputStream()
        val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (scaled !== bitmap) scaled.recycle()
        // A refused compress leaves an empty buffer; Base64 of it read as "an image exists".
        return if (compressed) out.toByteArray() else null
    }

    private fun scaleToFit(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val ratio = maxEdge.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
}
