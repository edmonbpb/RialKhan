package com.rialkhan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.toConversionResult
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.GlassSurface
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDecimalDigits
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.viewmodel.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.rialkhan.app.ui.theme.fs
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.ui.platform.LocalContext

/**
 * صفحه «تاریخچه» (History Screen).
 *
 * چیدمان کاملاً راست‌چین (RTL) شامل:
 * ۱. نوار جستجو (SearchBar) متصل به [MainViewModel.historySearchQuery].
 * ۲. چیپ‌های فیلتر نوع: همه (All)، اسکن (SCAN)، دستی (MANUAL).
 * ۳. دکمه «پاک کردن همه» همراه با دیالوگ تایید (Clear-All Confirmation Dialog).
 * ۴. لیست [LazyColumn] آیتم‌ها با [GlassCard] شامل مبلغ تومان/ریال فرمت‌شده،
 *    دکمه کپی مبلغ و دکمه حذف تکی.
 * ۵. حالت خالی (Empty State) هنگام نبود آیتم.
 */
@Composable
fun HistoryScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current

    val historyList by viewModel.historyList.collectAsStateWithLifecycle()
    // X1.1 — `historyList` is an empty list until Room answers, so this is what tells the first
    // frame apart from a device that really has nothing saved.
    val historyLoaded by viewModel.historyLoaded.collectAsStateWithLifecycle()
    val searchQuery by viewModel.historySearchQuery.collectAsStateWithLifecycle()
    val typeFilter by viewModel.historyTypeFilter.collectAsStateWithLifecycle()
    // A search or type filter narrows `historyList`; an empty narrowed list does not mean the
    // device has saved nothing, and the header and empty state must not say that it does.
    val filtersActive = searchQuery.isNotBlank() || typeFilter != null

    val context = LocalContext.current
    var showClearAllDialog by remember { mutableStateOf(false) }

    val pictureIds by viewModel.receiptPictureIds.collectAsStateWithLifecycle()
    var pictureItem by remember { mutableStateOf<HistoryItemEntity?>(null) }

    // T-40 — a tap on the row's trash icon used to be the deletion itself. This is the row waiting
    // for a yes or a no instead.
    var pendingDelete by remember { mutableStateOf<HistoryItemEntity?>(null) }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.backgroundGradient)
                .padding(horizontal = 20.dp, vertical = 24.dp)
        ) {
            // Header + Clear-All action
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "تاریخچه",
                        fontSize = fs(22),
                        fontWeight = FontWeight.Bold,
                        color = palette.onBackground
                    )
                    // X1.1 — until Room answers, this line would be a claim about an unanswered
                    // question, so the header carries only its title for that first frame.
                    if (historyLoaded) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = when {
                                historyList.isNotEmpty() -> "${persianDigits(historyList.size.toString())} مورد ذخیره شده"
                                filtersActive -> "چیزی با این جستجو یا فیلتر پیدا نشد"
                                else -> "هنوز چیزی ذخیره نشده است"
                            },
                            fontSize = fs(13),
                            color = palette.onSurfaceVariant
                        )
                    }
                }
                if (historyList.isNotEmpty()) {
                    // TASKS.md §5.4 — the documented text export of the visible list.
                    IconButton(
                        onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, viewModel.buildHistoryExport(historyList))
                            }
                            context.startActivity(Intent.createChooser(send, "خروجی تاریخچه"))
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = "اشتراک‌گذاری متن تاریخچه",
                            tint = palette.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    IconButton(onClick = { showClearAllDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "پاک کردن همه تاریخچه",
                            tint = palette.onSurfaceVariant,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { viewModel.setHistorySearchQuery(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        text = "جستجو در مبلغ، حروف و یادداشت…",
                        fontSize = fs(14),
                        color = palette.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "جستجو",
                        tint = palette.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.setHistorySearchQuery("") }) {
                            Icon(
                                imageVector = Icons.Rounded.Clear,
                                contentDescription = "پاک کردن جستجو",
                                tint = palette.onSurfaceVariant
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = palette.onSurface,
                    unfocusedTextColor = palette.onSurface,
                    focusedBorderColor = palette.primary.copy(alpha = 0.6f),
                    unfocusedBorderColor = palette.outline.copy(alpha = 0.35f),
                    focusedContainerColor = palette.glassBackground,
                    unfocusedContainerColor = palette.glassBackground,
                    cursorColor = palette.primary
                )
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Filter chips: All / Scan / Manual
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HistoryFilterChip(
                    label = "همه",
                    selected = typeFilter == null,
                    onClick = { viewModel.setHistoryTypeFilter(null) },
                    modifier = Modifier.weight(1f)
                )
                HistoryFilterChip(
                    label = "اسکن",
                    selected = typeFilter == HistoryItemEntity.TYPE_SCAN,
                    onClick = { viewModel.setHistoryTypeFilter(HistoryItemEntity.TYPE_SCAN) },
                    modifier = Modifier.weight(1f)
                )
                HistoryFilterChip(
                    label = "دستی",
                    selected = typeFilter == HistoryItemEntity.TYPE_MANUAL,
                    onClick = { viewModel.setHistoryTypeFilter(HistoryItemEntity.TYPE_MANUAL) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // List or Empty state
            when {
                // X1.1 — no empty-state card and no count until the first Room answer arrives.
                !historyLoaded -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(32.dp),
                        color = palette.primary,
                        strokeWidth = 3.dp
                    )
                }

                historyList.isEmpty() -> HistoryEmptyState(
                    filtersActive = filtersActive,
                    modifier = Modifier.fillMaxWidth()
                )

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = historyList,
                        key = { it.id }
                    ) { item ->
                        HistoryItemCard(
                            item = item,
                            hasPicture = item.id in pictureIds,
                            onDelete = { pendingDelete = item },
                            onShowPicture = { pictureItem = item },
                        )
                    }
                }
            }
        }

        // Clear-All confirmation dialog
        if (showClearAllDialog) {
            AlertDialog(
                onDismissRequest = { showClearAllDialog = false },
                title = {
                    Text(
                        text = "پاک کردن همه تاریخچه؟",
                        fontSize = fs(17),
                        fontWeight = FontWeight.Bold,
                        color = palette.onSurface,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                text = {
                    Text(
                        text = "همه موارد ذخیره‌شده برای همیشه حذف می‌شوند. این عمل قابل بازگشت نیست.",
                        fontSize = fs(14),
                        color = palette.onSurfaceVariant,
                        lineHeight = fs(22),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.clearAllHistory()
                            showClearAllDialog = false
                        }
                    ) {
                        Text(
                            text = "بله، پاک کن",
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showClearAllDialog = false }) {
                        Text(
                            text = "انصراف",
                            color = palette.onSurfaceVariant
                        )
                    }
                },
                containerColor = palette.surface,
                shape = RoundedCornerShape(20.dp)
            )
        }

        // T-40 — one row, one yes. «پاک کردن همه» already asked; a single tap that erased a
        // transaction and its receipt picture without asking was the same mistake at a smaller size.
        val doomed = pendingDelete
        if (doomed != null) {
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = {
                    Text(
                        text = "حذف این تراکنش؟",
                        fontSize = fs(17),
                        fontWeight = FontWeight.Bold,
                        color = palette.onSurface,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                text = {
                    Text(
                        text = "این مبلغ و هر چه از آن مانده (یادداشت و عکسِ فیش) از تاریخچهٔ این گوشی پاک می‌شود. این عمل قابل بازگشت نیست.",
                        fontSize = fs(14),
                        color = palette.onSurfaceVariant,
                        lineHeight = fs(22),
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.deleteHistoryItem(doomed)
                            pendingDelete = null
                        }
                    ) {
                        Text(
                            text = "بله، حذف کن",
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) {
                        Text(
                            text = "انصراف",
                            color = palette.onSurfaceVariant
                        )
                    }
                },
                containerColor = palette.surface,
                shape = RoundedCornerShape(20.dp)
            )
        }

        val shownPicture = pictureItem
        if (shownPicture != null) {
            ReceiptPictureDialog(
                item = shownPicture,
                loadBytes = { viewModel.receiptPictureBytes(shownPicture.id) },
                onDismiss = { pictureItem = null },
            )
        }
    }
}

@Composable
private fun HistoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = fs(13),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = palette.primary,
            selectedLabelColor = palette.onPrimary,
            containerColor = palette.glassBackground,
            labelColor = palette.onSurfaceVariant
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = if (selected) palette.primary else palette.glassBorder,
            selectedBorderColor = palette.primary,
            borderWidth = 1.dp,
            selectedBorderWidth = 1.dp
        )
    )
}

@Composable
private fun HistoryItemCard(
    item: HistoryItemEntity,
    hasPicture: Boolean,
    onDelete: () -> Unit,
    onShowPicture: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current
    val clipboardManager = LocalClipboardManager.current

    val isScan = item.type == HistoryItemEntity.TYPE_SCAN
    // T-6 — the hero used to be `formatWithCommas(item.tomanAmount)`, the whole-Toman part on its
    // own, so a five Rial row read «۰ تومان»: the residue was dropped on screen even though the
    // engine carries it. The row now prints the very string the converter card prints, from the same
    // engine call («۰٫۵» for five Rial), and the words line under it still spells out
    // «نیم تومان (پنج ریال)». A stored figure the engine will not convert (a negative Rial amount)
    // keeps the old grouped digits rather than throwing inside the list.
    val conversion = remember(item.rialAmount) {
        if (item.rialAmount >= 0L) item.toConversionResult() else null
    }
    val formattedTomanFa = if (conversion != null) {
        persianDecimalDigits(conversion.formattedToman)
    } else {
        persianAmount(item.tomanAmount)
    }
    val formattedRialFa = persianAmount(item.rialAmount)
    val dateFa = remember(item.timestamp) {
        persianDigits(formatTimestamp(item.timestamp))
    }

    GlassCard(
        modifier = modifier.fillMaxWidth(),
        backgroundColor = palette.glassBackground,
        borderColor = palette.glassBorder,
        borderWidth = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            // Top row: type badge + date + actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(palette.primary.copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = when {
                                isScan -> Icons.Rounded.PhotoCamera
                                else -> Icons.Rounded.Edit
                            },
                            contentDescription = null,
                            tint = palette.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = when {
                                isScan -> "اسکن"
                                else -> "دستی"
                            },
                            fontSize = fs(11),
                            fontWeight = FontWeight.Bold,
                            color = palette.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    text = dateFa,
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Toman amount (hero)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = formattedTomanFa,
                    fontSize = fs(24),
                    fontWeight = FontWeight.Black,
                    color = palette.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "تومان",
                    fontSize = fs(14),
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primary
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "$formattedRialFa ریال",
                fontSize = fs(13),
                fontWeight = FontWeight.Medium,
                color = palette.onSurfaceVariant
            )

            if (item.tomanWords.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = item.tomanWords,
                    fontSize = fs(12),
                    color = palette.onSurface.copy(alpha = 0.8f),
                    lineHeight = fs(19),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!item.notes.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "یادداشت: ${item.notes}",
                    fontSize = fs(12),
                    color = palette.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isScan && !hasPicture) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "عکس این فیش روی این دستگاه نگه داشته نشده است؛ مبلغ و متن سرِ جایشان‌اند.",
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Bottom actions: copy amount + delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Copy Toman
                TextButton(
                    onClick = {
                        clipboardManager.setText(
                            AnnotatedString("$formattedTomanFa تومان ($formattedRialFa ریال)")
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "کپی مبلغ",
                        tint = palette.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "کپی مبلغ",
                        fontSize = fs(13),
                        fontWeight = FontWeight.SemiBold,
                        color = palette.primary
                    )
                }

                if (hasPicture) {
                    TextButton(onClick = onShowPicture) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoCamera,
                            contentDescription = "عکس فیش",
                            tint = palette.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "عکس فیش",
                            fontSize = fs(13),
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primary
                        )
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "حذف این مورد",
                        tint = palette.onSurfaceVariant.copy(alpha = 0.85f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/** What the stored bytes turned out to be: still reading, a picture, or nothing to show. */
private sealed interface ReceiptPicture {
    data object Loading : ReceiptPicture

    /** null from the decoder is [Gone], not a blank frame: an unreadable file is not a receipt. */
    data class Ready(val bitmap: android.graphics.Bitmap) : ReceiptPicture
    data object Gone : ReceiptPicture
}

/**
 * Shows the small JPEG this row kept beside its amount. The bytes are read on demand, so a long
 * history never decodes six hundred bitmaps just to draw a list, and a row whose file was evicted by
 * the storage budget says so instead of opening an empty dialog.
 */
@Composable
private fun ReceiptPictureDialog(
    item: HistoryItemEntity,
    loadBytes: suspend () -> ByteArray?,
    onDismiss: () -> Unit,
) {
    val palette = LocalThemeColors.current
    var picture by remember(item.id) { mutableStateOf<ReceiptPicture>(ReceiptPicture.Loading) }
    LaunchedEffect(item.id) {
        picture = loadBytes()
            ?.let { bytes -> BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            ?.let { ReceiptPicture.Ready(it) }
            ?: ReceiptPicture.Gone
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "عکس فیش",
                fontSize = fs(17),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            when (val current = picture) {
                ReceiptPicture.Loading -> Text(
                    text = "در حال خواندنِ عکس…",
                    fontSize = fs(13),
                    color = palette.onSurfaceVariant
                )

                ReceiptPicture.Gone -> Text(
                    text = "عکس این فیش دیگر روی این دستگاه نیست؛ مبلغ و متنِ خوانده‌شده در تاریخچه " +
                        "سرِ جایشان‌اند.",
                    fontSize = fs(13),
                    color = palette.onSurfaceVariant,
                    lineHeight = fs(21),
                    modifier = Modifier.fillMaxWidth()
                )

                is ReceiptPicture.Ready -> Image(
                    bitmap = current.bitmap.asImageBitmap(),
                    contentDescription = "عکس فیش این تراکنش",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "بستن",
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
            }
        },
        containerColor = palette.surface,
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
private fun HistoryEmptyState(filtersActive: Boolean, modifier: Modifier = Modifier) {    val palette = LocalThemeColors.current
    GlassSurface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        backgroundColor = palette.surface.copy(alpha = 0.35f),
        borderColor = palette.outline.copy(alpha = 0.2f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(palette.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = palette.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = if (filtersActive) "چیزی پیدا نشد" else "تاریخچه خالی است",
                fontSize = fs(17),
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (filtersActive) {
                    "عبارتِ جستجو یا فیلتر را تغییر دهید؛ موارد ذخیره‌شده پاک نشده‌اند."
                } else {
                    "مبالغ تبدیل‌شده را ذخیره کنید تا اینجا نمایش داده شوند. می‌توانید جستجو کنید یا بر اساس اسکن و دستی فیلتر کنید."
                },
                fontSize = fs(13),
                color = palette.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = fs(21)
            )
        }
    }
}

private fun formatTimestamp(timestamp: Long): String {
    return try {
        val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)
        sdf.format(Date(timestamp))
    } catch (_: Exception) {
        ""
    }
}
