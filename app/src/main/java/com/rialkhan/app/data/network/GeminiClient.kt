package com.rialkhan.app.data.network

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

sealed class GeminiResult {
    /**
     * [modelUsed] is the id that actually answered, so a discovered fallback is never silent.
     * [finishReason] is Google's own word for why it stopped, defaulted to null so every current
     * caller keeps compiling: an answer cut at the token ceiling has to be named as that, and not
     * handed to the parser as if the model had simply written a bad shape (B-44).
     */
    data class Success(
        val text: String,
        val usageTokens: Int = 0,
        val modelUsed: String? = null,
        val finishReason: String? = null
    ) : GeminiResult()

    /** [httpCode] is the status Google answered with, or null when no status was ever received. */
    data class Error(
        val errorMessage: String,
        val isSanctionBlocked: Boolean = false,
        val httpCode: Int? = null,
    ) : GeminiResult()
}

// Request Models
data class GeminiRequestBody(
    @SerializedName("contents") val contents: List<GeminiContent>,
    @SerializedName("system_instruction") val systemInstruction: GeminiSystemInstruction? = null,
    @SerializedName("generationConfig") val generationConfig: GenerationConfig? = null
)

data class GeminiContent(
    @SerializedName("role") val role: String = "user",
    @SerializedName("parts") val parts: List<GeminiPart>
)

/**
 * `system_instruction` is not a Content: the Generative Language API has no "system" role and
 * refuses a request that invents one, so this structure carries parts only.
 */
data class GeminiSystemInstruction(
    @SerializedName("parts") val parts: List<GeminiPart>
)

sealed class GeminiPart {
    data class TextPart(
        @SerializedName("text") val text: String
    ) : GeminiPart()

    data class InlineDataPart(
        @SerializedName("inline_data") val inlineData: InlineData
    ) : GeminiPart()
}

data class InlineData(
    @SerializedName("mime_type") val mimeType: String,
    @SerializedName("data") val base64Data: String
)

data class GenerationConfig(
    @SerializedName("temperature") val temperature: Double = 0.4,
    @SerializedName("maxOutputTokens") val maxOutputTokens: Int = 2048
)

/**
 * T-12 — PRD §4.3 promised «چت متنی عمیق» while every send was `contents = listOf(one message)` and
 * `ChatDao.getRecentMessages` was never called. One remembered turn, already in the API's own role
 * vocabulary so the network layer never has to know what Room stores; the ViewModel does that mapping
 * and these two functions turn the result into `contents` without touching a socket.
 */
data class GeminiHistoryTurn(
    val role: String,
    val text: String
)

/** The only two roles `generateContent` accepts in `contents`; a turn with any other role is dropped. */
const val GEMINI_ROLE_USER = "user"

/** Gemini's own word for an assistant turn; "assistant" is not a role this endpoint recognises. */
const val GEMINI_ROLE_MODEL = "model"

/** T-12 — the cap the assistant screen prints: the last ten stored messages, i.e. five pairs. */
const val CHAT_HISTORY_MESSAGE_CAP = 10

/**
 * T-12 — roughly how much remembered text may ride along in one request. A long chat of pasted
 * receipts would otherwise grow every send forever (T-18 is about the money side of that). Going
 * over it sheds the oldest remembered turns, and never fails the request.
 */
const val CHAT_HISTORY_CHAR_BUDGET = 8_000

/**
 * Pure: keeps the newest remembered turns and nothing else. Unknown roles and blank text go first,
 * then everything past [maxTurns] from the end, then the oldest turns again while the payload is over
 * [maxChars]. The newest turn survives even if it alone busts the budget — dropping the one thing the
 * model still had would turn a long chat into a request with no context at all.
 */
fun trimConversationHistory(
    history: List<GeminiHistoryTurn>,
    maxTurns: Int = CHAT_HISTORY_MESSAGE_CAP,
    maxChars: Int = CHAT_HISTORY_CHAR_BUDGET
): List<GeminiHistoryTurn> {
    val usable = history
        .filter { it.role == GEMINI_ROLE_USER || it.role == GEMINI_ROLE_MODEL }
        .filter { it.text.isNotBlank() }
        .takeLast(maxTurns.coerceAtLeast(0))

    val kept = ArrayList<GeminiHistoryTurn>()
    var used = 0
    for (turn in usable.asReversed()) {
        if (kept.isNotEmpty() && used + turn.text.length > maxChars) break
        kept.add(turn)
        used += turn.text.length
    }
    return kept.asReversed()
}

/**
 * Pure: the whole `contents` array of one chat send — remembered turns in chronological order, then
 * the message being sent now. Turns that end up beside another of the same role (an error row dropped
 * out of the middle leaves two user turns in a row) are merged into that content as extra parts
 * instead of producing two consecutive `user` contents, because an alternating transcript is what the
 * documented shape asks for.
 */
fun assembleConversationContents(
    history: List<GeminiHistoryTurn>,
    prompt: String,
    imageBase64: String? = null,
    imageMimeType: String = "image/jpeg"
): List<GeminiContent> {
    val contents = mutableListOf<GeminiContent>()
    for (turn in trimConversationHistory(history)) {
        contents.appendTurnContent(turn.role, listOf(GeminiPart.TextPart(turn.text)))
    }

    val currentParts = mutableListOf<GeminiPart>()
    if (!imageBase64.isNullOrBlank()) {
        currentParts.add(GeminiPart.InlineDataPart(InlineData(imageMimeType, imageBase64)))
    }
    currentParts.add(GeminiPart.TextPart(prompt))
    contents.appendTurnContent(GEMINI_ROLE_USER, currentParts)

    return contents
}

/** Appends one turn, folding it into the trailing content when the roles already match. */
private fun MutableList<GeminiContent>.appendTurnContent(role: String, parts: List<GeminiPart>) {
    val previous = lastOrNull()
    if (previous != null && previous.role == role) {
        removeAt(lastIndex)
        add(previous.copy(parts = previous.parts + parts))
    } else {
        add(GeminiContent(role = role, parts = parts))
    }
}

// Response Models
data class GeminiResponseBody(
    @SerializedName("candidates") val candidates: List<GeminiCandidate>?,
    @SerializedName("usageMetadata") val usageMetadata: UsageMetadata?,
    @SerializedName("promptFeedback") val promptFeedback: GeminiPromptFeedback? = null,
    @SerializedName("error") val error: GeminiApiError? = null
)

data class GeminiCandidate(
    @SerializedName("content") val content: GeminiCandidateContent?,
    @SerializedName("finishReason") val finishReason: String? = null
)

/** Google's own word for answering with no text; a blank reply is never reported as a mystery. */
data class GeminiPromptFeedback(
    @SerializedName("blockReason") val blockReason: String? = null
)

data class GeminiCandidateContent(
    @SerializedName("parts") val parts: List<GeminiResponsePart>?,
    @SerializedName("role") val role: String?
)

data class GeminiResponsePart(
    @SerializedName("text") val text: String?
)

data class UsageMetadata(
    @SerializedName("promptTokenCount") val promptTokenCount: Int = 0,
    @SerializedName("candidatesTokenCount") val candidatesTokenCount: Int = 0,
    @SerializedName("totalTokenCount") val totalTokenCount: Int = 0
)

data class GeminiApiError(
    @SerializedName("code") val code: Int?,
    @SerializedName("message") val message: String?,
    @SerializedName("status") val status: String?
)

/** One entry of the documented `GET /v1beta/models` answer, as far as this app cares. */
data class GeminiModelInfo(
    @SerializedName("name") val name: String?,
    @SerializedName("supportedGenerationMethods") val supportedGenerationMethods: List<String>? = null
)

data class GeminiModelListResponse(
    @SerializedName("models") val models: List<GeminiModelInfo>? = null
)

/** The method a model must advertise to be usable from [GeminiClient.generateResponse]. */
const val GEMINI_GENERATE_CONTENT_METHOD = "generateContent"

/** `models/gemini-2.5-flash` is a resource name; the generateContent URL wants the bare id. */
fun modelIdOf(resourceName: String?): String? =
    resourceName?.substringAfterLast('/')?.trim()?.takeIf { it.isNotEmpty() }

/** Pure: discovery is parsed apart from the fetch so a captured body can be handed to a test. */
fun parseGeminiModelList(json: String, gson: Gson = Gson()): List<GeminiModelInfo> = try {
    gson.fromJson(json, GeminiModelListResponse::class.java)?.models.orEmpty()
} catch (_: Exception) {
    emptyList()
}

/**
 * The ids usable for [requiredMethod], still in Google's own order. A model whose capability list is
 * absent stays out of the result: an unverified capability is exactly how the old hardcoded
 * `FALLBACK_MODEL` turned a refused key into a "no text returned" message.
 */
fun List<GeminiModelInfo>.modelIds(requiredMethod: String? = GEMINI_GENERATE_CONTENT_METHOD): List<String> =
    mapNotNull { info ->
        val id = modelIdOf(info.name) ?: return@mapNotNull null
        val methods = info.supportedGenerationMethods
        if (requiredMethod != null &&
            methods.orEmpty().none { it.equals(requiredMethod, ignoreCase = true) }
        ) {
            return@mapNotNull null
        }
        id
    }

/**
 * A 404, or a 400/403 whose body names this model id, means the id is wrong for this key. Nothing
 * else may be dressed up as a model problem — above all not a geographic block, which would let a
 * sanction hide behind a model swap.
 */
fun isModelUnavailableResponse(code: Int, body: String, model: String): Boolean {
    if (isGeoSanctionResponse(body)) return false
    if (code == 404) return true
    if (code != 400 && code != 403) return false
    // Same structural rule as the probe: only a body the Gemini API layer wrote can name a model,
    // so an HTML edge page never gets a refusal laundered into "let's try another model id".
    if (!isGeminiApiJsonErrorBody(body)) return false
    val lower = body.lowercase()
    if (!lower.contains(model.lowercase()) && !lower.contains("publisher model")) return false
    return listOf(
        "was not found",
        "not found",
        "does not exist",
        "no such model",
        "is not available",
        "not available",
        "access denied",
        "permission_denied",
        "not supported for this",
    ).any { lower.contains(it) }
}

/** The generateContent URL. No `?key=`: see [GEMINI_API_KEY_HEADER]. */
fun geminiGenerateContentUrl(model: String): String = "$GEMINI_PROBE_ENDPOINT/$model:generateContent"

private val GEMINI_JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

class GeminiClient(
    private val networkManager: AppNetworkManager,
    private val gson: Gson = Gson()
) {
    companion object {
        /**
         * SPEC.md pins this as the documented default. There is deliberately no hardcoded second id:
         * when Google refuses this one the client discovers what the key really sees, instead of
         * inventing a model name and reporting the resulting silence as "no text returned".
         */
        const val DEFAULT_MODEL = "gemini-2.5-flash"

        // B-44 — 2.5-flash thinking here measured at 588..3929 tokens; a lower ceiling cuts the JSON body mid-string.
        const val RECEIPT_VISION_MAX_OUTPUT_TOKENS = 8_192

        // One builder serves chat and receipt photo alike, so without a second figure the B-44 ceiling
        // would silently quadruple what an ordinary text answer may cost. A chat turn's measured
        // completion is 188..226 tokens, so this leaves room without raising anyone's bill.
        const val TEXT_CHAT_MAX_OUTPUT_TOKENS = 1_024

        /** T-30 — the budget for a request that carries a receipt photo, in seconds. */
        const val VISION_READ_TIMEOUT_SECONDS = 120L
        const val VISION_WRITE_TIMEOUT_SECONDS = 120L

        val FINANCIAL_SYSTEM_INSTRUCTION = """
شما دستیار هوشمند و تحلیل‌گر ارشد مالی در اپلیکیشن تخصصی «ریال‌خوان» هستید.
وظیفه اصلی شما:
۱. تبدیل فوق‌العاده دقیق و بدون ابهام مبالغ بین «ریال» و «تومان» (هر ۱۰ ریال = ۱ تومان).
۲. شفاف‌سازی ابهامات بانکی برای کاربران، خصوصاً رفع خطای متداول جابجایی صفرها در مبالغ فیش‌های پایا، ساتنا، چک‌های صیادی و قراردادها.
۳. در صورت مواجهه با تصویر یا متن فیش و چک بانکی:
   - مبلغ اصلی را تفکیک کنید.
   - نام بانک، شماره پیگیری، تاریخ، شماره حساب یا شبا و طرفین تراکنش را استخراج و مرتب بیان کنید.
   - اگر ابهامی در تشخیص رقم وجود دارد (مانند خط‌خوردگی یا تفاوت بین رقم و حروف)، آن را با هشدار صریح به کاربر یادآوری کنید.
۴. لحن شما همواره فارسی، روان، مودبانه، مطمئن و از دید یک کارشناس خبره بانکی و مالی در ایران است.
""".trimIndent()
    }

    /** The ids this key can actually see, straight from the documented model-list endpoint. */
    suspend fun listAvailableModels(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        fetchModels(apiKey).models.modelIds(requiredMethod = null)
    }

    /** Of those ids, only the ones advertising `generateContent`. */
    suspend fun listModelsForGeneration(apiKey: String): List<String> = withContext(Dispatchers.IO) {
        fetchModels(apiKey).models.modelIds(GEMINI_GENERATE_CONTENT_METHOD)
    }

    suspend fun generateResponse(
        apiKey: String,
        prompt: String,
        imageBase64: String? = null,
        imageMimeType: String = "image/jpeg",
        model: String = DEFAULT_MODEL,
        history: List<GeminiHistoryTurn> = emptyList()
    ): GeminiResult = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiResult.Error("کلید API جِمینای تعریف نشده است. لطفاً در بخش تنظیمات کلید معتبر وارد کنید.")
        }

        val json = gson.toJson(buildFinancialRequest(prompt, imageBase64, imageMimeType, history))
        val tried = mutableListOf(model)
        val first = postGenerate(apiKey, model, json, carriesImage = imageBase64 != null)

        if (first.transport == null && isModelUnavailableResponse(first.code ?: 0, first.body, model)) {
            // Google itself says this id is unusable for this key. Ask the key which ids it has
            // rather than inventing one, and name every id touched in whatever gets reported.
            val discovery = fetchModels(apiKey)
            val replacement = discovery.models
                .modelIds(GEMINI_GENERATE_CONTENT_METHOD)
                .firstOrNull { it != model }
            if (replacement == null) {
                return@withContext GeminiResult.Error(modelProblemMessage(model, tried, discovery, first))
            }
            tried += replacement
            return@withContext interpret(
                postGenerate(apiKey, replacement, json, carriesImage = imageBase64 != null),
                tried,
                replacement,
            )
        }

        interpret(first, tried, model)
    }

    private fun buildFinancialRequest(
        prompt: String,
        imageBase64: String?,
        imageMimeType: String,
        history: List<GeminiHistoryTurn>
    ): GeminiRequestBody {
        // T-12 — this is where the statelessness lived: a hand-built single `user` content, whatever
        // the conversation already held. The remembered turns now ride in front of the new message,
        // and a receipt scan (which passes no history) still produces exactly one content as before.
        return GeminiRequestBody(
            contents = assembleConversationContents(history, prompt, imageBase64, imageMimeType),
            systemInstruction = GeminiSystemInstruction(
                parts = listOf(GeminiPart.TextPart(FINANCIAL_SYSTEM_INSTRUCTION))
            ),
            generationConfig = GenerationConfig(
                temperature = 0.3,
                // B-54 — one builder, two jobs: only a request that carries a receipt photo needs the
                // thinking-sized ceiling, and only that one is measured against it.
                maxOutputTokens = if (imageBase64 != null) {
                    RECEIPT_VISION_MAX_OUTPUT_TOKENS
                } else {
                    TEXT_CHAT_MAX_OUTPUT_TOKENS
                }
            )
        )
    }

    private suspend fun postGenerate(
        apiKey: String,
        model: String,
        json: String,
        carriesImage: Boolean = false,
    ): RawCall = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(geminiGenerateContentUrl(model))
            .post(json.toRequestBody(GEMINI_JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("User-Agent", "RialKhan-Android/1.0")
            .apply { if (apiKey.isNotBlank()) header(GEMINI_API_KEY_HEADER, apiKey) }
            .build()
        executeCall(request, carriesImage)
    }

    private suspend fun fetchModels(apiKey: String): ModelDiscovery = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(GEMINI_PROBE_ENDPOINT)
            .header("User-Agent", "RialKhan-Android/1.0")
            .apply { if (apiKey.isNotBlank()) header(GEMINI_API_KEY_HEADER, apiKey) }
            .build()
        val call = executeCall(request)
        val code = call.code
        ModelDiscovery(
            models = if (code != null && code in 200..299) parseGeminiModelList(call.body, gson) else emptyList(),
            httpCode = code,
            transport = call.transport,
        )
    }

    @Volatile
    private var inFlight: okhttp3.Call? = null

    /**
     * T-24 — every request goes through here, so this is the one place a socket can be handed back.
     * It used to be abandoned: leaving the assistant screen left `execute()` running to completion,
     * the tokens were spent and the answer had nowhere to go. The call is held so a dispose path can
     * cancel it, and cleared in a `finally` so a failure cannot leave a dead call registered.
     */
    private fun executeCall(request: Request, carriesImage: Boolean = false): RawCall = try {
        // T-30 — measured on the SM-A155F: a receipt photo was answered in ~40s, so the shared 30s
        // read timeout killed the gallery scan while the same model answered the camera shot. Only a
        // request carrying a picture gets the longer budget; a text chat must not hang for minutes.
        val base = networkManager.getClient()
        val client = if (carriesImage) {
            base.newBuilder()
                .readTimeout(VISION_READ_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(VISION_WRITE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                .build()
        } else {
            base
        }
        val call = client.newCall(request)
        inFlight = call
        try {
            call.execute().use { response ->
                RawCall(code = response.code, body = response.body?.string().orEmpty())
            }
        } finally {
            inFlight = null
        }
    } catch (e: Exception) {
        RawCall(code = null, body = "", transport = e)
    }

    /** Cancels the request this client is holding, if any. Safe to call when nothing is running. */
    fun cancelInFlight() {
        inFlight?.cancel()
        inFlight = null
    }

    /** Turns one raw call into the truth: the API's own words, never a generic sentence. */
    private fun interpret(call: RawCall, tried: List<String>, model: String): GeminiResult {
        val attempts = "مدل‌های آزموده‌شده: ${tried.joinToString(" → ")}"
        val transport = call.transport
        if (transport != null) {
            val detail = transport.localizedMessage ?: transport.message ?: "بدون جزئیات"
            return GeminiResult.Error(
                "${probeFailureLabelFa(classifyProbeFailure(transport))} ($detail) — $attempts"
            )
        }

        val code = call.code ?: 0
        val body = call.body
        val parsed = try {
            gson.fromJson(body, GeminiResponseBody::class.java)
        } catch (_: Exception) {
            null
        }
        // Whatever Google itself wrote; a generic sentence is only used when the body held none.
        val apiMessage = parsed?.error?.message ?: body.take(240)

        // A geographic block stays a block whatever the status line claimed, with the reason Google wrote.
        if (isGeoSanctionResponse(body)) {
            return GeminiResult.Error(
                errorMessage = "تحریم جغرافیایی گوگل (کد $code): $apiMessage " +
                    "دی‌ان‌اس شکن، الکترو یا ۴۰۳ را فعال کنید.",
                isSanctionBlocked = true
            )
        }

        // A 403 whose body is not the documented API JSON error: neither "the key was refused" nor a
        // sanction may be claimed, so the shared wording from the probe path is used verbatim.
        if (code == 403 && !isGeminiApiJsonErrorBody(body)) {
            return GeminiResult.Error(geminiRefusalOutsideApiLayerFa(code, attempts), httpCode = code)
        }

        if (code !in 200..299) {
            return GeminiResult.Error(
                "گوگل کد $code پس داد ($attempts): $apiMessage",
                httpCode = code,
            )
        }

        if (parsed == null) {
            return GeminiResult.Error("پاسخ ۲۰۰ گوگل JSON خوانا نبود ($attempts): ${body.take(200)}")
        }

        // A 200 can still carry an error object; the body wins over the status line.
        val error = parsed.error
        if (error != null) {
            return GeminiResult.Error("گوگل در پاسخ ۲۰۰ خطا داد ($attempts): ${error.message ?: error.status ?: "بدون جزئیات"}")
        }

        val candidates = parsed.candidates
        // B-44 — read before the text decides anything, because an answer cut at the token ceiling
        // still carries text; that is precisely the case the format complaint used to swallow.
        val finishReason = candidates?.firstOrNull()?.finishReason
        val text = candidates?.firstOrNull()?.content?.parts
            ?.mapNotNull { it.text }
            ?.joinToString(separator = "")
            ?.takeIf { it.isNotBlank() }

        if (text != null) {
            return GeminiResult.Success(
                text = text,
                usageTokens = parsed.usageMetadata?.totalTokenCount ?: 0,
                modelUsed = model,
                finishReason = finishReason
            )
        }

        // "no text returned" is only honest next to the reason the API gave for returning none.
        val blockReason = parsed.promptFeedback?.blockReason
        val reason = when {
            blockReason != null -> "سامانهٔ ایمنی گوگل ورودی را مسدود کرد (blockReason=$blockReason)"
            finishReason != null -> "مدل بدون هیچ متن پاسخ داد (finishReason=$finishReason)"
            candidates.isNullOrEmpty() -> "گوگل هیچ کاندیدایی پس نداد"
            else -> "هیچ بخشی از پاسخ گوگل متن نداشت"
        }
        return GeminiResult.Error("$reason ($attempts)")
    }

    private fun apiErrorOf(body: String): GeminiApiError? = try {
        gson.fromJson(body, GeminiResponseBody::class.java)?.error
    } catch (_: Exception) {
        null
    }

    /** Names the ids tried and says what discovery returned, so a refusal is never a mystery. */
    private fun modelProblemMessage(
        model: String,
        tried: List<String>,
        discovery: ModelDiscovery,
        call: RawCall
    ): String {
        val apiMessage = apiErrorOf(call.body)?.message ?: call.body.take(200)
        val transport = discovery.transport
        val discoveryCode = discovery.httpCode
        val usable = discovery.models.modelIds(GEMINI_GENERATE_CONTENT_METHOD)
        val discoveryWords = when {
            transport != null -> "فهرست مدل‌های این کلید هم گرفته نشد (${transport.localizedMessage ?: transport.message ?: "بدون جزئیات"})"
            discoveryCode == null -> "فهرست مدل‌ها درخواست نشد"
            discoveryCode !in 200..299 -> "اندپوینت فهرست مدل‌ها کد $discoveryCode پس داد"
            usable.isEmpty() -> "این کلید در فهرست رسمی هیچ مدلی با توانایی generateContent ندارد"
            else -> "در فهرست این کلید جایگزینِ قابل‌استفادهٔ دیگری نبود"
        }
        return "گوگل مدل «$model» را برای این کلید نپذیرفت (کد ${call.code}): $apiMessage — $discoveryWords. " +
            "مدل‌های آزموده‌شده: ${tried.joinToString(" → ")}"
    }

    /** code == null means no HTTP status ever arrived; the reason is in [transport]. */
    private data class RawCall(val code: Int?, val body: String, val transport: Throwable? = null)

    private data class ModelDiscovery(
        val models: List<GeminiModelInfo>,
        val httpCode: Int?,
        val transport: Throwable?
    )
}
