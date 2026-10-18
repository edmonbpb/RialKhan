package com.rialkhan.app.ui.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import com.rialkhan.app.ui.components.CameraControlName
import com.rialkhan.app.ui.components.CameraExposureWindow
import com.rialkhan.app.ui.components.CameraZoomWindow
import com.rialkhan.app.ui.components.cameraExposureWindow
import com.rialkhan.app.ui.components.cameraNoticeFa
import com.rialkhan.app.ui.components.cameraNoticeFor
import com.rialkhan.app.ui.components.cameraRequestAnswerOf
import com.rialkhan.app.ui.components.cameraWindowReadNotice
import com.rialkhan.app.ui.components.cameraZoomWindow
import com.rialkhan.app.ui.components.clampExposureIndex
import com.rialkhan.app.ui.components.exposureFractionFromIndex
import com.rialkhan.app.ui.components.exposureIndexFromFraction
import com.rialkhan.app.ui.components.exposureSliderEnabled
import com.rialkhan.app.ui.components.figureToShowAfterARefusal
import com.rialkhan.app.ui.components.formatZoomRatio
import com.rialkhan.app.ui.components.framingGuideSize
import com.rialkhan.app.ui.components.pinchedLinearZoom
import com.rialkhan.app.ui.components.steppedLinearZoom
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import java.io.File
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * TASKS.md 5.1 - live viewfinder with the framing guide, the torch switch, and a still capture.
 *
 * The frame handed to [onCaptured] is upright: `takePicture` to a file writes an EXIF orientation
 * tag that `BitmapFactory` ignores, and `ImageCapture` keeps its own `targetRotation` at
 * `ROTATION_0` until a view says otherwise, so a straight decode reaches the vision engine with the
 * receipt lying on its side. Both halves are done here - the target rotation is read from the view
 * at shutter time and the EXIF rotation is applied to the decoded bitmap - because
 * `ReceiptVisionScanner` encodes the bitmap it is given for Gemini and only uses a rotation figure
 * for its local fallback. The screen therefore passes `rotationDegrees = 0` on and both engines see
 * the same picture the user saw in the viewfinder.
 *
 * The second half of [onCaptured] is the capture's own JPEG bytes, read off the shutter's file before
 * that file is deleted. They are the receipt's archive: the only copy on the device with more detail
 * than the 1200 px the vision model is sent, and the stored picture has to be readable by a different
 * AI later (`receipt-photo-quality-contract-2026-10-18.md`), which the thumbnail cannot promise.
 * This composable does not decide what happens to them - `ImageEncoder.archiveBytes` does, on the byte
 * bound - and it hands `null` rather than a half-truth when the file could not be read, so the caller
 * falls back to the encode it makes today instead of filing an empty picture. Note that these bytes
 * carry the camera's EXIF orientation tag, so a reader that honours EXIF sees the same upright frame
 * the model was given.
 *
 * The camera is bound only while [active] and while [granted] is the CAMERA permission the OS has
 * actually given, so the sensor is never held open behind another tab. T-11 - that answer comes from
 * the screen, which owns the permission launcher; a preview that re-checked the grant on its own
 * could sit out of step with the button that just asked for it.
 *
 * B-46 - the controls are a row of their own under the picture, not drawn on top of it. A shutter
 * sitting on the live image covers the receipt at the moment the user is lining it up, and the owner
 * reported exactly that on his phone. Every control below is at least [MinTouchTarget] and names
 * itself, so it can be read and reached without guessing.
 *
 * B-48 - zoom (two buttons plus a two-finger pinch) and manual exposure, both taken from the range
 * the bound camera itself publishes. The arithmetic lives in the pure `CameraRange.kt` so it can be
 * judged on a bare JVM; nothing here computes a clamp of its own.
 *
 * B-55 - the height the caller gives this component is not free. The control block is three rows of
 * [MinTouchTarget] with [Space.Small] between them, and the picture gets only what is left by
 * `weight(1f)`; a pinned height smaller than that block plus a viewfinder leaves the picture a strip.
 * `ScanScreen` therefore passes `receiptCameraFrameHeightDp()` rather than a rounded guess, and the
 * guide measures the box it landed in, so a short box shrinks the guide instead of overflowing it.
 */
@Composable
fun ReceiptCameraPreview(
    active: Boolean,
    granted: Boolean,
    torchOn: Boolean,
    onTorchChanged: (Boolean) -> Unit,
    onCaptured: (bitmap: Bitmap, archiveJpeg: ByteArray?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = LocalThemeColors.current

    var statusMessage by remember { mutableStateOf<String?>(null) }
    var capturing by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var zoomWindow by remember { mutableStateOf(CameraZoomWindow(1f, 1f)) }
    var zoomRatio by remember { mutableStateOf(1f) }
    var exposureWindow by remember { mutableStateOf(CameraExposureWindow(0, 0)) }
    var exposureIndex by remember { mutableStateOf(0) }
    // B-57 - the camera's own answer about manual light, kept apart from the range it publishes: the
    // range says how far the slider could travel, this says whether the lens would move at all.
    var exposureSupportedByLens by remember { mutableStateOf(false) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }
    // B-56 - a lens answer is read on the main thread, the same executor the shutter already uses.
    val mainExecutor = ContextCompat.getMainExecutor(context)

    LaunchedEffect(active, granted) {
        if (!active || !granted) {
            // B-47 - the torch is put out here as well as in `onDispose`: the camera is being given
            // back to the system right now, and a torch left burning is the light nobody turned off.
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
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
            val camera = provider.bindToLifecycle(
                context as LifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
            )
            boundCamera = camera
            // B-48 / B-57 - each window is read on its own, and each failure names the control that
            // lost it. Both reads used to sit in one caught block with no `onFailure`, so a throw in
            // either left the zoom window at (1,1) and the exposure window at (0,0) forever: the zoom
            // buttons and the slider greyed out together and the screen said nothing about either.
            // B-57 - and the light control is gated on the camera's own support flag, not on the
            // range it happens to publish: an unsupported lens can still answer with a wide range,
            // and a supported one is allowed to publish an empty one.
            val zoomRead = runCatching {
                val zoom = camera.cameraInfo.zoomState.value
                    ?: error("zoomState has not published a value for the camera that just bound")
                cameraZoomWindow(zoom.minZoomRatio, zoom.maxZoomRatio) to zoom.zoomRatio
            }
            zoomRead.onSuccess { (window, figure) ->
                zoomWindow = window
                zoomRatio = figure
            }
            // B-48 - camera-core 1.5.0 hands back `ExposureState` directly: the descriptor of
            // `CameraInfo.getExposureState()` is `()Landroidx/camera/core/ExposureState;`, so there is
            // no LiveData here and no `.value` to read. `zoomState` above genuinely is LiveData; this
            // is the other shape. The answer that *is* observable is the future
            // `setExposureCompensationIndex` returns - see `observeLensAnswer` - which is where a
            // refused index has to be caught, because nothing here is subscribed to a stream.
            val exposureRead = runCatching {
                val exposure = camera.cameraInfo.exposureState
                CameraExposureReading(
                    window = cameraExposureWindow(
                        exposure.exposureCompensationRange.lower,
                        exposure.exposureCompensationRange.upper,
                    ),
                    supported = exposure.isExposureCompensationSupported,
                    index = exposure.exposureCompensationIndex,
                )
            }
            exposureRead.onSuccess { reading ->
                exposureWindow = reading.window
                exposureSupportedByLens = reading.supported
                exposureIndex = clampExposureIndex(reading.index, reading.window)
            }
            // B-57 - whichever half failed is the half the user is told about; nothing is left as a
            // pair of silent defaults. A camera that answered and has no manual light is said too.
            // The whole surface is rewritten here, because this is a freshly bound camera: a notice
            // left over from the lens that was just unbound describes a camera that is gone.
            statusMessage = cameraWindowReadNotice(
                zoomReadFailed = zoomRead.isFailure,
                exposureReadFailed = exposureRead.isFailure,
                exposureSupportedByCamera = exposureRead.getOrNull()?.supported == true,
                exposureWindow = exposureRead.getOrNull()?.window ?: exposureWindow,
            )?.let { cameraNoticeFa(it) }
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
        onDispose {
            // B-47 - unbinding is not putting the torch out. The light goes last, and the owner is
            // not left with a burning torch on a screen he has already left.
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { providerHolder[0]?.unbindAll() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Large)),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                // B-48 - the two-finger pinch is the second way in; the two buttons are the first.
                .pointerInput(Unit) {
                    detectTransformGestures { _, _, gestureZoom, _ ->
                        // B-48 - `gestureZoom` is already the multiplicative factor for this event and
                        // `pinchedLinearZoom` multiplies by it, so `1f + gestureZoom` would roughly
                        // double the zoom on every event. `pinchZoomIncrement` is the figure a readout
                        // would show, not the value the camera is handed.
                        // B-48 / B-56 - the window is the ratio range the lens published and the value
                        // handed back is a ratio, so `setZoomRatio` is the call that fits: what it gets
                        // is `CameraZoomWindow`'s own ends, and `setLinearZoom` would want 0f..1f of the
                        // lens's travel instead, which is a different quantity from the same numbers.
                        // B-56 - what the lens does NOT take is not thrown at this call site either.
                        // camera-core 1.5.0 answers an out-of-window value with a failed future, so a
                        // caught block here sits green forever and the refusal is never seen: the answer
                        // is read off the future below, on the main executor.
                        val next = pinchedLinearZoom(zoomRatio, gestureZoom, zoomWindow)
                        if (next != zoomRatio) {
                            zoomRatio = next
                            // B-56 - the future is observed, not dropped.
                            boundCamera?.cameraControl?.setZoomRatio(next)?.let { lens ->
                                observeLensAnswer(
                                    future = lens,
                                    control = CameraControlName.Zoom,
                                    promised = next,
                                    mainExecutor = mainExecutor,
                                    figureFromTheLens = {
                                        boundCamera?.cameraInfo?.zoomState?.value?.zoomRatio
                                    },
                                    onFigure = { zoomRatio = it },
                                    onNotice = { statusMessage = cameraNoticeFa(it) },
                                )
                            }
                        }
                    }
                },
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            // B-55 - the guide is measured from the box it is drawn on, never from a fixed rectangle.
            // It used to be a flat 250 by 190 while the control block under the picture had already
            // shrunk this Box to about 132dp, so the guide reached past the live image and the
            // controls sat on top of it - B-46 rebuilt by arithmetic instead of by an overlay.
            // `framingGuideSize` cannot return a rectangle larger than the box it is given, so
            // whatever height the box ends up with, the guide stays inside the picture.
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val guide = framingGuideSize(maxWidth.value, maxHeight.value)
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = guide.width.dp, height = guide.height.dp)
                        .border(2.dp, palette.primary.copy(alpha = 0.85f), RoundedCornerShape(Radius.Medium)),
                )
            }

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
        }

        CameraControlRow(
            enabled = active && granted,
            capturing = capturing,
            torchOn = torchOn,
            zoomFigure = formatZoomRatio(zoomRatio),
            canZoom = zoomWindow.maxLinearZoom > zoomWindow.minLinearZoom,
            exposureWindow = exposureWindow,
            // B-57 - the camera's own flag gates the slider, not the length of the range it published.
            canAdjustExposure = exposureSliderEnabled(exposureSupportedByLens, exposureWindow),
            exposureFraction = exposureFractionFromIndex(exposureIndex, exposureWindow),
            onTorchChanged = onTorchChanged,
            onCapture = {
                capturing = true
                statusMessage = null
                // Without this the shot comes back in sensor orientation whenever the phone is held
                // sideways; `previewView` is the only view here with a live display.
                imageCapture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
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
                                // The archive bytes are read while the file still exists: this is the
                                // only copy on the device with more detail than the 1200 px encode, and
                                // deleting it here is what made every stored receipt unreadable in the
                                // small print. Read on the thread the full-res decode already occupies -
                                // the file read is the smaller half of that block, so it adds no new
                                // thread to a shutter path that is already doing the heavy work here.
                                val archiveJpeg = runCatching { target.readBytes() }.getOrNull()
                                val bitmap = decodeUprightReceipt(target.absolutePath)
                                target.delete()
                                if (bitmap != null) onCaptured(bitmap, archiveJpeg) else statusMessage = "تصویر ثبت‌شده خوانده نشد"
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
            onZoomStep = { steps ->
                val next = steppedLinearZoom(zoomRatio, steps, zoomWindow)
                if (next != zoomRatio) {
                    zoomRatio = next
                    // B-56 - same rule as the pinch: the step is only done when the lens says so.
                    boundCamera?.cameraControl?.setZoomRatio(next)?.let { lens ->
                        observeLensAnswer(
                            future = lens,
                            control = CameraControlName.Zoom,
                            promised = next,
                            mainExecutor = mainExecutor,
                            figureFromTheLens = {
                                boundCamera?.cameraInfo?.zoomState?.value?.zoomRatio
                            },
                            onFigure = { zoomRatio = it },
                            onNotice = { statusMessage = cameraNoticeFa(it) },
                        )
                    }
                }
            },
            onExposureFraction = { fraction ->
                val next = exposureIndexFromFraction(fraction, exposureWindow)
                if (next != exposureIndex) {
                    exposureIndex = next
                    // B-56 - and the light index is the lens's answer too, not this lambda's promise.
                    boundCamera?.cameraControl?.setExposureCompensationIndex(next)?.let { lens ->
                        observeLensAnswer(
                            future = lens,
                            control = CameraControlName.Exposure,
                            promised = next,
                            mainExecutor = mainExecutor,
                            figureFromTheLens = {
                                boundCamera?.cameraInfo?.exposureState?.exposureCompensationIndex
                            },
                            onFigure = { exposureIndex = it },
                            onNotice = { statusMessage = cameraNoticeFa(it) },
                        )
                    }
                }
            },
        )
    }
}

/**
 * B-56 - the answer the lens gives to a zoom or light request, read instead of thrown away.
 *
 * camera-core 1.5.0 does not throw at the call site when a value sits outside the window it published.
 * `ZoomControl` catches the `IllegalArgumentException` its own `ZoomStateImpl` throws and returns
 * `Futures.immediateFailedFuture`; `ExposureControl` builds an `IllegalArgumentException` and returns
 * the same failed future (both read off the camera-camera2 1.5.0 bytecode). A `runCatching` wrapped
 * around either call therefore never sees anything: the button looked alive, the figure on screen
 * moved, and the lens stayed where it was. So the future's own terminal state is what gets asked -
 * `get()` on a completed future returns immediately or throws `ExecutionException`, and
 * `isCancelled`/`OperationCanceledException` is how a rebound camera drops a request.
 *
 * A refusal says which control refused it, and puts the figure the lens reports back on the screen, so
 * the number the user reads is the lens's number rather than the one that was asked for.
 */
private fun <T> observeLensAnswer(
    future: ListenableFuture<*>,
    control: CameraControlName,
    promised: T,
    mainExecutor: Executor,
    figureFromTheLens: () -> T?,
    onFigure: (T) -> Unit,
    onNotice: (String) -> Unit,
) {
    future.addListener(
        {
            val failure = runCatching { future.get() }.exceptionOrNull()
            val answer = cameraRequestAnswerOf(
                failed = failure != null,
                cancelled = future.isCancelled,
                control = control,
            )
            cameraNoticeFor(answer)?.let { notice ->
                // The reason belongs in the log as well as the screen: the sentence there is short on
                // purpose, and "which value did the lens refuse" is answered by the exception, not by
                // the user.
                android.util.Log.w(CameraLogTag, "$control refused the request", failure)
                onNotice(notice)
                onFigure(figureToShowAfterARefusal(promised, figureFromTheLens()))
            }
        },
        mainExecutor,
    )
}

/** Where a lens refusal goes in the log. */
private const val CameraLogTag = "ReceiptCameraPreview"

/**
 * B-57 - the three things `ExposureState` answers about manual light, taken in one read so a throw
 * there fails only the exposure half and is named as the exposure half.
 */
private data class CameraExposureReading(
    val window: CameraExposureWindow,
    val supported: Boolean,
    val index: Int,
)

/**
 * B-46 - the controls, in a row of their own under the picture.
 *
 * B-57 - the light slider answers to [canAdjustExposure], which is the camera's own support flag and
 * not a length of the published range: the range tells how far a slider could travel, the flag tells
 * whether this lens would move at all.
 *
 * Every button here is at least [MinTouchTarget] and carries a Persian label and a
 * `contentDescription`, so nothing has to be guessed from an icon. They are a sibling of the frame
 * `Box` and never a child of it: a shutter drawn on the live image covers the receipt at the exact
 * moment the user is lining it up.
 */
@Composable
private fun CameraControlRow(
    enabled: Boolean,
    capturing: Boolean,
    torchOn: Boolean,
    zoomFigure: String,
    canZoom: Boolean,
    exposureWindow: CameraExposureWindow,
    canAdjustExposure: Boolean,
    exposureFraction: Float,
    onTorchChanged: (Boolean) -> Unit,
    onCapture: () -> Unit,
    onZoomStep: (Int) -> Unit,
    onExposureFraction: (Float) -> Unit,
) {
    val palette = LocalThemeColors.current

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CameraActionButton(
                label = TorchLabelFa,
                description = if (torchOn) "خاموش کردن فلاش" else "روشن کردن فلاش",
                icon = if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                enabled = enabled,
                modifier = Modifier.weight(1f),
                onClick = { onTorchChanged(!torchOn) },
            )

            CameraActionButton(
                label = CaptureLabelFa,
                description = "عکس گرفتن از رسید",
                icon = Icons.Rounded.CameraAlt,
                enabled = enabled && !capturing,
                modifier = Modifier.weight(1f),
                onClick = onCapture,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CameraActionButton(
                label = ZoomOutLabelFa,
                description = ZoomOutDescriptionFa,
                icon = Icons.Rounded.ZoomOut,
                enabled = enabled && canZoom,
                onClick = { onZoomStep(-1) },
            )

            CameraActionButton(
                label = ZoomInLabelFa,
                description = ZoomInDescriptionFa,
                icon = Icons.Rounded.ZoomIn,
                enabled = enabled && canZoom,
                onClick = { onZoomStep(1) },
            )

            Text(
                text = zoomFigure,
                fontSize = fs(13),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MinTouchTarget)
                    .semantics { contentDescription = ZoomFigureDescriptionFa },
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MinTouchTarget),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = ExposureLabelFa,
                fontSize = fs(13),
                color = palette.onSurfaceVariant,
            )
            Slider(
                value = exposureFraction,
                onValueChange = onExposureFraction,
                // B-57 - gated on the flag the camera itself gave (`canAdjustExposure`), so an
                // unsupported lens cannot show a live slider and a supported lens with no travel shows
                // a dead one *with* the reason in the notice strip above the picture.
                enabled = enabled && canAdjustExposure,
                // A camera with no manual exposure reports an empty range; there is nothing to slide.
                steps = (exposureWindow.maxIndex - exposureWindow.minIndex - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(
                    activeTrackColor = palette.primary,
                    thumbColor = palette.primary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = ExposureDescriptionFa },
            )
        }
    }
}

/** One labelled control: an icon, a word, and a target no smaller than the project's minimum. */
@Composable
private fun CameraActionButton(
    label: String,
    description: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(Radius.Large),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.primary,
            contentColor = palette.onPrimary,
            disabledContainerColor = palette.primary.copy(alpha = 0.25f),
            disabledContentColor = palette.onSurfaceVariant,
        ),
        modifier = modifier.heightIn(min = MinTouchTarget),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(Space.Small))
        Text(
            text = label,
            fontSize = fs(13),
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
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

// B-46 / B-48 - the words on the controls that did not exist before. They are written as U+XXXX
// codepoint escapes on a pure-ASCII line because this project's Write path has been measured dropping
// or substituting codepoints inside RTL prose while still reporting success, and a hand-typed RTL
// word is exactly the thing that would be silently mangled. Each escape names its own gloss above it.

/** Flash. */
private const val TorchLabelFa = "\u0641\u0644\u0627\u0634"

/** Take the picture. */
private const val CaptureLabelFa = "\u06AF\u0631\u0641\u062A\u0646 \u0639\u06A9\u0633"

/** Zoom out. */
private const val ZoomOutLabelFa = "\u0632\u0648\u0645 \u06A9\u0645\u062A\u0631"

/** Zoom in. */
private const val ZoomInLabelFa = "\u0632\u0648\u0645 \u0628\u06CC\u0634\u062A\u0631"

/** The zoom-out button as a screen reader names it. */
private const val ZoomOutDescriptionFa = "\u06A9\u0645\u062A\u0631 \u06A9\u0631\u062F\u0646 \u0632\u0648\u0645"

/** The zoom-in button as a screen reader names it. */
private const val ZoomInDescriptionFa = "\u0628\u06CC\u0634\u062A\u0631 \u06A9\u0631\u062F\u0646 \u0632\u0648\u0645"

/** The zoom figure between the two buttons, which is the current magnification. */
private const val ZoomFigureDescriptionFa = "\u0628\u0632\u0631\u06AF\u200C\u0646\u0645\u0627\u06CC\u06CC"

/** Light: the exposure slider's own word. */
private const val ExposureLabelFa = "\u0646\u0648\u0631"

/** Manual light: the exposure slider as a screen reader names it. */
private const val ExposureDescriptionFa = "\u0646\u0648\u0631 \u062F\u0633\u062A\u06CC"