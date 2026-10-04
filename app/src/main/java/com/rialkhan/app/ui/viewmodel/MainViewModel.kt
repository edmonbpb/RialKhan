package com.rialkhan.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rialkhan.app.auth.GoogleDriveSyncManager
import com.rialkhan.app.auth.SyncOutcome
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
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.AppThemeMode
import com.rialkhan.app.ui.theme.DayNightMode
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
        benchmarkDnsServers()
    }

    // ---- appearance -------------------------------------------------------

    fun setScreen(screen: AppScreen) {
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
        speechHelper.speakAmount(result.rialAmount)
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
        _manualConversionResult.value = PersianNumberUtil.convertRialToToman(candidate.amount)
    }

    fun setOcrScanning(scanning: Boolean) {
        _isOcrScanning.value = scanning
    }

    fun onOcrResult(result: OcrResult?) {
        _ocrResult.value = result
        _selectedCandidate.value = result?.primaryCandidate
    }

    override fun onCleared() {
        liveVoice.stop()
        speechHelper.shutdown()
        super.onCleared()
    }
}
