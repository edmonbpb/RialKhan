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
    private const val JPEG_QUALITY = 85

    fun uriToBase64(context: Context, uri: Uri): String? = try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val scaled = scaleToFit(decoded)
        val out = ByteArrayOutputStream().use { stream ->
            scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
            stream.toByteArray()
        }
        if (scaled !== decoded) scaled.recycle()
        Base64.encodeToString(out, Base64.NO_WRAP)
    } catch (error: Exception) {
        null
    }

    private fun scaleToFit(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_EDGE) return bitmap
        val ratio = MAX_EDGE.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1),
            true,
        )
    }
}
