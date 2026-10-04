package com.rialkhan.app.ui.camera

import android.Manifest
import androidx.lifecycle.LifecycleOwner
import android.graphics.Bitmap
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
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
 * TASKS.md §5.1 — live viewfinder with the framing guide, the torch switch, and a still capture
 * that hands a bitmap straight to the local ML Kit pipeline.
 *
 * The camera is bound only while [active] and while the CAMERA permission is granted, so the
 * sensor is never held open behind another tab.
 */
@Composable
fun ReceiptCameraPreview(
    active: Boolean,
    torchOn: Boolean,
    onTorchChanged: (Boolean) -> Unit,
    onCaptured: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalThemeColors.current
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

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
            statusMessage = "دوربین باز نشد: ${error.localizedMessage}"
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
                    val target = File.createTempFile("receipt_", ".jpg", context.cacheDir)
                    imageCapture.takePicture(
                        ImageCapture.OutputFileOptions.Builder(target).build(),
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                capturing = false
                                val bitmap = BitmapFactory.decodeFile(target.absolutePath)
                                target.delete()
                                if (bitmap != null) onCaptured(bitmap) else statusMessage = "تصویر ثبت نشد"
                            }

                            override fun onError(exception: ImageCaptureException) {
                                capturing = false
                                target.delete()
                                statusMessage = "خطای دوربین: ${exception.message}"
                            }
                        },
                    )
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
            Text(text = text, fontSize = fs(12), color = color)
        }
    }
}
