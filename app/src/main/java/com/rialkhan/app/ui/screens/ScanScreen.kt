package com.rialkhan.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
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
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.theme.Radius
import com.rialkhan.app.ui.theme.Space
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.util.ImageEncoder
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

    var torchOn by remember { mutableStateOf(false) }
    var isPreparingImage by remember { mutableStateOf(false) }
    var isListingLocalNumbers by remember { mutableStateOf(false) }

    /**
     * The frame the last capture produced. The offline case needs it a second time: the vision
     * scanner returns the local *amount* but not the local *rival numbers*, and the candidate list
     * has to come from the same engine that produced the amount.
     */
    var lastFrame by remember { mutableStateOf<Bitmap?>(null) }

    val reading = visionResult?.reportedReading()
    val candidates = ocrResult?.allCandidates.orEmpty()

    // TEST_PLAN.md §2.1 — rivals are hidden on a decisive reading and surface only for the local
    // engine, which genuinely is not sure between the numbers it found.
    val showCandidates = reading?.engine == ReadingEngine.LocalMlKit && candidates.size > 1

    val headline = remember(reading, selectedCandidate, conversionResult, showCandidates) {
        buildScanHeadline(
            reading = reading,
            picked = if (showCandidates) selectedCandidate else null,
            pickedConversion = conversionResult,
        )
    }

    /** The single entry point for the shutter button and the gallery picker: one engine, one frame. */
    fun readFrame(bitmap: Bitmap, rotationDegrees: Int = 0) {
        // The state delegates are read rather than `isBusy`, so a captured lambda still sees whether
        // a reading is in flight; `MainViewModel.onVisionImage` drops a frame while one is running.
        if (isVisionScanning || isPreparingImage) {
            scope.launch { snackbarHostState.showSnackbar(BusyAlreadyReadingFa) }
            return
        }
        lastFrame = bitmap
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

                ReceiptCameraPreview(
                    active = true,
                    torchOn = torchOn,
                    onTorchChanged = { torchOn = it },
                    // The helper hands over an upright frame, so the residual rotation is zero and
                    // both the model and the local engine see the same picture the user saw.
                    onCaptured = { bitmap -> readFrame(bitmap, rotationDegrees = 0) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                )

                Spacer(modifier = Modifier.height(Space.Large))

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

                if (isVisionScanning) BusyStrip(BusyVisionReadingFa)
                if (isPreparingImage) BusyStrip(BusyPreparingImageFa)
                if (isListingLocalNumbers) BusyStrip(BusyLocalNumbersFa)

                Spacer(modifier = Modifier.height(Space.X2L))

                val result = visionResult
                if (result == null) {
                    IdleScanCard()
                } else {
                    VisionOutcome(
                        result = result,
                        reading = reading,
                        headline = headline,
                        showCandidates = showCandidates,
                        candidates = candidates,
                        selected = selectedCandidate,
                        onSelectCandidate = { viewModel.selectCandidate(it) },
                        onSpeak = { text -> viewModel.speechHelper.speak(text) },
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
                            scope.launch {
                                viewModel.historyRepository.insertItem(
                                    amount.conversion.toHistoryItemEntity(
                                        type = HistoryItemEntity.TYPE_SCAN,
                                        receiptType = HistoryItemEntity.RECEIPT_TYPE_RECEIPT,
                                        notes = amount.notesFa,
                                        rawInput = amount.conversion.rialAmount.toString(),
                                    ),
                                )
                                // The field is fed the Rial figure itself, never a formatted string.
                                viewModel.setManualAmountFromRial(amount.conversion.rialAmount)
                                snackbarHostState.showSnackbar(SavedToHistoryFa)
                            }
                        },
                        enabled = headline != null,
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
                            text = SaveFa,
                            fontSize = fs(16),
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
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
    onSelectCandidate: (OcrCandidate) -> Unit,
    onSpeak: (String) -> Unit,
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
            SectionCard(
                title = amount.labelFa,
                subtitle = "$EngineLabelFa: ${amount.engineLabelFa}",
            ) {
                BadgeRow(amount.reportedUnitFa?.let { "$ReportedUnitFa: $it" })
                PersianAmountCard(
                    result = amount.conversion,
                    palette = palette,
                    warning = amount.reportedUnitNoticeFa,
                    onSpeak = onSpeak,
                )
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

        reading?.limitationsFa?.takeIf { it.isNotEmpty() }?.let { limits ->
            LimitationsPanel(limits)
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
                    text = PersianNumberUtil.toPersianDigits(candidate.formattedText),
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

/** The one amount the screen announces: the model's decision, or the number the user picked. */
private data class ScanHeadline(
    val conversion: ConversionResult,
    val labelFa: String,
    val engineLabelFa: String,
    val reportedUnitFa: String?,
    val reportedUnitNoticeFa: String?,
    val notesFa: String,
)

private fun buildScanHeadline(
    reading: ReceiptReading?,
    picked: OcrCandidate?,
    pickedConversion: ConversionResult?,
): ScanHeadline? {
    val pickedUnitIsToman = picked?.currencyUnit?.contains(TomanUnitFa) == true
    return if (picked != null && pickedConversion != null) {
        ScanHeadline(
            conversion = pickedConversion,
            labelFa = HeadlinePickedFa,
            engineLabelFa = ReadingEngine.LocalMlKit.labelFa,
            reportedUnitFa = picked.currencyUnit,
            reportedUnitNoticeFa = if (pickedUnitIsToman) TomanReportedNoticeFa else null,
            notesFa = "$HistoryNotesPrefixFa$OfflineEngineLabelFa",
        )
    } else if (reading != null) {
        ScanHeadline(
            conversion = PersianNumberUtil.convertRialToToman(reading.amountAsRial()),
            labelFa = HeadlineMainFa,
            engineLabelFa = reading.engine.labelFa,
            reportedUnitFa = reading.reportedUnitFa,
            reportedUnitNoticeFa = if (reading.amountMayBeToman) TomanReportedNoticeFa else null,
            notesFa = buildString {
                append(HistoryNotesPrefixFa)
                append(reading.engine.labelFa)
                reading.storeName?.let { append(" — $it") }
            },
        )
    } else {
        null
    }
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
 * [ReceiptReading.amountRial] is the number the engine *reported*, deliberately un-converted. A
 * receipt written in Toman is ten times smaller in Rial figures, so the multiplication happens here
 * and is said out loud — the same 10x class of money error the candidate path fixed in the view model.
 */
private fun ReceiptReading.amountAsRial(): Long =
    if (amountMayBeToman) amountRial * 10L else amountRial

private data class ScanFailureFa(
    val headerFa: String,
    val messageFa: String?,
    val detailFa: String?,
    val tone: NoticeTone,
    val actionFa: String?,
    val actionTarget: AppScreen?,
)

private fun VisionScanResult.failureFa(): ScanFailureFa? = when (this) {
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

    is VisionScanResult.NoAmountFound -> ScanFailureFa(
        headerFa = NoAmountHeaderFa,
        messageFa = detailFa,
        detailFa = null,
        tone = NoticeTone.Blocked,
        actionFa = null,
        actionTarget = null,
    )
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
    VisionUnavailableReason.RequestRejected -> null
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

private const val TomanUnitFa = "تومان"
private const val OfflineEngineLabelFa = "موتور آفلاین محدود دستگاه"
private const val HistoryNotesPrefixFa = "خوانش رسید — "

private const val BusyVisionReadingFa = "در حال خوانش رسید با بینایی ماشین…"
private const val BusyPreparingImageFa = "در حال آماده‌سازی تصویر…"
private const val BusyLocalNumbersFa = "در حال شمردن اعداد دیگر با موتور آفلاین…"
private const val BusyAlreadyReadingFa = "خوانش پیشین هنوز تمام نشده است؛ یک لحظه صبر کنید."
private const val GalleryDecodeFailedFa = "تصویر انتخاب‌شده باز نشد؛ ممکن است فایل خراب باشد."
private const val LocalNumberListFailedFa = "فهرست اعدادِ موتور آفلاین هم گرفته نشد."
private const val SavedToHistoryFa = "مبلغ در تاریخچه ذخیره شد"

private const val IdleHintFa =
    "پس از گرفتنِ عکس یا انتخابِ تصویر، مبلغ اصلی رسید همین‌جا اعلام می‌شود."

private const val HeadlineMainFa = "مبلغ اصلی رسید"
private const val HeadlinePickedFa = "مبلغ منتخب شما"
private const val EngineLabelFa = "موتور خوانش"
private const val ReportedUnitFa = "واحدِ گزارش‌شده"
private const val TomanReportedNoticeFa =
    "رسید این مبلغ را به تومان نوشته است؛ معادل ریال با افزودن یک صفر ساخته می‌شود، نه با تقسیم."

private const val RawTextTitleFa = "متن خام رسید"
private const val ModelRawTitleFa = "متن خام پاسخ مدل"
private const val StoreLabelFa = "پذیرنده"
private const val TrackingLabelFa = "شماره پیگیری"
private const val DateTimeLabelFa = "تاریخ و ساعت"
private const val CopyActionFa = "کپی متن رسید در کلیپ‌بورد"
private const val CopiedFeedbackFa = "همهٔ متن در کلیپ‌بورد کپی شد"
private const val EmptyTextFa = "هیچ خطِ خوانایی در این متن نیست."
private const val LimitationsTitleFa = "محدودیت‌های این خوانش"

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
private const val TechnicalDetailPrefixFa = "جزئیات فنی: "

private const val OpenSettingsFa = "کلید API را در تنظیمات وارد کنید"
private const val OpenNetworkFa = "تنظیمات شبکه و تحریم را باز کنید"
private const val ManualInputFa = "مبلغ را دستی وارد کنید"
private const val RescanFa = "پاک کردن نتیجه و اسکن دوباره"
private const val SaveFa = "تأیید و ذخیره در تاریخچه"
