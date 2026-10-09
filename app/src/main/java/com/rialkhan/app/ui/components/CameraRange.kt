package com.rialkhan.app.ui.components

/**
 * B-48 - the two clampings the live viewfinder needs, with no CameraX type in this file at all.
 *
 * `ZoomState` and `ExposureState` are `androidx.camera.core` classes that only exist on a device,
 * so any arithmetic done directly on them is unjudgeable on a bare JVM: the one defect this file
 * exists to make judgeable is a value that leaves the range the camera itself published. Everything
 * here is therefore a total function over plain floats and ints, and the composable does nothing but
 * read `camera.cameraInfo.zoomState` / `camera.cameraInfo.exposureState` and hand the numbers over.
 *
 * Two rules hold throughout, and both are asserted in `CameraRangeTest`:
 *
 *  1. every value that reaches `setZoomRatio` or `setExposureCompensationIndex` is clamped into the
 *     range the camera reported, in whichever order the two ends arrive (some devices publish a
 *     reversed pair, and a `coerceIn` with a low above its high throws);
 *  2. a NaN scale factor - which a two-finger gesture really does produce when a pointer leaves the
 *     window mid-pinch - never reaches the camera as NaN. `coerceIn` lets NaN through untouched, so
 *     the NaN is caught before the clamp, not after it.
 *
 * Nothing here claims a device-specific figure: min/max zoom and min/max exposure index are read at
 * runtime from the bound camera and passed in.
 *
 * B-55 - the frame's own geometry lives at the bottom of this file for the same reason: whether a
 * guide rectangle fits inside a measured box is arithmetic, and the arithmetic is what was wrong. It
 * is a `CameraRange.kt` neighbour of the clamps rather than a Compose expression so that a bare JVM
 * can judge it; the composable only hands the box over and draws what comes back.
 */

/**
 * The zoom window a bound camera published, as the ratio range its `ZoomState` reported. The values are
 * ratios, because `ReceiptCameraPreview` hands them to `setZoomRatio`; the field names still say
 * LinearZoom, and that rename is deliberately left out of this rescue and recorded as a follow-up.
 */
data class CameraZoomWindow(
    val minLinearZoom: Float,
    val maxLinearZoom: Float,
)

/** The exposure window a bound camera published, as the compensation-index range the API takes. */
data class CameraExposureWindow(
    val minIndex: Int,
    val maxIndex: Int,
) {
    /** A camera with no manual exposure publishes an empty window; there is nothing to slide. */
    val isAdjustable: Boolean get() = maxIndex > minIndex
}

/**
 * The window a camera published, read out of its `ZoomState`. `minZoomRatio` and `maxZoomRatio` are
 * the multiplicative ratios from `ZoomState`; `minLinearZoom` is 1.0 on every zoom-capable device
 * and is passed in so a caller that knows otherwise is not overruled here.
 */
fun cameraZoomWindow(
    minZoomRatio: Float,
    maxZoomRatio: Float,
): CameraZoomWindow {
    val low = minOf(minZoomRatio, maxZoomRatio)
    val high = maxOf(minZoomRatio, maxZoomRatio)
    return CameraZoomWindow(minLinearZoom = low, maxLinearZoom = high)
}

/** The window a camera published, read out of its `ExposureState`. */
fun cameraExposureWindow(minIndex: Int, maxIndex: Int): CameraExposureWindow =
    CameraExposureWindow(minIndex = minOf(minIndex, maxIndex), maxIndex = maxOf(minIndex, maxIndex))

/**
 * [requested] forced into [window]. A NaN request becomes the bottom of the range rather than NaN,
 * because `coerceIn` passes NaN through and a NaN zoom ratio is not a value any camera accepts.
 */
fun clampLinearZoom(requested: Float, window: CameraZoomWindow): Float {
    // B-48 - the ends are ordered here, not only in `cameraZoomWindow`, because `CameraZoomWindow` is
    // a plain data class a caller can build the wrong way round, and `coerceIn` throws rather than
    // clamping when its low sits above its high.
    val low = minOf(window.minLinearZoom, window.maxLinearZoom)
    val high = maxOf(window.minLinearZoom, window.maxLinearZoom)
    if (requested.isNaN()) return low
    return requested.coerceIn(low, high)
}

/** True when [value] is a number a camera could be handed, rather than NaN or an infinity. */
fun isUsableZoom(value: Float): Boolean = !value.isNaN() && !value.isInfinite()

/**
 * [current] moved by [steps] button presses of [step] each, clamped back into [window].
 *
 * A non-positive [step] is treated as one step: a zero step would make the button look live while
 * the ratio never moved, which is the same defect as a disabled button wearing an enabled style.
 */
fun steppedLinearZoom(
    current: Float,
    steps: Int,
    window: CameraZoomWindow,
    step: Float = 0.2f,
): Float {
    val size = if (isUsableZoom(step) && step > 0f) step else DEFAULT_ZOOM_STEP
    return clampLinearZoom((if (isUsableZoom(current)) current else window.minLinearZoom) + steps * size, window)
}

/**
 * [current] after a pinch of [scaleFactor]. The factor is applied multiplicatively because that is
 * what a two-finger spread means; it is then clamped, so a fast pinch cannot ask for 40x on a camera
 * that stops at 2x.
 */
fun pinchedLinearZoom(current: Float, scaleFactor: Float, window: CameraZoomWindow): Float {
    if (!isUsableZoom(scaleFactor) || scaleFactor <= 0f) return clampLinearZoom(current, window)
    val base = if (isUsableZoom(current)) current else window.minLinearZoom
    return clampLinearZoom(base * scaleFactor, window)
}

/** The ratio a two-finger spread of [scaleFactor] should move by, before the camera's own clamp. */
fun pinchZoomIncrement(current: Float, scaleFactor: Float): Float =
    if (!isUsableZoom(scaleFactor) || !isUsableZoom(current)) 0f else current * (scaleFactor - 1f)

/** [requested] forced into [window]. The ends arrive in either order, so they are ordered here. */
fun clampExposureIndex(requested: Int, window: CameraExposureWindow): Int =
    requested.coerceIn(
        minOf(window.minIndex, window.maxIndex),
        maxOf(window.minIndex, window.maxIndex),
    )

/**
 * The compensation index a slider sitting at [fraction] of its travel should ask for.
 *
 * [fraction] is clamped to `0f..1f` first, so a drag that leaves the track cannot ask for an index
 * the camera never published; the window itself is clamped again by [clampExposureIndex].
 */
fun exposureIndexFromFraction(fraction: Float, window: CameraExposureWindow): Int {
    if (!window.isAdjustable) return window.minIndex
    val span = window.maxIndex - window.minIndex
    if (!isUsableZoom(fraction)) return window.minIndex
    val offset = Math.round(fraction.coerceIn(0f, 1f) * span)
    return clampExposureIndex(window.minIndex + offset, window)
}

/** Where the slider handle sits for [index], as a fraction of [window]'s travel. */
fun exposureFractionFromIndex(index: Int, window: CameraExposureWindow): Float {
    if (!window.isAdjustable) return 0f
    val span = window.maxIndex - window.minIndex
    return ((clampExposureIndex(index, window) - window.minIndex).toFloat() / span).coerceIn(0f, 1f)
}

/** One button press of exposure compensation, clamped back into [window]. */
fun steppedExposureIndex(current: Int, steps: Int, window: CameraExposureWindow, step: Int = 1): Int {
    val size = if (step != 0) step else 1
    return clampExposureIndex(current + steps * size, window)
}

/** A zoom ratio rendered for the user, e.g. `1.0` at the wide end and `2.5` at the telephoto end. */
fun formatZoomRatio(linearZoom: Float, digits: Int = 1): String {
    if (!isUsableZoom(linearZoom)) return "-"
    val places = digits.coerceIn(0, 3)
    var scale = 1
    repeat(places) { scale *= 10 }
    val rounded = Math.round(linearZoom * scale).toFloat() / scale
    return if (places == 0) rounded.toInt().toString() else rounded.toString()
}

/** The default size of one zoom button press, used when a caller passes a step that cannot work. */
const val DEFAULT_ZOOM_STEP: Float = 0.2f

// ---- B-55: the guide and the frame it has to fit inside --------------------------------------

/**
 * B-55 - the framing guide's own shape, kept as the ratio of the rectangle the guide has always
 * drawn (250 x 190). Only the ratio survives; the two absolute figures are what overflowed.
 */
const val FRAMING_GUIDE_ASPECT: Float = 1.3158f

/**
 * B-55 - the share of the picture box the guide may take. Below 1.0 on purpose: the notice strip is
 * drawn at the top of the same box, and a guide that reaches the edge is a guide under a banner.
 */
const val FRAMING_GUIDE_MARGIN: Float = 0.8f

/** The control block's rows, and the one figure each row demands from the frame. */
const val CAMERA_CONTROL_ROWS: Int = 3

/** The shortest line a control row may take. Mirrors `MinTouchTarget` in `theme/Dimens.kt`. */
const val CAMERA_CONTROL_TARGET_DP: Float = 48f

/** `Space.Small`, both between the control rows and between the picture and the block. Mirrors `Dimens.kt`. */
const val CAMERA_CONTROL_GAP_DP: Float = 8f

/**
 * B-55 - the shortest viewfinder a receipt can still be lined up in. The old frame left the picture
 * about 132dp tall, because nothing in the pinned height reserved room for the 160dp control block
 * that is stacked under the picture.
 */
const val CAMERA_VIEWFINDER_FLOOR_DP: Float = 250f

/** One side pair of the framing guide, in dp. */
data class CameraGuideSize(val width: Float, val height: Float)

/**
 * B-55 - the largest guide of shape [guideAspect] that still sits inside a box of
 * [boxWidth] x [boxHeight] dp, taking [margin] of that box.
 *
 * This is the whole answer to the row: the guide used to be a fixed `.size(width = 250.dp, height =
 * 190.dp)` drawn on a picture that the control block had shrunk to about 132dp, so the guide reached
 * past the live image and the controls landed on it. Measuring the guide from the box means the
 * rectangle cannot be bigger than the picture on either axis, whatever height the box ends up with -
 * including the smaller boxes a `weight(1f)` hands back when a row grows at a large font scale.
 *
 * Both inputs are made usable here rather than trusted: a box that is not a number (an infinite
 * height, which a scroll parent can give a `Box` that was never measured) yields a zero guide, which
 * draws nothing. A silent zero is the honest failure; a rectangle off the screen is the defect again.
 */
fun framingGuideSize(
    boxWidth: Float,
    boxHeight: Float,
    guideAspect: Float = FRAMING_GUIDE_ASPECT,
    margin: Float = FRAMING_GUIDE_MARGIN,
): CameraGuideSize {
    val width = if (isUsableZoom(boxWidth)) boxWidth.coerceAtLeast(0f) else 0f
    val height = if (isUsableZoom(boxHeight)) boxHeight.coerceAtLeast(0f) else 0f
    val share = if (isUsableZoom(margin)) margin.coerceIn(0f, 1f) else 1f
    val aspect =
        if (isUsableZoom(guideAspect) && guideAspect > 0f) guideAspect else FRAMING_GUIDE_ASPECT
    val roomW = width * share
    val roomH = height * share
    // Fit on both axes: whichever end binds first decides the other, so no axis can pass its box.
    val guideWidth = minOf(roomW, roomH * aspect)
    val guideHeight = if (guideWidth <= 0f) 0f else guideWidth / aspect
    return CameraGuideSize(width = guideWidth, height = guideHeight.coerceAtMost(roomH))
}

/**
 * B-55 - the height the block under the picture needs: [rows] targets of [target] dp with [gap]
 * between each pair. The gaps are `rows - 1` because `Arrangement.spacedBy` puts none before the
 * first row; counting [rows] of them makes the frame taller than the block it is reserving room for.
 */
fun cameraControlRowHeightDp(
    rows: Int = CAMERA_CONTROL_ROWS,
    target: Float = CAMERA_CONTROL_TARGET_DP,
    gap: Float = CAMERA_CONTROL_GAP_DP,
): Float {
    val count = rows.coerceAtLeast(1)
    return count * target + (count - 1) * gap.coerceAtLeast(0f)
}

/**
 * B-55 - the height the camera component as a whole has to be given, so that a viewfinder of at least
 * [viewfinder] dp survives *next to* the control block instead of being eaten by it. This is the
 * number `ScanScreen` must pass; the old pinned `300.dp` was smaller than floor + block + gap, which
 * is exactly how the guide came to overflow.
 */
fun receiptCameraFrameHeightDp(
    viewfinder: Float = CAMERA_VIEWFINDER_FLOOR_DP,
    rows: Int = CAMERA_CONTROL_ROWS,
    target: Float = CAMERA_CONTROL_TARGET_DP,
    gap: Float = CAMERA_CONTROL_GAP_DP,
    frameGap: Float = CAMERA_CONTROL_GAP_DP,
): Float = viewfinder.coerceAtLeast(0f) + frameGap.coerceAtLeast(0f) + cameraControlRowHeightDp(rows, target, gap)
