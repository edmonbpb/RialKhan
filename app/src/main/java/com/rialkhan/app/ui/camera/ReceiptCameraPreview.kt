package com.rialkhan.app.ui.camera

import androidx.lifecycle.LifecycleOwner
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * TASKS.md §5.1 — live viewfinder with the framing guide, the torch switch, and a still capture.
 *
 * The frame handed to [onCaptured] is upright: `takePicture` to a file writes an EXIF orientation
 * tag that `BitmapFactory` ignores, and `ImageCapture` keeps its own `targetRotation` at
 * `ROTATION_0` until a view says otherwise, so a straight decode reaches the vision engine with the
 * receipt lying on its side. Both halves are done here — the target rotation is read from the view
 * at shutter time and the EXIF rotation is applied to the decoded bitmap — because
 * `ReceiptVisionScanner` encodes the bitmap it is given for Gemini and only uses a rotation figure
 * for its local fallback. The screen therefore passes `rotationDegrees = 0` on and both engines see
 * the same picture the user saw in the viewfinder.
 *
 * The camera is bound only while [active] and while [granted] is the CAMERA permission the OS has
 * actually given, so the sensor is never held open behind another tab. T-11 — that answer comes from
 * the screen, which owns the permission launcher; a preview that re-checked the grant on its own
 * could sit out of step with the button that just asked for it.
 */
@Composable
fun ReceiptCameraPreview(
    active: Boolean,
    granted: Boolean,
    torchOn: Boolean,
    onTorchChanged: (Boolean) -> Unit,
    onCaptured: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalThemeColors.current

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }

    LaunchedEffect(active, granted) {
        if (!active || !granted) {
            providerHolder[0]?.unbindAll()
            boundCamera = null
            return@LaunchedEffect
        }
        try {
            // getInstance().get() blocks until the provider binds, so it runs off the main thread.
            val provider = withContext(Dispatchers.IO) { ProcessCameraProvider.getInstance(context).get() }
            providerHolder[0] = provider
            val preview = Preview.Builder().build().apply {
                setSurfaceProvider(previewView.surfaceProvider)
            }
            provider.unbindAll()
            boundCamera = provider.bindToLifecycle(
                context as LifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
            )
        } catch (error: Exception) {
            // The viewfinder failing to bind must still be said out loud, never left as a black box.
            statusMessage = "دوربین باز نشد: " +
                (error.localizedMessage ?: error.message ?: "بدون جزئیات")
        }
    }

    LaunchedEffect(torchOn, boundCamera) {
        // A device without a flash simply ignores the request; no crash, no fake success.
        runCatching { boundCamera?.cameraControl?.enableTorch(torchOn) }
    }

    DisposableEffect(Unit) {
        onDispose { runCatching { providerHolder[0]?.unbindAll() } }
    }

    Box(modifier = modifier.clip(RoundedCornerShape(Radius.Large))) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(width = 250.dp, height = 190.dp)
                .border(2.dp, palette.primary.copy(alpha = 0.85f), RoundedCornerShape(Radius.Medium)),
        )

        if (!granted) {
            CameraNotice(
                text = "برای اسکن، اجازهٔ دسترسی به دوربین را بدهید.",
                color = palette.errorColor,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        statusMessage?.let {
                CameraNotice(it, palette.errorColor, modifier = Modifier.align(Alignment.TopCenter))
            }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(Space.Medium),
            horizontalArrangement = Arrangement.spacedBy(Space.Medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                modifier = Modifier.size(MinTouchTarget),
                onClick = { onTorchChanged(!torchOn) },
            ) {
                Icon(
                    imageVector = if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                    contentDescription = if (torchOn) "خاموش کردن فلاش" else "روشن کردن فلاش",
                    tint = if (torchOn) palette.primary else palette.onSurface,
                )
            }

            IconButton(
                modifier = Modifier.size(64.dp),
                enabled = active && granted && !capturing,
                onClick = {
                    capturing = true
                    statusMessage = null
                    // Without this the shot comes back in sensor orientation whenever the phone is
                    // held sideways; `previewView` is the only view here with a live display.
                    imageCapture.targetRotation =
                        previewView.display?.rotation ?: Surface.ROTATION_0
                    val target = runCatching {
                        File.createTempFile("receipt_", ".jpg", context.cacheDir)
                    }.getOrNull()
                    if (target == null) {
                        capturing = false
                        statusMessage = "جای ذخیرهٔ موقت برای عکس آماده نشد"
                    } else {
                        imageCapture.takePicture(
                            ImageCapture.OutputFileOptions.Builder(target).build(),
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                    capturing = false
                                    val bitmap = decodeUprightReceipt(target.absolutePath)
                                    target.delete()
                                    if (bitmap != null) onCaptured(bitmap) else statusMessage = "تصویر ثبت‌شده خوانده نشد"
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    capturing = false
                                    target.delete()
                                    statusMessage = "خطای دوربین: ${exception.message ?: exception.localizedMessage ?: "بدون جزئیات"}"
                                }
                            },
                        )
                    }
                },
            ) {
                if (capturing) {
                    CircularProgressIndicator(modifier = Modifier.size(30.dp), color = palette.primary)
                } else {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = "عکس گرفتن از رسید",
                        tint = palette.primary,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            SpacerLikeButton()
        }
    }
}

/** Keeps the shutter centred by balancing the torch button on the other side. */
@Composable
private fun SpacerLikeButton() {
    Box(modifier = Modifier.size(MinTouchTarget))
}

@Composable
private fun CameraNotice(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier = modifier.padding(Space.Medium)) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(Radius.Small))
                .background(color.copy(alpha = 0.18f))
                .padding(horizontal = Space.Medium, vertical = Space.Small),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Warning, null, tint = color, modifier = Modifier.size(16.dp))
            Text(
                text = text,
                fontSize = fs(12),
                color = color,
                lineHeight = fs(18),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** Decodes the shutter's JPEG and turns it upright, or returns null when the file is unreadable. */
private fun decodeUprightReceipt(path: String): Bitmap? {
    val decoded = BitmapFactory.decodeFile(path) ?: return null
    val orientation = runCatching {
        ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return decoded.uprightedBy(orientation)
}

/**
 * The rotation that puts a bitmap whose EXIF tag is [orientation] back upright. Mirrored tags are
 * left alone on purpose: the framing here is the back camera and receipt photos from the gallery,
 * and guessing at a mirror would rotate the digits the engines have to read.
 */
internal fun exifRotationDegrees(orientation: Int): Int = when (orientation) {
    ExifInterface.ORIENTATION_ROTATE_90 -> 90
    ExifInterface.ORIENTATION_ROTATE_180 -> 180
    ExifInterface.ORIENTATION_ROTATE_270 -> 270
    else -> 0
}

/** [this], rotated upright. The original is recycled when a new bitmap actually had to be made. */
internal fun Bitmap.uprightedBy(orientation: Int): Bitmap {
    val degrees = exifRotationDegrees(orientation)
    if (degrees == 0) return this
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    val rotated = Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    if (rotated !== this) recycle()
    return rotated
}
