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