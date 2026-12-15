package com.rialkhan.app.domain.offline

import com.rialkhan.app.data.network.GeminiClient
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.VisionUnavailableReason

/**
 * The one door the receipt scanner asks for a model answer: the cloud client today, the local
 * Gemma client once it is wired. The engine tag travels with the answer so the reading names the
 * engine that actually produced it.
 */
interface VisionTextGateway {
    val engine: ReadingEngine

    suspend fun generateResponse(
        apiKey: String,
        prompt: String,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        model: String = "",
        history: List<GeminiHistoryTurn> = emptyList(),
    ): GeminiResult

    /** Why this gateway cannot answer at all right now, or `null` when it is ready. */
    fun preflightUnavailable(): GatewayAvailability? = null
}

/** A reason the gateway is unavailable before any request is sent, with its own honest sentence. */
data class GatewayAvailability(
    val reason: VisionUnavailableReason,
    val detailFa: String,
)

/** The cloud gateway: every call goes to [GeminiClient], exactly as the scanner did before. */
class GeminiVisionTextGateway(
    private val geminiClient: GeminiClient,
) : VisionTextGateway {

    override val engine: ReadingEngine = ReadingEngine.GeminiVision

    override suspend fun generateResponse(
        apiKey: String,
        prompt: String,
        imageBase64: String?,
        imageMimeType: String,
        model: String,
        history: List<GeminiHistoryTurn>,
    ): GeminiResult = geminiClient.generateResponse(
        apiKey = apiKey,
        prompt = prompt,
        imageBase64 = imageBase64,
        imageMimeType = imageMimeType,
        model = model.ifBlank { GeminiClient.DEFAULT_MODEL },
        history = history,
    )
}

/** Which AI mode the user asked for; [Auto] picks at request time. */
enum class ScanEnginePreference {
    Auto,
    OnlineGemini,
    OfflineGemma;

    val labelFa: String
        get() = when (this) {
            Auto -> "خودکار"
            OnlineGemini -> "آنلاین (Gemini)"
            OfflineGemma -> "آفلاین (Gemma)"
        }
}

/** The mode one request actually runs in. */
enum class AiMode {
    OnlineGemini,
    OfflineGemma,
}

/** Pure choice of the mode for one request; no Android, no network, testable on a bare JVM. */
object AiModeResolver {
    fun resolve(
        preference: ScanEnginePreference,
        activeModelInstalled: Boolean,
        hasApiKey: Boolean,
        networkAvailable: Boolean,
    ): AiMode = when (preference) {
        ScanEnginePreference.OfflineGemma -> AiMode.OfflineGemma
        ScanEnginePreference.OnlineGemini -> AiMode.OnlineGemini
        ScanEnginePreference.Auto -> if (activeModelInstalled && (!hasApiKey || !networkAvailable)) {
            AiMode.OfflineGemma
        } else {
            AiMode.OnlineGemini
        }
    }
}
