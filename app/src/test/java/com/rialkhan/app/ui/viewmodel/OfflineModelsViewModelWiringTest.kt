package com.rialkhan.app.ui.viewmodel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline models wiring in MainViewModel: source-text seams of the observable state and actions that
 * a JVM cannot construct directly (no Robolectric on this host).
 */
class OfflineModelsViewModelWiringTest {

    // ================================================================
    // MainViewModel source guards
    // ================================================================

    @Test
    fun theViewModelObservesModelDownloadsThroughWorkManager() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")

        assertTrue(
            "the ViewModel no longer observes per-model download work",
            code.contains("getWorkInfosForUniqueWorkFlow("),
        )
        assertTrue(
            "the ViewModel no longer maps catalog specs to their download work names",
            code.contains("ModelDownloadWorker.workName("),
        )
        assertTrue(
            "the offline model list is no longer built by the pure builder",
            code.contains("buildOfflineModelsUi("),
        )
    }

    @Test
    fun theViewModelExposesOfflineModelStateFlows() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")

        assertTrue(
            "the offlineModels state flow was dropped or renamed",
            code.contains("val offlineModels: StateFlow<List<OfflineModelUi>>"),
        )
        assertTrue(
            "the scanEnginePreference state flow was dropped or renamed",
            code.contains("val scanEnginePreference: StateFlow<ScanEnginePreference>"),
        )
        assertTrue(
            "the activeAiMode state flow was dropped or renamed",
            code.contains("val activeAiMode: StateFlow<AiMode>"),
        )
    }

    @Test
    fun theViewModelExposesModelActionsAndSettingsTabRequests() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")

        for (signature in listOf(
            "fun requestModelDownload(",
            "fun cancelModelDownload(",
            "fun deleteOfflineModel(",
            "fun setActiveOfflineModel(",
            "fun requestSettingsTab(",
            "fun consumeRequestedSettingsTab(",
        )) {
            assertTrue(
                "the ViewModel no longer declares $signature",
                code.contains(signature),
            )
        }
        assertTrue(
            "requestModelDownload no longer handles the refused outcome",
            code.contains("DownloadRequestOutcome.Refused ->"),
        )
    }

    @Test
    fun requestModelDownloadDelegatesToTheRepository() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun requestModelDownload(")

        assertTrue(
            "requestModelDownload no longer delegates to the repository",
            body.contains("localGemmaRepository.requestDownload(modelId)"),
        )
    }

    @Test
    fun cancelModelDownloadDelegatesToTheRepository() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun cancelModelDownload(")

        assertTrue(
            "cancelModelDownload no longer delegates to the repository",
            body.contains("localGemmaRepository.cancelDownload(modelId)"),
        )
    }

    @Test
    fun deleteOfflineModelDelegatesToTheRepository() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun deleteOfflineModel(")

        assertTrue(
            "deleteOfflineModel no longer delegates to the repository",
            body.contains("localGemmaRepository.deleteModel(modelId)"),
        )
    }

    @Test
    fun setActiveOfflineModelDelegatesToTheRepository() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun setActiveOfflineModel(")

        assertTrue(
            "setActiveOfflineModel no longer delegates to the repository",
            body.contains("localGemmaRepository.setActiveModel(modelId)"),
        )
    }

    @Test
    fun theViewModelExposesDeviceCapabilityFlowsAndRefresh() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")
        val raw = sourceOf("ui/viewmodel/MainViewModel.kt").readText()

        assertTrue(
            "the deviceHardwareProfile state flow was not exposed",
            code.contains("val deviceHardwareProfile: StateFlow<DeviceHardwareProfile>"),
        )
        assertTrue(
            "the modelRecommendation state flow was not exposed",
            code.contains("val modelRecommendation: StateFlow<ModelRecommendation>"),
        )
        assertTrue(
            "the ViewModel no longer declares fun refreshDeviceCapability()",
            code.contains("fun refreshDeviceCapability()"),
        )
        assertTrue(
            "the ViewModel no longer declares fun pauseModelDownload(",
            code.contains("fun pauseModelDownload("),
        )
        assertTrue(
            "the ViewModel no longer inspects device hardware through the inspector",
            raw.contains("deviceCapabilityInspector.inspect()"),
        )
    }

    @Test
    fun pauseModelDownloadDelegatesToTheRepository() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "fun pauseModelDownload(")

        assertTrue(
            "pauseModelDownload no longer delegates to the repository",
            body.contains("localGemmaRepository.pauseDownload(modelId)"),
        )
    }

    @Test
    fun offlineModelsSnapshotUsesRecommendationAndResumeAwareSnapshots() {
        val code = codeOf("ui/viewmodel/MainViewModel.kt")
        val snapshot = bodyOf("ui/viewmodel/MainViewModel.kt", "private fun offlineModelsSnapshot(")

        assertTrue(
            "MainViewModel no longer calls DeviceCapabilityRules.recommendBestModel(",
            code.contains("DeviceCapabilityRules.recommendBestModel("),
        )
        assertTrue(
            "MainViewModel no longer resolves download snapshots through resolveDownloadSnapshot(",
            snapshot.contains("resolveDownloadSnapshot("),
        )
        assertTrue(
            "MainViewModel no longer reads saved partial bytes from the repository",
            code.contains("localGemmaRepository.partialBytes("),
        )
        assertTrue(
            "MainViewModel no longer passes the recommended model id to the pure builder",
            snapshot.contains("recommendedModelId = recommendation.recommendedModelId"),
        )
    }

    @Test
    fun offlineModelsCombineWiresTheDeviceHardwareProfile() {
        val block = initializerOf("ui/viewmodel/MainViewModel.kt", "val offlineModels: StateFlow<List<OfflineModelUi>>")

        assertTrue(
            "the offlineModels combine no longer observes deviceHardwareProfile",
            block.contains("deviceHardwareProfile"),
        )
        assertTrue(
            "the offlineModels combine no longer passes the profile into offlineModelsSnapshot",
            block.contains("offlineModelsSnapshot(prefs, works, profile)"),
        )
        assertTrue(
            "the offlineModels initial value no longer passes the current hardware profile",
            block.contains(
                "offlineModelsSnapshot(_preferences.value, GemmaModelCatalog.ALL.map { emptyList() }, _deviceHardwareProfile.value)",
            ),
        )
    }

    @Test
    fun offlineModelsSnapshotUsesThePassedProfileAndReadsPartialBytesOnce() {
        val snapshot = bodyOf("ui/viewmodel/MainViewModel.kt", "private fun offlineModelsSnapshot(")
        val signature = declarationHeadOf("ui/viewmodel/MainViewModel.kt", "private fun offlineModelsSnapshot(")

        assertTrue(
            "offlineModelsSnapshot no longer accepts the hardware profile as a parameter",
            signature.contains("profile: DeviceHardwareProfile"),
        )
        assertTrue(
            "offlineModelsSnapshot still reads _deviceHardwareProfile.value instead of using the passed profile",
            !snapshot.contains("_deviceHardwareProfile.value"),
        )
        assertTrue(
            "offlineModelsSnapshot no longer passes the passed profile to recommendBestModel",
            snapshot.contains("profile = profile"),
        )
        assertEquals(
            "partialBytesByModelId() must be computed exactly once per snapshot emission",
            1,
            snapshot.split("partialBytesByModelId()").size - 1,
        )
    }

    @Test
    fun downloadSnapshotOfReadsAndPassesDownloadSpeed() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "private fun downloadSnapshotOf(")

        assertTrue(
            "downloadSnapshotOf no longer reads the worker's speed key",
            body.contains("ModelDownloadWorker.KEY_SPEED_BYTES_PER_SECOND"),
        )
        assertTrue(
            "downloadSnapshotOf no longer passes speedBytesPerSecond into the snapshot",
            body.contains("speedBytesPerSecond"),
        )
    }

    @Test
    fun currentAiModeParsesThePreferenceThroughThePureHelper() {
        val body = bodyOf("ui/viewmodel/MainViewModel.kt", "private fun currentAiMode()")

        assertTrue(
            "currentAiMode no longer parses the saved preference through scanEnginePreferenceOf",
            body.contains("scanEnginePreferenceOf("),
        )
    }

    // ================================================================
    // Helpers
    // ================================================================

    /**
     * A source file with its comment lines dropped, so a promise cannot be satisfied by prose.
     */
    private fun codeOnly(file: File): String = codeOnly(file.readText())

    private fun codeOnly(text: String): String = text.lineSequence()
        .map { it.trim() }
        .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
        .joinToString("\n")

    private fun codeOf(relativePath: String): String = codeOnly(sourceOf(relativePath))

    private fun bodyOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        assertEquals(
            "the signature this test slices on must name exactly one function, or the " +
                "first match could be judged instead of the intended one",
            1,
            code.split(signature).size - 1,
        )
        val start = code.indexOf(signature)
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /**
     * The whole property initializer starting at [declaration], up to the next member declaration.
     */
    private fun initializerOf(relativePath: String, declaration: String): String {
        val code = sourceOf(relativePath).readText()
        val start = code.indexOf(declaration)
        assertTrue("declaration not found: $declaration", start >= 0)
        val nextVal = code.indexOf("\n    val ", start + declaration.length)
        val nextPrivate = code.indexOf("\n    private ", start + declaration.length)
        val candidates = listOf(nextVal, nextPrivate).filter { it > start }
        val end = candidates.minOrNull() ?: code.length
        return codeOnly(code.substring(start, end))
    }

    /**
     * The declaration text from [signature] up to (but not including) its opening brace.
     */
    private fun declarationHeadOf(relativePath: String, signature: String): String {
        val code = sourceOf(relativePath).readText()
        val start = code.indexOf(signature)
        assertTrue("signature not found: $signature", start >= 0)
        val open = code.indexOf('{', start)
        return codeOnly(code.substring(start, open))
    }

    private fun sourceOf(relativePath: String): File {
        val fromModule = File("src/main/java/com/rialkhan/app/$relativePath")
        val fromRoot = File("app/src/main/java/com/rialkhan/app/$relativePath")
        return when {
            fromModule.isFile -> fromModule
            fromRoot.isFile -> fromRoot
            else -> throw IllegalStateException(
                "no $relativePath under ${System.getProperty("user.dir")} — this test would " +
                    "otherwise pass by reading nothing",
            )
        }
    }
}
