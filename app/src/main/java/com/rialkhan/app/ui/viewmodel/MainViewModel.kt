package com.rialkhan.app.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rialkhan.app.auth.GoogleAuthManager
import com.rialkhan.app.auth.GoogleDriveSyncManager
import com.rialkhan.app.auth.GoogleIdentityLauncher
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.auth.UnconfiguredGoogleIdentityLauncher
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.data.model.OcrResult
import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.data.network.DnsConfig
import com.rialkhan.app.data.network.DnsLatencyResult
import com.rialkhan.app.data.network.DnsMode
import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.data.network.ProxyType
import com.rialkhan.app.data.repository.ChatRepository
import com.rialkhan.app.data.repository.ChatRepositoryImpl
import com.rialkhan.app.data.repository.HistoryRepository
import com.rialkhan.app.data.repository.HistoryRepositoryImpl
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.ocr.ReceiptOcrProcessor
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionScanResult
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.AppThemeMode
import com.rialkhan.app.ui.theme.DayNightMode
import com.rialkhan.app.util.AccessState
import com.rialkhan.app.util.AccessStateManager
import com.rialkhan.app.util.AppPreferences
import com.rialkhan.app.util.GeminiKeyFormat
import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.LiveVoiceManager
import com.rialkhan.app.util.LiveVoicePhase
import com.rialkhan.app.util.SpeechHelper
import com.rialkhan.app.util.ThemePreferencesManager
import com.rialkhan.app.util.UserApiKeyManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    val historyRepository: HistoryRepository = HistoryRepositoryImpl(db.historyDao())
    val chatRepository: ChatRepository = ChatRepositoryImpl(db.chatDao())
    val networkManager = AppNetworkManager()
    val geminiClient = GeminiClient(networkManager)
    val ocrProcessor = ReceiptOcrProcessor()

    private val prefsManager = ThemePreferencesManager(application)
    private val apiKeyManager = UserApiKeyManager(application)
    val speechHelper = SpeechHelper(application)

    private val accessManager = AccessStateManager(application)
    private val googleAuthManager = GoogleAuthManager(application)

    /**
     * PRD.md §4.5 — the Google door as the gate sees it. It is `Unconfigured` in this build because
     * no OAuth client id exists yet, and the launcher says so rather than faking a session.
     * `LoginScreen` calls [GoogleIdentityLauncher.requestIdentity] itself; [requestGoogleIdentity]
     * is the same call with the bookkeeping attached, for any caller that would rather not handle
     * the outcome.
     */
    val googleIdentityLauncher: GoogleIdentityLauncher = UnconfiguredGoogleIdentityLauncher()

    /**
     * SPEC.md §3.1 — the only thing that decides whether the app is readable. `MainActivity`
     * renders `LoginScreen` alone while [AccessState.isLocked] holds.
     */
    val accessState: StateFlow<AccessState> = accessManager.accessState

    // Navigation & Theme
    private val _currentScreen = MutableStateFlow(AppScreen.MANUAL)
    val currentScreen: StateFlow<AppScreen> = _currentScreen.asStateFlow()

    private val _preferences = prefsManager.preferences
    val preferences: StateFlow<AppPreferences> = _preferences

    val currentTheme: StateFlow<AppThemeMode> = _preferences
        .map { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _preferences.value.themeMode)

    val dayNight: StateFlow<DayNightMode> = _preferences
        .map { it.dayNight }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _preferences.value.dayNight)

    val typography: StateFlow<com.rialkhan.app.ui.theme.AppTypographyConfig> = _preferences
        .map { it.font }
        .stateIn(viewModelScope, SharingStarted.Eagerly, _preferences.value.font)

    // Manual input state
    private val _manualInputText = MutableStateFlow("")
    val manualInputText: StateFlow<String> = _manualInputText.asStateFlow()

    private val _isInputRial = MutableStateFlow(true)
    val isInputRial: StateFlow<Boolean> = _isInputRial.asStateFlow()

    private val _manualConversionResult = MutableStateFlow<ConversionResult?>(null)
    val manualConversionResult: StateFlow<ConversionResult?> = _manualConversionResult.asStateFlow()

    // OCR scan state
    private val _isOcrScanning = MutableStateFlow(false)
    val isOcrScanning: StateFlow<Boolean> = _isOcrScanning.asStateFlow()

    private val _ocrResult = MutableStateFlow<OcrResult?>(null)
    val ocrResult: StateFlow<OcrResult?> = _ocrResult.asStateFlow()

    private val _selectedCandidate = MutableStateFlow<OcrCandidate?>(null)
    val selectedCandidate: StateFlow<OcrCandidate?> = _selectedCandidate.asStateFlow()

    // Gemini vision state (SPEC.md §2.1). The scanner reuses the same geminiClient and the same
    // local OCR processor, so a receipt has one key, one proxy route and one offline engine.
    private val visionScanner = ReceiptVisionScanner(
        geminiClient = geminiClient,
        ocrProcessor = ocrProcessor,
    )

    private val _visionResult = MutableStateFlow<VisionScanResult?>(null)

    /**
     * The one honest receipt reading. `ReceiptReading.amountRial` is the number the engine
     * *reported*, deliberately un-converted: when [com.rialkhan.app.domain.vision.ReceiptReading.amountMayBeToman]
     * holds, a call site that wants Rial must multiply by ten itself, exactly as
     * [selectCandidate] does for the local candidates.
     */
    val visionResult: StateFlow<VisionScanResult?> = _visionResult.asStateFlow()

    private val _isVisionScanning = MutableStateFlow(false)
    val isVisionScanning: StateFlow<Boolean> = _isVisionScanning.asStateFlow()

    // History state
    private val _historySearchQuery = MutableStateFlow("")
    val historySearchQuery: StateFlow<String> = _historySearchQuery.asStateFlow()

    private val _historyTypeFilter = MutableStateFlow<String?>(null)
    val historyTypeFilter: StateFlow<String?> = _historyTypeFilter.asStateFlow()

    val historyList: StateFlow<List<HistoryItemEntity>> = combine(
        historyRepository.allHistory,
        _historySearchQuery,
        _historyTypeFilter,
    ) { all: List<HistoryItemEntity>, query: String, typeFilter: String? ->
        var list = if (typeFilter != null) all.filter { it.type == typeFilter } else all
        if (query.isNotBlank()) {
            val normalizedQuery = PersianNumberUtil.toEnglishDigits(query.trim())
            list = list.filter { item ->
                item.rialAmount.toString().contains(normalizedQuery) ||
                    item.tomanAmount.toString().contains(normalizedQuery) ||
                    item.tomanWords.contains(query, ignoreCase = true) ||
                    (item.notes?.contains(query, ignoreCase = true) == true)
            }
        }
        list
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Chat / assistant state
    val chatHistory: StateFlow<List<ChatMessageEntity>> = chatRepository.allMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private val _chatInputText = MutableStateFlow("")
    val chatInputText: StateFlow<String> = _chatInputText.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _pendingReceiptImage = MutableStateFlow<String?>(null)
    val pendingReceiptImage: StateFlow<String?> = _pendingReceiptImage.asStateFlow()

    // Network / anti-sanction state
    private val _dnsLatencies = MutableStateFlow<Map<DnsMode, DnsLatencyResult>>(emptyMap())
    val dnsLatencies: StateFlow<Map<DnsMode, DnsLatencyResult>> = _dnsLatencies.asStateFlow()

    private val _geminiHealth = MutableStateFlow<GeminiHealthStatus>(GeminiHealthStatus.Idle)
    val geminiHealth: StateFlow<GeminiHealthStatus> = _geminiHealth.asStateFlow()

    private val _geminiApiKey = MutableStateFlow(apiKeyManager.readKey())
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _apiKeyValidation = MutableStateFlow(GeminiKeyFormat.validate(_geminiApiKey.value))
    val apiKeyValidation: StateFlow<ApiKeyValidation> = _apiKeyValidation.asStateFlow()

    val apiKeyStoredInPlaintext: Boolean get() = apiKeyManager.isPlaintextFallback

    // Live voice
    private val _liveVoicePhase = MutableStateFlow(LiveVoicePhase.IDLE)
    val liveVoicePhase: StateFlow<LiveVoicePhase> = _liveVoicePhase.asStateFlow()

    private val _liveVoiceLevel = MutableStateFlow(0f)
    val liveVoiceLevel: StateFlow<Float> = _liveVoiceLevel.asStateFlow()

    private val _liveVoiceError = MutableStateFlow<String?>(null)
    val liveVoiceError: StateFlow<String?> = _liveVoiceError.asStateFlow()

    private val _voiceSheetVisible = MutableStateFlow(false)

    /**
     * PRD.md §4.4 — the pitch/rate sheet is app state rather than composable state, so Settings
     * owns one open/closed value that survives the screen it is rendered from.
     */
    val voiceSheetVisible: StateFlow<Boolean> = _voiceSheetVisible.asStateFlow()

    // Cloud and local backup (TASKS.md §5.5 tab 4)
    private val driveSync = GoogleDriveSyncManager(
        context = application,
        database = db,
        networkManager = networkManager,
    )

    private val _backupOutcome = MutableStateFlow<SyncOutcome?>(null)
    val backupOutcome: StateFlow<SyncOutcome?> = _backupOutcome.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    val googleAccounts: List<com.rialkhan.app.auth.GoogleAccount>
        get() = driveSync.accounts()

    private val liveVoice = LiveVoiceManager(
        speech = speechHelper,
        scope = viewModelScope,
        askAssistant = { transcript -> askAssistantText(transcript) },
    )

    init {
        networkManager.updateConfig(_preferences.value.dnsConfig)
        speechHelper.setRate(_preferences.value.voiceRate)
        speechHelper.setPitch(_preferences.value.voicePitch)
        benchmarkDnsServers()
    }

    // ---- access gate ------------------------------------------------------

    /**
     * SPEC.md §3.2 step 2, in the order the spec lists it: the Google session is dropped, both
     * gate flags go down (`is_guest_mode` included — [AccessStateManager.lockOut] writes all three
     * keys in one commit), and the active tab becomes LOGIN. The flags are what locks the UI; the
     * tab only records where the user was, so TEST_PLAN.md §3.2 step 4 holds even if a screen ever
     * asks for `currentScreen` while locked.
     */
    fun logoutUser() {
        googleAuthManager.signOut()
        accessManager.lockOut()
        _currentScreen.value = AppScreen.LOGIN
    }

    /**
     * TEST_PLAN.md §3.1 — one tap on the guest door and every section is reachable; nothing here is
     * narrowed for a guest, and no Google call is made.
     */
    fun continueAsGuest() {
        accessManager.enterAsGuest()
        landOnFirstScreenAfterUnlock()
    }

    /**
     * PRD.md §4.5 — records the address a verified identity handed back. Never call it with typed
     * text: [AccessStateManager.signInWith] exists precisely because no path accepts that.
     */
    fun onGoogleSignedIn(accountEmail: String) {
        accessManager.signInWith(accountEmail)
        landOnFirstScreenAfterUnlock()
    }

    /**
     * Runs the account picker and books whatever it honestly reports. [LoginScreen] drives the
     * launcher itself and only this VM may write the gate, so a caller that uses this does not have
     * to remember to. Nothing unlocks unless the outcome is
     * [GoogleIdentityOutcome.SignedIn], which today no launcher can produce.
     */
    suspend fun requestGoogleIdentity(activity: Activity?): GoogleIdentityOutcome {
        val outcome = googleIdentityLauncher.requestIdentity(activity)
        if (outcome is GoogleIdentityOutcome.SignedIn) onGoogleSignedIn(outcome.email)
        return outcome
    }

    private fun landOnFirstScreenAfterUnlock() {
        if (_currentScreen.value == AppScreen.LOGIN) _currentScreen.value = AppScreen.MANUAL
    }

    // ---- appearance -------------------------------------------------------

    /**
     * Navigation between the six real destinations. [AppScreen.LOGIN] is not selectable: the gate
     * is a lock, not a tab, and [logoutUser] is the only way back to it.
     */
    fun setScreen(screen: AppScreen) {
        if (screen == AppScreen.LOGIN) return
        _currentScreen.value = screen
    }

    fun setTheme(theme: AppThemeMode) = updatePrefs { it.copy(themeMode = theme) }

    fun setDayNight(mode: DayNightMode) = updatePrefs { it.copy(dayNight = mode) }

    fun setTypography(transform: (com.rialkhan.app.ui.theme.AppTypographyConfig) ->
        com.rialkhan.app.ui.theme.AppTypographyConfig) = updatePrefs {
        it.copy(font = transform(it.font))
    }

    fun setVoiceRate(rate: Float) = updatePrefs { it.copy(voiceRate = rate) }.also {
        speechHelper.setRate(rate)
    }

    /** PRD.md §4.4 — the same contract as [setVoiceRate]: persisted, then handed to the engine. */
    fun setVoicePitch(pitch: Float) = updatePrefs { it.copy(voicePitch = pitch) }.also {
        speechHelper.setPitch(pitch)
    }

    /**
     * Opens the pitch/rate sheet. `VoiceCustomizationSheet` is a `ModalBottomSheet` owned by the
     * screen that hosts it; this flag is only the visible-or-not half of that, so a screen can be
     * written as `if (voiceSheetVisible) VoiceCustomizationSheet(pitch = preferences.voicePitch,
     * rate = preferences.voiceRate, onPitchChange = ::setVoicePitch, onRateChange =
     * ::setVoiceRate, onPlayChime = speechHelper::playChime, onSpeakSample =
     * speechHelper::speak, onDismiss = ::hideVoiceSheet)` and nothing else has to be added here.
     */
    fun showVoiceSheet() {
        _voiceSheetVisible.value = true
    }

    fun hideVoiceSheet() {
        _voiceSheetVisible.value = false
    }

    private fun updatePrefs(transform: (AppPreferences) -> AppPreferences) {
        prefsManager.update(transform)
    }

    // ---- manual conversion ------------------------------------------------

    fun onManualInputChanged(input: String) {
        _manualInputText.value = input
        recalculateManualConversion()
    }

    fun toggleInputUnit() {
        _isInputRial.value = !_isInputRial.value
        recalculateManualConversion()
    }

    fun applyQuickAmount(deltaRial: Long) {
        val raw = PersianNumberUtil.parseAmount(_manualInputText.value) ?: 0L
        val current = if (_isInputRial.value) raw else raw * 10L
        val next = (current + deltaRial).coerceAtLeast(0L)
        _manualInputText.value = if (_isInputRial.value) next.toString() else (next / 10L).toString()
        recalculateManualConversion()
    }

    /**
     * `BentoGridDashboard`'s `onAmountSelected` emits **Rial** and means "this amount", not "add
     * this amount", so the field is replaced rather than stepped. The text follows whichever unit
     * the toggle is on, exactly as [applyQuickAmount] keeps the unit honest for deltas.
     */
    fun setManualAmountFromRial(rialAmount: Long) {
        val safeRial = rialAmount.coerceAtLeast(0L)
        _manualInputText.value =
            if (_isInputRial.value) safeRial.toString() else (safeRial / 10L).toString()
        recalculateManualConversion()
    }

    fun clearManualInput() {
        _manualInputText.value = ""
        _manualConversionResult.value = null
    }

    private fun recalculateManualConversion() {
        val raw = _manualInputText.value
        if (raw.isBlank()) {
            _manualConversionResult.value = null
            return
        }
        val parsedAmount = PersianNumberUtil.parseAmount(raw) ?: 0L
        val rial = if (_isInputRial.value) parsedAmount else parsedAmount * 10L
        _manualConversionResult.value = PersianNumberUtil.convertRialToToman(rial)
    }

    fun speakCurrentAmount() {
        val result = _manualConversionResult.value ?: return
        // PRD.md §4.4 — the automatic reading is chime-first, so SpeechHelper.speakAmount (no cue)
        // cannot be used here. The wording below is that function's, kept identical so the sentence
        // a user hears does not change; only the short chime in front of it is new.
        speechHelper.speakWithChime(amountReadingFa(result.rialAmount))
    }

    /** Mirrors `SpeechHelper.speakAmount`: words, never digits, and Toman whenever it is exact. */
    private fun amountReadingFa(rialAmount: Long): String {
        val wholeToman = rialAmount % 10L == 0L
        val value = if (wholeToman) rialAmount / 10L else rialAmount
        return PersianNumberUtil.numberToPersianWords(value) +
            if (wholeToman) " تومان" else " ریال"
    }

    fun saveCurrentConversionToHistory(notes: String? = null) {
        val res = _manualConversionResult.value ?: return
        viewModelScope.launch {
            historyRepository.insertItem(
                res.toHistoryItemEntity(
                    type = HistoryItemEntity.TYPE_MANUAL,
                    notes = notes,
                    rawInput = _manualInputText.value,
                ),
            )
        }
    }

    // ---- history ----------------------------------------------------------

    fun setHistorySearchQuery(query: String) {
        _historySearchQuery.value = query
    }

    fun setHistoryTypeFilter(type: String?) {
        _historyTypeFilter.value = type
    }

    fun deleteHistoryItem(item: HistoryItemEntity) {
        viewModelScope.launch { historyRepository.deleteItem(item) }
    }

    fun clearAllHistory() {
        viewModelScope.launch { historyRepository.clearAll() }
    }

    /** A single tab-separated block, ready for the system share sheet or the clipboard. */
    fun buildHistoryExport(items: List<HistoryItemEntity>): String {
        if (items.isEmpty()) return "هیچ تراکنشی برای خروجی گرفتن وجود ندارد."
        val header = "زمان\tریال\tتومان\tبه حروف\tمنبع\tیادداشت"
        val rows = items.joinToString("\n") { item ->
            listOf(
                exportDateFormat.format(java.util.Date(item.timestamp)),
                item.rialAmount.toString(),
                item.tomanAmount.toString(),
                item.tomanWords,
                item.type,
                item.notes.orEmpty(),
            ).joinToString("\t")
        }
        return "گزارش تراکنش‌های ریال‌خوان\n$header\n$rows"
    }

    private val exportDateFormat =
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ENGLISH)

    // ---- network ----------------------------------------------------------

    fun selectDnsMode(mode: DnsMode) {
        updatePrefs { it.copy(dnsMode = mode) }
        applyNetworkConfig()
        testActiveGeminiConnection()
    }

    fun setCustomDns(primary: String, secondary: String) {
        updatePrefs {
            it.copy(
                dnsMode = DnsMode.CUSTOM,
                customDnsPrimary = primary.trim(),
                customDnsSecondary = secondary.trim(),
            )
        }
        applyNetworkConfig()
    }

    fun updateProxy(enabled: Boolean, host: String, port: Int, type: ProxyType) {
        updatePrefs {
            it.copy(
                proxyEnabled = enabled,
                proxyHost = host.trim(),
                proxyPort = port.coerceIn(1, 65534),
                proxyType = type,
            )
        }
        applyNetworkConfig()
    }

    fun updateProxyCredentials(user: String, pass: String) {
        updatePrefs { it.copy(proxyUser = user.trim(), proxyPass = pass) }
        applyNetworkConfig()
    }

    fun proxySocksAuthUnsupported(): Boolean = networkManager.proxyCredentialsUnsupported()

    private fun applyNetworkConfig() {
        networkManager.updateConfig(prefsManager.current().dnsConfig)
    }

    fun benchmarkDnsServers() {
        viewModelScope.launch {
            val map = mutableMapOf<DnsMode, DnsLatencyResult>()
            val probe = listOf(
                DnsMode.SHECAN,
                DnsMode.ELECTRO,
                DnsMode.DNS_403,
                DnsMode.RADAR,
                DnsMode.CLOUDFLARE,
                DnsMode.SYSTEM,
            )
            for (mode in probe) {
                map[mode] = networkManager.testDnsLatency(mode)
                _dnsLatencies.value = map.toMap()
            }
        }
    }

    fun testActiveGeminiConnection() {
        viewModelScope.launch {
            _geminiHealth.value = GeminiHealthStatus.Checking
            _geminiHealth.value = networkManager.checkGeminiConnectivity(_geminiApiKey.value)
        }
    }

    // ---- api key ----------------------------------------------------------

    fun setGeminiApiKey(key: String) {
        val trimmed = key.filter { !it.isWhitespace() }
        _geminiApiKey.value = trimmed
        _apiKeyValidation.value = GeminiKeyFormat.validate(trimmed)
        apiKeyManager.saveKey(trimmed)
    }

    fun clearGeminiApiKey() {
        apiKeyManager.clear()
        _geminiApiKey.value = ""
        _apiKeyValidation.value = ApiKeyValidation.Empty
    }

    // ---- assistant --------------------------------------------------------

    fun onChatInputChanged(text: String) {
        _chatInputText.value = text
    }

    fun attachReceiptImage(base64: String?) {
        _pendingReceiptImage.value = base64
    }

    fun sendChatMessage(imageBase64: String? = null) {
        val prompt = _chatInputText.value.trim()
        val image = imageBase64 ?: _pendingReceiptImage.value
        if (prompt.isBlank() && image == null) return

        _chatInputText.value = ""
        _pendingReceiptImage.value = null
        _chatError.value = null
        _isChatLoading.value = true

        viewModelScope.launch {
            chatRepository.insertMessage(
                ChatMessageEntity(
                    role = ChatMessageEntity.ROLE_USER,
                    messageText = prompt.ifBlank { "تحلیل تصویر فیش" },
                    referencedAmount = _manualConversionResult.value?.rialAmount,
                ),
            )
            val result = geminiClient.generateResponse(
                apiKey = _geminiApiKey.value,
                prompt = prompt.ifBlank {
                    "لطفاً تصویر این فیش یا چک را تحلیل و مبالغ ریال و تومان آن را استخراج کنید."
                },
                imageBase64 = image,
            )
            _isChatLoading.value = false
            when (result) {
                is GeminiResult.Success -> chatRepository.insertMessage(
                    ChatMessageEntity(
                        role = ChatMessageEntity.ROLE_ASSISTANT,
                        messageText = result.text,
                    ),
                )

                is GeminiResult.Error -> {
                    _chatError.value = result.errorMessage
                    chatRepository.insertMessage(
                        ChatMessageEntity(
                            role = ChatMessageEntity.ROLE_ASSISTANT,
                            messageText = "⚠️ خطا: ${result.errorMessage}",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun askAssistantText(prompt: String): String? {
        val result = geminiClient.generateResponse(
            apiKey = _geminiApiKey.value,
            prompt = prompt,
            imageBase64 = null,
        )
        return when (result) {
            is GeminiResult.Success -> result.text
            is GeminiResult.Error -> null
        }
    }

    fun clearChat() {
        viewModelScope.launch { chatRepository.clearChat() }
    }

    // ---- live voice -------------------------------------------------------

    fun startLiveVoice() {
        _liveVoiceError.value = null
        liveVoice.start()
        viewModelScope.launch { liveVoice.phase.collect { _liveVoicePhase.value = it } }
        viewModelScope.launch { liveVoice.level.collect { _liveVoiceLevel.value = it } }
        viewModelScope.launch { liveVoice.error.collect { _liveVoiceError.value = it } }
    }

    fun stopLiveVoice() {
        liveVoice.stop()
        _liveVoicePhase.value = LiveVoicePhase.IDLE
        _liveVoiceLevel.value = 0f
    }

    val isLiveVoiceActive: Boolean get() = liveVoice.isActive

    // ---- backup -----------------------------------------------------------

    fun exportBackupLocally() = runBackup { driveSync.exportToLocalFile() }

    fun restoreBackupLocally() = runBackup { driveSync.restoreFromLocalFile() }

    fun uploadBackupToDrive(accountName: String) = runBackup { driveSync.uploadToDrive(accountName) }

    fun downloadBackupFromDrive(accountName: String) = runBackup { driveSync.downloadFromDrive(accountName) }

    fun clearBackupMessage() {
        _backupOutcome.value = null
    }

    private fun runBackup(action: suspend () -> SyncOutcome) {
        _isBackupBusy.value = true
        _backupOutcome.value = null
        viewModelScope.launch {
            _backupOutcome.value = action()
            _isBackupBusy.value = false
        }
    }

    // ---- ocr --------------------------------------------------------------

    fun selectCandidate(candidate: OcrCandidate) {
        _selectedCandidate.value = candidate
        _manualConversionResult.value =
            PersianNumberUtil.convertRialToToman(candidate.amountInRial())
    }

    /**
     * SPEC.md §2 / PRD.md §4.1 — `OcrCandidate.amount` is the number *printed* on the receipt and
     * [OcrCandidate.currencyUnit] says what that number counts. A receipt printed in Toman is
     * therefore ten times smaller in Rial terms than its digits alone suggest, so every consumer
     * normalises here first. Without this a «۵۰۰٬۰۰۰ تومان» receipt was shown as ۵۰٬۰۰۰ تومان —
     * the amount the user is about to pay, divided by ten.
     */
    private fun OcrCandidate.amountInRial(): Long =
        if (currencyUnit?.contains(TomanUnitFa) == true) amount * 10L else amount

    fun setOcrScanning(scanning: Boolean) {
        _isOcrScanning.value = scanning
    }

    fun onOcrResult(result: OcrResult?) {
        _ocrResult.value = result
        _selectedCandidate.value = result?.primaryCandidate
    }

    // ---- receipt vision ---------------------------------------------------

    /**
     * SPEC.md §2.1 — the full line for one camera or gallery frame: the Gemini vision model first
     * with the key the user already owns, then the local ML Kit engine as its fallback. The result
     * lands in [visionResult] as-is; a failure is never folded into a zero amount, and no amount is
     * pushed into the manual field from here — that is the screen's call to make.
     */
    fun onVisionImage(bitmap: Bitmap, rotationDegrees: Int = 0) {
        if (_isVisionScanning.value) return
        _isVisionScanning.value = true
        _visionResult.value = null
        viewModelScope.launch {
            _visionResult.value = try {
                visionScanner.scan(
                    apiKey = _geminiApiKey.value,
                    bitmap = bitmap,
                    rotationDegrees = rotationDegrees,
                )
            } catch (error: Exception) {
                // An exception inside the pipeline is still a failed reading, not a silent success.
                VisionScanResult.NoAmountFound(
                    engine = ReadingEngine.GeminiVision,
                    detailFa = "بینایی ماشین اجرا نشد: " +
                        (error.localizedMessage ?: error.message ?: "خطای ناشناخته"),
                )
            }
            _isVisionScanning.value = false
        }
    }

    /** Lets the screen fall back to its idle state once a reading has been consumed. */
    fun clearVisionResult() {
        _visionResult.value = null
    }

    override fun onCleared() {
        liveVoice.stop()
        speechHelper.shutdown()
        super.onCleared()
    }
}

/** The unit word `ReceiptOcrProcessor` and the vision model both report for a Toman figure. */
private const val TomanUnitFa = "تومان"
