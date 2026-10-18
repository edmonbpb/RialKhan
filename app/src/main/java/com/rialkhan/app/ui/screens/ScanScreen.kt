package com.rialkhan.app.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.vision.AmountUnit
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.ReceiptReading
import com.rialkhan.app.domain.vision.VisionScanResult
import com.rialkhan.app.domain.vision.VisionUnavailableReason
import com.rialkhan.app.ui.camera.ReceiptCameraPreview
import com.rialkhan.app.ui.camera.uprightedBy
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.NoticeBanner
import com.rialkhan.app.ui.components.NoticeTone
import com.rialkhan.app.ui.components.PersianAmountCard
import com.rialkhan.app.ui.components.SectionCard
import com.rialkhan.app.ui.components.receiptCameraFrameHeightDp
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.ThemeColors
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.ImageEncoder
import com.rialkhan.app.util.voiceReadingMessageFa
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * PRD.md §4.1 / SPEC.md §2.1 / TEST_PLAN.md §2.1 — the receipt screen, driven by the vision engine.
 *
 * One engine call per frame: [MainViewModel.onVisionImage] owns the whole line, including the ML Kit
 * fallback, so this screen never asks two engines for the same picture. It only renders what comes
 * back, and every branch of [VisionScanResult] renders something readable — a missing key, a blocked
 * connection, a malformed model answer and a plain "no amount" each say why in Persian, with the
 * reading engine named out loud and a way to start clean again.
 *
 * The candidate list is no longer the primary decision (PRD.md §4.1 «حذف اعداد متفرقه و کاندیدا»);
 * it stays only where the offline engine really is unsure, because there it is what keeps the
 * screen usable. Nothing here claims accurate Persian OCR offline: [ReceiptVisionScanner]'s own
 * `limitationsFa` are printed instead of an accuracy promise.
 *
 * The 760.dp body cap is applied by `MainActivity` (SPEC.md §4.1), so every block here is
 * `fillMaxWidth()` and centred inside that cap rather than capping again.
 */
@Composable
fun ScanScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val isVisionScanning by viewModel.isVisionScanning.collectAsStateWithLifecycle()
    val visionResult by viewModel.visionResult.collectAsStateWithLifecycle()
    val ocrResult by viewModel.ocrResult.collectAsStateWithLifecycle()
    val selectedCandidate by viewModel.selectedCandidate.collectAsStateWithLifecycle()
    val conversionResult by viewModel.manualConversionResult.collectAsStateWithLifecycle()
    // What the last read-aloud attempt ended as. The card renders a sentence from it whenever the
    // reading did not happen, so a silent refusal cannot look like a press that did nothing.
    val readingOutcome by viewModel.speechHelper.readingOutcome.collectAsStateWithLifecycle()

    var torchOn by remember { mutableStateOf(false) }
    var isPreparingImage by remember { mutableStateOf(false) }
    var isListingLocalNumbers by remember { mutableStateOf(false) }

    /**
     * T-11 — PRD.md §4.1 promised camera scanning, but nothing in the app ever asked for CAMERA:
     * [ReceiptCameraPreview] could only print its red "give the permission" banner above a shutter
     * that the missing grant itself had disabled. The state is local on purpose, exactly like the
     * microphone's in `AssistantScreen`, because a permission the screen owns is a permission the
     * screen can re-read the moment the dialog or the settings page closes.
     */
    val activity = context as? Activity
    var cameraGranted by remember { mutableStateOf(cameraIsGranted(context)) }
    var cameraRationaleAvailable by remember { mutableStateOf<Boolean?>(null) }
    val cameraAction = cameraPermissionActionOf(cameraGranted, cameraRationaleAvailable)

    /**
     * The frame the last capture produced. The offline case needs it a second time: the vision
     * scanner returns the local *amount* but not the local *rival numbers*, and the candidate list
     * has to come from the same engine that produced the amount.
     */
    var lastFrame by remember { mutableStateOf<Bitmap?>(null) }
    // The capture's own JPEG bytes, kept beside the frame so the stored picture is the picture that
    // produced this number at the sensor's detail rather than at the model's 1200px ceiling.
    var lastArchive by remember { mutableStateOf<ByteArray?>(null) }

    val reading = visionResult?.reportedReading()
    val candidates = ocrResult?.allCandidates.orEmpty()

    // TEST_PLAN.md §2.1 — rivals are hidden on a decisive reading and surface only for the local
    // engine, which genuinely is not sure between the numbers it found.
    val showCandidates = reading?.engine == ReadingEngine.LocalMlKit && candidates.size > 1

    /**
     * T-4 — the unit the engines could not decide, and the user's answer to exactly that question.
     * «نامشخص» is not «ریال»: nothing is multiplied, and nothing is stored, until someone says which
     * unit this receipt was printed in. Reset with the reading (and with a new picked number), so an
     * answer given for one receipt cannot leak into the next one.
     */
    var declaredUnitToman by remember(reading, selectedCandidate) { mutableStateOf<Boolean?>(null) }

    val headline = remember(reading, selectedCandidate, conversionResult, showCandidates, declaredUnitToman, visionResult) {
        buildScanHeadline(
            reading = reading,
            picked = if (showCandidates) selectedCandidate else null,
            pickedConversion = conversionResult,
            declaredUnitToman = declaredUnitToman,
            visionResult = visionResult,
        )
    }

    /** The single entry point for the shutter button and the gallery picker: one engine, one frame. */
    fun readFrame(bitmap: Bitmap, rotationDegrees: Int = 0, archiveJpeg: ByteArray? = null) {
        // The state delegates are read rather than `isBusy`, so a captured lambda still sees whether
        // a reading is in flight; `MainViewModel.onVisionImage` drops a frame while one is running.
        if (isVisionScanning || isPreparingImage) {
            scope.launch { snackbarHostState.showSnackbar(BusyAlreadyReadingFa) }
            return
        }
        lastFrame = bitmap
        // The stored picture has to be the picture that produced this reading. A gallery pick carries
        // no capture bytes, so it clears them: keeping the previous shot's archive would attach a
        // photo to a row that never saw it.
        lastArchive = archiveJpeg
        // A re-scan starts clean: the stale candidate list goes before the new reading arrives.
        viewModel.onOcrResult(null)
        viewModel.onVisionImage(bitmap, rotationDegrees)
    }

    LaunchedEffect(visionResult) {
        val frame = lastFrame
        val local = reading?.takeIf { it.engine == ReadingEngine.LocalMlKit }
        if (frame == null || local == null || local.alternativeNumberCount == 0 || candidates.isNotEmpty()) {
            return@LaunchedEffect
        }
        isListingLocalNumbers = true
        try {
            viewModel.onOcrResult(viewModel.ocrProcessor.processBitmap(frame))
        } catch (error: Exception) {
            snackbarHostState.showSnackbar(LocalNumberListFailedFa)
        } finally {
            isListingLocalNumbers = false
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (isVisionScanning || isPreparingImage) {
            scope.launch { snackbarHostState.showSnackbar(BusyAlreadyReadingFa) }
            return@rememberLauncherForActivityResult
        }
        isPreparingImage = true
        scope.launch {
            val frame = withContext(Dispatchers.IO) { decodeReceiptFromUri(context, uri) }
            isPreparingImage = false
            if (frame != null) readFrame(frame) else snackbarHostState.showSnackbar(GalleryDecodeFailedFa)
        }
    }

    // T-11 — the same contract the microphone uses: ask through the system dialog, then believe the
    // answer. A denial is read back from `shouldShowRequestPermissionRationale`, which is the only
    // thing that tells this screen whether the OS is still willing to show the dialog at all.
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
        cameraRationaleAvailable = if (granted) {
            null
        } else {
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
        }
        if (!granted) scope.launch { snackbarHostState.showSnackbar(CameraPermissionRefusedFa) }
    }

    // The settings page is launched for a result, not fire-and-forget: coming back from it is the
    // one moment the grant can change with no dialog ever appearing, so it gets re-read.
    val appSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        cameraGranted = cameraIsGranted(context)
        if (cameraGranted) scope.launch { snackbarHostState.showSnackbar(CameraPermissionGrantedFa) }
    }

    fun openCameraAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        )
        // A ROM that has no per-app page must take the screen down no more than a dead sensor may.
        try {
            appSettingsLauncher.launch(intent)
        } catch (error: Exception) {
            scope.launch { snackbarHostState.showSnackbar(AppSettingsPageFailedFa) }
        }
    }

    /**
     * B-47 — whether the viewfinder is the thing the user is actually looking at.
     *
     * The sensor is bound on this answer alone. While an engine is reading the last frame, while a
     * gallery picture is being decoded, or while the result card is on screen, nobody is framing a
     * receipt, and holding the camera open through all three is what left the owner's torch burning
     * on a tab he had already left. The result card is the case the row was filed about: it covers
     * the lower half of the screen and the preview behind it is dead weight.
     *
     * Every term is a state this screen already keeps, so nothing new has to be maintained to keep
     * the two answers in step.
     */
    val cameraActive = !isVisionScanning &&
        !isPreparingImage &&
        !isListingLocalNumbers &&
        visionResult == null &&
        ocrResult == null

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Box(modifier = modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.backgroundGradient)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.XL, vertical = Space.X2L),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.Small),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DocumentScanner,
                        contentDescription = "اسکن رسید",
                        tint = palette.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = "اسکن رسید",
                        fontSize = fs(22),
                        fontWeight = FontWeight.Bold,
                        color = palette.onBackground,
                    )
                }

                Spacer(modifier = Modifier.height(Space.Micro))
                Text(
                    text = "رسید را در کادر قرار دهید یا از گالری انتخاب کنید",
                    fontSize = fs(13),
                    color = palette.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = fs(20),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(Space.XL))

                // B-38 - the answer a press produces is composed BEFORE the viewfinder, not under
                // it. The column used to open with the title, a 418dp camera frame and the gallery
                // card, so on the short screen this row measured, every result banner landed below
                // the fold and one press changed nothing the user could see. The scroll-anchor pair
                // in ScrollAnchor.kt cannot answer for this screen: anchoredScrollOffset()
                // deliberately leaves the offset alone while the user is at the top, and a shutter
                // press always happens at the top. So the banners move instead of the scroll, which
                // is what the register asks for: one press, no scroll, the message is visible.
                // The busy strips travel with the outcome, so the press answers while it is still
                // reading rather than only once the reading is off the fold.
                if (isVisionScanning) BusyStrip(BusyVisionReadingFa)
                if (isPreparingImage) BusyStrip(BusyPreparingImageFa)
                if (isListingLocalNumbers) BusyStrip(BusyLocalNumbersFa)

                Spacer(modifier = Modifier.height(Space.X2L))

                visionResult?.let { result ->
                    VisionOutcome(
                        result = result,
                        reading = reading,
                        headline = headline,
                        showCandidates = showCandidates,
                        candidates = candidates,
                        selected = selectedCandidate,
                        declaredUnitToman = declaredUnitToman,
                        onUnitChosen = { declaredUnitToman = it },
                        onSelectCandidate = { viewModel.selectCandidate(it) },
                        // T-14 — PRD §4.4 says chime-first for every spoken reading, and the manual
                        // screen already does exactly that. The scan path called the bare `speak()`, so
                        // the two frequencies that tell a blind or distracted user «a reading is about to
                        // start» were missing on the one screen where the amount arrives unexpectedly.
                        onSpeak = { text -> viewModel.speechHelper.speakCloudFirst(text) },
                        speakNoticeFa = voiceReadingMessageFa(readingOutcome),
                        onGoTo = { screen -> viewModel.setScreen(screen) },
                        onRescan = {
                            viewModel.clearVisionResult()
                            viewModel.onOcrResult(null)
                        },
                    )

                    Spacer(modifier = Modifier.height(Space.XL))

                    Button(
                        onClick = {
                            val amount = headline ?: return@Button
                            // T-4 — an undecided unit is not a savable reading. The stored row would
                            // carry a Rial figure the machine never earned, and history is where a
                            // ten-times error keeps being read aloud.
                            // The same lock covers a figure that only exists because the cloud answer
                            // was refused: it stays on screen and stays labelled, but the local
                            // fallback's number is not a number the cloud engine stood behind.
                            if (amount.unitNeedsAChoice || amount.cameFromARefusedReading) return@Button
                            scope.launch {
                                // The frame the scanner just read is stored beside the row, at the same
                                // 1200 px the vision model saw, so the picture in Drive is the picture
                                // that produced this number — not a second, differently-cropped encode.
                                viewModel.persistHistoryItem(
                                    amount.conversion.toHistoryItemEntity(
                                        type = HistoryItemEntity.TYPE_SCAN,
                                        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
                                        notes = amount.notesFa,
                                        rawInput = amount.conversion.rialAmount.toString(),
                                    ),
                                    frame = lastFrame,
                                    archiveJpeg = lastArchive,
                                )
                                // The field is fed the Rial figure itself, never a formatted string.
                                viewModel.setManualAmountFromRial(amount.conversion.rialAmount)
                                snackbarHostState.showSnackbar(SavedToHistoryFa)
                            }
                        },
                        enabled = headline != null &&
                            !headline.unitNeedsAChoice &&
                            !headline.cameFromARefusedReading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                        shape = RoundedCornerShape(Radius.Large),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primary,
                            contentColor = palette.onPrimary,
                            disabledContainerColor = palette.primary.copy(alpha = 0.25f),
                            disabledContentColor = palette.onSurfaceVariant,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = "ذخیره در تاریخچه",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(Space.Small))
                        Text(
                            text = if (headline?.unitNeedsAChoice == true) SaveNeedsUnitFa else SaveFa,
                            fontSize = fs(16),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                ReceiptCameraPreview(
                    // B-47 — this used to be the constant `true`, which held the sensor open for the
                    // whole life of the tab, including while the result card was up. The answer now
                    // comes from the state the screen already keeps, so binding follows the viewfinder.
                    active = cameraActive,
                    // Read here rather than inside the preview, so binding the sensor follows the same
                    // answer the button below is acting on.
                    granted = cameraGranted,
                    torchOn = torchOn,
                    onTorchChanged = { torchOn = it },
                    // The helper hands over an upright frame, so the residual rotation is zero and
                    // both the model and the local engine see the same picture the user saw. The
                    // capture's own JPEG rides through the same single entry point as the frame, so
                    // the stored picture and the reading always come from one shutter press.
                    onCaptured = { bitmap, archiveJpeg ->
                        readFrame(bitmap, rotationDegrees = 0, archiveJpeg = archiveJpeg)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        // B-55 — this used to be pinned at a flat 300 of height. The component is the
                        // picture *plus* a control block of three 48dp rows with 8dp between them, so
                        // that pin left the viewfinder about 132dp and the framing guide stuck out of
                        // it. The figure now comes from the same arithmetic the rows use: a 250dp
                        // viewfinder floor, the block, and the gap between the two = 418dp.
                        .height(receiptCameraFrameHeightDp().dp),
                )

                Spacer(modifier = Modifier.height(Space.Large))

                if (cameraAction != CameraPermissionAction.None) {
                    CameraPermissionGate(
                        action = cameraAction,
                        onRequest = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        onOpenSettings = { openCameraAppSettings() },
                    )
                    Spacer(modifier = Modifier.height(Space.Large))
                }

                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = MinTouchTarget)
                        .clickable { galleryLauncher.launch("image/*") },
                    backgroundColor = palette.glassBackground,
                    borderColor = palette.glassBorder,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Space.Large, vertical = Space.Medium),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "انتخاب از گالری",
                            tint = palette.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(Space.Medium))
                        Text(
                            text = "انتخاب تصویر رسید از گالری",
                            fontSize = fs(15),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Space.X2L))

                // B-38 - the idle hint stays below the viewfinder on purpose: it is not the answer
                // to a press, and hoisting it would push the 418dp frame - and the capture row
                // inside it - down by the hint's own height on exactly the screens this row says
                // are already too short.
                if (visionResult == null) IdleScanCard()
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(Space.Medium),
            )
        }
    }
}

@Composable
private fun BusyStrip(text: String) {
    val palette = LocalThemeColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.Large),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            color = palette.primary,
            strokeWidth = 2.dp,
        )
        Spacer(modifier = Modifier.width(Space.Small))
        Text(
            text = text,
            color = palette.onSurfaceVariant,
            fontSize = fs(13),
            lineHeight = fs(19),
        )
    }
}

@Composable
private fun IdleScanCard() {
    val palette = LocalThemeColors.current
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        backgroundColor = palette.surface.copy(alpha = 0.35f),
        borderColor = palette.outline.copy(alpha = 0.2f),
    ) {
        Text(
            text = IdleHintFa,
            modifier = Modifier
                .fillMaxWidth()
                .padding(Space.X2L),
            fontSize = fs(14),
            color = palette.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = fs(22),
        )
    }
}

/**
 * T-11 — the control the screen never had: one real, tappable button in front of the banner. It
 * opens the system dialog while the OS is still willing to show it, and the app's own settings page
 * once a denial has closed the dialog for good. Nothing is claimed here: with the grant missing the
 * shutter stays disabled and the reason stays on screen.
 */
@Composable
private fun CameraPermissionGate(
    action: CameraPermissionAction,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalThemeColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        NoticeBanner(text = cameraPermissionNoticeFa(action), tone = NoticeTone.Blocked)
        Button(
            onClick = {
                if (action == CameraPermissionAction.OpenSettings) onOpenSettings() else onRequest()
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = MinTouchTarget),
            shape = RoundedCornerShape(Radius.Large),
            colors = ButtonDefaults.buttonColors(
                containerColor = palette.primary,
                contentColor = palette.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.CameraAlt,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(Space.Small))
            Text(
                text = cameraPermissionLabelFa(action),
                fontSize = fs(15),
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                lineHeight = fs(21),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Everything the screen says about one finished scan. The failure wording comes from the scanner's
 * own maps, so a failure is reported as a failure and never folded into an empty success.
 */
@Composable
private fun VisionOutcome(
    result: VisionScanResult,
    reading: ReceiptReading?,
    headline: ScanHeadline?,
    showCandidates: Boolean,
    candidates: List<OcrCandidate>,
    selected: OcrCandidate?,
    declaredUnitToman: Boolean?,
    onUnitChosen: (Boolean) -> Unit,
    onSelectCandidate: (OcrCandidate) -> Unit,
    onSpeak: (String) -> Unit,
    speakNoticeFa: String?,
    onGoTo: (AppScreen) -> Unit,
    onRescan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.Medium),
    ) {
        result.failureFa()?.let { failure ->
            NoticeBanner(text = failure.headerFa, tone = failure.tone)
            failure.messageFa?.let { NoticeBanner(text = it, tone = NoticeTone.Idle) }
            failure.detailFa?.let { NoticeBanner(text = it, tone = NoticeTone.Warn) }
            if (reading != null) {
                NoticeBanner(text = FallbackReadingFa, tone = NoticeTone.Warn)
            }
            val label = failure.actionFa
            val target = failure.actionTarget
            if (label != null && target != null) {
                ScreenButton(label = label, onClick = { onGoTo(target) })
            }
        }

        if (result is VisionScanResult.MalformedModelOutput && result.raw.isNotBlank()) {
            RawTextPanel(title = ModelRawTitleFa, text = result.raw)
        }

        if (result is VisionScanResult.NoAmountFound) {
            Text(
                text = "$EngineLabelFa: ${result.engine.labelFa}",
                fontSize = fs(13),
                color = palette.onSurface,
                lineHeight = fs(21),
                modifier = Modifier.fillMaxWidth(),
            )
            // TEST_PLAN.md §2.3 — the offline dead end still shows what it did see, and says plainly
            // that the offline engine reads Latin glyphs and can miss a Persian amount entirely.
            if (result.engine == ReadingEngine.LocalMlKit) {
                NoticeBanner(text = OfflineLimitationFa, tone = NoticeTone.Warn)
            }
            if (result.rawText.isNotBlank()) {
                RawTextPanel(title = RawTextTitleFa, text = result.rawText)
            }
            ScreenButton(label = ManualInputFa, onClick = { onGoTo(AppScreen.MANUAL) })
        }

        headline?.let { amount ->
            amount.environmentalObstacle?.let { obstacle ->
                NoticeBanner(
                    text = "هشدار کیفیت تصویر: $obstacle",
                    tone = NoticeTone.Warn,
                )
            }
            speakNoticeFa?.let { notice ->
                NoticeBanner(text = notice, tone = NoticeTone.Blocked)
            }
            SectionCard(
                title = amount.labelFa,
                subtitle = "$EngineLabelFa: ${amount.engineLabelFa}",
            ) {
                BadgeRow(amount.unitBadgeFa)
                PersianAmountCard(
                    result = amount.conversion,
                    palette = palette,
                    warning = amount.reportedUnitNoticeFa,
                    onSpeak = onSpeak,
                )
                // T-4 — an undecided unit is asked, not assumed, and the answer stays changeable.
                // Until it is answered the figure below is the printed number only, and the save
                // control stays out of reach.
                if (amount.unitIsUndecided) {
                    UnitChoiceRow(declaredUnitToman = declaredUnitToman, onUnitChosen = onUnitChosen)
                }
                // The few fields the engine is allowed to name beside the amount; each one wraps, so
                // none of them is a fixed-height row that clips at 130% font scale.
                reading?.let { receipt ->
                    MetaRow(StoreLabelFa, receipt.storeName)
                    MetaRow(TrackingLabelFa, receipt.trackingCode)
                    MetaRow(DateTimeLabelFa, receipt.dateTime)
                }
            }
        }

        reading?.takeIf { it.rawText.isNotBlank() }?.let { receipt ->
            RawTextPanel(title = RawTextTitleFa, text = receipt.rawText)
        }

        reading?.let { receipt ->
            (receipt.limitationsFa + unverifiedFieldCaveatsFa(receipt))
                .takeIf { it.isNotEmpty() }?.let { LimitationsPanel(it) }
        }

        if (showCandidates) {
            SectionCard(title = CandidatesTitleFa, subtitle = CandidatesNoteFa) {
                CandidateChips(
                    candidates = candidates,
                    selected = selected,
                    onSelect = onSelectCandidate,
                )
            }
        }

        ScreenButton(label = RescanFa, onClick = onRescan)
    }
}

@Composable
private fun BadgeRow(text: String?) {
    if (text == null) return
    val palette = LocalThemeColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(Radius.Small))
            .background(palette.primary.copy(alpha = 0.16f))
            .padding(horizontal = Space.Medium, vertical = Space.Small),
    ) {
        Text(
            text = text,
            fontSize = fs(12),
            fontWeight = FontWeight.Medium,
            color = palette.primary,
            lineHeight = fs(18),
        )
    }
}

/**
 * The one question the engines are not allowed to answer for the user: which unit this receipt was
 * printed in. Both answers are on screen at once, each at least [MinTouchTarget] tall, and the one
 * already chosen is filled so a wrong tap is visible and correctable. Nothing here is multiplied
 * until a tap happens — see [buildScanHeadline].
 */
@Composable
private fun UnitChoiceRow(
    declaredUnitToman: Boolean?,
    onUnitChosen: (Boolean) -> Unit,
) {
    val palette = LocalThemeColors.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        NoticeBanner(text = UnitUndecidedQuestionFa, tone = NoticeTone.Warn)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.Small),
        ) {
            UnitChoiceButton(
                label = UnitChoiceTomanFa,
                chosen = declaredUnitToman == true,
                onClick = { onUnitChosen(true) },
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            UnitChoiceButton(
                label = UnitChoiceRialFa,
                chosen = declaredUnitToman == false,
                onClick = { onUnitChosen(false) },
                palette = palette,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun UnitChoiceButton(
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
    palette: ThemeColors,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (chosen) palette.primary else palette.surface.copy(alpha = 0.55f),
            contentColor = if (chosen) palette.onPrimary else palette.onSurface,
        ),
    ) {
        Text(
            text = label,
            fontSize = fs(13),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = fs(19),
        )
    }
}

/** One named field of the reading. A field the engine did not find is not rendered as an empty row. */
@Composable
private fun MetaRow(labelFa: String, value: String?) {
    if (value.isNullOrBlank()) return
    val palette = LocalThemeColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        Text(
            text = "$labelFa:",
            fontSize = fs(12),
            color = palette.onSurfaceVariant,
            lineHeight = fs(18),
        )
        Text(
            text = value,
            fontSize = fs(13),
            fontWeight = FontWeight.Medium,
            color = palette.onSurface,
            lineHeight = fs(20),
            textAlign = TextAlign.Start,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun LimitationsPanel(items: List<String>) {
    val palette = LocalThemeColors.current
    SectionCard(title = LimitationsTitleFa) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(Space.Small),
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = Space.Micro)
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(palette.warningColor),
                )
                Text(
                    text = item,
                    fontSize = fs(12),
                    color = palette.onSurface,
                    lineHeight = fs(19),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** TEST_PLAN.md §2.2 — the whole extracted text, line by line, with a copy control that answers. */
@Composable
private fun RawTextPanel(title: String, text: String) {
    val palette = LocalThemeColors.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copied by remember(text) { mutableStateOf(false) }
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    SectionCard(
        title = title,
        action = {
            IconButton(
                modifier = Modifier.size(MinTouchTarget),
                onClick = {
                    clipboard.setText(AnnotatedString(text))
                    copied = true
                    scope.launch {
                        delay(2400)
                        copied = false
                    }
                },
            ) {
                Icon(
                    imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                    contentDescription = if (copied) CopiedFeedbackFa else CopyActionFa,
                    tint = if (copied) palette.primary else palette.onSurfaceVariant,
                )
            }
        },
    ) {
        if (copied) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.Small),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = palette.successColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = CopiedFeedbackFa,
                    fontSize = fs(12),
                    fontWeight = FontWeight.Medium,
                    color = palette.successColor,
                )
            }
        }
        if (lines.isEmpty()) {
            Text(
                text = EmptyTextFa,
                fontSize = fs(12),
                color = palette.onSurfaceVariant,
                lineHeight = fs(19),
            )
        } else {
            lines.forEach { line ->
                Text(
                    text = line,
                    fontSize = fs(13),
                    color = palette.onSurface,
                    lineHeight = fs(21),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ScreenButton(label: String, onClick: () -> Unit) {
    val palette = LocalThemeColors.current
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(Radius.Medium),
    ) {
        Text(
            text = label,
            fontSize = fs(14),
            fontWeight = FontWeight.Bold,
            color = palette.primary,
            textAlign = TextAlign.Center,
            lineHeight = fs(20),
        )
    }
}

/**
 * The fallback affordance, kept for the offline engine only (PRD.md §4.1). Every chip is at least
 * [MinTouchTarget] tall and the number wraps rather than clips, because this list is what keeps an
 * offline scan usable when the machine is not sure.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CandidateChips(
    candidates: List<OcrCandidate>,
    selected: OcrCandidate?,
    onSelect: (OcrCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.Small),
        verticalArrangement = Arrangement.spacedBy(Space.Small),
    ) {
        candidates.forEach { candidate ->
            val isSelected = selected == candidate
            Column(
                modifier = Modifier
                    .heightIn(min = MinTouchTarget)
                    .clip(RoundedCornerShape(Radius.Medium))
                    .background(
                        if (isSelected) palette.primary else palette.surface.copy(alpha = 0.5f),
                    )
                    .border(
                        1.dp,
                        if (isSelected) palette.primary else palette.outline.copy(alpha = 0.4f),
                        RoundedCornerShape(Radius.Medium),
                    )
                    .clickable { onSelect(candidate) }
                    .padding(horizontal = Space.Medium, vertical = Space.Small),
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    // B-22 — the paper decides its own group separator: FORMATTED_AMOUNT_REGEX
                    // (ReceiptOcrProcessor.kt:46) admits U+002C, U+060C and a space, and `formattedText`
                    // is that span verbatim, so displaying it puts a mark the app never chose on a money
                    // figure — and toPersianGrouping maps U+002C only, so two of the three styles stay
                    // non-Persian. The chip shows the amount the parser read instead. Display only: the
                    // candidate amount, its unit, the score and the selection are untouched.
                    text = PersianNumberUtil.toPersianAmount(candidate.amount),
                    fontSize = fs(14),
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) palette.onPrimary else palette.onSurface,
                    lineHeight = fs(20),
                )
                candidate.label?.takeIf { it.isNotBlank() }?.let { label ->
                    Text(
                        text = label,
                        fontSize = fs(10),
                        color = if (isSelected) palette.onPrimary.copy(alpha = 0.85f)
                        else palette.onSurfaceVariant,
                        lineHeight = fs(14),
                    )
                }
            }
        }
    }
}

/**
 * The one amount the screen announces: the model's decision, or the number the user picked.
 *
 * [unitIsUndecided] is the honest third state — the engine did not name the unit — and
 * [unitNeedsAChoice] adds the user's silence to it. While that holds, [conversion] is only the
 * printed figure read as Rial, the badge says «نامشخص», and the save control stays disabled.
 */
private data class ScanHeadline(
    val conversion: ConversionResult,
    val labelFa: String,
    val engineLabelFa: String,
    val unitBadgeFa: String,
    val reportedUnitNoticeFa: String?,
    val notesFa: String,
    val unitIsUndecided: Boolean,
    val unitNeedsAChoice: Boolean,
    /**
     * True when this figure exists only because the cloud answer was REFUSED and the local fallback
     * filled the gap. The figure stays on screen and stays labelled by the engine that produced it;
     * what must not happen is a save, because history is where a ten-times error gets read aloud later.
     */
    val cameFromARefusedReading: Boolean = false,
    val environmentalObstacle: String? = null,
)

private fun buildScanHeadline(
    reading: ReceiptReading?,
    picked: OcrCandidate?,
    pickedConversion: ConversionResult?,
    declaredUnitToman: Boolean?,
    visionResult: VisionScanResult?,
): ScanHeadline? = when {
    picked != null && pickedConversion != null -> {
        val reportedUnitFa = picked.currencyUnit?.trim()?.takeIf { it.isNotEmpty() }
        val reportedIsToman = reportedUnitFa?.contains(TomanUnitFa) == true
        val reportedIsRial = reportedUnitFa?.contains(RialUnitFa) == true
        // A candidate with no unit word is an undecided candidate: [MainViewModel.selectCandidate]
        // folds that null into Rial, so the Toman answer is applied to the printed number here and
        // the stored row is the one the user actually confirmed.
        val unitWasReported = reportedIsToman || reportedIsRial
        val unitIsToman = if (unitWasReported) reportedIsToman else declaredUnitToman == true
        val conversion = if (!unitWasReported && unitIsToman) {
            PersianNumberUtil.convertRialToToman(picked.amount * 10L)
        } else {
            pickedConversion
        }
        ScanHeadline(
            conversion = conversion,
            labelFa = HeadlinePickedFa,
            engineLabelFa = ReadingEngine.LocalMlKit.labelFa,
            unitBadgeFa = unitBadgeFa(reportedUnitFa, if (unitWasReported) null else declaredUnitToman),
            reportedUnitNoticeFa = when {
                unitWasReported && unitIsToman -> TomanReportedNoticeFa
                unitWasReported -> null
                else -> chosenUnitNotice(declaredUnitToman)
            },
            notesFa = "$HistoryNotesPrefixFa$OfflineEngineLabelFa" +
                declaredUnitNote(unitWasReported, declaredUnitToman),
            unitIsUndecided = !unitWasReported,
            unitNeedsAChoice = !unitWasReported && declaredUnitToman == null,
            cameFromARefusedReading = visionResult?.headlineCameFromARefusal() == true,
        )
    }

    reading != null -> {
        val unitWasReported = !reading.unitIsUnknown
        val unitIsToman = if (unitWasReported) reading.amountMayBeToman else declaredUnitToman == true
        ScanHeadline(
            conversion = PersianNumberUtil.convertRialToToman(reading.amountAsRial(unitIsToman)),
            labelFa = HeadlineMainFa,
            engineLabelFa = reading.engine.labelFa,
            unitBadgeFa = unitBadgeFa(reading.reportedUnitFa, if (unitWasReported) null else declaredUnitToman),
            reportedUnitNoticeFa = when {
                unitWasReported && unitIsToman -> TomanReportedNoticeFa
                unitWasReported -> null
                else -> chosenUnitNotice(declaredUnitToman)
            },
            notesFa = buildString {
                append(HistoryNotesPrefixFa)
                append(reading.engine.labelFa)
                reading.storeName?.let { append(" — $it") }
                append(declaredUnitNote(unitWasReported, declaredUnitToman))
            },
            unitIsUndecided = !unitWasReported,
            unitNeedsAChoice = !unitWasReported && declaredUnitToman == null,
            cameFromARefusedReading = visionResult?.headlineCameFromARefusal() == true,
            environmentalObstacle = reading.environmentalObstacle,
        )
    }

    else -> null
}

/** The badge line. An unanswered unit is printed as unanswered, never as a silent «ریال». */
private fun unitBadgeFa(reportedUnitFa: String?, declaredUnitToman: Boolean?): String = when {
    declaredUnitToman == true -> "$ChosenUnitFa: $TomanUnitFa"
    declaredUnitToman == false -> "$ChosenUnitFa: $RialUnitFa"
    else -> "$ReportedUnitFa: ${reportedUnitFa ?: UnknownUnitFa}"
}

/** What the screen says about the unit once the user named it (and while they have not). */
private fun chosenUnitNotice(declaredUnitToman: Boolean?): String = when (declaredUnitToman) {
    true -> TomanChosenNoticeFa
    false -> RialChosenNoticeFa
    null -> UnitUndecidedNoticeFa
}

/** A history note that records a human answer; nothing is appended when the engine was sure. */
private fun declaredUnitNote(unitWasReported: Boolean, declaredUnitToman: Boolean?): String = when {
    unitWasReported || declaredUnitToman == null -> ""
    declaredUnitToman -> "$UnitChosenNoteFa$TomanUnitFa"
    else -> "$UnitChosenNoteFa$RialUnitFa"
}

/**
 * SPEC.md §2.1 — the reading shown as the decisive amount: the model's own, or the local engine's
 * when the model failed and the scanner carried a fallback. A fallback stays labelled by its engine
 * so the screen never says "Google read this" about a local number.
 */
private fun VisionScanResult.reportedReading(): ReceiptReading? = when (this) {
    is VisionScanResult.Recognised -> reading
    is VisionScanResult.VisionUnavailable -> (localFallback as? VisionScanResult.Recognised)?.reading
    is VisionScanResult.MalformedModelOutput -> (localFallback as? VisionScanResult.Recognised)?.reading
    is VisionScanResult.NoAmountFound -> null
}

/**
 * True when the number on screen is not the cloud's own reading but the local fallback the scanner
 * carried after REFUSING the model's figure. The figure itself stays on screen and stays labelled by
 * its own engine; what must not happen is a save, because history is where a ten-times error gets read
 * aloud later. Sliced on its own, this is the whole rule: no headline from a refusal is savable.
 *
 * Only [VisionScanResult.MalformedModelOutput] counts as a refusal. [VisionScanResult.VisionUnavailable]
 * does NOT: no key and no network refused nothing, there simply was no answer, and locking those would
 * dead-end an offline scan the user can still read correctly from the local engine. Caught by the
 * read-only review of 76ff99c, which found the first version of this rule too broad.
 */
private fun VisionScanResult.headlineCameFromARefusal(): Boolean =
    this is VisionScanResult.MalformedModelOutput && reportedReading() != null

/**
 * [ReceiptReading.amountRial] is the number the engine *reported*, deliberately un-converted. A
 * receipt written in Toman is ten times smaller in Rial figures, so the multiplication happens here
 * and is said out loud — the same 10x class of money error the candidate path fixed in the view model.
 *
 * The caller decides [unitIsToman] and only ever gets it from a unit the engine named or a unit the
 * user chose. An undecided unit is never silently multiplied and never silently left alone: the
 * screen asks (see [UnitChoiceRow]) and the raw figure is shown as what it is, a printed number.
 */
private fun ReceiptReading.amountAsRial(unitIsToman: Boolean): Long =
    if (unitIsToman) amountRial * 10L else amountRial

internal data class ScanFailureFa(
    val headerFa: String,
    val messageFa: String?,
    val detailFa: String?,
    val tone: NoticeTone,
    val actionFa: String?,
    val actionTarget: AppScreen?,
)

internal fun VisionScanResult.failureFa(): ScanFailureFa? = when (this) {
    is VisionScanResult.Recognised -> null

    is VisionScanResult.VisionUnavailable -> {
        val remedy = reason.remedy()
        ScanFailureFa(
            headerFa = VisionUnavailableHeaderFa,
            messageFa = messageFa,
            detailFa = detailFa.takeIf { it != messageFa }?.let { "$TechnicalDetailPrefixFa$it" },
            tone = NoticeTone.Blocked,
            actionFa = remedy?.second,
            actionTarget = remedy?.first,
        )
    }

    is VisionScanResult.MalformedModelOutput -> ScanFailureFa(
        headerFa = MalformedHeaderFa,
        messageFa = problemFa,
        detailFa = null,
        tone = NoticeTone.Blocked,
        actionFa = null,
        actionTarget = null,
    )

    is VisionScanResult.NoAmountFound -> {
        // The card is chosen by the obstacle being present as DATA beside the sentence, never by
        // sniffing keywords out of detailFa: the offline engine, the local "no amount" miss and the
        // crash branch all fill that string with something that is not a complaint about a photo.
        val obstacle = environmentalObstacleFa
        if (obstacle != null) {
            ScanFailureFa(
                headerFa = LowQualityImageHeaderFa,
                messageFa = obstacle,
                detailFa = LowQualityImageDetailFa,
                tone = NoticeTone.Blocked,
                actionFa = null,
                actionTarget = null,
            )
        } else {
            ScanFailureFa(
                headerFa = NoAmountHeaderFa,
                messageFa = detailFa,
                detailFa = null,
                tone = NoticeTone.Blocked,
                actionFa = null,
                actionTarget = null,
            )
        }
    }
}

/**
 * The screen where a blocked vision engine can actually be fixed, with the button that says so —
 * a key that is missing is a Settings job, a sanction or a dead connection is a network job, and a
 * rejected request or an unusable picture has no shortcut, only another shot.
 */
private fun VisionUnavailableReason.remedy(): Pair<AppScreen, String>? = when (this) {
    VisionUnavailableReason.NoApiKey -> AppScreen.SETTINGS to OpenSettingsFa
    VisionUnavailableReason.SanctionBlocked -> AppScreen.NETWORK to OpenNetworkFa
    VisionUnavailableReason.NoConnectivity -> AppScreen.NETWORK to OpenNetworkFa

    // B-45 — a silent resolver is fixed on the same screen that owns the resolver choice, so this
    // reuses the NoConnectivity pair: same target, same button label, no new user action and no new
    // string. The sentence above it is what differs, and that is the whole point of the row.
    VisionUnavailableReason.DnsBlocked -> AppScreen.NETWORK to OpenNetworkFa
    VisionUnavailableReason.RequestRejected -> null
    VisionUnavailableReason.ServerUnavailable -> null
    VisionUnavailableReason.ImageUnavailable -> null
}

/**
 * The gallery frame, upright and no bigger than the vision pipeline asks for. A 12 MP phone shot is
 * several times the 1200 px SPEC.md §2.1 cap, and an unrotated EXIF frame reaches the model lying on
 * its side, so both are fixed before the bitmap is handed over.
 */
private fun decodeReceiptFromUri(
    context: android.content.Context,
    uri: android.net.Uri,
): Bitmap? {
    // Everything runs off the main thread and nothing is allowed to throw: a picker that opens a
    // broken provider has to land on the honest "image did not open" strip, not on a crash.
    return try {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        if (bytes == null || bytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight) },
        ) ?: return null

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        decoded.uprightedBy(orientation)
    } catch (error: Exception) {
        null
    }
}

private fun sampleSizeFor(width: Int, height: Int): Int {
    val longest = maxOf(width, height)
    var sample = 1
    while (longest / sample > ImageEncoder.VISION_MAX_EDGE && sample < longest) sample *= 2
    return sample
}

/** Whether the OS has actually handed the camera over right now. */
private fun cameraIsGranted(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

/** What the camera permission control does next: nothing, the system dialog, or the settings page. */
internal enum class CameraPermissionAction { None, Request, OpenSettings }

/**
 * T-11 — the whole decision, kept apart from Compose so a unit test can hold it.
 *
 * [cameraRationaleAvailable] is `shouldShowRequestPermissionRationale`'s answer and is `null` while
 * the dialog has never been answered in this visit, which is what keeps a first launch on the
 * request path: before the first ask the OS reports "no rationale" for a brand-new permission too,
 * and reading that as a permanent denial would send a fresh install straight to the settings page.
 */
internal fun cameraPermissionActionOf(
    cameraGranted: Boolean,
    cameraRationaleAvailable: Boolean?,
): CameraPermissionAction = when {
    cameraGranted -> CameraPermissionAction.None
    cameraRationaleAvailable == false -> CameraPermissionAction.OpenSettings
    else -> CameraPermissionAction.Request
}

/** The button's own words: what the tap opens, so the settings path says it is the settings path. */
internal fun cameraPermissionLabelFa(action: CameraPermissionAction): String = when (action) {
    CameraPermissionAction.None -> ""
    CameraPermissionAction.Request -> RequestCameraPermissionFa
    CameraPermissionAction.OpenSettings -> OpenCameraAppSettingsFa
}

/** Why the camera is idle, in the language the rest of this screen answers in. */
internal fun cameraPermissionNoticeFa(action: CameraPermissionAction): String = when (action) {
    CameraPermissionAction.None -> ""
    CameraPermissionAction.Request -> CameraPermissionAskFa
    CameraPermissionAction.OpenSettings -> CameraPermissionDialogClosedFa
}

private const val TomanUnitFa = "تومان"
private val RialUnitFa = AmountUnit.Rial.labelFa
private val UnknownUnitFa = AmountUnit.Unknown.labelFa
private const val OfflineEngineLabelFa = "موتور آفلاین محدود دستگاه"
private const val HistoryNotesPrefixFa = "خوانش رسید — "

private const val BusyVisionReadingFa = "در حال خوانش رسید با بینایی ماشین…"
private const val BusyPreparingImageFa = "در حال آماده‌سازی تصویر…"
private const val BusyLocalNumbersFa = "در حال شمردن اعداد دیگر با موتور آفلاین…"
private const val BusyAlreadyReadingFa = "خوانش پیشین هنوز تمام نشده است؛ یک لحظه صبر کنید."
private const val GalleryDecodeFailedFa = "تصویر انتخاب‌شده باز نشد؛ ممکن است فایل خراب باشد."
private const val LocalNumberListFailedFa = "فهرست اعدادِ موتور آفلاین هم گرفته نشد."
private const val SavedToHistoryFa = "مبلغ در تاریخچه ذخیره شد"

// T-11 — مجوز دوربین. سه حالت دارد: مجوز داده شده که دکمه‌ای نمی‌خواهد، حالتی که سیستم هنوز
// درخواست را می‌پرسد، و حالتی که پنجرهٔ پرسش برای همیشه بسته شده و تنها تنظیماتِ برنامه راه است.
private const val RequestCameraPermissionFa = "درخواست اجازه دوربین"
private const val OpenCameraAppSettingsFa = "اجازهٔ دوربین را از تنظیمات برنامه روشن کنید"
private const val CameraPermissionAskFa =
    "بدون اجازهٔ دوربین، عکس گرفته نمی‌شود و دکمهٔ اسکن غیرفعال می‌ماند؛ دکمهٔ زیر پنجرهٔ اجازهٔ سیستم را باز می‌کند."
private const val CameraPermissionDialogClosedFa =
    "پنجرهٔ اجازهٔ دوربین دیگر باز نمی‌شود؛ برای روشن کردنش باید تنظیماتِ برنامه را باز کنید."
private const val CameraPermissionRefusedFa =
    "اجازهٔ دسترسی به دوربین داده نشد؛ اسکن با دوربین همچنان غیرفعال است."
private const val CameraPermissionGrantedFa = "اجازهٔ دوربین داده شد؛ حالا می‌توان از رسید عکس گرفت."
private const val AppSettingsPageFailedFa = "صفحهٔ تنظیماتِ برنامه روی این دستگاه باز نشد."

private const val IdleHintFa =
    "پس از گرفتنِ عکس یا انتخابِ تصویر، مبلغ اصلی رسید همین‌جا اعلام می‌شود."

private const val HeadlineMainFa = "مبلغ اصلی رسید"
private const val HeadlinePickedFa = "مبلغ منتخب شما"
private const val EngineLabelFa = "موتور خوانش"
private const val ReportedUnitFa = "واحدِ گزارش‌شده"
private const val TomanReportedNoticeFa =
    "رسید این مبلغ را به تومان نوشته است؛ معادل ریال با افزودن یک صفر ساخته می‌شود، نه با تقسیم."

// T-4 — واحدِ نامشخص. سه حالت دارد: ریال، تومان، و «نامشخص» که هیچ‌کدام نیست و باید پرسیده شود.
private const val UnitUndecidedQuestionFa = "واحدِ این مبلغ روشن نیست. رسید ریال بود یا تومان؟"
private const val UnitUndecidedNoticeFa =
    "نه پاسخ مدل و نه متنِ رسید واحد را قطع نکردند؛ عددِ چاپ‌شده دست‌نخورده مانده است و معادلِ " +
        "ریالیِ آن تا شما واحد را مشخص نکنید قطعی نیست."
private const val TomanChosenNoticeFa =
    "واحد را تومان انتخاب کردید؛ معادل ریال با افزودن یک صفر ساخته می‌شود."
private const val RialChosenNoticeFa =
    "واحد را ریال انتخاب کردید؛ همان عدد می‌ماند و صفری افزوده نمی‌شود."
private const val UnitChoiceTomanFa = "رسید تومان بود"
private const val UnitChoiceRialFa = "رسید ریال بود"
private const val ChosenUnitFa = "واحدِ انتخابیِ شما"
private const val UnitChosenNoteFa = " — واحد با انتخاب شما: "
private const val SaveNeedsUnitFa = "برای ذخیره، اول واحدِ رسید را مشخص کنید"

private const val RawTextTitleFa = "متن خام رسید"
private const val ModelRawTitleFa = "متن خام پاسخ مدل"
private const val StoreLabelFa = "پذیرنده"
private const val TrackingLabelFa = "شماره پیگیری"
private const val DateTimeLabelFa = "تاریخ و ساعت"
private const val CopyActionFa = "کپی متن رسید در کلیپ‌بورد"
private const val CopiedFeedbackFa = "همهٔ متن در کلیپ‌بورد کپی شد"
private const val EmptyTextFa = "هیچ خطِ خوانایی در این متن نیست."
private const val LimitationsTitleFa = "محدودیت‌های این خوانش"

internal const val UnverifiedFieldNotInAnswerFa =
    "\u00ab\u00bb \u062f\u0631 \u0645\u062a\u0646\u0650 \u067e\u0627\u0633\u062e\u0650 \u0645\u062f\u0644 \u067e\u06cc\u062f\u0627 \u0646\u0634\u062f\u061b \u0627\u06cc\u0646 \u0645\u0648\u0631\u062f \u062a\u0623\u06cc\u06cc\u062f \u0646\u0634\u062f\u0647 \u0627\u0633\u062a."

/**
 * B-70 - what the caveat panel says about a value the model reported but its own transcription does not
 * carry. The fields arrive as the ASCII keys the prompt asks for; the label beside each one is the same
 * words the card prints above, so the caveat cannot name a field the user has never seen named.
 *
 * The sentence is written as codepoint escapes on purpose, the way
 * [ReceiptVisionScanner.TRUNCATED_ANSWER_PROBLEM_FA] documents: this project's tooling has been measured
 * corrupting Persian on write, so the line stays pure ASCII and the suite judges it by codepoints. The two
 * guillemets are the placeholder the field's own card label is dropped between.
 */
internal fun unverifiedFieldCaveatsFa(reading: ReceiptReading): List<String> =
    reading.unverifiedFields.mapNotNull { field ->
        when (field) {
            "store_name" -> StoreLabelFa
            "tracking_code" -> TrackingLabelFa
            "date_time" -> DateTimeLabelFa
            else -> null
        }?.let {
            UnverifiedFieldNotInAnswerFa.replace("\u00ab\u00bb", "\u00ab" + it + "\u00bb")
        }
    }

private const val CandidatesTitleFa = "یک عدد را خودتان انتخاب کنید"
private const val CandidatesNoteFa =
    "موتور آفلاین علاوه بر مبلغ منتخب چند عدد دیگر هم دیده است و هیچ‌کدام قطعی نیست؛ " +
        "این فهرست فقط برای همان حالت آفلاین مانده است."

private const val OfflineLimitationFa =
    "موتور آفلاین دستگاه خط فارسی را نمی‌شناسد و تنها گروه‌های رقم لاتین را از تصویر برمی‌دارد؛ " +
        "پس عددی که می‌آید ممکن است شمارهٔ پیگیری یا تاریخی دیگر باشد، نه مبلغ تراکنش."

private const val FallbackReadingFa =
    "بینایی ماشین نتیجهٔ قطعی نداد؛ مبلغ زیر را موتور آفلاین دستگاه خوانده است."

private const val VisionUnavailableHeaderFa = "بینایی ماشین قابل مشاوره نبود"
private const val MalformedHeaderFa = "مدل پاسخ داد ولی قالب خروجی قابل قبول نبود"
private const val NoAmountHeaderFa = "هیچ مبلغی از این تصویر گرفته نشد"
private const val LowQualityImageHeaderFa = "کیفیت تصویر برای خوانش کافی نیست"
private const val LowQualityImageDetailFa =
    "عکس تار یا کم‌نور است، لطفاً از فاصلهٔ نزدیک‌تر و با نور کافی دوباره عکس بگیرید"
private const val TechnicalDetailPrefixFa = "جزئیات فنی: "

private const val OpenSettingsFa = "کلید API را در تنظیمات وارد کنید"
private const val OpenNetworkFa = "تنظیمات شبکه و تحریم را باز کنید"
private const val ManualInputFa = "مبلغ را دستی وارد کنید"
private const val RescanFa = "پاک کردن نتیجه و اسکن دوباره"
private const val SaveFa = "تأیید و ذخیره در تاریخچه"
