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
 * The window a camera published, read out of its `ZoomState`: the two multiplicative ratios
 * `getMinZoomRatio()` / `getMaxZoomRatio()` report, ordered here rather than trusted, because some
 * devices publish the pair the other way round and `coerceIn` throws when its low sits above its
 * high. There is no third parameter: the `minLinearZoom` figure this helper used to take was deleted
 * at `cd623ea`, and `ZoomState` in camera-core 1.5.0 offers no `getMinLinearZoom()` to read one from.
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

// ---- B-56: what the lens answered, said out loud ---------------------------------------------

/** Which lens control a sentence is about. "the camera failed" is nothing a user can act on. */
enum class CameraControlName { Zoom, Exposure }

/** B-56 - the two states a camera request's future can end in. */
sealed class CameraRequestAnswer {
    /** The lens took the value. There is nothing to say. */
    object Applied : CameraRequestAnswer()

    /**
     * The lens did not take it. A refused value and a dropped request land in the same state on
     * purpose: what the user has to know is that the figure on the screen is not the lens's figure.
     */
    data class Refused(val control: CameraControlName) : CameraRequestAnswer()
}

/**
 * B-56 - the answer one camera future gave.
 *
 * camera-core 1.5.0 does not throw at the call site when a value sits outside the window it published:
 * `ZoomControl` catches the `IllegalArgumentException` its own `ZoomStateImpl` throws and returns
 * `Futures.immediateFailedFuture`, and `ExposureControl` does the same for an index outside the range
 * (both read off the camera-camera2 1.5.0 bytecode). So
 * `runCatching { cameraControl.setZoomRatio(v) }` is always green - there is nothing there to catch -
 * and the refusal lands nowhere: not the screen, not the log, not a test.
 *
 * [cancelled] is folded into the same answer as [failed] on purpose. The screen's job in both cases is
 * identical - say that this control did not move - while the cause is not for the user, so it goes to
 * the log with the exception. Splitting the two states here would buy a second sentence nobody asked
 * for and one more branch no test could tell apart.
 */
fun cameraRequestAnswerOf(
    failed: Boolean,
    cancelled: Boolean,
    control: CameraControlName,
): CameraRequestAnswer =
    if (failed || cancelled) CameraRequestAnswer.Refused(control) else CameraRequestAnswer.Applied

/**
 * The sentence the user gets for [answer], or null when the lens took the value and there is nothing
 * to report.
 */
fun cameraNoticeFor(answer: CameraRequestAnswer): String? = when (answer) {
    CameraRequestAnswer.Applied -> null
    is CameraRequestAnswer.Refused -> "${cameraControlNameFa(answer.control)} $LensRefusedSuffixFa"
}

/** One camera sentence as the screen shows it: the lead-in the preview's own failure lines use. */
fun cameraNoticeFa(sentence: String): String = "$CameraErrorPrefixFa$sentence"

/**
 * "camera error: ". The preview's two older failure lines print this lead-in in their own literals;
 * this const is the copy the new refusal and read-failure sentences are built from, so the codepoints
 * for anything reaching `statusMessage` from [CameraRange] are in one place.
 */
const val CameraErrorPrefixFa = "\u062e\u0637\u0627\u06cc \u062f\u0648\u0631\u0628\u06cc\u0646: "

/**
 * B-56 - the number to show after a refusal: the one the lens reports it is actually sitting at, or
 * [promised] when the lens has not published a figure at all. The promised value is the fallback
 * because the alternative - leaving a number the lens never agreed to - is the defect this row is
 * filed about.
 */
fun <T> figureToShowAfterARefusal(promised: T, figureFromTheLens: T?): T = figureFromTheLens ?: promised

/** The word the screen uses for [control], the same one its own control already carries. */
fun cameraControlNameFa(control: CameraControlName): String = when (control) {
    CameraControlName.Zoom -> ZoomControlNameFa
    CameraControlName.Exposure -> ExposureControlNameFa
}

/** Magnification. Same codepoints as the zoom figure's own `contentDescription`. */
private const val ZoomControlNameFa = "\u0628\u0632\u0631\u06AF\u200C\u0646\u0645\u0627\u06CC\u06CC"

/** Manual light. Same codepoints as the exposure slider's own `contentDescription`. */
private const val ExposureControlNameFa = "\u0646\u0648\u0631 \u062F\u0633\u062A\u06CC"

/** "was not accepted", built from the two words already used elsewhere in this app. */
private const val LensRefusedSuffixFa = "\u067e\u0630\u06cc\u0631\u0641\u062a\u0647 \u0646\u0634\u062f"

// ---- B-57: each window read on its own, and the camera's own support flag --------------------

/**
 * B-57 - the sentence for a window the camera would not publish, naming the control that lost it. The
 * two reads used to sit in one caught block, so a throw in either left both windows at their defaults
 * - the zoom buttons grey, the slider grey - and nothing was said about either.
 */
fun cameraRangeNoticeFor(control: CameraControlName): String =
    "${cameraControlNameFa(control)} $RangeNotReadSuffixFa"

/**
 * B-57 - the light slider is live only while the camera itself says it supports manual exposure.
 *
 * The window alone cannot answer this. An unsupported camera may still publish a wide range (and did,
 * which is why the flag was asked for), and a supported one may publish an empty range - so gating on
 * `isAdjustable` alone shows either a slider that moves nothing or a disabled slider on a lens that
 * can do the job. The camera's own answer comes first; the range only decides whether there is travel.
 */
fun exposureSliderEnabled(supportedByCamera: Boolean, window: CameraExposureWindow): Boolean =
    supportedByCamera && window.isAdjustable

/**
 * B-57 - the one sentence the two window reads can owe, or null when both are answered and the light
 * control is really available.
 *
 * A read failure is named before anything else, because an unread window is a broken camera answer
 * while an empty one is a lens that simply has no manual light. [exposureSupportedByCamera] is the
 * camera's own flag rather than a guess from the range, and it is read as false when the read failed,
 * so a half-read camera never claims to support something it did not answer about.
 */
fun cameraWindowReadNotice(
    zoomReadFailed: Boolean,
    exposureReadFailed: Boolean,
    exposureSupportedByCamera: Boolean,
    exposureWindow: CameraExposureWindow,
): String? = when {
    zoomReadFailed -> cameraRangeNoticeFor(CameraControlName.Zoom)
    exposureReadFailed -> cameraRangeNoticeFor(CameraControlName.Exposure)
    !exposureSliderEnabled(exposureSupportedByCamera, exposureWindow) ->
        "${cameraControlNameFa(CameraControlName.Exposure)} $LensHasNoneSuffixFa"

    else -> null
}

/** "could not be read", the same words the shutter's own failure line uses. */
private const val RangeNotReadSuffixFa = "\u062e\u0648\u0627\u0646\u062f\u0647 \u0646\u0634\u062f"

/** "does not have", for a lens that answered and said it has no manual light. */
private const val LensHasNoneSuffixFa = "\u0646\u062f\u0627\u0631\u062f"