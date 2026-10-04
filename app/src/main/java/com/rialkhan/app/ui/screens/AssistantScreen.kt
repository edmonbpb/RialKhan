package com.rialkhan.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.ui.theme.fs
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.rialkhan.app.ui.components.LiveVoicePanel
import com.rialkhan.app.util.ImageEncoder
import com.rialkhan.app.util.LiveVoicePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope

/**
 * صفحه «دستیار مالی هوشمند» (Assistant Screen).
 *
 * چیدمان کاملاً راست‌چین (RTL) شامل:
 * ۱. فهرست اسکرول‌پذیر پیام‌های گفتگو با تمایز کاربر (USER) و دستیار (ASSISTANT).
 * ۲. نمایش تحلیل مالی با قالب GlassCard.
 * ۳. فیلد ورودی پیام در پایین صفحه به همراه دکمه ارسال.
 * ۴. نشانگر بارگذاری هنگام دریافت پاسخ از هوش مصنوعی.
 * ۵. بنر خطا در صورت بروز مشکل در ارتباط.
 */
@Composable
fun AssistantScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val palette = LocalThemeColors.current

    val chatHistory by viewModel.chatHistory.collectAsStateWithLifecycle()
    val chatInput by viewModel.chatInputText.collectAsStateWithLifecycle()
    val isLoading by viewModel.isChatLoading.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val pendingImage by viewModel.pendingReceiptImage.collectAsStateWithLifecycle()
    val voicePhase by viewModel.liveVoicePhase.collectAsStateWithLifecycle()
    val voiceLevel by viewModel.liveVoiceLevel.collectAsStateWithLifecycle()
    val voiceError by viewModel.liveVoiceError.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var micDenied by remember { mutableStateOf(false) }

    val recordAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micDenied = !granted
        if (granted) viewModel.startLiveVoice()
    }

    // PRD.md §4.3 — attach a receipt photo for deep invoice analysis.
    val receiptPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val encoded = ImageEncoder.uriToBase64(context, uri)
            withContext(Dispatchers.Main) { viewModel.attachReceiptImage(encoded) }
        }
    }

    val listState = rememberLazyListState()

    LaunchedEffect(chatHistory.size) {
        if (chatHistory.isNotEmpty()) {
            listState.animateScrollToItem(chatHistory.size - 1)
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.backgroundGradient)
                .imePadding()
        ) {
            ChatHeader(
                messageCount = chatHistory.size,
                onClearChat = { viewModel.clearChat() }
            )

            AnimatedVisibility(
                visible = chatError != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                ErrorBanner(
                    message = chatError ?: "",
                    onDismiss = { viewModel.onChatInputChanged(chatInput) }
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = chatHistory,
                    key = { it.id }
                ) { message ->
                    ChatMessageItem(message = message)
                }

                if (isLoading) {
                    item(key = "loading") {
                        LoadingIndicator()
                    }
                }
            }

            LiveVoicePanel(
                phase = voicePhase,
                level = voiceLevel,
                lastTranscript = null,
                errorMessage = if (micDenied) "اجازهٔ دسترسی به میکروفون داده نشد." else voiceError,
                onToggle = {
                    if (voicePhase == LiveVoicePhase.IDLE) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED
                        ) {
                            viewModel.startLiveVoice()
                        } else {
                            recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    } else {
                        viewModel.stopLiveVoice()
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            ChatInputBar(
                input = chatInput,
                onInputChange = { viewModel.onChatInputChanged(it) },
                onSend = { viewModel.sendChatMessage() },
                isLoading = isLoading,
                hasAttachedImage = pendingImage != null,
                onAttachImage = { receiptPicker.launch("image/*") },
                onRemoveImage = { viewModel.attachReceiptImage(null) },
            )
        }
    }
}

@Composable
private fun ChatHeader(
    messageCount: Int,
    onClearChat: () -> Unit
) {
    val palette = LocalThemeColors.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "دستیار مالی هوشمند",
                fontSize = fs(20),
                fontWeight = FontWeight.Bold,
                color = palette.onBackground
            )
            Text(
                text = "${persianDigits(messageCount.toString())} پیام",
                fontSize = fs(12),
                color = palette.onSurfaceVariant
            )
        }

        if (messageCount > 0) {
            Text(
                text = "پاک‌سازی",
                fontSize = fs(13),
                fontWeight = FontWeight.Medium,
                color = palette.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.primary.copy(alpha = 0.12f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

@Composable
private fun ChatMessageItem(message: ChatMessageEntity) {
    val palette = LocalThemeColors.current
    val isUser = message.role == ChatMessageEntity.ROLE_USER

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.Start else Arrangement.End
    ) {
        if (!isUser) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.primary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "AI",
                    fontSize = fs(11),
                    fontWeight = FontWeight.Bold,
                    color = palette.primary
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
        }

        GlassCard(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            backgroundColor = if (isUser) {
                palette.primary.copy(alpha = 0.15f)
            } else {
                palette.surface.copy(alpha = 0.7f)
            },
            borderColor = if (isUser) {
                palette.primary.copy(alpha = 0.35f)
            } else {
                palette.outline.copy(alpha = 0.25f)
            }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = message.messageText,
                    fontSize = fs(14),
                    lineHeight = fs(20),
                    color = palette.onSurface
                )

                if (message.referencedAmount != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "مبلغ مرجع: ${persianAmount(message.referencedAmount)} ریال",
                        fontSize = fs(11),
                        color = palette.onSurfaceVariant
                    )
                }
            }
        }

        if (isUser) {
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(palette.secondary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "ش",
                    fontSize = fs(13),
                    fontWeight = FontWeight.Bold,
                    color = palette.secondary
                )
            }
        }
    }
}

@Composable
private fun LoadingIndicator() {
    val palette = LocalThemeColors.current

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End
    ) {
        GlassCard(
            shape = RoundedCornerShape(18.dp),
            backgroundColor = palette.surface.copy(alpha = 0.7f),
            borderColor = palette.outline.copy(alpha = 0.25f)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                repeat(3) { index ->
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                palette.primary.copy(alpha = 0.4f + (index * 0.2f))
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit
) {
    val palette = LocalThemeColors.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        GlassCard(
            shape = RoundedCornerShape(12.dp),
            backgroundColor = Color(0xFFE53935).copy(alpha = 0.12f),
            borderColor = Color(0xFFE53935).copy(alpha = 0.4f)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = message,
                    modifier = Modifier.weight(1f),
                    fontSize = fs(13),
                    color = Color(0xFFFF5252)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "بستن",
                    fontSize = fs(12),
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFFF5252),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFFE53935).copy(alpha = 0.15f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun ChatInputBar(
    input: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    isLoading: Boolean,
    hasAttachedImage: Boolean,
    onAttachImage: () -> Unit,
    onRemoveImage: () -> Unit,
) {
    val palette = LocalThemeColors.current

    Column(modifier = Modifier.fillMaxWidth()) {
        if (hasAttachedImage) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = palette.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "تصویر فیش آمادهٔ ارسال است",
                    fontSize = fs(12),
                    color = palette.onSurface,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onRemoveImage) {
                    Text("حذف", color = palette.errorColor, fontSize = fs(12))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface.copy(alpha = 0.5f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(
                onClick = onAttachImage,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PhotoLibrary,
                    contentDescription = "افزودن تصویر فیش",
                    tint = if (hasAttachedImage) palette.primary else palette.onSurfaceVariant,
                )
            }
        OutlinedTextField(
            value = input,
            onValueChange = onInputChange,
            modifier = Modifier.weight(1f),
            placeholder = {
                Text(
                    text = "پیام خود را بنویسید...",
                    fontSize = fs(14),
                    color = palette.onSurfaceVariant
                )
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = palette.primary.copy(alpha = 0.6f),
                unfocusedBorderColor = palette.outline.copy(alpha = 0.3f),
                focusedContainerColor = palette.surface.copy(alpha = 0.8f),
                unfocusedContainerColor = palette.surface.copy(alpha = 0.5f)
            ),
            singleLine = false,
            maxLines = 4
        )

        IconButton(
            onClick = onSend,
            enabled = input.isNotBlank() && !isLoading,
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(
                    if (input.isNotBlank() && !isLoading) {
                        palette.primary
                    } else {
                        palette.primary.copy(alpha = 0.25f)
                    }
                ),
            colors = IconButtonDefaults.iconButtonColors(
                contentColor = palette.onPrimary,
                disabledContentColor = palette.onSurfaceVariant
            )
        ) {
            Icon(
                imageVector = Icons.Rounded.Send,
                contentDescription = "ارسال پیام",
                modifier = Modifier.size(22.dp)
            )
            }
        }
    }
}
