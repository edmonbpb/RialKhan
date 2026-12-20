package com.rialkhan.app.ui.viewmodel

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.rialkhan.app.auth.CloudBackupEngine
import com.rialkhan.app.auth.DriveBackupProtocol
import com.rialkhan.app.auth.GoogleDriveSyncManager
import com.rialkhan.app.auth.GoogleDriveTokenSource
import com.rialkhan.app.auth.GoogleSignInLauncher
import com.rialkhan.app.auth.SyncOutcome
import com.rialkhan.app.auth.account.AccountGateway
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.auth.account.FirebaseAccountGateway
import com.rialkhan.app.auth.account.GoogleSignInAccountSource
import com.rialkhan.app.ui.account.AccountController
import com.rialkhan.app.ui.account.PrefsRememberedEmailStore
import com.rialkhan.app.auth.authorizeFailedFa
import com.rialkhan.app.auth.backupFingerprintOf
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.mapper.toHistoryItemEntity
import com.rialkhan.app.data.media.ReceiptMediaStore
import com.rialkhan.app.data.model.ConversionResult
import com.rialkhan.app.data.model.OcrCandidate
import com.rialkhan.app.data.model.OcrResult
import com.rialkhan.app.data.offline.DownloadRequestOutcome
import com.rialkhan.app.data.offline.GemmaModelRepository
import com.rialkhan.app.data.offline.LocalGemmaClient
import com.rialkhan.app.data.offline.ModelDownloadWorker
import com.rialkhan.app.data.network.AppNetworkManager
import com.rialkhan.app.data.network.CHAT_HISTORY_MESSAGE_CAP
import com.rialkhan.app.data.network.GEMINI_ROLE_MODEL
import com.rialkhan.app.data.network.GEMINI_ROLE_USER
import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiHealthStatus
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.data.network.GeminiSpeechClient
import com.rialkhan.app.data.network.KeyProbeResult
import com.rialkhan.app.data.network.ProxyType
import com.rialkhan.app.data.network.SpeechResult
import com.rialkhan.app.data.network.androidBase64Decode
import com.rialkhan.app.data.network.keyRemovedVerdictVoidedFa
import com.rialkhan.app.data.repository.ChatRepository
import com.rialkhan.app.data.repository.ChatRepositoryImpl
import com.rialkhan.app.data.repository.HistoryRepository
import com.rialkhan.app.data.repository.HistoryRepositoryImpl
import com.rialkhan.app.domain.engine.PersianNumberUtil
import com.rialkhan.app.domain.offline.AiMode
import com.rialkhan.app.domain.offline.AiModeResolver
import com.rialkhan.app.domain.offline.DeviceCapabilityInspector
import com.rialkhan.app.domain.offline.DeviceCapabilityRules
import com.rialkhan.app.domain.offline.DeviceHardwareProfile
import com.rialkhan.app.domain.offline.DownloadProgressSnapshot
import com.rialkhan.app.domain.offline.GemmaModelCatalog
import com.rialkhan.app.domain.offline.ModelRecommendation
import com.rialkhan.app.domain.offline.OfflineModelUi
import com.rialkhan.app.domain.offline.ScanEnginePreference
import com.rialkhan.app.domain.offline.buildOfflineModelsUi
import com.rialkhan.app.domain.offline.resolveDownloadSnapshot
import com.rialkhan.app.domain.offline.scanEnginePreferenceOf
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.ReceiptVisionScanner
import com.rialkhan.app.domain.vision.VisionScanResult
import com.rialkhan.app.domain.vision.WitnessState
import com.rialkhan.app.ui.navigation.AppScreen
import com.rialkhan.app.ui.theme.AppThemeMode
import com.rialkhan.app.ui.theme.DayNightMode
import com.rialkhan.app.util.ImageEncoder
import com.rialkhan.app.util.AccessState
import com.rialkhan.app.util.AccessStateManager
import com.rialkhan.app.util.AppLockManager
import com.rialkhan.app.util.AppPreferences
import com.rialkhan.app.util.GeminiKeyFormat
import com.rialkhan.app.util.ApiKeyValidation
import com.rialkhan.app.util.CloudFeatures
import com.rialkhan.app.util.CloudVoiceAudio
import com.rialkhan.app.util.CloudVoiceFailure
import com.rialkhan.app.util.LiveVoiceManager
import com.rialkhan.app.util.LiveVoicePhase
import com.rialkhan.app.util.SpeechHelper
import com.rialkhan.app.util.ThemePreferencesManager
import com.rialkhan.app.util.UserApiKeyManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Drive lane answers only when the cloud switch is on. Local backup is never gated by this. */
fun cloudBackupAllowed(cloudEnabled: Boolean = CloudFeatures.ENABLED): Boolean = cloudEnabled

/** Which of the four backup rows is running, so only the pressed one spins. `null` == nothing running. */
enum class BackupAction { LocalWrite, LocalRestore, DriveSend, DriveRestore }

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getDatabase(application)
    val historyRepository: HistoryRepository = HistoryRepositoryImpl(db.historyDao())
    val chatRepository: ChatRepository = ChatRepositoryImpl(db.chatDao())

    /**
     * The small JPEG of a scanned receipt, kept beside its history row under one total budget.
     * Nothing uploads from here; the Drive lane reads these files later.
     */
    val receiptMediaStore = ReceiptMediaStore(application, db.receiptMediaDao())
    val networkManager = AppNetworkManager()
    val geminiClient = GeminiClient(networkManager)

    /**
     * The cloud voice lane of `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`: Google's
     * text-to-speech model, asked for the words the scan card already shows. It is handed the *same*
     * [networkManager] as [geminiClient] on purpose — that is what puts this call behind the shared
     * OkHttp client with the anti-sanction resolver installed for every host
     * (`data/network/AppNetworkManager.kt`), so a sanctioned route that reaches the assistant reaches
     * the voice too. A second `AppNetworkManager()` here would have given this lane its own DNS and
     * proxy config, invisible to the network tab and quietly different from the rest of the app.
     *
     * `private` because nothing outside this class asks it anything: the screen reads
     * [speechHelper] and that helper is what calls this. The client's own in-memory cache
     * (`GeminiSpeechClient.kt` `cache`) is why reading the same line twice spends no quota twice, and it
     * needs no second instance.
     */
    private val speechClient = GeminiSpeechClient(networkManager, base64Decode = ::androidBase64Decode)

    private val prefsManager = ThemePreferencesManager(application)
    private val localGemmaRepository = GemmaModelRepository(application, prefsManager)
    private val localGemmaClient = LocalGemmaClient(
        modelFileProvider = {
            localGemmaRepository.installedActiveModel()?.let { localGemmaRepository.modelFile(it) }
        },
        cacheDirProvider = { java.io.File(application.cacheDir, "gemma") },
        base64Decode = ::androidBase64Decode,
    )
    private val apiKeyManager = UserApiKeyManager(application)
    val speechHelper = SpeechHelper(application)

    private val accessManager = AccessStateManager(application)

    /**
     * PRD.md §4.5 — the real Google identity path. It is configured whenever the `google-services`
     * plugin produced a web client id, and [GoogleSignInLauncher.isConfigured] is what the Settings
     * backup card reads; nothing here claims a session the picker did not hand back.
     *
     * Identity and permission are two separate questions, and this type is deliberately the concrete
     * launcher rather than the [com.rialkhan.app.auth.GoogleIdentityLauncher] interface:
     * [signOutOfGoogle]'s real sign-out and the T-38 grant reset (`revokeGrants()`, used in `runBackup`)
     * are the two calls that live outside that interface.
     *
     * What a successful sign-in buys is an address, recorded by [AccessStateManager.signInWith] so the
     * backup card can name the account a push would belong to. It buys no access to the app — the gate
     * is the account lane's ([AccountGateway], added 2026-11-05), not this Drive session's — and an
     * address is not a permission either: the `drive.appdata` bearer token is a
     * second question, asked by [GoogleDriveTokenSource] at the moment a sync spends it, and a
     * refused answer reaches the user as [SyncOutcome.Skipped] rather than as a green box.
     */
    val googleIdentityLauncher: GoogleSignInLauncher = GoogleSignInLauncher(application)

    /**
     * The persisted Google session, published for the one place that shows it — the Settings backup
     * card. It decides nothing about what the user can reach: the account gate reads
     * [AccountGateway], not this state, so a Drive sign-out does not move the person off their screen.
     * What it does decide is whether a Drive push has an owner, which is why the send row stays
     * disabled while `isLoggedIn` is false.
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

    val isAppLocked: StateFlow<Boolean> = combine(_preferences, AppLockManager.isUnlocked) { prefs, unlocked ->
        prefs.appLockEnabled && !unlocked
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        _preferences.value.appLockEnabled && !AppLockManager.isUnlocked.value,
    )

    // Manual input state
    private val _manualInputText = MutableStateFlow("")
    val manualInputText: StateFlow<String> = _manualInputText.asStateFlow()

    private val _isInputRial = MutableStateFlow(true)
    val isInputRial: StateFlow<Boolean> = _isInputRial.asStateFlow()

    private val _manualConversionResult = MutableStateFlow<ConversionResult?>(null)
    val manualConversionResult: StateFlow<ConversionResult?> = _manualConversionResult.asStateFlow()

    /**
     * T-5 — why the converter refused what is in the field, in Persian, or `null` when it accepted
     * it.
     *
     * The refusal used to be invisible: `parseAmount(raw) ?: 0L` turned un-readable text into a real
     * zero, and the screen then printed «صفر تومان تمام» — a plausible amount for input that carries
     * no amount at all. An answer the app is not sure of is worse than no answer here, so the result
     * stays `null` (the island, the words card and the save button all go quiet with it) and the
     * reason is shown next to the digits instead.
     */
    private val _manualInputError = MutableStateFlow<String?>(null)
    val manualInputError: StateFlow<String?> = _manualInputError.asStateFlow()

    // OCR scan state
    private val _isOcrScanning = MutableStateFlow(false)
    val isOcrScanning: StateFlow<Boolean> = _isOcrScanning.asStateFlow()

    private val _ocrResult = MutableStateFlow<OcrResult?>(null)
    val ocrResult: StateFlow<OcrResult?> = _ocrResult.asStateFlow()

    private val _selectedCandidate = MutableStateFlow<OcrCandidate?>(null)
    val selectedCandidate: StateFlow<OcrCandidate?> = _selectedCandidate.asStateFlow()

    // Gemini vision state (SPEC.md §2.1). The scanner reuses the same geminiClient, so a receipt has
    // one key and one proxy route.
    private val visionScanner = ReceiptVisionScanner(
        geminiClient = geminiClient,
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
        all.filter { historyRowMatches(it, query, typeFilter) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * X1.1 — `historyList` starts as an empty list, which on screen reads the same as a history
     * Room has not answered about yet. This says whether the first answer has arrived, so the
     * screen can show a spinner rather than claim «empty» for the first frame.
     */
    val historyLoaded: StateFlow<Boolean> = historyRepository.allHistory
        .map { true }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    // Chat / assistant state
    val chatHistory: StateFlow<List<ChatMessageEntity>> = chatRepository.allMessages
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private val _chatInputText = MutableStateFlow("")
    val chatInputText: StateFlow<String> = _chatInputText.asStateFlow()

    // T-38 — a `PendingIntent` is not something a ViewModel may start on its own, and holding an
    // Activity is the leak this project already fixed once elsewhere; the screen takes it from here.
    private val _driveConsent = MutableStateFlow<android.app.PendingIntent?>(null)
    val driveConsent: StateFlow<android.app.PendingIntent?> = _driveConsent.asStateFlow()

    private var driveResetTried = false
    private var driveConsentLaunches = 0

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    // T-18 — Google reports the tokens each answer cost (`usageMetadata`), and the number was already
    // being parsed and then dropped. On this app every user spends their own quota, so the figure the
    // key holder is responsible for has to be visible somewhere, not just analysed.
    private val _lastAnswerTokens = MutableStateFlow<Int?>(null)
    val lastAnswerTokens: StateFlow<Int?> = _lastAnswerTokens.asStateFlow()

    private val _pendingReceiptImage = MutableStateFlow<String?>(null)
    val pendingReceiptImage: StateFlow<String?> = _pendingReceiptImage.asStateFlow()

    // Network / anti-sanction state
    private val _geminiHealth = MutableStateFlow<GeminiHealthStatus>(GeminiHealthStatus.Idle)
    val geminiHealth: StateFlow<GeminiHealthStatus> = _geminiHealth.asStateFlow()

    private val _geminiApiKey = MutableStateFlow(apiKeyManager.readKey())
    val geminiApiKey: StateFlow<String> = _geminiApiKey.asStateFlow()

    private val _apiKeyValidation = MutableStateFlow(GeminiKeyFormat.validate(_geminiApiKey.value))
    val apiKeyValidation: StateFlow<ApiKeyValidation> = _apiKeyValidation.asStateFlow()

    val apiKeyStoredInPlaintext: Boolean get() = apiKeyManager.isPlaintextFallback

    /**
     * B-2 — whether the text the key field shows is the text the key store holds. A rejected edit
     * lives in memory only, so the two can legitimately disagree, and a caller printing
     * `GeminiKeyFormat.mask(apiKey)` must not present an unsaved half-key as the stored one. The
     * field starts equal to `readKey()`, which is the stored key only when a user key exists; on a
     * build that ships a packaged default the field shows a key this device never stored.
     */
    private val _isGeminiApiKeyFieldStored = MutableStateFlow(
        apiKeyManager.hasUserStoredKey() || _geminiApiKey.value.isEmpty(),
    )

    val isGeminiApiKeyFieldStored: StateFlow<Boolean> = _isGeminiApiKeyFieldStored.asStateFlow()

    // Offline Gemma models (Task 8): observable model cards, download progress from WorkManager,
    // engine preference and the resolved active AI mode.
    private val workManager: WorkManager? = runCatching { WorkManager.getInstance(application) }.getOrNull()
    private val deviceCapabilityInspector = DeviceCapabilityInspector(application)
    private val _deviceHardwareProfile =
        MutableStateFlow(deviceCapabilityInspector.inspect())
    val deviceHardwareProfile: StateFlow<DeviceHardwareProfile> =
        _deviceHardwareProfile.asStateFlow()
    private val _offlineModelsRefresh = MutableStateFlow(0)
    private val modelDownloadFlows: List<Flow<List<WorkInfo>>> = GemmaModelCatalog.ALL.map { spec ->
        workManager?.getWorkInfosForUniqueWorkFlow(ModelDownloadWorker.workName(spec.id))
            ?: flowOf(emptyList<WorkInfo>())
    }

    private fun partialBytesByModelId(): Map<String, Long> =
        GemmaModelCatalog.ALL.associate { it.id to localGemmaRepository.partialBytes(it.id) }

    val modelRecommendation: StateFlow<ModelRecommendation> = combine(
        deviceHardwareProfile,
        _offlineModelsRefresh,
    ) { profile: DeviceHardwareProfile, _: Int ->
        DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile,
            partialBytesByModelId = partialBytesByModelId(),
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = _deviceHardwareProfile.value,
        ),
    )

    private fun downloadSnapshotOf(info: WorkInfo): DownloadProgressSnapshot? = when (info.state) {
        WorkInfo.State.ENQUEUED,
        WorkInfo.State.RUNNING,
        WorkInfo.State.BLOCKED,
        -> DownloadProgressSnapshot(
            running = true,
            percent = info.progress.getInt(ModelDownloadWorker.KEY_PERCENT, 0).coerceIn(0, 100),
            bytesDownloaded = info.progress.getLong(ModelDownloadWorker.KEY_BYTES_DOWNLOADED, 0L),
            totalBytes = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 0L),
            speedBytesPerSecond = info.progress
                .getLong(ModelDownloadWorker.KEY_SPEED_BYTES_PER_SECOND, 0L)
                .coerceAtLeast(0L),
            errorFa = null,
        )
        WorkInfo.State.FAILED -> DownloadProgressSnapshot(
            running = false,
            percent = info.progress.getInt(ModelDownloadWorker.KEY_PERCENT, 0).coerceIn(0, 100),
            bytesDownloaded = info.progress.getLong(ModelDownloadWorker.KEY_BYTES_DOWNLOADED, 0L),
            totalBytes = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, 0L),
            errorFa = info.outputData.getString(ModelDownloadWorker.KEY_ERROR_FA)
                ?.takeIf { it.isNotBlank() }
                ?: "دانلود مدل ناموفق بود؛ دوباره تلاش کنید.",
        )
        WorkInfo.State.SUCCEEDED,
        WorkInfo.State.CANCELLED,
        -> null
    }

    private fun offlineModelsSnapshot(
        prefs: AppPreferences,
        works: List<List<WorkInfo>>,
        profile: DeviceHardwareProfile,
    ): List<OfflineModelUi> {
        val partialBytesById = partialBytesByModelId()
        val recommendation = DeviceCapabilityRules.recommendBestModel(
            specs = GemmaModelCatalog.ALL,
            profile = profile,
            partialBytesByModelId = partialBytesById,
        )
        val downloads = mutableMapOf<String, DownloadProgressSnapshot>()
        for ((index, spec) in GemmaModelCatalog.ALL.withIndex()) {
            val info: WorkInfo? = works.getOrNull(index)?.lastOrNull()
            val workSnapshot = if (info != null) downloadSnapshotOf(info) else null
            val snapshot = resolveDownloadSnapshot(
                workSnapshot = workSnapshot,
                partialBytesOnDisk = partialBytesById[spec.id] ?: 0L,
                totalSizeBytes = spec.sizeBytes,
            )
            if (snapshot != null) downloads[spec.id] = snapshot
        }
        val installedIds = localGemmaRepository.installedModelIds()
        return buildOfflineModelsUi(
            specs = GemmaModelCatalog.ALL,
            activeModelId = prefs.activeOfflineModelId,
            installedIds = installedIds,
            advisories = recommendation.perModelAdvisory,
            downloads = downloads,
            recommendedModelId = recommendation.recommendedModelId,
        )
    }

    val offlineModels: StateFlow<List<OfflineModelUi>> = combine(
        _preferences,
        _offlineModelsRefresh,
        combine(modelDownloadFlows) { it.toList() },
        deviceHardwareProfile,
    ) { prefs: AppPreferences, _: Int, works: List<List<WorkInfo>>, profile: DeviceHardwareProfile ->
        offlineModelsSnapshot(prefs, works, profile)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        offlineModelsSnapshot(_preferences.value, GemmaModelCatalog.ALL.map { emptyList() }, _deviceHardwareProfile.value),
    )

    val scanEnginePreference: StateFlow<ScanEnginePreference> = _preferences
        .map { scanEnginePreferenceOf(it.scanEnginePreference) }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            scanEnginePreferenceOf(_preferences.value.scanEnginePreference),
        )

    val activeAiMode: StateFlow<AiMode> = combine(_preferences, _geminiApiKey, offlineModels) { prefs, key, models ->
        val preference = scanEnginePreferenceOf(prefs.scanEnginePreference)
        val activeInstalled = models.any { it.active && it.installed }
        AiModeResolver.resolve(
            preference = preference,
            activeModelInstalled = activeInstalled,
            hasApiKey = key.isNotBlank(),
            networkAvailable = isNetworkAvailable(),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, currentAiMode())

    private val _offlineModelNotice = MutableStateFlow<String?>(null)
    val offlineModelNotice: StateFlow<String?> = _offlineModelNotice.asStateFlow()

    fun clearOfflineModelNotice() {
        _offlineModelNotice.value = null
    }

    private val _requestedSettingsTab = MutableStateFlow<Int?>(null)
    val requestedSettingsTab: StateFlow<Int?> = _requestedSettingsTab.asStateFlow()

    fun requestSettingsTab(index: Int) {
        _requestedSettingsTab.value = index
    }

    fun consumeRequestedSettingsTab() {
        _requestedSettingsTab.value = null
    }

    fun requestModelDownload(modelId: String) {
        when (val outcome = localGemmaRepository.requestDownload(modelId)) {
            DownloadRequestOutcome.Enqueued -> _offlineModelNotice.value = null
            DownloadRequestOutcome.AlreadyInstalled -> _offlineModelNotice.value = null
            is DownloadRequestOutcome.Refused -> _offlineModelNotice.value = outcome.reasonFa
        }
        _offlineModelsRefresh.value += 1
    }

    fun pauseModelDownload(modelId: String) {
        localGemmaRepository.pauseDownload(modelId)
        _offlineModelsRefresh.value += 1
    }

    fun refreshDeviceCapability() {
        _deviceHardwareProfile.value = deviceCapabilityInspector.inspect()
        _offlineModelsRefresh.value += 1
    }

    fun cancelModelDownload(modelId: String) {
        localGemmaRepository.cancelDownload(modelId)
        _offlineModelsRefresh.value += 1
    }

    fun deleteOfflineModel(modelId: String) {
        localGemmaRepository.deleteModel(modelId)
        _offlineModelsRefresh.value += 1
    }

    fun setActiveOfflineModel(modelId: String) {
        if (!localGemmaRepository.setActiveModel(modelId)) {
            _offlineModelNotice.value = "این مدل هنوز روی این دستگاه نصب نشده است."
        }
        _offlineModelsRefresh.value += 1
    }

    // Live voice
    private val _liveVoicePhase = MutableStateFlow(LiveVoicePhase.IDLE)
    val liveVoicePhase: StateFlow<LiveVoicePhase> = _liveVoicePhase.asStateFlow()

    private val _liveVoiceLevel = MutableStateFlow(0f)
    val liveVoiceLevel: StateFlow<Float> = _liveVoiceLevel.asStateFlow()

    private val _liveVoiceError = MutableStateFlow<String?>(null)
    val liveVoiceError: StateFlow<String?> = _liveVoiceError.asStateFlow()

    // T-17 — what the microphone actually heard, shown while the answer is being thought. The panel
    // used to be handed a hard `null`, so a spoken turn vanished the moment the listening tone ended.
    private val _liveVoiceTranscript = MutableStateFlow<String?>(null)
    val liveVoiceTranscript: StateFlow<String?> = _liveVoiceTranscript.asStateFlow()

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
        mediaStore = receiptMediaStore,
    )

    /**
     * The `drive.appdata` token source, asked at the moment a sync spends it and never cached.
     *
     * This replaced the old AccountManager route, which on most handsets hands a third-party app no
     * app-folder token at all; the engine could only ever answer [SyncOutcome.Skipped] through it.
     * The swap is one constructor argument — the engine, the protocol and the seal did not change,
     * which is what the [com.rialkhan.app.auth.DriveTokenSource] seam exists for.
     */
    private val driveTokenSource = GoogleDriveTokenSource(application)

    /**
     * The v2 cloud route. A token is only one of its preconditions: with no live session, or with the
     * scope not yet granted, [driveTokenSource] answers `null` and the engine reports
     * [SyncOutcome.Skipped] with the reason instead of claiming an upload.
     */
    private val cloudBackup = CloudBackupEngine(
        context = application,
        database = db,
        networkManager = networkManager,
        tokenSource = driveTokenSource,
        mediaStore = receiptMediaStore,
    )

    private val _backupOutcome = MutableStateFlow<SyncOutcome?>(null)
    val backupOutcome: StateFlow<SyncOutcome?> = _backupOutcome.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _runningBackup = MutableStateFlow<BackupAction?>(null)
    val runningBackup: StateFlow<BackupAction?> = _runningBackup.asStateFlow()

    /**
     * B-53 — the automatic Drive backup: a change detector that wakes every
     * [AUTO_BACKUP_TICK_MS] and asks one question, «did a row change since the last thing this device
     * put in the account». It is not a push interval. Most ticks compare and send nothing.
     *
     * Why the tick hangs off this flow instead of a coroutine started in `init`: nothing scheduling
     * exists in this build (no `androidx.work` in the version catalog, and periodic work floors at
     * fifteen minutes anyway), and the register asks for the lane to stop when the app goes to the
     * background — which is exactly what `WhileSubscribed` plus a screen collecting through
     * `collectAsStateWithLifecycle` already does. Compose drops the subscription on `ON_STOP`, the
     * five-second grace closes the loop, and the cold `flow {}` above it is cancelled with it. A
     * timer started in `viewModelScope` would keep running behind the home screen and would need a
     * lifecycle callback this class has no way to receive.
     *
     * The consequence, stated plainly: the lane runs only while a screen is collecting
     * [autoBackupTick]. Nothing collects it yet, because the tick's own checkbox belongs to
     * `SettingsScreen.kt` — see the report.
     */
    internal val autoBackupTick: StateFlow<AutoBackupTick> = flow {
        if (!cloudBackupAllowed()) {
            emit(AutoBackupTick.NotRunning)
            return@flow
        }
        while (true) {
            emit(runOneAutoBackupTick())
            delay(AUTO_BACKUP_TICK_MS)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoBackupTick.NotRunning)

    /** True while the automatic lane is inside its own push, so the next tick cannot overlap it. */
    private var autoBackupSending = false

    /**
     * Latched when the cloud refused this device rather than being busy: a Drive 401/403, or a token
     * that is not there at all. Every one of those answers means the same thing — the lane cannot
     * succeed until a person does something — and a tick that retried them every 30 seconds would
     * spend the owner's quota on a refusal Google has already given. Cleared by any press on the
     * backup card, see [runBackup].
     */
    private var autoBackupHalted = false

    /**
     * The address the live session actually holds, or null when the stored session says it holds none.
     *
     * The stored record is still the source — nothing here is remembered, so a session that ended
     * elsewhere is not printed from a stale copy — but it is not the only question. [signOutOfGoogle]
     * clears that record synchronously and only afterwards launches the Google sign-out, so for that
     * window Firebase still answers `currentUser` while the app has already let the account go; a card
     * reading the session alone would name an open session beside a send row that refuses to move.
     * [driveAccountNameFor] asks the record first, so label and session cannot disagree about the same
     * moment.
     *
     * This names the account a Drive backup would belong to; it is display data, and it is not a
     * promise that a token exists — the token is still a separate question the engine asks when it
     * pushes.
     */
    val driveAccountName: String?
        get() = driveAccountNameFor(accessState.value, driveTokenSource.currentAccountName)

    private val liveVoice = LiveVoiceManager(
        speech = speechHelper,
        scope = viewModelScope,
        askAssistant = { transcript -> askAssistantVoice(transcript) },
    )

    init {
        networkManager.updateConfig(_preferences.value.networkConfig)
        speechHelper.setRate(_preferences.value.voiceRate)
        speechHelper.setPitch(_preferences.value.voicePitch)
        // The cloud voice lane of `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`. With
        // a source assigned, `SpeechHelper.speakCloudFirst` hands the words here and plays what comes
        // back; with none it still reads them through the device engine, which on the handset that
        // contract was written for meant silence.
        //
        // The key is read at call time, not captured at construction: a key saved after this view model
        // exists must reach the voice lane without a process restart, exactly as it already reaches
        // [runChatTurn] and [onVisionImage]. Nothing logs the text or the key.
        speechHelper.cloudAudioSource = { text ->
            cloudVoiceAudioOf(speechClient.synthesize(apiKey = _geminiApiKey.value, text = text))
        }
    }

    // ---- google session ---------------------------------------------------

    /**
     * Ends the Google session. The stored record goes down first and synchronously
     * ([AccessStateManager.clearSession] writes both remaining keys in one commit), and the real
     * sessions — Firebase, plus the picker's local record of the account — end right behind it in one
     * bounded coroutine. [GoogleSignInLauncher.signOut] wraps both of its own steps in `runCatching`,
     * so a failure there cannot leave this half-applied. The call that used to sit here was the
     * AccountManager manager's `signOut`, whose body was only a comment, so «خروج» cleared a flag and
     * left a live Google session on the device; that gap is what the line below closes.
     *
     * It navigates nothing. Signing out used to route the user back to a full-screen gate; with the
     * gate removed the press leaves them where they are — on the Settings card that offers the sign-in
     * again.
     */
    fun signOutOfGoogle() {
        accessManager.clearSession()
        viewModelScope.launch { googleIdentityLauncher.signOut() }
    }

    /**
     * PRD.md §4.5 — records the address a verified identity handed back, and nothing else: there is no
     * screen to leave, because there was never a screen to be locked behind. Never call it with typed
     * text: [AccessStateManager.signInWith] exists precisely because no path accepts that.
     */
    fun onGoogleSignedIn(accountEmail: String) {
        accessManager.signInWith(accountEmail)
    }

    // ---- appearance -------------------------------------------------------

    /**
     * Navigation between the destinations. All six of [AppScreen] are selectable: the enum used to
     * carry a seventh, the gate, and pressing a tab could never land there.
     */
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

    /** PRD.md §4.4 — the same contract as [setVoiceRate]: persisted, then handed to the engine. */
    fun setVoicePitch(pitch: Float) = updatePrefs { it.copy(voicePitch = pitch) }.also {
        speechHelper.setPitch(pitch)
    }

    /**
     * Opens the pitch/rate sheet. `VoiceCustomizationSheet` is a `ModalBottomSheet` owned by the
     * screen that hosts it; this flag is only the visible-or-not half of that, so a screen can be
     * written as `if (voiceSheetVisible) VoiceCustomizationSheet(pitch = preferences.voicePitch,
     * rate = preferences.voiceRate, onPitchChange = ::setVoicePitch, onRateChange =
     * ::setVoiceRate, onPlayChime = speechHelper::playChime,
     * onDismiss = ::hideVoiceSheet)` and nothing else has to be added here.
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

    fun setScanEnginePreference(preference: ScanEnginePreference) {
        prefsManager.update { it.copy(scanEnginePreference = preference.name) }
    }

    /**
     * Which engine answers the next scan or chat turn, decided from the saved preference, the active
     * offline model, the key and the network state. Auto prefers the local model only when a model is
     * installed and the cloud route cannot be used.
     */
    private fun currentAiMode(): AiMode {
        val raw = prefsManager.current().scanEnginePreference
        val preference = scanEnginePreferenceOf(raw)
        val activeModelInstalled = localGemmaRepository.installedActiveModel() != null
        val hasApiKey = _geminiApiKey.value.isNotBlank()
        val networkAvailable = isNetworkAvailable()
        return AiModeResolver.resolve(
            preference = preference,
            activeModelInstalled = activeModelInstalled,
            hasApiKey = hasApiKey,
            networkAvailable = networkAvailable,
        )
    }

    private fun isNetworkAvailable(): Boolean = try {
        val cm = getApplication<Application>()
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val network = cm?.activeNetwork
        val caps = if (cm != null && network != null) cm.getNetworkCapabilities(network) else null
        caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false
    } catch (_: Throwable) {
        false
    }

    fun setAppLockEnabled(enabled: Boolean) {
        updatePrefs { it.copy(appLockEnabled = enabled) }
        if (enabled) {
            unlockApp()
        }
    }

    /** The chosen lock, stored by [com.rialkhan.app.util.LockChoice] name. */
    fun setAppLockMethod(raw: String) {
        updatePrefs { it.copy(appLockMethod = raw) }
    }

    fun unlockApp() {
        AppLockManager.unlock()
    }

    fun lockApp() {
        AppLockManager.lock()
    }

    /**
     * The one-time security nudge has been shown or dismissed; setting it true is the only write, so
     * the dialog never returns.
     */
    fun markAppLockSuggestionShown() {
        updatePrefs { it.copy(appLockSuggestionShown = true) }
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
        val current = when (val reading = readManualInput(_manualInputText.value, _isInputRial.value)) {
            is ManualInputReading.Accepted -> reading.rial
            // An empty field is a genuine starting point: the chip sets the amount.
            ManualInputReading.Empty -> 0L
            // T-5 — this line used to be `parseAmount(raw) ?: 0L`, so a chip pressed on text the
            // engine could not read produced an amount out of nothing. The field is left alone and
            // the refusal is re-surfaced instead.
            else -> {
                recalculateManualConversion()
                return
            }
        }
        if (current > Long.MAX_VALUE - deltaRial) {
            _manualConversionResult.value = null
            _manualInputError.value = ManualInputOutOfRangeFa
            return
        }
        val next = current + deltaRial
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
        _manualInputError.value = null
    }

    private fun recalculateManualConversion() {
        when (val reading = readManualInput(_manualInputText.value, _isInputRial.value)) {
            ManualInputReading.Empty -> {
                // Kept exactly as it was: a blank field is nobody waiting for an answer, not a
                // broken one, and it must not read «صفر تومان» either.
                _manualConversionResult.value = null
                _manualInputError.value = null
            }

            ManualInputReading.Unreadable -> {
                _manualConversionResult.value = null
                _manualInputError.value = ManualInputUnreadableFa
            }

            ManualInputReading.OutOfRange -> {
                _manualConversionResult.value = null
                _manualInputError.value = ManualInputOutOfRangeFa
            }

            is ManualInputReading.Accepted -> {
                _manualInputError.value = null
                _manualConversionResult.value = PersianNumberUtil.convertRialToToman(reading.rial)
            }
        }
    }

    // Suspend and return the id so the button can wait for the row and only then claim success;
    // 0 means there was nothing to save.
    suspend fun saveCurrentConversionToHistory(notes: String? = null): Long {
        val res = _manualConversionResult.value ?: return 0L
        return historyRepository.insertItem(
            res.toHistoryItemEntity(
                type = HistoryItemEntity.TYPE_MANUAL,
                notes = historyNoteOrNull(notes),
                rawInput = _manualInputText.value,
            ),
        )
    }



    // ---- history ----------------------------------------------------------

    fun setHistorySearchQuery(query: String) {
        _historySearchQuery.value = query
    }

    fun setHistoryTypeFilter(type: String?) {
        _historyTypeFilter.value = type
    }

    fun deleteHistoryItem(item: HistoryItemEntity) {
        viewModelScope.launch {
            // The FK cascade drops the media *row*; only this call drops the *.jpg*, so skipping it
            // would leave an unseen file behind for every receipt the user deletes.
            receiptMediaStore.remove(item.id)
            historyRepository.deleteItem(item)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            receiptMediaStore.clearAll()
            historyRepository.clearAll()
        }
    }

    /**
     * Saves one reading and, when a frame is in hand, the picture that goes with it in the archive.
     *
     * [archiveJpeg] is the capture's own bytes, straight off the shutter, and the owner's rule for them
     * is that a DIFFERENT AI must be able to read the stored file later
     * (`receipt-photo-quality-contract-2026-10-18.md`) - which the 1200 px copy the vision model was
     * sent cannot promise, since a fresh reader of that file got this receipt's printed date wrong
     * three different ways. [com.rialkhan.app.util.ImageEncoder.archiveBytes] decides between keeping
     * those bytes and re-encoding the frame at the archive limits, so the same frame that produced
     * [item]'s amount is the frame that gets filed, never a second capture.
     *
     * When [archiveJpeg] is absent the stored picture is exactly what was stored before this lane
     * existed - the small encode of [frame] - so a screen that has not been rewired yet loses nothing.
     * Returns the row id even when the picture was refused, because the money must survive a storage
     * failure: the screen says the picture is missing rather than losing the row.
     */
    suspend fun persistHistoryItem(
        item: HistoryItemEntity,
        frame: Bitmap? = null,
        archiveJpeg: ByteArray? = null,
    ): Long {
        val id = historyRepository.insertItem(item)
        if (frame == null || id <= 0L) return id
        val jpeg = ImageEncoder.archiveBytes(archiveJpeg, frame) ?: return id
        receiptMediaStore.attach(id, jpeg, frame.width, frame.height)
        return id
    }

    /** The stored picture of one history row, or null when nothing readable is on this device. */
    suspend fun receiptPictureBytes(historyId: Long): ByteArray? = receiptMediaStore.readBytes(historyId)

    /**
     * Which rows have a media row at all. A row can still be listed here with its file gone — the
     * viewer re-reads the bytes and says so — because the alternative is a table query per card.
     */
    val receiptPictureIds: StateFlow<Set<Long>> = db.receiptMediaDao().getAll()
        .map { rows -> rows.map { it.historyId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /**
     * A single tab-separated block, ready for the system share sheet or the clipboard.
     *
     * T-6 — the تومان column is the whole-Toman part only, so a 5 Rial row exported as `0` with no
     * trace of the residue. It gets its own column now.
     *
     * B-3 — the three money columns used to be `Long.toString()`, the one place in the app that
     * printed an amount the user reads in Latin digits while every card beside it printed Persian
     * ones. They now go through [persianMoneyFa], and only the money columns change glyph: the
     * timestamp, the source and the notes are looked up rather than read as amounts, so they keep
     * the characters that made them searchable.
     */
    fun buildHistoryExport(items: List<HistoryItemEntity>): String {
        if (items.isEmpty()) return "هیچ تراکنشی برای خروجی گرفتن وجود ندارد."
        val header = "زمان\tریال\tتومان\tباقی‌مانده ریال\tبه حروف\tمنبع\tیادداشت"
        val rows = items.joinToString("\n") { item ->
            historyExportRowFa(exportDateFormat.format(java.util.Date(item.timestamp)), item)
        }
        return "گزارش تراکنش‌های ریال‌خوان\n$header\n$rows"
    }

    private val exportDateFormat =
        java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.ENGLISH)

    // ---- network ----------------------------------------------------------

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
        networkManager.updateConfig(prefsManager.current().networkConfig)
    }

    /**
     * B-37 — the live-probe button on the AI settings tab promises to test the KEY, and on a build
     * that ships no key it went to the network anyway and came back with a DNS verdict
     * (`docs/reports/raw/qa-99-walkthrough-summary.txt`), sending the user off to diagnose resolvers
     * over a fact this class already knows: there is no key to test.
     *
     * [requireKey] is what separates the two promises this one function has been asked to keep. The
     * AI tab's key test passes true and must not open a socket when there is nothing to test. The
     * route probe answers false — the settings ping row passes it by name, while the network tab's
     * real-probe row takes it from the default — because
     * SPEC.md §5.3 deliberately reads a *keyless* answer as route evidence (400/404/403-all-but-geo
     * prove the path is open), and a sanctioned user with no key is exactly the person who needs that
     * measurement. Guarding those too would have traded one dishonest banner for three dead buttons,
     * which is B-4 in a new coat.
     *
     * The decision is a seam rather than an `if` here because no JVM test can construct this class
     * (no Robolectric jar resolves on this host, as `ReceiptMediaStoreTest` records — measured there,
     * while `AccessStateManagerTest` only records that no Robolectric test exists in the suite yet), and a
     * source-text test stays green when the code never runs — the lesson of B-36.
     * [geminiProbeOrSkipWhenNoKey] is the rule; a test hands it a probe that records being reached.
     */
    fun testActiveGeminiConnection(requireKey: Boolean = false) {
        viewModelScope.launch {
            _geminiHealth.value = GeminiHealthStatus.Checking
            // B-37 — the guard runs before a socket opens. Both writes happen in one undispatched run
            // of this body, so a refused key test never renders the `Checking` state: a StateFlow
            // collector resumes only after the body returns, and by then the value is already the
            // no-probe one.
            _geminiHealth.value = geminiProbeOrSkipWhenNoKey(_geminiApiKey.value, requireKey) {
                networkManager.checkGeminiConnectivity(_geminiApiKey.value)
            }
        }
    }

    // ---- api key ----------------------------------------------------------

    fun setGeminiApiKey(key: String) {
        val trimmed = key.filter { !it.isWhitespace() }
        _geminiApiKey.value = trimmed
        _apiKeyValidation.value = GeminiKeyFormat.validate(trimmed)
        // B-2 — `saveKey` used to run on every keystroke, so typing a key out wrote 39 partial
        // values to the store and left the last half of them as the app's "saved key". Storage now
        // advances only on what [apiKeyStoreDecision] accepts; a rejected edit stays in memory,
        // where the field can still echo it.
        when (apiKeyStoreDecision(trimmed)) {
            ApiKeyStoreDecision.STORE -> {
                apiKeyManager.saveKey(trimmed)
                _isGeminiApiKeyFieldStored.value = true
            }
            // A deliberately blanked field is the user saying "no key", so nothing may survive it —
            // the one write that is honest even though the value is not a key.
            ApiKeyStoreDecision.CLEAR -> {
                apiKeyManager.clear()
                _isGeminiApiKeyFieldStored.value = true
            }
            // Half-typed or malformed: no write. The store keeps the last key it accepted, and the
            // field knowingly differs from it — [isGeminiApiKeyFieldStored] says so instead of
            // letting a caller mask the unsaved text as if it were stored.
            ApiKeyStoreDecision.KEEP_STORED -> _isGeminiApiKeyFieldStored.value = false
        }
    }

    /**
     * B-41 — deleting the key also retires the verdict that key was measured with, so the panel cannot
     * keep advertising a capability this device no longer holds. The stored value is read before the
     * field is blanked because after that write there is no way left to tell a held key from a device
     * that never had one, and only the first has a verdict to void.
     */
    fun clearGeminiApiKey() {
        val removedKey = _geminiApiKey.value
        apiKeyManager.clear()
        _geminiApiKey.value = ""
        _apiKeyValidation.value = ApiKeyValidation.Empty
        _isGeminiApiKeyFieldStored.value = true
        _geminiHealth.value = geminiHealthAfterKeyRemoval(_geminiHealth.value, removedKey)
    }

    // ---- api key wizard (W2) ---------------------------------------------

    private val _keyWizardStatusText = MutableStateFlow<String?>(null)
    val keyWizardStatusText: StateFlow<String?> = _keyWizardStatusText.asStateFlow()

    private val _keyWizardStatusIsError = MutableStateFlow(false)
    val keyWizardStatusIsError: StateFlow<Boolean> = _keyWizardStatusIsError.asStateFlow()

    private val _keyWizardExpandSignal = MutableStateFlow(0)
    val keyWizardExpandSignal: StateFlow<Int> = _keyWizardExpandSignal.asStateFlow()

    /** A banner elsewhere asks the settings key card to open; every press is a new value to react to. */
    fun requestKeyWizard() {
        _keyWizardExpandSignal.value += 1
    }

    fun clearKeyWizardStatus() {
        _keyWizardStatusText.value = null
        _keyWizardStatusIsError.value = false
    }

    /**
     * W2 — the pasted key is proved against Google *before* it is stored: the models list answers 200
     * for a route that refuses `generateContent` (measured on the phone on 2026-10-23), so only a real
     * answer may turn into «saved». Storage stays [setGeminiApiKey]'s job on the [KeyProbeResult.Ok]
     * arm alone, which keeps one path for trimming, validation, masking and the encrypted write, and
     * keeps a key Google refused out of the store. The key itself never enters a status string — only
     * [GeminiKeyFormat.mask] does. S-01's clipboard wipe rides the same arm, on the cleaned key that
     * was really stored: the wizard read it out of a buffer every other app can see.
     */
    fun checkAndSaveGeminiKey(raw: String) {
        val cleaned = normalizePastedKey(raw)
        if (GeminiKeyFormat.validate(cleaned) !is ApiKeyValidation.Valid) {
            _keyWizardStatusIsError.value = true
            _keyWizardStatusText.value = KEY_WIZARD_NOT_A_KEY_FA
            return
        }
        viewModelScope.launch {
            _keyWizardStatusIsError.value = false
            _keyWizardStatusText.value = KEY_WIZARD_CHECKING_FA
            when (withContext(Dispatchers.IO) { geminiClient.probeKey(cleaned) }) {
                KeyProbeResult.Ok -> {
                    setGeminiApiKey(cleaned)
                    clearClipboardIfKey(cleaned)
                    _keyWizardStatusText.value = keyWizardAcceptedFa(GeminiKeyFormat.mask(cleaned))
                    _keyWizardStatusIsError.value = false
                }

                KeyProbeResult.InvalidKey -> keyWizardRefused(KEY_WIZARD_INVALID_KEY_FA)
                KeyProbeResult.PathRefused -> keyWizardRefused(KEY_WIZARD_PATH_REFUSED_FA)
                KeyProbeResult.Quota -> keyWizardRefused(KEY_WIZARD_QUOTA_FA)
                KeyProbeResult.Unreachable -> keyWizardRefused(KEY_WIZARD_UNREACHABLE_FA)
            }
        }
    }

    /**
     * S-01 — a key the app has just consumed must not stay in a buffer every other app can read.
     *
     * Only the clip that literally holds this key is touched: anything else in there is the person's
     * own copying, and this wizard is the one place a key ever arrives from the clipboard.
     */
    private fun clearClipboardIfKey(key: String) {
        val app = getApplication<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(app)?.toString()?.trim() ?: return
        if (text != key) return
        // `clearPrimaryClip` is API 33 and this app's floor is 24, so older releases get an empty clip.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    private fun keyWizardRefused(sentenceFa: String) {
        _keyWizardStatusText.value = sentenceFa
        _keyWizardStatusIsError.value = true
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
        // T-18 — a pasted wall of text is spent from the user's own quota, so it is refused before a
        // request is built rather than after Google has already billed it.
        chatPromptTooLongFa(prompt)?.let { tooLong ->
            _chatError.value = tooLong
            return
        }

        _chatInputText.value = ""
        _pendingReceiptImage.value = null
        viewModelScope.launch { runChatTurn(prompt, image, isVoice = false) }
    }

    /**
     * T-17 — one heard turn, recorded and answered the way a typed one is.
     *
     * The voice loop has to get the answer back to speak it, and the conversation needs both turns in
     * the table. The old callback asked the model and returned the text while the database saw nothing,
     * so a spoken question left no trace at all and the `isVoice` column was never written. One body
     * now serves both doors.
     */
    private suspend fun askAssistantVoice(transcript: String): String? {
        val heard = transcript.trim()
        // B-58 (یک) — nothing heard is no turn at all, said here for the same reason the typed door
        // says it at `sendChatMessage`: with no text and no image there is nothing to store and
        // nothing to ask. Blanking the transcript is not a judgement about what was heard.
        if (heard.isBlank()) return null
        chatPromptTooLongFa(heard)?.let { tooLong ->
            _chatError.value = tooLong
            return null
        }
        return runChatTurn(heard, image = null, isVoice = true)
    }

    /**
     * One chat turn: remember, store the question, ask, store the answer.
     *
     * Returns the model's text because the voice path speaks it; the typed path ignores the value and
     * renders the stored rows instead.
     */
    private suspend fun runChatTurn(prompt: String, image: String?, isVoice: Boolean): String? {
        val mode = currentAiMode()
        _chatError.value = null
        _isChatLoading.value = true

        // T-12 — read what the assistant may remember *before* this message is stored, so the
        // prompt being sent cannot reach the model twice (once as a remembered turn, once as the
        // new one). The DAO answers newest-first; a conversation is read oldest-first.
        val remembered = chatTurnsOf(
            chatRepository
                .getRecentMessages(CHAT_HISTORY_QUERY_ROWS)
                .first()
                .asReversed(),
        )
        // B-58 (یک) — permission is asked *before* the table sees the question, not taken back after.
        // A refused turn writes no row; it still reaches the banner below, because a blank key makes
        // `generateResponse` answer with its own sentence without building a request (T-19 keeps the
        // failure out of history), so the refusal is seen and the wording is not copied a second time.
        if (chatTurnMayBeWritten(
                apiKey = _geminiApiKey.value,
                prompt = prompt,
                isVoice = isVoice,
                hasImage = image != null,
                offlineReady = mode == AiMode.OfflineGemma,
            )
        ) {
            chatRepository.insertMessage(
                ChatMessageEntity(
                    role = ChatMessageEntity.ROLE_USER,
                    messageText = prompt.ifBlank { "تحلیل تصویر فیش" },
                    isVoice = isVoice,
                    referencedAmount = _manualConversionResult.value?.rialAmount,
                ),
            )
        }
        val chatPrompt = prompt.ifBlank {
            "لطفاً تصویر این فیش یا چک را تحلیل و مبالغ ریال و تومان آن را استخراج کنید."
        }
        val result = if (mode == AiMode.OfflineGemma) {
            localGemmaClient.generateResponse(
                apiKey = _geminiApiKey.value,
                prompt = chatPrompt,
                imageBase64 = image,
                history = remembered,
            )
        } else {
            geminiClient.generateResponse(
                apiKey = _geminiApiKey.value,
                prompt = chatPrompt,
                imageBase64 = image,
                history = remembered,
            )
        }
        _isChatLoading.value = false
        _lastAnswerTokens.value = (result as? GeminiResult.Success)?.usageTokens?.takeIf { it > 0 }
        // T-19 — a failure is a banner, never a chat row. It goes to `_chatError`, which
        // `AssistantScreen` renders as the red `ErrorBanner` and «بستن» (`dismissChatError`)
        // ends, while [chatRowsToPersistFor] hands the table nothing about it. Storing one under
        // `ROLE_ASSISTANT` was the defect: conversation memory (T-12) replayed our own error
        // wording to Google as a turn the model had already said.
        if (result is GeminiResult.Error) {
            _chatError.value = result.errorMessage
        }
        for (row in chatRowsToPersistFor(result)) {
            chatRepository.insertMessage(row)
        }
        return (result as? GeminiResult.Success)?.text
    }

    fun clearChat() {
        viewModelScope.launch { chatRepository.clearChat() }
    }

    // ---- live voice -------------------------------------------------------

    fun startLiveVoice() {
        _liveVoiceError.value = null
        // A new listening session must not open with the sentence heard in the last one.
        _liveVoiceTranscript.value = null
        liveVoice.start()
        liveVoiceCollectors.forEach { it.cancel() }
        liveVoiceCollectors = listOf(
            viewModelScope.launch { liveVoice.phase.collect { _liveVoicePhase.value = it } },
            viewModelScope.launch { liveVoice.level.collect { _liveVoiceLevel.value = it } },
            viewModelScope.launch { liveVoice.error.collect { _liveVoiceError.value = it } },
            viewModelScope.launch { liveVoice.lastTranscript.collect { _liveVoiceTranscript.value = it } },
        )
    }

    fun stopLiveVoice() {
        liveVoice.stop()
        // T-23 — these mirror collectors used to be launched on every `startLiveVoice()` and never
        // cancelled, so a stop→restart stacked three more coroutines writing the same StateFlows for
        // the life of the process. They are held and cancelled here instead.
        liveVoiceCollectors.forEach { it.cancel() }
        liveVoiceCollectors = emptyList()
        _liveVoicePhase.value = LiveVoicePhase.IDLE
        _liveVoiceLevel.value = 0f
    }

    private var liveVoiceCollectors: List<Job> = emptyList()

    /**
     * T-20 — «بستن» on the error banner closes the thing it names. Without this the dismissal could
     * only be remembered by the screen, and the banner came back on its own the next time the tab was
     * opened, which is not what a button called «close» promises.
     */
    fun dismissChatError() {
        _chatError.value = null
    }

    val isLiveVoiceActive: Boolean get() = liveVoice.isActive

    // ---- backup -----------------------------------------------------------

    fun exportBackupLocally() = runBackup(BackupAction.LocalWrite) { driveSync.exportToLocalFile() }

    fun restoreBackupLocally() = runBackup(BackupAction.LocalRestore) { driveSync.restoreFromLocalFile() }

    /**
     * Sends what this device holds to the account the live session names — which is the only account
     * it can send to. The old `chooseDriveAccount` picker is gone with the AccountManager route:
     * picking an address this app cannot get a token for would have written a backup into a Drive
     * nobody authorised, and the engine no longer has a slot to remember such a choice in.
     */
    /**
     * Push the backup, asking Google for the app-folder token first.
     *
     * T-38 — the engine used to be the only thing that ever looked at the token, so a token Drive
     * refused with 403 produced the same message on every press with nothing to do about it. Asking
     * here means a consent page Google already offers reaches the screen instead of being thrown
     * away, and [activity] is what makes starting that page possible at all.
     *
     * B-31 — the press is published before the token is asked for. Measured on the owner's handset:
     * one press put its banner on the screen about 35 s later and another had no banner 4 m 22 s
     * later, and the token question alone is bounded by [GoogleDriveTokenSource.AUTHORIZE_WAIT_MS].
     * Until this line moved, `isBackupBusy` was raised only inside [runBackup] — after the token had
     * answered — so a send that was running looked exactly like a button that does nothing.
     */
    fun pushBackupToDrive(activity: Activity? = null) {
        if (!cloudBackupAllowed()) return
        // B-53 — a press is the event the automatic lane's halt waits for, and it counts even when the
        // press stops at a consent page: the person has just gone looking for the token, which is the
        // only thing that can end that refusal. Cleared here as well as in [runBackup] because the two
        // paths divide at the token question, and a press that never reaches the engine still reached Google.
        autoBackupHalted = false
        val source = driveTokenSource as? GoogleDriveTokenSource ?: return runBackup(BackupAction.DriveSend) { cloudBackup.push() }
        publishDriveSend(DriveSendPhase.Pressed)
        viewModelScope.launch {
            val ask = try {
                source.request(DriveBackupProtocol.APP_DATA_SCOPE, activity)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // B-36 — narrowed from `Throwable` to `Exception`: an `Error` (OOM, StackOverflow) is a
                // fatal JVM condition that should reach logcat and crash the process, not be converted
                // to a Persian string and continue. The token source already `runCatching`s inside,
                // so the exceptions that can reach here are the `CancellationException` (rethrown above)
                // and ordinary `IOException` / `SecurityException` — all `Exception`.
                // A token phase that ends with no answer at all is still *said*, because the press
                // already raised `busy` and only a published outcome lowers it again: swallowing this
                // would leave the whole backup card disabled with nothing on screen to explain why.
                GoogleDriveTokenSource.TokenRequest.Refused(
                    authorizeFailedFa(failure.localizedMessage ?: failure.javaClass.simpleName),
                )
            }
            when (ask) {
                is GoogleDriveTokenSource.TokenRequest.Ready -> {
                    publishDriveSend(DriveSendPhase.TokenReady)
                    runBackup(BackupAction.DriveSend) { cloudBackup.push() }
                }
                is GoogleDriveTokenSource.TokenRequest.NeedsConsent -> {
                    // Twice, then stop: a person who declines the consent page must not have it
                    // reopened on every press of a button they are not touching.
                    if (driveConsentLaunches < 2) {
                        driveConsentLaunches += 1
                        _driveConsent.value = ask.consent
                        publishDriveSend(DriveSendPhase.ConsentOffered)
                    } else {
                        publishDriveSend(DriveSendPhase.ConsentExhausted)
                    }
                }
                is GoogleDriveTokenSource.TokenRequest.Refused ->
                    publishDriveSend(DriveSendPhase.TokenRefused(ask.reasonFa))
                GoogleDriveTokenSource.TokenRequest.NoSession ->
                    publishDriveSend(DriveSendPhase.NoSession)
            }
        }
    }

    /**
     * One phase of a Drive send, published through the one rule the settings screen already binds to:
     * [isBackupBusy] feeds the button spinner and [backupOutcome] feeds the result banner, so nothing
     * new has to be read on screen for an in-flight send to be visible.
     */
    private fun publishDriveSend(phase: DriveSendPhase) {
        val state = driveSendStateFor(phase)
        _isBackupBusy.value = state.busy
        _runningBackup.value = BackupAction.DriveSend.takeIf { state.busy }
        _backupOutcome.value = state.outcome
    }

    /** The consent page Google offered, consumed by the settings screen once it is started. */
    fun driveConsentShown() {
        _driveConsent.value = null
    }

    /** Replaces the local tables with the account's copy. The screen owns the confirmation; this is the yes. */
    fun restoreBackupFromDrive() = runBackup(BackupAction.DriveRestore) { cloudBackup.restore() }

    fun clearBackupMessage() {
        _backupOutcome.value = null
    }

    private fun runBackup(action: BackupAction, block: suspend () -> SyncOutcome) {
        if (!cloudBackupAllowed() && (action == BackupAction.DriveSend || action == BackupAction.DriveRestore)) return
        // B-53 — a press on this card is the "the user did something" the halt latch waits for. The
        // automatic lane never comes through here, so clearing it cannot mask a refusal the tick
        // has not been shown yet.
        autoBackupHalted = false
        _isBackupBusy.value = true
        _backupOutcome.value = null
        viewModelScope.launch {
            _runningBackup.value = action
            val outcome = backupOutcomeOf(block)
            // T-38 — Drive said the bearer token is not good for its app folder. Revoking the app's
            // grants is the only reset this client version offers, and it is tried once per session:
            // the next press then has to go back to Google, and Google answers with a consent page
            // that this class hands to the screen instead of a token that fails again.
            if (outcome is SyncOutcome.Failed && outcome.tokenRejected && !driveResetTried) {
                driveResetTried = true
                googleIdentityLauncher.revokeGrants()
            }
            // B-53 — a press that put this device's rows into the account (or pulled the account's
            // rows onto this device) moves the baseline, so the next automatic tick sees a device
            // that is already backed up instead of pushing the whole document all over again.
            when (outcome) {
                is SyncOutcome.CloudPushed -> recordCloudBackup(outcome.documentFingerprint)
                is SyncOutcome.CloudRestored -> recordCloudBackup(outcome.documentFingerprint)
                else -> Unit
            }
            _backupOutcome.value = outcome
            _isBackupBusy.value = false
            _runningBackup.value = null
        }
    }

    /**
     * B-53 — one turn of the automatic lane: read the three tables, ask the pure questions, and push
     * only if the answer is still "send" by the time the rows are in hand.
     *
     * Two things it deliberately does not touch: [backupOutcome] (the settings banner is an answer to
     * a press, and a tick that keeps painting green boxes is a new defect) and [_isBackupBusy] (the
     * card would disable its own buttons on its own every thirty seconds). The lane keeps its own
     * in-flight flag instead, [autoBackupSending].
     */
    private suspend fun runOneAutoBackupTick(): AutoBackupTick {
        val blocked = autoBackupBlockFor(
            AutoBackupGate(
                switchOn = _preferences.value.autoDriveBackupEnabled,
                signedIn = accessState.value.isLoggedIn,
                halted = autoBackupHalted,
                sendInFlight = _isBackupBusy.value || autoBackupSending,
                receiptScanInFlight = _isVisionScanning.value || _isOcrScanning.value,
            ),
        )
        // The cheap gates come first on purpose: reading three tables to discover the switch was
        // never turned on would cost the owner Room work on every tick of every session, forever.
        if (blocked != null) return AutoBackupTick.Blocked(blocked)

        val current = currentRowFingerprint()
        if (!autoBackupDataChanged(prefsManager.autoBackupBaseline(), current)) {
            return AutoBackupTick.Blocked(AutoBackupBlock.DataUnchanged)
        }

        autoBackupSending = true
        return try {
            // The bound is this device's own last write: Drive's `modifiedTime` for the document, if
            // it is later, means a second handset got there first and this tick must not overwrite it.
            val outcome = backupOutcomeOf {
                cloudBackup.push(refuseIfCloudNewerThanEpochMs = prefsManager.lastCloudBackupAtEpochMs())
            }
            val followUp = autoBackupFollowUpFor(outcome)
            recordCloudBackup(followUp.newBaseline)
            if (followUp.haltsTheLane) autoBackupHalted = true
            AutoBackupTick.Sent(outcome)
        } finally {
            autoBackupSending = false
        }
    }

    /**
     * The rows exactly as they stand, reduced to [backupFingerprintOf]'s three sections.
     *
     * Three Room reads — one per table — because that is what this data layer offers: the DAOs have
     * `SELECT COUNT(*)` flows but no `MAX(timestamp)` query, and adding one is not this item's file.
     * A full read of both history tables is also what `readPayload()` already does for one push, so
     * the tick's cost is one backup's worth of reads every [AUTO_BACKUP_TICK_MS] rather than a new
     * kind of query.
     */
    private suspend fun currentRowFingerprint(): String = withContext(Dispatchers.IO) {
        backupFingerprintOf(
            history = db.historyDao().getAllHistory().first(),
            chat = db.chatDao().getAllMessages().first(),
            media = db.receiptMediaDao().getAll().first(),
        )
    }

    /** B-53 — what a successful cloud write leaves behind: the new baseline and its instant. */
    private fun recordCloudBackup(fingerprint: String?) {
        if (fingerprint.isNullOrEmpty()) return
        prefsManager.setAutoBackupBaseline(fingerprint)
        prefsManager.setLastCloudBackupAtEpochMs(System.currentTimeMillis())
    }

    /**
     * B-53 — the switch. Off is the default and off is what an install that never asked gets; the
     * only way the app ever pushes without a press is this line having been called by one.
     */
    fun setAutoDriveBackupEnabled(enabled: Boolean) {
        if (!cloudBackupAllowed()) return
        prefsManager.update { it.copy(autoDriveBackupEnabled = enabled) }
        // Turning it back on is a person acting, which is exactly what the halt waits for.
        if (enabled) autoBackupHalted = false
    }

    // ---- ocr --------------------------------------------------------------

    fun selectCandidate(candidate: OcrCandidate) {
        _selectedCandidate.value = candidate
        if (candidate.currencyUnit.isNullOrBlank()) {
            // A missing unit is not a Rial unit. The engines now answer `null` when nothing on the
            // receipt names one, and converting anyway would show the printed figure as if it were
            // Rial — a silent ten-times error on a Toman receipt. Refuse and say why instead.
            _manualConversionResult.value = null
            _manualInputError.value = CANDIDATE_UNIT_UNKNOWN_FA
            return
        }
        _manualInputError.value = null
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
     * SPEC.md §2.1 — the full line for one camera or gallery frame: the Gemini vision model with the
     * key the user already owns, and nothing else. The result lands in [visionResult] as-is; a
     * failure is never folded into a zero amount, and no amount is pushed into the manual field from
     * here — that is the screen's call to make.
     */
    fun onVisionImage(bitmap: Bitmap, rotationDegrees: Int = 0) {
        if (_isVisionScanning.value) return
        _isVisionScanning.value = true
        _visionResult.value = null
        val mode = currentAiMode()
        viewModelScope.launch {
            _visionResult.value = try {
                applyManualConfirmThreshold(
                    visionScanner.scan(
                        apiKey = _geminiApiKey.value,
                        bitmap = bitmap,
                        rotationDegrees = rotationDegrees,
                        gateway = if (mode == AiMode.OfflineGemma) localGemmaClient else null,
                    ),
                )
            } catch (error: Exception) {
                // An exception inside the pipeline is still a failed reading, not a silent success.
                VisionScanResult.NoAmountFound(
                    engine = if (mode == AiMode.OfflineGemma) ReadingEngine.OfflineGemma else ReadingEngine.GeminiVision,
                    detailFa = "بینایی ماشین اجرا نشد: " +
                        (error.localizedMessage ?: error.message ?: "خطای ناشناخته"),
                )
            }
            _isVisionScanning.value = false
        }
    }

    /**
     * S-05 — مبلغِ بالای آستانه، هر چه شاهدهایش گفته باشند، پیش از نمایش «قطعی» و ذخیره باید
     * تأییدِ دستیِ خودِ کاربر را بگیرد. پس‌پردازشِ همان نتیجه است؛ مسیرِ بینایی ماشین دست‌نخورده.
     */
    private fun applyManualConfirmThreshold(result: VisionScanResult): VisionScanResult {
        val recognised = result as? VisionScanResult.Recognised ?: return result
        val reading = recognised.reading
        if (reading.witnessState == WitnessState.NeedsManualConfirm) return result
        if (reading.amountRial > ReceiptVisionScanner.MANUAL_CONFIRM_THRESHOLD_RIAL) {
            return recognised.copy(reading = reading.copy(witnessState = WitnessState.NeedsManualConfirm))
        }
        return result
    }

    /** Lets the screen fall back to its idle state once a reading has been consumed. */
    fun clearVisionResult() {
        _visionResult.value = null
    }

    // ---- scan card state (W2) ---------------------------------------------

    /**
     * W2 — the frame, its own capture bytes and the unit answer used to be `remember`ed inside
     * `ScanScreen`, so a rotation or a tab switch dropped the photo while the save button still
     * offered to file the row: the row was stored with no picture and the snackbar said it was saved.
     * They live beside [visionResult] now, so the picture that produced the reading outlives the screen.
     */
    private val _lastScanFrame = MutableStateFlow<Bitmap?>(null)
    val lastScanFrame: StateFlow<Bitmap?> = _lastScanFrame.asStateFlow()

    private val _lastScanArchive = MutableStateFlow<ByteArray?>(null)
    val lastScanArchive: StateFlow<ByteArray?> = _lastScanArchive.asStateFlow()

    private val _scanDeclaredUnitToman = MutableStateFlow<Boolean?>(null)
    val scanDeclaredUnitToman: StateFlow<Boolean?> = _scanDeclaredUnitToman.asStateFlow()

    fun setLastScanFrame(frame: Bitmap?, archive: ByteArray?) {
        _lastScanFrame.value = frame
        _lastScanArchive.value = archive
    }

    fun setScanDeclaredUnitToman(value: Boolean?) {
        _scanDeclaredUnitToman.value = value
    }

    // ---- account lane (docs/contracts/account-lane-contract.md) -----------

    /**
     * The account lane the owner asked for on 2026-11-05: e-mail/password sign-in and registration, the
     * Google door, password reset, and the «waiting for e-mail verification» screen.
     *
     * [accountGateway] is the one Firebase-touching object in this lane, and it is built here rather
     * than read off the Drive session: the Drive session answers «is a Google identity held for the
     * backup», while this answers «is there an account and is its address verified». They are two
     * different questions about the same person and neither may be answered from the other's state.
     *
     * [accountController] is a plain class, not a ViewModel, and it is handed this ViewModel's own
     * [viewModelScope] so each callback returns on the main thread and the controller cannot outlive
     * the screen that built it.
     */
    private val accountGateway: AccountGateway = FirebaseAccountGateway()
    private val accountGoogleSource: GoogleSignInAccountSource = GoogleSignInAccountSource(
        exchange = { idToken -> googleIdentityLauncher.exchangeIdToken(idToken) },
    )
    val accountController: AccountController = AccountController(
        gateway = accountGateway,
        googleLauncher = accountGoogleSource,
        rememberedEmailStore = PrefsRememberedEmailStore(application),
        scope = viewModelScope,
    )

    /**
     * The account state the gate reads, seeded from the session Firebase already holds at startup.
     *
     * The first value is deliberately [AccountState.Unavailable] and not a guess: this build may carry
     * no `google-services.json` (the contract's rule that such a package must never crash), and a
     * composition that opened the shell on the first frame would show the app to somebody whose session
     * has not been read yet. [refreshAccountState] replaces it as soon as the answer is known.
     */
    private val _accountState = MutableStateFlow<AccountState>(AccountState.Unavailable)
    val accountState: StateFlow<AccountState> = _accountState.asStateFlow()

    /** True until the first session read answers, so the gate can hold a neutral frame instead of guessing. */
    private val _accountResolved = MutableStateFlow(false)
    val accountResolved: StateFlow<Boolean> = _accountResolved.asStateFlow()

    /**
     * Reads the session once and publishes it: a verified session opens the shell, an unverified account
     * sends the gate to the pending screen, no session (or no usable build) sends it to the login screen.
     *
     * [checkVerification] is used rather than [AccountGateway.verifiedSession] directly, so the rule for
     * «verified flag but a blank field is not a session» runs on this path too instead of only on the
     * pending screen's button.
     */
    fun refreshAccountState() {
        accountController.checkVerification { state ->
            _accountState.value = state
            _accountResolved.value = true
        }
    }

    /** The gate's own transition: a screen that was handed a different state publishes it back. */
    fun onAccountStateChanged(state: AccountState) {
        _accountState.value = state
        _accountResolved.value = true
    }

    /**
     * The account lane's own way out, offered by the Settings backup card while the ACCOUNT is signed in.
     *
     * The callback form of [AccountController.signOut] is used rather than a bare call, because the
     * sign-out lands on the scope LATER and the gate must re-read the session after the drop has
     * happened, not beside it: a `refreshAccountState()` launched next to the drop could read the still
     * live session and publish it back. The re-read is [refreshAccountState] itself — the same rule that
     * lands a person on the sign-in screen at startup — so there is exactly one way to reach that screen
     * and no second navigation invented here.
     *
     * This is the ACCOUNT session, which is a different question from [signOutOfGoogle]'s Drive session:
     * the two never sign each other out.
     */
    fun signOutOfAccount() {
        accountController.signOut { refreshAccountState() }
    }

    /**
     * T-24 — the screen calls this when the assistant leaves the composition, and [onCleared] calls it
     * on teardown. A request that nobody is waiting for still costs the key's quota.
     */
    fun cancelPendingChatRequest() {
        geminiClient.cancelInFlight()
        _isChatLoading.value = false
    }

    override fun onCleared() {
        liveVoice.stop()
        geminiClient.cancelInFlight()
        speechHelper.shutdown()
        localGemmaClient.close()
        super.onCleared()
    }
}

/** The unit word the vision model reports for a Toman figure. */
private const val TomanUnitFa = "تومان"

/** T-2 / T-4 — a candidate whose receipt never named a unit; the figure cannot be scaled. */
internal const val CANDIDATE_UNIT_UNKNOWN_FA =
    "واحد این مبلغ روی رسید نوشته نشده بود؛ مشخص کنید رسید ریال بود یا تومان."

/** T-5 — the field holds something that does not read as an amount at all. */
internal const val ManualInputUnreadableFa = "مبلغ قابل خواندن نیست"

/** T-5 — the amount reads, but it is negative or too large for the engine to convert. */
internal const val ManualInputOutOfRangeFa = "مبلغ خارج از محدوده است"

/** What [readManualInput] made of the converter field. */
internal sealed interface ManualInputReading {

    /** Nothing typed: no answer, and no complaint either. */
    data object Empty : ManualInputReading

    /** The typed figure, in Rial, whatever unit the toggle is on. */
    data class Accepted(val rial: Long) : ManualInputReading

    /** Digits are present but the engine cannot read an amount out of them. */
    data object Unreadable : ManualInputReading

    /** Readable digits, but negative or past the range the converter can express. */
    data object OutOfRange : ManualInputReading
}

/**
 * T-5 — the one decision the manual converter makes about its input, kept Android-free and
 * top-level so a plain JVM test can pin it down; [MainViewModel] only moves the answer into its
 * state flows.
 *
 * `null` from [PersianNumberUtil.parseAmount] used to be folded into `?: 0L` at both call sites,
 * which made un-readable text answer with «صفر تومان تمام» — indistinguishable from a real zero.
 * A figure the app is not sure of is the one thing this screen may not print, so the failure is
 * returned as a failure and the caller withholds the answer.
 *
 * The two other refusals are the ones that used to crash or wrap: a negative amount reaches
 * `convertRialToToman`'s own `require`, and a Toman figure above Long.MAX_VALUE / 10 overflows the
 * `* 10L` that the unit toggle puts in front of it.
 */
internal fun readManualInput(text: String, isInputRial: Boolean): ManualInputReading {
    if (text.isBlank()) return ManualInputReading.Empty
    val parsed = PersianNumberUtil.parseAmount(text) ?: return ManualInputReading.Unreadable
    if (parsed < 0L) return ManualInputReading.OutOfRange
    if (isInputRial) return ManualInputReading.Accepted(parsed)
    if (parsed > Long.MAX_VALUE / 10L) return ManualInputReading.OutOfRange
    return ManualInputReading.Accepted(parsed * 10L)
}

/**
 * T-16 — what the two save paths write into the `notes` column. An untouched or whitespace-only note
 * field is the absence of a note, so it stores `null` rather than `""`: the history row prints its
 * note only when the string is non-blank, while the DAO search excludes nothing but `NULL`, so an
 * empty string would be a note nobody wrote that still survives in the table forever. Pure and
 * Android-free so a plain JVM test can pin it down.
 */
internal fun historyNoteOrNull(notes: String?): String? =
    notes?.trim()?.takeIf { it.isNotEmpty() }

/**
 * T-18 — the one ceiling a chat request may not cross.
 *
 * Google's own limit is far higher, so this is not a protocol rule: it is the app refusing to spend
 * somebody else's paid quota on a paste that is almost certainly a mistake. A page of text is well
 * inside it; a whole book is not.
 */
internal const val MaxChatPromptChars = 6_000

/** The Persian refusal for an over-long prompt, or null when the prompt may be sent. */
internal fun chatPromptTooLongFa(prompt: String): String? {
    if (prompt.length <= MaxChatPromptChars) return null
    return "متن پیام از ${PersianNumberUtil.toPersianDisplay(MaxChatPromptChars.toString())} نویسه " +
        "بیشتر است و فرستاده نشد؛ چنین متنی سهمیهٔ کلیدِ خودتان را یک‌جا خرج می‌کند. " +
        "مهمِ پرسش را جدا بنویسید."
}

/**
 * T-19 — the marker older builds wrote on a failed reply. Nothing is written with it any more (a
 * failure is a banner now, see [chatRowsToPersistFor]); it survives only because [chatTurnsOf] has
 * to keep recognising the rows those builds left in the database and refuse to replay them. Keeping
 * it as one constant means the marker the old rows carry and the marker the filter looks for cannot
 * drift apart.
 */
internal const val CHAT_ERROR_PREFIX_FA = "⚠️ خطا: "

/**
 * T-12 — more rows than the cap, because [chatTurnsOf] is allowed to drop some of them (a legacy
 * error row, a blank row, an unknown role). Reading exactly ten rows would hand the model fewer than
 * the ten messages the assistant screen promises whenever one of them has to be dropped.
 */
private const val CHAT_HISTORY_QUERY_ROWS = CHAT_HISTORY_MESSAGE_CAP * 2

/**
 * T-12 — stored chat rows turned into the roles Gemini itself accepts, oldest first, for
 * [com.rialkhan.app.data.network.assembleConversationContents]. Pure and Android-free so a plain JVM
 * test can pin it down. A row whose role is neither USER nor ASSISTANT is skipped, and so is an
 * assistant row that really holds our own error banner: this app does not put its network failures
 * into the model's mouth. Since T-19 that rule is for legacy data only — a failure is no longer
 * written to the table at all, so no new row can carry the marker, while installs an older build
 * already filled still hold such rows and they must still never be replayed. A user row is never
 * skipped for that marker, even if it carried one — those words are the user's, not a fabricated
 * reply.
 */
internal fun chatTurnsOf(rows: List<ChatMessageEntity>): List<GeminiHistoryTurn> = rows.mapNotNull { row ->
    val role = when (row.role) {
        ChatMessageEntity.ROLE_USER -> GEMINI_ROLE_USER
        ChatMessageEntity.ROLE_ASSISTANT -> GEMINI_ROLE_MODEL
        else -> null
    } ?: return@mapNotNull null
    if (row.messageText.isBlank()) return@mapNotNull null
    if (role == GEMINI_ROLE_MODEL && row.messageText.startsWith(CHAT_ERROR_PREFIX_FA)) {
        return@mapNotNull null
    }
    GeminiHistoryTurn(role = role, text = row.messageText)
}

/**
 * T-19 — the rows the chat table receives for one Gemini reply: the model's text when it answered,
 * and nothing at all when it failed.
 *
 * A failure used to be stored as a `ROLE_ASSISTANT` row carrying [CHAT_ERROR_PREFIX_FA], which made
 * our own error wording part of the permanent conversation: it would be replayed to Google as a turn
 * the model had said, and the chat list would keep showing a complaint the user cannot tell apart
 * from an answer. A failure now lives only in [MainViewModel.chatError] — the banner
 * `AssistantScreen` renders and [MainViewModel.dismissChatError] ends — so the table stays exactly
 * what it promises to be: what the user asked, and what Google answered. Pure and Android-free so a
 * plain JVM test can pin it down.
 */
internal fun chatRowsToPersistFor(result: GeminiResult): List<ChatMessageEntity> = when (result) {
    is GeminiResult.Success -> listOf(
        ChatMessageEntity(
            role = ChatMessageEntity.ROLE_ASSISTANT,
            messageText = result.text,
        ),
    )

    is GeminiResult.Error -> emptyList()
}

/**
 * B-58 (یک) — whether one turn may reach the chat table at all, decided before anything is written.
 *
 * The row was the defect. [runChatTurn] stored the question and only then asked the model, so a room
 * murmur caught on a device with no key defined became permanent history and the assistant tab showed
 * it as a question the user had asked by voice — B-40's measured incident, and the half of its FIX
 * column that was never implemented. Refusing *before* the write is the whole of this rule; a
 * write-then-delete would leave the row behind on any crash between the two, which is the same defect
 * wearing another coat.
 *
 * Two questions are asked here because these are the only two the ViewModel holds without measuring
 * anything: is there a key to ask with, and is there anything at all to ask. Nothing judges whether
 * what the engine heard *is* a question — that is clause (دو) of the same row and it needs a number
 * taken off the owner's handset, so guessing one is forbidden here.
 *
 * The key half is deliberately narrow: a *spoken* turn is audio nobody confirmed, while a typed
 * question is something the person did with their hands, and T-19 keeps the user's own row replayable
 * ([chatTurnsOf]). Widening that rule to the typed door would drop history the register never named,
 * with or without a Google account — [runChatTurn] consults no session, so this is the only door either
 * of them has. An image-only turn keeps its row because the picture is the question.
 */
internal fun chatTurnMayBeWritten(
    apiKey: String,
    prompt: String,
    isVoice: Boolean,
    hasImage: Boolean,
    offlineReady: Boolean = false,
): Boolean = when {
    isVoice && apiKey.isBlank() && !offlineReady -> false
    prompt.isBlank() && !hasImage -> false
    else -> true
}

/**
 * B-3 — the money rendering of an exported row: the displayed grouped string, engine side.
 *
 * B-19 — this *is* [PersianNumberUtil.toPersianAmount], not a restatement of it, and the view's
 * `UiKit.persianAmount` is the same call under the other name. The ViewModel gains neither a view
 * dependency nor a second copy of the rule.
 */
internal fun persianMoneyFa(value: Long): String = PersianNumberUtil.toPersianAmount(value)

/**
 * B-17 — one history row against the search box and the type chip.
 *
 * A pasted amount is compared as digits. Until now the query was only glyph-translated, so the
 * grouping mark of «۱٬۴۸۵٬۰۰۰» — a figure the user can copy straight off the card — was matched
 * against a stored `rialAmount` that carries no mark at all, and searching for the number on the
 * screen found nothing. Words and notes are still compared as typed — the glyph translation never
 * touches them — because there the punctuation is part of what was written.
 *
 * The parts of a query are ANDed, never ORed: a row answers a query only when every part of it that
 * asks for something is satisfied — [historyPartMatches] takes each whitespace-separated piece alone
 * rather than one string made of all of them, its digits as one whole amount of the row's two and
 * each run of letters from the row's own words or its own note. A part that names neither a figure
 * nor a word asks for nothing a row could hold, so [historyPartAsksForAnything] leaves it out.
 * A query whose figure matches was used to let the row through however different its text
 * was, and in a money app a wrong amount offered as a search result is a wrong answer, not a close
 * one. The same rule now runs the other way, and three things follow from it and are pinned by the
 * tests: a run of digits *inside* an amount is not that amount, so 148500 does not answer a row whose
 * figures are 1485000 and 14850000; a query with no asking part at all has nothing left to satisfy,
 * so the trimmed query is compared verbatim and finds nothing unless a row literally holds it; and a
 * run of letters ends at a digit, so «b9probe» asks for «b» and «probe» and a note is read as the
 * characters typed into it, never as «bprobe» — while its digit run asks, alone, for a row whose
 * amount is nine.
 */
internal fun historyRowMatches(item: HistoryItemEntity, query: String, typeFilter: String?): Boolean {
    if (typeFilter != null && item.type != typeFilter) return false
    if (query.isBlank()) return true
    val typed = query.trim()
    val parts = typed.split(' ', '\t', '\n', '\r').filter { it.isNotEmpty() }
    val asked = parts.filter { historyPartAsksForAnything(it) }
    if (asked.isEmpty()) return item.holdsText(typed)
    return asked.all { historyPartMatches(item, it) }
}

/**
 * Whether one part of a query asks for anything a row could hold: a run of digits, or a run of
 * letters.
 *
 * The «-» of «1485000 -» names no figure and no word, and no row was written with it either, so as a
 * mandatory condition it silenced a query that used to find its row. It is skipped while any other
 * part asks; only a query with nothing at all to ask is compared verbatim, marks and all.
 */
private fun historyPartAsksForAnything(part: String): Boolean = part.any { it.isDigit() || it.isLetter() }

/**
 * One whitespace-separated part of a history query, satisfied on its own terms: its digit run as
 * exactly one of the row's two amounts, and its runs of letters against the row's own words or note.
 *
 * [historyRowMatches] calls this only for a part that asks for something, so one of the two is never
 * empty here, and the marks a part carries besides them are not a condition of their own.
 *
 * A digit run is compared as the figure it is, never as a run sitting inside a figure. 148500 is a
 * run inside 1485000 and inside 14850000, and a row whose amounts are those two answered a search for
 * a sum the user never typed — in a money app the substring rule offers a wrong amount confidently.
 *
 * The digits of one part never join those of the next. They used to be taken out of the whole query
 * at once, so a query naming 12000 and 34000 asked a single amount to hold the ten-digit weld of
 * both, and no amount does — naming two figures returned nothing even from a row that held each of
 * them. Every part still has to be answered, so this is a finer split and not an OR — a query of two
 * figures where the row holds only one of them still finds nothing.
 */
private fun historyPartMatches(item: HistoryItemEntity, part: String): Boolean {
    val digits = PersianNumberUtil.toEnglishDigits(part).filter { it.isDigit() }
    val words = historyQueryWords(part)
    val amountIsThatFigure =
        item.rialAmount.toString() == digits || item.tomanAmount.toString() == digits
    return (digits.isEmpty() || amountIsThatFigure) && words.all { item.holdsText(it) }
}

/**
 * The runs of letters a history query asks for, in the order the user typed them.
 *
 * Anything that is not a letter ends a run and never joins two of them, so the digits of «b9probe»
 * split it into «b» and «probe» rather than welding the letters into «bprobe» — a note is searched
 * as the characters it was written with.
 */
internal fun historyQueryWords(query: String): List<String> = buildString {
    for (ch in query) append(if (ch.isLetter()) ch else ' ')
}.split(' ').filter { it.isNotEmpty() }

/** One word of a query against the row's own text: the words it was stored with, or its note. */
private fun HistoryItemEntity.holdsText(word: String): Boolean =
    tomanWords.contains(word, ignoreCase = true) || notes?.contains(word, ignoreCase = true) == true

/**
 * B-3 — one exported history row, pure and Android-free so a plain JVM test can pin *which* columns
 * were allowed to change glyph. The three money figures follow the cards; the [timestamp] the caller
 * formats, the words, the source and the notes are passed through untouched, because those are
 * looked up rather than read as amounts.
 */
internal fun historyExportRowFa(timestamp: String, item: HistoryItemEntity): String = listOf(
    timestamp,
    persianMoneyFa(item.rialAmount),
    persianMoneyFa(item.tomanAmount),
    persianMoneyFa(item.rialAmount % 10L),
    item.tomanWords,
    item.type,
    item.notes.orEmpty(),
).joinToString("\t")

/** What [MainViewModel.setGeminiApiKey] may do to the durable key store about one field value. */
internal enum class ApiKeyStoreDecision {
    /** A complete key in an accepted format: this is what becomes the stored value. */
    STORE,

    /** The field was blanked on purpose; «no key» must not be contradicted by a stored key. */
    CLEAR,

    /** Half-typed or malformed: nothing is written, and the last accepted key stays stored. */
    KEEP_STORED,
}

/**
 * B-2 — the single rule behind the key field: only a value [GeminiKeyFormat] calls complete may
 * reach `SharedPreferences`.
 *
 * `saveKey` used to run on every keystroke, so typing a key out stored all 39 prefixes along the way
 * and a user who gave up halfway left the app holding a key that cannot work, masked as if it could.
 * A rejected edit is deliberately *not* treated as a deletion — deleting is the field going blank,
 * or the «حذف کلید» button — because an unfinished edit must not destroy the key that still works;
 * it simply never gets stored, and [MainViewModel.isGeminiApiKeyFieldStored] reports the resulting
 * disagreement instead of hiding it. Kept free of Android so the register's acceptance criterion — a
 * keystroke-by-keystroke typing run produces no write until the last character — is testable.
 */
internal fun apiKeyStoreDecision(value: String): ApiKeyStoreDecision = when {
    value.isBlank() -> ApiKeyStoreDecision.CLEAR
    GeminiKeyFormat.validate(value) is ApiKeyValidation.Valid -> ApiKeyStoreDecision.STORE
    else -> ApiKeyStoreDecision.KEEP_STORED
}

/**
 * W2 — a key copied off a wrapped line arrives with spaces or newlines inside it, and
 * [GeminiKeyFormat.validate] refuses any whitespace outright, so the paste is cleaned first.
 * Dropping whitespace is the whole rule: it cannot turn a sentence into a key, and [GeminiKeyFormat]
 * still decides what a key is. Android-free so the JVM test can hold the newline case.
 */
internal fun normalizePastedKey(raw: String): String = raw.filter { !it.isWhitespace() }

// W2 — the key wizard's status sentences, copied from the approved plan (section ۳) character for
// character. The success sentence's example key sits between [KEY_WIZARD_ACCEPTED_PREFIX_FA] and
// [KEY_WIZARD_ACCEPTED_SUFFIX_FA], and the mask is what goes there.
internal const val KEY_WIZARD_CHECKING_FA = "کلید را دیدم؛ دارم امتحانش می‌کنم…"
internal const val KEY_WIZARD_ACCEPTED_PREFIX_FA = "کلید پذیرفته و ذخیره شد کلیدِ شما ("
internal const val KEY_WIZARD_ACCEPTED_SUFFIX_FA = ")."
internal const val KEY_WIZARD_NOT_A_KEY_FA = "چیزی که در حافظهٔ کپی هست شبیه کلید نیست. برگرد به صفحهٔ گوگل و دکمهٔ Copy را بزن."
internal const val KEY_WIZARD_INVALID_KEY_FA = "گوگل این کلید را نپذیرفت. مطمئن شو کلیدِ کامل را کپی کرده‌ای."
internal const val KEY_WIZARD_PATH_REFUSED_FA = "گوگل این مسیرِ اینترنت را نپذیرفت. فیلترشکن را روشن کن یا خروجیِ دیگری انتخاب کن."
internal const val KEY_WIZARD_QUOTA_FA = "سهمیهٔ رایگانِ این کلید همین حالا پر است. چند دقیقه بعد دوباره امتحان کن."
internal const val KEY_WIZARD_UNREACHABLE_FA = "به گوگل نرسیدیم. اینترنت را بسنج و دوباره امتحان کن."

/** The plan's success sentence, with [GeminiKeyFormat.mask] standing where its example key stood. */
internal fun keyWizardAcceptedFa(mask: String): String =
    "$KEY_WIZARD_ACCEPTED_PREFIX_FA$mask$KEY_WIZARD_ACCEPTED_SUFFIX_FA"

/**
 * B-37 — the one rule the «test the key with a live probe» press obeys: no key, no probe.
 *
 * The blank arm is the whole defect. `AppNetworkManager.checkGeminiConnectivity` is written to probe
 * *keyless* on purpose (it adds the `x-goog-api-key` header only `if (apiKey.isNotBlank())`) because
 * a keyless answer is still route evidence under SPEC.md §5.3 — right for the network tab's sweep,
 * useless as the verdict of a button that says it tests a key. On the signed release build the
 * packaged key is the empty string (`buildConfigField("String", "GEMINI_API_KEY", "\"\"")`), so every
 * press of that button measured DNS and reported a transport error as if it were the key's answer.
 *
 * `requireKey` is how the caller says which promise it is keeping: false leaves the route probe
 * exactly as it was, keyless and all.
 *
 * A whitespace-only field counts as no key for the same reason the manager counts it so: it sends no
 * header, so the probe would be keyless in every sense but the label.
 *
 * B-41 — the refused arm answers with `NoKeyToTest`, not with `Idle`. `Idle` is the case both panels
 * render as "no test has ever run", so a refusal wearing it deleted a route measurement that had
 * really been taken; the refusal was honest, the erasure was not. The other shape the register offered
 * — leave the field alone and let the `ApiKeyValidation.Empty` row above the button be the feedback —
 * is provably inert, because that row is already on screen whenever no key is stored, so the press
 * would change nothing visible anywhere, which is row B-38 rather than a fix of it.
 *
 * No path but the refused one is touched: with a probe allowed to run, its own answer comes back
 * unchanged, including an honest transport error. No Android in it, so a plain JVM test can pin it down.
 */
internal suspend fun geminiProbeOrSkipWhenNoKey(
    apiKey: String,
    requireKey: Boolean,
    probe: suspend () -> GeminiHealthStatus,
): GeminiHealthStatus =
    if (requireKey && apiKey.isBlank()) GeminiHealthStatus.NoKeyToTest() else probe()

/**
 * B-41 — the mirror half of the same field: a verdict must not outlive the key it was measured with.
 * [removedKey] is what the store held a moment before the delete, and it is the whole question,
 * because a `Connected` from the keyless route sweep belongs to no key and survives deleting one.
 * Red and neutral states are left standing for the reason B-37 left the route probe alone: SPEC.md
 * §5.3 treats a sanction and a transport failure as route evidence a keyless user still needs, and
 * voiding those would trade this row for that one.
 */
internal fun geminiHealthAfterKeyRemoval(
    current: GeminiHealthStatus,
    removedKey: String,
): GeminiHealthStatus =
    if (removedKey.isNotBlank() && current is GeminiHealthStatus.Connected) {
        GeminiHealthStatus.NoKeyToTest(keyRemovedVerdictVoidedFa())
    } else {
        current
    }

/**
 * The cloud voice lane's one bridge: what [GeminiSpeechClient] answered, restated in the vocabulary
 * `util/CloudVoicePlayer.kt` accepts, for [MainViewModel]'s `speechHelper.cloudAudioSource`.
 *
 * Top-level, pure and Android-free for the same reason [geminiProbeOrSkipWhenNoKey] is: no JVM test
 * can construct this class — see the note on [MainViewModel.testActiveGeminiConnection] — so the same
 * rule kept inside the body could only ever be checked by reading its source text. Here a test can
 * hand it each [SpeechResult] and watch which [CloudVoiceFailure] comes back.
 *
 * No `else`, deliberately. [SpeechResult] is sealed, so a seventh answer added to the network lane
 * later fails to compile here instead of reaching the scan card as a blank, or as one of the five
 * sentences already written for another reason. Every reason the cloud has for staying silent must be
 * named, never folded (`docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md` §3).
 *
 * [SpeechResult.Ready.mimeType] is dropped because [CloudVoiceAudio.Ready] holds no such slot: the
 * player writes the bytes as a file of its own and asks the platform for nothing besides them.
 */
internal fun cloudVoiceAudioOf(result: SpeechResult): CloudVoiceAudio = when (result) {
    is SpeechResult.Ready -> CloudVoiceAudio.Ready(result.wav)
    SpeechResult.NoKey -> CloudVoiceAudio.Refused(CloudVoiceFailure.NoApiKey)
    SpeechResult.Blocked -> CloudVoiceAudio.Refused(CloudVoiceFailure.SanctionBlocked)
    SpeechResult.Unreachable -> CloudVoiceAudio.Refused(CloudVoiceFailure.NoConnection)
    is SpeechResult.Rejected -> CloudVoiceAudio.Refused(CloudVoiceFailure.Rejected)
    SpeechResult.NoAudio -> CloudVoiceAudio.Refused(CloudVoiceFailure.NoAudio)
}

/** T-38 — Google wants a second look at the app-folder permission; the screen starts what it offers. */
internal const val DRIVE_CONSENT_ASKED_FA =
    "گوگل برای این پوشهٔ درایو یک بارِ دیگر اجازه می‌خواهد؛ پنجرهٔ اجازه باز می‌شود و پس از پاسخِ شما، " +
        "ارسال خودکار ادامه می‌یابد."

/** What the card says once the consent page has been offered and refused twice. */
internal const val DRIVE_CONSENT_DECLINED_FA =
    "پنجرهٔ اجازهٔ گوگل بسته شد و «ارسال به Drive» انجام نشد؛ هیچ فایلی در ابر ساخته یا عوض نشد. " +
        "هر وقت خواستید دوباره «ارسال به Drive» را بزنید."

internal const val DRIVE_NO_SESSION_FA =
    "نشست گوگل بسته نیست؛ برای فرستادن به Drive اول با حساب گوگل وارد شوید."

/**
 * B-31 — the phases one Drive send passes through, and what each of them puts on the screen.
 *
 * The gap this closes is the one B-24 closed for the chime: a slow operation with no visible state of
 * its own. The press is a phase of its own because the token question in front of the push can take
 * [GoogleDriveTokenSource.AUTHORIZE_WAIT_MS] to answer, and the four answers the token source gives
 * are phases too — each one ends the token phase, and only [TokenReady] hands the work on.
 */
internal sealed class DriveSendPhase {

    /** The user pressed. Nothing has been asked of Google yet, and that is what the screen must say. */
    data object Pressed : DriveSendPhase()

    /** Google returned a token; the push runs now and owns the busy flag from here. */
    data object TokenReady : DriveSendPhase()

    /** Google wants the person's answer first, and the page it offered is startable. */
    data object ConsentOffered : DriveSendPhase()

    /** The same page has been offered twice and the person has not granted it. */
    data object ConsentExhausted : DriveSendPhase()

    /** The token phase ended with no token, with the reason its answer gave — quoted as-is. */
    data class TokenRefused(val reasonFa: String) : DriveSendPhase()

    /** There is no session, so there is no account a backup could belong to. */
    data object NoSession : DriveSendPhase()
}

/** The two facts [SettingsScreen] reads for one phase: the spinner flag and the result banner. */
internal data class DriveSendState(val busy: Boolean, val outcome: SyncOutcome?)

/**
 * The rule, with no Android and no coroutine in it, so the register's three questions about a Drive
 * send have answers a JVM test can ask: is a press visible before the token answers, does every
 * branch that ends the send lower the flag again, and is a token phase without a token *said*?
 *
 * The second question is the load-bearing one. While `busy` is true every button on the backup card
 * is disabled, so a phase that ends the send without lowering it leaves the card dead until the app
 * restarts — a worse silence than the one this row was filed for.
 */
internal fun driveSendStateFor(phase: DriveSendPhase): DriveSendState = when (phase) {
    DriveSendPhase.Pressed, DriveSendPhase.TokenReady ->
        DriveSendState(busy = true, outcome = null)
    DriveSendPhase.ConsentOffered ->
        DriveSendState(busy = false, outcome = SyncOutcome.Skipped(DRIVE_CONSENT_ASKED_FA))
    DriveSendPhase.ConsentExhausted ->
        DriveSendState(busy = false, outcome = SyncOutcome.Skipped(DRIVE_CONSENT_DECLINED_FA))
    is DriveSendPhase.TokenRefused ->
        DriveSendState(busy = false, outcome = SyncOutcome.Failed(phase.reasonFa))
    DriveSendPhase.NoSession ->
        DriveSendState(busy = false, outcome = SyncOutcome.Skipped(DRIVE_NO_SESSION_FA))
}

/**
 * The address the Drive card may show, with the stored session asked before the live one.
 *
 * [sessionEmail] is what the token source answers right now, which is [MainViewModel] Firebase's
 * `currentUser.email` on the device. After [MainViewModel.signOutOfGoogle] that value outlives the
 * decision to leave: the stored record goes down synchronously and the real sign-out runs behind it
 * in a coroutine, so for that window the session source still names a person the app has already let
 * go. Read alone, the card said a Google session was open — a
 * sentence, and two enabled Drive rows, beside a send row that refuses to move.
 *
 * So the stored record decides first, and only a signed-in one lets the session answer.
 *
 * Kept Android-free and coroutine-free, and typed on plain values rather than on a manager, so a JVM
 * test can hand it the very two facts that disagree.
 */
internal fun driveAccountNameFor(state: AccessState, sessionEmail: String?): String? =
    if (!state.isLoggedIn) {
        null
    } else {
        sessionEmail?.takeIf { it.isNotBlank() }
    }

/**
 * B-36 — a throw from the engine must not leave the card with a spinner that never stops.
 *
 * `runBackup` used to hold this `try` itself, which left the rule with no witness a JVM test can
 * run: the only test of it read its source text, so it stayed green even when the code never
 * executed. The catch lives here so the flag release stays below the call in `runBackup`, and so
 * a plain JVM test can call this function and watch what a throwing engine actually produces.
 *
 * Cancellation is deliberately not caught here, and the flag going down with it is not a leak. The
 * only cancellation that can reach this is `viewModelScope` dying: AndroidX cancels it in
 * `onCleared` and nothing else does, `runBackup` keeps no [Job] to cancel by hand, and the engine's
 * one deadline is `withTimeoutOrNull`, which answers null instead of throwing. By then the
 * ViewModel is being destroyed and nobody collects `isBackupBusy`; the flag is a per-instance flow
 * that reads false again on the next ViewModel.
 */
internal suspend fun backupOutcomeOf(action: suspend () -> SyncOutcome): SyncOutcome {
    return try {
        action()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        // B-36 — a throw from the engine (a bad socket, an unsealed payload, a Gson shape
        // that does not match) must not leave the card with a spinner that never stops.
        // The flag drops, the card says what failed, and the next press starts clean.
        SyncOutcome.Failed("پشتیبان انجام نشد: ${error.localizedMessage ?: error.message ?: "خطای ناشناخته"}")
    }
}

/**
 * B-53 — how often the automatic lane re-reads the tables.
 *
 * This is a *change-detector* interval, not a push interval: a tick that finds nothing new costs three
 * Room reads and no network at all, so the number below is the delay of a backup, not its price. The
 * owner asked for 30 seconds and the register row says the same, so it is what it is — with no
 * scheduling dependency in this build (`androidx.work` is not declared, and periodic work floors at
 * fifteen minutes), the only way to get it is a loop a screen keeps subscribed.
 */
internal const val AUTO_BACKUP_TICK_MS = 30_000L

/** Why one automatic tick sent nothing. Named, because the register asks what a skip *is*. */
internal enum class AutoBackupBlock {

    /** The switch has never been turned on — the default, and the answer for every install that did not ask. */
    SwitchOff,

    /** Drive refused this device (401/403, or no token at all) and nobody has pressed anything since. */
    HaltedAfterCloudRefusal,

    /** No session on record, so no account a backup could belong to. */
    NoSignedInSession,


    /** A send or a restore already owns the backup card. The tick skips; it does not queue. */
    SendInFlight,

    /** A receipt is being read, and a push in the middle of it competes with the scan for the same socket and the same rows. */
    ReceiptScanInFlight,

    /** Nothing moved since this device's last write — the whole point of the fingerprint. */
    DataUnchanged,
}

/** Everything a tick may ask before it has read a single row. */
internal data class AutoBackupGate(
    val switchOn: Boolean,
    val signedIn: Boolean,
    val halted: Boolean,
    val sendInFlight: Boolean,
    val receiptScanInFlight: Boolean,
)

/**
 * The gates in front of the comparison, as one rule with no Android and no clock in it.
 *
 * Order is the ladder of cost and of harm: a refusal nobody has answered yet is the one state that
 * must not be retried on a timer at all, so it is checked before a changed table could spend it;
 * the switch comes next because an install that never asked for this feature should not be doing any
 * work for it; and the busy flags come last because they are about *this* tick's timing, not about
 * whether the lane is wanted.
 *
 * `null` means every cheap gate passed and the rows are worth reading.
 */
internal fun autoBackupBlockFor(gate: AutoBackupGate): AutoBackupBlock? = when {
    !gate.switchOn -> AutoBackupBlock.SwitchOff
    gate.halted -> AutoBackupBlock.HaltedAfterCloudRefusal
    !gate.signedIn -> AutoBackupBlock.NoSignedInSession
    gate.sendInFlight -> AutoBackupBlock.SendInFlight
    gate.receiptScanInFlight -> AutoBackupBlock.ReceiptScanInFlight
    else -> null
}

/**
 * Did this device's rows move since the last thing it put in the account?
 *
 * An empty baseline is "this handset has never written a backup here", which is a change: a person
 * who turns the switch on owns data that is not in Drive yet, and the first tick is the one that
 * puts it there. Everything else is plain equality over [backupFingerprintOf]'s three sections — so
 * the case this whole feature rests on, identical data read twice, answers `false` and sends nothing.
 */
internal fun autoBackupDataChanged(baseline: String, current: String): Boolean =
    baseline.isEmpty() || baseline != current

/** What the lane does with one cloud answer: keep going, or stop until a person presses something. */
internal data class AutoBackupFollowUp(val haltsTheLane: Boolean, val newBaseline: String?)

/**
 * The after-action rule for one automatic push, kept away from the coroutine so a JVM test can ask it
 * about every answer the engine gives without a token, a socket or a handset.
 *
 * A write that succeeded hands back the fingerprint of the rows it actually sent — the baseline the
 * next tick compares against. A `Skipped` is Drive's own «there is no token for this account» (see
 * [DriveBackupProtocol.noTokenOutcome], which is the only reason the automatic route reuses rather
 * than a third outcome invented here) and a `Failed` with `tokenRejected` is Google saying no to the
 * bearer token: both mean nothing this device can do will change the answer, so the lane stops
 * instead of spending another authorize call and another upload every 30 seconds on a refusal.
 *
 * Every other failure — a socket, a quota, a seal that refused — is deliberately *not* a halt. That
 * is the transient case, and the next tick is the retry the register expects.
 */
internal fun autoBackupFollowUpFor(outcome: SyncOutcome): AutoBackupFollowUp = when (outcome) {
    is SyncOutcome.CloudPushed -> AutoBackupFollowUp(haltsTheLane = false, newBaseline = outcome.documentFingerprint)
    is SyncOutcome.CloudRestored -> AutoBackupFollowUp(haltsTheLane = false, newBaseline = outcome.documentFingerprint)
    is SyncOutcome.Failed -> AutoBackupFollowUp(haltsTheLane = outcome.tokenRejected, newBaseline = null)
    is SyncOutcome.Skipped -> AutoBackupFollowUp(haltsTheLane = true, newBaseline = null)
    else -> AutoBackupFollowUp(haltsTheLane = false, newBaseline = null)
}

/**
 * What the last turn of the automatic lane did, published for whoever wants to show it.
 *
 * This is the quiet surface [backupOutcome] is not: the settings banner answers a press, and a tick
 * that painted a green box every time it found a new receipt would be the new defect B-53 was filed
 * to avoid. Nothing on screen reads this flow yet — see the report's open question — but the lane has
 * to publish *somewhere*, both because that is what keeps the subscription (and so the tick) alive,
 * and because "the backup silently stopped" is how the next register row gets written.
 */
internal sealed class AutoBackupTick {

    /** No tick has run in this subscription yet. */
    data object NotRunning : AutoBackupTick()

    /** The tick compared and sent nothing; [why] says which gate stopped it. */
    data class Blocked(val why: AutoBackupBlock) : AutoBackupTick()

    /** The tick pushed, with the engine's own answer — including the answers that are not success. */
    data class Sent(val outcome: SyncOutcome) : AutoBackupTick()
}
