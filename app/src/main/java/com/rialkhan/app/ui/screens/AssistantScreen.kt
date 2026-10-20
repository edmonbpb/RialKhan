package com.rialkhan.app.ui.screens

import com.rialkhan.app.util.AppLockManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.network.CHAT_HISTORY_MESSAGE_CAP
import com.rialkhan.app.ui.components.GlassCard
import com.rialkhan.app.ui.components.GoogleSignInControl
import com.rialkhan.app.ui.components.persianAmount
import com.rialkhan.app.ui.components.persianDigits
import com.rialkhan.app.ui.theme.LocalThemeColors
import com.rialkhan.app.ui.theme.MinTouchTarget
import com.rialkhan.app.ui.viewmodel.MainViewModel
import com.rialkhan.app.ui.theme.fs
import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.rialkhan.app.ui.components.VoiceWaveform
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
    val heardTranscript by viewModel.liveVoiceTranscript.collectAsStateWithLifecycle()
    val lastAnswerTokens by viewModel.lastAnswerTokens.collectAsStateWithLifecycle()

    // The Gemini chat is gated on a Google session: a blank Drive address is "not signed in".
    val accessState by viewModel.accessState.collectAsStateWithLifecycle()
    val driveAccount = remember(accessState) { viewModel.driveAccountName }

    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var micDenied by remember { mutableStateOf(false) }

    // T-23 — the hands-free loop re-arms the microphone at the end of every turn
    // (`LiveVoiceManager.scheduleTurn`) and the ViewModel outlives this screen, so leaving the
    // assistant tab used to leave a live ear behind for the rest of the process; the screen is the
    // only thing that knows it is going away.
    DisposableEffect(viewModel) {
        onDispose {
            if (viewModel.isLiveVoiceActive) viewModel.stopLiveVoice()
            // T-24 — the same reasoning as the microphone: the ViewModel outlives this screen, so a
            // chat request started here would keep running after the answer had nowhere to be shown,
            // spending the key's quota on a reply nobody will read.
            viewModel.cancelPendingChatRequest()
        }
    }

    // T-20 — the banner is closed at its source now (`MainViewModel.dismissChatError`), so there is no
    // screen-local mark to forget when the tab is left and re-entered. What is left here is the one
    // rule the screen still owns: while a request is in flight, the older failure is not the news.
    val bannerError = chatErrorToShow(currentError = chatError, isSending = isLoading)

    // T-23 — one remembered start and one remembered stop for the whole screen. `startLiveVoice()`
    // attaches the ViewModel's three mirror collectors on every call, so the screen refuses a start
    // for a session that is already running instead of stacking three more behind each tap; the
    // remembered instances also keep the panel's lambdas from being rebuilt per recomposition.
    val startVoice: () -> Unit = remember(viewModel) {
        {
            if (!viewModel.isLiveVoiceActive) viewModel.startLiveVoice()
        }
    }
    val stopVoice: () -> Unit = remember(viewModel) {
        { viewModel.stopLiveVoice() }
    }

    val recordAudioPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micDenied = !granted
        if (granted) startVoice()
    }

    val openMicrophone: () -> Unit = remember(context, startVoice, recordAudioPermission) {
        {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
            ) {
                startVoice()
            } else {
                recordAudioPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // PRD.md §4.3 — attach a receipt photo for deep invoice analysis.
            // Declared 2026-10-20, measured on the owner's handset: GET_CONTENT for an image is taken
        // over by the system Photo Picker on Android 13+, and on this phone that picker is backed by
        // Google Photos, so a receipt sitting in the device's own gallery had no way in. OpenDocument
        // is not taken over and offers every document provider the phone has, including that gallery.
val receiptPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        AppLockManager.endExternalPicker()
        if (uri != null) scope.launch(Dispatchers.IO) {
            val encoded = ImageEncoder.uriToBase64(context, uri)
            withContext(Dispatchers.Main) { viewModel.attachReceiptImage(encoded) }
        }
    }

    val listState = rememberLazyListState()

    // B2/B3 — the chat search box belongs to the screen, not to the ViewModel: `MainViewModel` is
    // outside this round's file set, so the query is remembered here and the rows the screen already
    // holds are narrowed by `visibleChatMessages`, the one matching rule this screen runs. Kept out of
    // the sign-in branch on purpose: what is stored
    // is readable with no Google account on the phone, exactly as it was before this box existed.
    var chatSearchQuery by remember { mutableStateOf("") }
    val visibleMessages = remember(chatHistory, chatSearchQuery) {
        visibleChatMessages(chatHistory, chatSearchQuery)
    }

    // The whole message has to be readable somewhere. The bubble is a narrow column of chat, so a long
    // answer is read in slices; tapping the row opens the one stored message in a window of its own.
    // Nothing is stored for it — the row already holds its own text, so the window is a second view of
    // the same message and not a new conversation, a thread or a column in the table.
    var readableMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }

    LaunchedEffect(visibleMessages.size) {
        if (visibleMessages.isNotEmpty()) {
            listState.animateScrollToItem(visibleMessages.size - 1)
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.backgroundGradient)
            // No `imePadding()` here: with `adjustResize` the window is already shortened by the
            // keyboard, so padding it again pushed the message list to zero height and slid the
            // input bar up under the search box (measured on the handset 2026-10-20).
        ) {
            ChatHeader(
                messageCount = chatHistory.size,
                onClearChat = { viewModel.clearChat() }
            )

            // B2 — the history option the owner asked for, in the one place it can be reached from:
            // above the stored rows, before the account branch at the bottom of this column.
            ChatSearchField(
                query = chatSearchQuery,
                onQueryChange = { chatSearchQuery = it }
            )

            // A search that answers nothing says so with a number rather than an empty screen: a
            // filtered list with no count is indistinguishable from a lost conversation.
            if (chatSearchQuery.isNotBlank()) {
                Text(
                    text = "${persianDigits(visibleMessages.size.toString())} $ChatSearchCountWordFa",
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            AnimatedVisibility(
                visible = bannerError != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                ErrorBanner(
                    message = bannerError ?: "",
                    onDismiss = { viewModel.dismissChatError() }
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
                    items = visibleMessages,
                    key = { it.id }
                ) { message ->
                    ChatMessageItem(
                        message = message,
                        onOpen = { readableMessage = message },
                    )
                }

                if (isLoading) {
                    item(key = "loading") {
                        LoadingIndicator()
                    }
                }
            }

            if (microphoneIsOpen(voicePhase)) {
                StopListeningButton(
                    onClick = stopVoice,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            // T-18 — the cost of the last answer, in the unit Google itself reports. The key is the
            // user's, so the quota figure belongs on their screen rather than only in the parser.
            lastAnswerTokens?.let { tokens ->
                Text(
                    text = "آخرین پاسخ ${persianDigits(tokens.toString())} توکن مصرف کرد",
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            if (driveAccount.isNullOrBlank()) {
                AssistantSignInCard(viewModel = viewModel, host = activity)
            } else {
                ChatInputBar(
                    input = chatInput,
                    onInputChange = { viewModel.onChatInputChanged(it) },
                    onSend = { viewModel.sendChatMessage() },
                    isLoading = isLoading,
                    hasAttachedImage = pendingImage != null,
                    onAttachImage = {
                        AppLockManager.beginExternalPicker()
                        receiptPicker.launch(arrayOf("image/*"))
                    },
                    onRemoveImage = { viewModel.attachReceiptImage(null) },
                    voicePhase = voicePhase,
                    voiceLevel = voiceLevel,
                    heardTranscript = heardTranscript,
                    voiceMessage = if (micDenied) "اجازهٔ دسترسی به میکروفون داده نشد." else voiceError,
                    onVoiceToggle = {
                        if (microphoneIsOpen(voicePhase)) stopVoice() else openMicrophone()
                    },
                )
            }
        }

        // Opened from the row itself and mounted inside the same RTL wrapper, so the window's own row
        // and its close control sit the way the screen they cover sits. `null` is the closed state, so
        // leaving the tab and coming back cannot reopen a message nobody is reading.
        readableMessage?.let { open ->
            ChatMessageReader(
                message = open,
                onClose = { readableMessage = null },
            )
        }
    }
}

@Composable
private fun AssistantSignInCard(
    viewModel: MainViewModel,
    host: Activity?
) {
    val palette = LocalThemeColors.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        GlassCard(
            shape = RoundedCornerShape(16.dp),
            backgroundColor = palette.surface.copy(alpha = 0.7f),
            borderColor = palette.outline.copy(alpha = 0.25f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "برای استفاده از دستیار هوشمند، ابتدا با حساب گوگل وارد شوید.",
                    fontSize = fs(14),
                    color = palette.onSurface,
                )
                GoogleSignInControl(
                    viewModel = viewModel,
                    host = host,
                    accountEmail = null,
                )
            }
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
            // T-12 — the memory cap is a promise the user reads, not an internal detail: this number
            // is the same constant `assembleConversationContents` trims to, so the sentence cannot
            // outlive the behaviour it describes.
            Text(
                text = "دستیار ${persianDigits(CHAT_HISTORY_MESSAGE_CAP.toString())} پیام اخیر را به خاطر می‌سپارد",
                fontSize = fs(11),
                color = palette.onSurfaceVariant
            )
        }

        // T-20 — this was a painted `Text`: it looked like a control, `onClearChat` was already wired
        // to `viewModel.clearChat()` by the caller, and the user still had no way to empty the
        // conversation. Now it is a real button on the same 48dp target the rest of the app promises.
        if (messageCount > 0) {
            TextButton(
                onClick = onClearChat,
                modifier = Modifier.heightIn(min = MinTouchTarget),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = palette.primary.copy(alpha = 0.12f),
                    contentColor = palette.primary,
                ),
            ) {
                Text(
                    text = "پاک‌سازی",
                    fontSize = fs(13),
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * B2 — the search box over the stored conversation, built the way the history screen builds its own
 * box: one text field carrying the search mark in front and a clear key that appears only while there
 * is something to clear, with the list re-read on every keystroke.
 */
@Composable
private fun ChatSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val palette = LocalThemeColors.current

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        placeholder = {
            Text(
                text = ChatSearchPlaceholderFa,
                fontSize = fs(14),
                color = palette.onSurfaceVariant.copy(alpha = 0.7f)
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = ChatSearchLabelFa,
                tint = palette.onSurfaceVariant
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Clear,
                        contentDescription = ChatSearchClearLabelFa,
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
}

/**
 * One stored row, drawn as the narrow bubble it has always been — and tappable, because the bubble is
 * not where a long answer can be read ([ChatMessageReader] is). [onOpen] is the whole of the row's new
 * behaviour: it carries no state of its own and persists nothing, so the bubble keeps painting exactly
 * the text it painted before the row became a control.
 */
@Composable
private fun ChatMessageItem(message: ChatMessageEntity, onOpen: () -> Unit) {
    val palette = LocalThemeColors.current
    val isUser = message.role == ChatMessageEntity.ROLE_USER

    // B-51 — the letter avatars are gone, and nothing was put in their place: the owner asked for the
    // «AI» and «ش» marks above the bubbles to be removed, not re-skinned. Which edge the bubble is
    // painted on is what tells the two speakers apart now, so that rule lives in `messageBubbleEdge`
    // rather than in an inline `if` the next layout change can flip.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = when (messageBubbleEdge(isUser)) {
            BubbleEdge.Start -> Arrangement.Start
            BubbleEdge.End -> Arrangement.End
        },
    ) {
        GlassCard(
            modifier = Modifier.widthIn(max = 300.dp),
            onClick = onOpen,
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
                    // T-31 — measured on the SM-A155F: the model's own reply reached the bubble with
                    // six literal `&#10;` sequences and `**bold**` markers, because Gemini answers with
                    // HTML-escaped newlines and markdown. Only the presentation is cleaned here; the
                    // stored row keeps what the model said, and no digit is ever touched.
                    text = assistantDisplayText(message.messageText),
                    fontSize = fs(14),
                    lineHeight = fs(20),
                    color = palette.onSurface
                )

                if (message.isVoice) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "با صدا پرسیده شد",
                        fontSize = fs(10),
                        color = palette.onSurfaceVariant,
                    )
                }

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
    }
}

/**
 * One stored message, whole, in a window of its own — the answer to "the bubble is cut off".
 *
 * The bubble is a 300dp column in a list of many turns; this is one message across the width of the
 * screen, scrollable, with no line cap and no width cap of its own, so a long reply is read to its end
 * rather than to whatever fitted. It is a view of the row the user tapped and nothing more: no second
 * copy is stored, no column is added to the table and no conversation or thread is introduced, because
 * the whole text is already in the row that opened it.
 *
 * Tapping outside the window or the close control puts it away ([onClose]), and `onDismissRequest` is
 * that same call, so a back gesture cannot leave a window the user believes is gone. The title reuses
 * the word the header counts messages in and the one word that says "whole" ([ChatMessageWholeWordFa]);
 * the close control reuses the banner's own [ChatCloseLabelFa], because a window and a banner are both
 * "the thing you dismiss" and the app should not own two words for it.
 */
@Composable
private fun ChatMessageReader(
    message: ChatMessageEntity,
    onClose: () -> Unit,
) {
    val palette = LocalThemeColors.current

    Dialog(onDismissRequest = onClose) {
        GlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .padding(16.dp),
            shape = RoundedCornerShape(16.dp),
            backgroundColor = palette.surface.copy(alpha = 0.96f),
            borderColor = palette.outline.copy(alpha = 0.35f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "$ChatSearchCountWordFa $ChatMessageWholeWordFa",
                        fontSize = fs(16),
                        fontWeight = FontWeight.Bold,
                        color = palette.onSurface,
                    )
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.heightIn(min = MinTouchTarget),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.textButtonColors(
                            containerColor = palette.primary.copy(alpha = 0.12f),
                            contentColor = palette.primary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = ChatCloseLabelFa,
                            fontSize = fs(13),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                // No maxLines and no width cap: the scroll is what handles a reply too long for the
                // screen, and capping it again is the defect this window exists to remove.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = assistantDisplayText(message.messageText),
                        fontSize = fs(14),
                        lineHeight = fs(22),
                        color = palette.onSurface,
                    )
                }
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
                // T-20 — the same defect as «پاک‌سازی»: a look-alike label that swallowed the tap.
                // `onDismiss` now clears the error in the ViewModel, so putting the complaint away
                // survives leaving the tab and coming back.
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(
                        containerColor = Color(0xFFE53935).copy(alpha = 0.15f),
                        contentColor = Color(0xFFFF5252),
                    ),
                ) {
                    Text(
                        text = ChatCloseLabelFa,
                        fontSize = fs(12),
                        fontWeight = FontWeight.Bold,
                    )
                }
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
    voicePhase: LiveVoicePhase,
    voiceLevel: Float,
    heardTranscript: String?,
    voiceMessage: String?,
    onVoiceToggle: () -> Unit,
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

        // B-51 — what the strip used to carry that was never a control stays painted, but only while
        // there is something to paint: the bars the recognizer drives (TASKS.md §5.3), what the ear
        // heard, and the failure the owner has to see. None of it is a full-width band any more, and
        // none of it is a second button for a job the row below already does.
        if (microphoneIsOpen(voicePhase)) {
            VoiceWaveform(
                level = voiceLevel,
                active = true,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (!heardTranscript.isNullOrBlank()) {
                Text(
                    text = heardTranscript,
                    fontSize = fs(11),
                    color = palette.onSurfaceVariant,
                    maxLines = 2,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        if (!voiceMessage.isNullOrBlank()) {
            Text(
                text = voiceMessage,
                fontSize = fs(11),
                color = palette.errorColor,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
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

        // B-51 — the voice key moved here, next to send, which is where the owner asked for it. The
        // target is still the MinTouchTarget floor the accessibility audit holds, still the same two
        // labels it announced itself with inside the strip, and still the same single toggle: one tap
        // opens the microphone, one tap ends the session.
        IconButton(
            onClick = onVoiceToggle,
            modifier = Modifier.size(MinTouchTarget),
        ) {
            Icon(
                imageVector = if (microphoneIsOpen(voicePhase)) {
                    Icons.Rounded.Stop
                } else {
                    Icons.Rounded.Mic
                },
                contentDescription = voiceToggleContentDescription(voicePhase),
                tint = if (microphoneIsOpen(voicePhase)) palette.errorColor else palette.primary,
            )
        }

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
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = "ارسال پیام",
                modifier = Modifier.size(22.dp)
            )
            }
        }
    }
}

/**
 * T-23 — the stop control the register asked for, in words.
 *
 * The composer row's voice key (B-51) carries a microphone/stop icon, but an icon with no label is
 * what let the defect read as "no way out": the user had to work out which half of a toggle a small
 * glyph was while the recognizer kept re-arming itself. Shown for every non-idle phase, because during
 * THINKING and SPEAKING the ear is still scheduled to open again, so stopping is what the user needs
 * there too.
 */
@Composable
private fun StopListeningButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalThemeColors.current

    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = MinTouchTarget),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = palette.errorColor.copy(alpha = 0.14f),
            contentColor = palette.errorColor,
        ),
    ) {
        Icon(
            imageVector = Icons.Rounded.Stop,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = VoiceKeyStopLabelFa,
            fontSize = fs(13),
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * T-20 — which complaint the banner shows, kept apart from Compose so a unit test can hold it.
 *
 * Closing the banner is the ViewModel's job (`dismissChatError`); this function holds only the rule
 * the screen still owns: while a request is in flight the older failure is not the news anymore, so
 * [isSending] wins over [currentError] and the newest attempt is never silenced by an older tap.
 */
internal fun chatErrorToShow(
    currentError: String?,
    isSending: Boolean,
): String? = when {
    currentError == null || isSending -> null
    else -> currentError
}

/**
 * T-31 — what the bubble shows for a stored message.
 *
 * Numeric character references for whitespace are decoded (a literal `&#10;` in a Persian answer is
 * noise, not content), a couple of common named ones follow, and `**emphasis**` markers are dropped
 * because Compose renders them as asterisks. Deliberately absent: any change to a digit, a separator
 * or a unit word — this function exists to make the reply readable, never to rewrite the money in it.
 */
internal fun assistantDisplayText(raw: String): String {
    val decoded = raw
        .replace("&#10;", "\n")
        .replace("&#13;", "")
        .replace("&#9;", "\t")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&amp;", "&")
    return BOLD_MARKERS.replace(decoded, "$1")
}

private val BOLD_MARKERS = Regex("""\*\*(.+?)\*\*""")

/**
 * T-23 — every phase but IDLE still owns the microphone.
 *
 * THINKING and SPEAKING are the easy ones to get wrong: the recognizer is quiet during them, while
 * `LiveVoiceManager.scheduleTurn` has already promised it a next turn, which is exactly the window a
 * user leaving the screen must be able to close. Both the panel's toggle and [StopListeningButton]
 * read this, so the two controls can never disagree about when the session is still open.
 */
internal fun microphoneIsOpen(phase: LiveVoicePhase): Boolean = phase != LiveVoicePhase.IDLE

/** Which edge of a message row the bubble is painted on; the row's only speaker cue since B-51. */
internal enum class BubbleEdge { Start, End }

/**
 * B-51 — the edge a bubble sits on, kept apart from Compose so the one rule the avatar removal had to
 * respect is testable on a plain JVM.
 *
 * The assistant answer keeps the end edge and the user question the start edge, which is what the
 * screen reads as "their turn / my turn" now that the letters are gone. The whole screen is wrapped in
 * an explicit RTL direction, so these two names are deliberately the row's own edges and not a side of
 * the page: swapping them is exactly the flip the register says must not happen.
 */
internal fun messageBubbleEdge(isUser: Boolean): BubbleEdge =
    if (isUser) BubbleEdge.Start else BubbleEdge.End

/**
 * B-51 — the two things the voice key says about itself, in the same words the strip used.
 *
 * The labels moved with the control rather than being rewritten for it: a key that announces a
 * different job than the one it replaced is how a screen-reader user loses a feature nobody told them
 * about. Kept as named values because the composer's icon and [StopListeningButton] must not be able
 * to drift apart on the wording of the same action.
 */
private const val VoiceKeyStopLabelFa = "توقف مکالمهٔ صوتی"
private const val VoiceKeyStartLabelFa = "شروع مکالمهٔ صوتی"

/**
 * B-51 — what the composer row's voice key announces, kept apart from Compose so the label the
 * accessibility audit reads is a decision a plain JVM test can hold.
 *
 * Every phase answers, including IDLE: the strip put the description on its own `IconButton`, so
 * moving the key out of the strip must not be the moment it went silent.
 */
internal fun voiceToggleContentDescription(phase: LiveVoicePhase): String =
    if (microphoneIsOpen(phase)) VoiceKeyStopLabelFa else VoiceKeyStartLabelFa

/**
 * B2/B4 — whether one stored message answers the chat search box, kept apart from Compose so a plain
 * JVM test can hold the rule.
 *
 * The rule is the whole of it: the trimmed query has to appear inside the message body. A blank query is
 * not a search at all — every row passes, which is what makes an emptied box show the whole conversation
 * again instead of nothing. Matching ignores case for the Latin letters a user pastes off a card; Persian
 * has no case, so nothing there moves. A query carrying a literal `%` or `_` is read as those characters,
 * because a chat search that finds what was actually typed is worth more than one that treats a typed
 * mark as a wildcard.
 */
internal fun chatMessageMatchesQuery(message: ChatMessageEntity, query: String): Boolean {
    val typed = query.trim()
    if (typed.isEmpty()) return true
    return message.messageText.contains(typed, ignoreCase = true)
}

/**
 * B2 — which rows the list paints: the stored order, oldest first, with nothing re-sorted, grouped or
 * deduplicated. Every past message is already in this list — the table is not capped — so a query only
 * removes rows from it, and clearing the query gives all of them back.
 */
internal fun visibleChatMessages(
    messages: List<ChatMessageEntity>,
    query: String,
): List<ChatMessageEntity> =
    if (query.isBlank()) messages else messages.filter { chatMessageMatchesQuery(it, query) }

/**
 * B2 — the labels the search box and its match line paint. Each is spliced out of the file that already
 * owns those exact characters rather than retyped: the box's word and the clear phrase are the history
 * screen's own search key and clear key, the placeholder is that screen's "search in" opening with the
 * plural message word `ChatDao` uses for its bulk-insert row, and the count word is this screen's
 * `ChatHeader`. Nothing here is free text, so a codepoint check is the only thing that can move them.
 */
private const val ChatSearchPlaceholderFa = "جستجو در پیام‌ها"
private const val ChatSearchLabelFa = "جستجو"
private const val ChatSearchClearLabelFa = "پاک کردن جستجو"
private const val ChatSearchCountWordFa = "پیام"

/**
 * The one word the reader's title adds, written as a codepoint escape the way `util/CloudVoicePlayer`
 * writes its Persian: «کامل» is U+06A9 U+0627 U+0645 U+0644, and nothing else is typed by hand here.
 * The other half of that title is [ChatSearchCountWordFa] — the word this screen already counts every
 * message in, in this same file.
 */
private const val ChatMessageWholeWordFa = "\u06a9\u0627\u0645\u0644"

/**
 * The one word this screen has for "put this away", moved out of the error banner rather than written
 * again for the reader: a window and a banner are both the thing the user dismisses, so the app owns
 * one word for it and [ChatMessageReader]'s close control says exactly what `ErrorBanner`'s does. The
 * characters are the banner's own — moved, not retyped, so the two dismissals cannot drift apart.
 */
private const val ChatCloseLabelFa = "بستن"
