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
