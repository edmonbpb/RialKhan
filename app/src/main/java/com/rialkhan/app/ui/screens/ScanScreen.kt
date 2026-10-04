package com.rialkhan.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.PersianAmountCard
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import com.rialkhan.app.ui.theme.fs
import com.rialkhan.app.ui.camera.ReceiptCameraPreview

@Composable
fun ScanScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = androidx.compose.ui.platform.LocalContext.current

    val isScanning by viewModel.isOcrScanning.collectAsStateWithLifecycle()
    val selectedCandidate by viewModel.selectedCandidate.collectAsStateWithLifecycle()
    val conversionResult by viewModel.manualConversionResult.collectAsStateWithLifecycle()

    var candidates by remember { mutableStateOf<List<OcrCandidate>>(emptyList()) }
    var isProcessing by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }

    /** The single OCR entry point for both the shutter button and the gallery picker. */
    fun analyse(bitmap: android.graphics.Bitmap) {
        isProcessing = true
        scope.launch {
            try {
                val result = viewModel.ocrProcessor.processBitmap(bitmap)
                candidates = result.allCandidates.ifEmpty {
                    listOfNotNull(result.primaryCandidate) + result.alternatives
                }
                if (candidates.isEmpty()) {
                    snackbarHostState.showSnackbar("مبلغی در تصویر تشخیص داده نشد")
                } else {
                    viewModel.onOcrResult(result)
                }
            } catch (e: Exception) {
                snackbarHostState.showSnackbar("خطا در پردازش تصویر: ${e.localizedMessage ?: "نامشخص"}")
            } finally {
                isProcessing = false
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isProcessing = true
        scope.launch {
            try {
                val bitmap = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
                if (bitmap != null) analyse(bitmap) else {
                    isProcessing = false
                    snackbarHostState.showSnackbar("خطا در باز کردن تصویر")
                }
            } catch (e: Exception) {
                isProcessing = false
                snackbarHostState.showSnackbar("خطا در پردازش تصویر: ${e.localizedMessage ?: "نامشخص"}")
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.backgroundGradient)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "اسکن رسید",
                fontSize = fs(22),
                fontWeight = FontWeight.Bold,
                color = palette.onBackground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "رسید را در کادر قرار دهید یا از گالری انتخاب کنید",
                fontSize = fs(13),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(18.dp))

            ReceiptCameraPreview(
                active = true,
                torchOn = torchOn,
                onTorchChanged = { torchOn = it },
                onCaptured = { bitmap -> analyse(bitmap) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp),
            )

            Spacer(modifier = Modifier.height(16.dp))

            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { galleryLauncher.launch("image/*") },
                backgroundColor = palette.glassBackground,
                borderColor = palette.glassBorder
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = "انتخاب از گالری",
                        tint = palette.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "انتخاب تصویر رسید از گالری",
                        fontSize = fs(15),
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }
            }

            if (isProcessing) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = palette.primary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("در حال پردازش تصویر...", color = palette.onSurfaceVariant, fontSize = fs(13))
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            if (candidates.isNotEmpty()) {
                Text(
                    text = "مبالغ تشخیص‌داده‌شده",
                    fontSize = fs(15),
                    fontWeight = FontWeight.Bold,
                    color = palette.onBackground,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                CandidateChips(
                    candidates = candidates,
                    selected = selectedCandidate,
                    onSelect = { viewModel.selectCandidate(it) }
                )
                Spacer(modifier = Modifier.height(20.dp))
            }

            if (conversionResult != null && selectedCandidate != null) {
                PersianAmountCard(result = conversionResult!!, palette = palette)
            } else {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    backgroundColor = palette.surface.copy(alpha = 0.35f),
                    borderColor = palette.outline.copy(alpha = 0.2f)
                ) {
                    Text(
                        text = "پس از اسکن یا انتخاب تصویر، مبلغ موردنظر را انتخاب کنید",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        fontSize = fs(14),
                        color = palette.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = {
                    val candidate = selectedCandidate ?: return@Button
                    scope.launch {
                        viewModel.historyRepository.insertItem(candidate.toHistoryItemEntity())
                        snackbarHostState.showSnackbar("مبلغ اسکن‌شده در تاریخچه ذخیره شد")
                    }
                },
                enabled = selectedCandidate != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.primary,
                    contentColor = palette.onPrimary,
                    disabledContainerColor = palette.primary.copy(alpha = 0.25f),
                    disabledContentColor = palette.onSurfaceVariant
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "تأیید و ذخیره در تاریخچه",
                    fontSize = fs(16),
                    fontWeight = FontWeight.Bold
                )
            }

            SnackbarHost(hostState = snackbarHostState)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun CandidateChips(
    candidates: List<OcrCandidate>,
    selected: OcrCandidate?,
    onSelect: (OcrCandidate) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        candidates.forEach { candidate ->
            val isSelected = selected == candidate
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (isSelected) palette.primary
                        else palette.surface.copy(alpha = 0.5f)
                    )
                    .border(
                        1.dp,
                        if (isSelected) palette.primary else palette.outline.copy(alpha = 0.4f),
                        CircleShape
                    )
                    .clickable { onSelect(candidate) }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    text = PersianNumberUtil.toPersianDigits(candidate.formattedText),
                    fontSize = fs(14),
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) palette.onPrimary else palette.onSurface
                )
            }
        }
    }
}
