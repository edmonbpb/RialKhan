package com.rialkhan.app.data.network

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.LinkedHashMap

/**
 * The cloud voice: Google's text-to-speech model reads the amount aloud
 * (`docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`).
 *
 * Why this file exists next to [GeminiClient] instead of inside it, in the register's own words: the
 * chat/vision lane works and 892 tests guard it, and giving it an audio mode would mean opening four
 * shared surfaces at once — `GenerationConfig`, `GeminiResponsePart`, `visibleTextOf` and
 * `executeCall`. A second, small client cannot regress them, and `visibleTextOf`
 * (`mapNotNull { it.text }`) is exactly the shape that would drop an audio part without trace.
 *
 * The socket call is separated from everything that decides what an answer *means*
 * ([speechRequestJson], [speechAudioOf], [classifySpeechAnswer], [classifySpeechTransportFailure]) for
 * the same reason [ReceiptVisionScanner] separates its parsers from its camera
 * (`ReceiptVisionScanner.kt` (`parseModelJson`, `decideAmountUnit`, `localReadingFrom`, `classifyVisionFailure`)): the decision must be testable on a bare JVM, with no server and
 * no Android framework class in the parsed path. [SpeechTransport] is that seam.
 *
 * Nothing here authors a user-facing Persian sentence. Failure leaves this file as a named case of
 * [SpeechResult] plus, at most, Google's own words — the scan screen owns the wording (contract
 * design decision 3, register row B-53: no silent substitution, no silent no-op).
 */

// ---- the measured shape, as constants so a test never retypes it ----------------------------------

/**
 * The model id the contract measured HTTP 200 with this key. Deliberately not
 * [GeminiClient.DEFAULT_MODEL]: that id is a chat/vision model and answers `generateContent` with
 * text, and there is no fallback chain here — a name Google does not accept ends as
 * [SpeechResult.Rejected] quoting Google's own line, never as a silently different voice.
 */
const val SPEECH_MODEL_DEFAULT: String = "gemini-3.8-flash-tts"

/** The voice the contract measured. A voice name is an API identifier, so it stays Latin. */
const val SPEECH_VOICE_DEFAULT: String = "Kore"

/** The one modality this request asks for. The chat lane never sends it. */
const val SPEECH_MODALITY_AUDIO: String = "AUDIO"

/** What Google's own 200 carries for this model family: measured RIFF/WAVE, one channel, 24 kHz, 16 bit. */
const val SPEECH_WAV_MIME_TYPE: String = "audio/wav"

/** Contract §Agent A.3 — at most three spoken lines stay in memory. */
const val SPEECH_CACHE_MAX_ENTRIES: Int = 3

/**
 * How much of Google's body may travel into [SpeechResult.Rejected.detail]. The same ceiling
 * `GeminiClient.interpret` keeps for an error object it cannot read a message out of, so no screen
 * ever receives a whole HTML page as "the reason".
 */
const val SPEECH_DETAIL_MAX_CHARS: Int = 240

/**
 * What one cloud reading ended as. Six cases, and each one says something different to the person
 * holding the phone — that is the point of keeping them apart: a missing key, a sanction, a dead
 * route and "Google answered but sent no audio" need different actions, and the silent no-op on the
 * scan result (`SpeechHelper.kt` `speak`, register B-53) is the defect being closed.
 */
sealed class SpeechResult {

    /**
     * Playable audio. [wav] is the decoded payload, never the base64 text; [mimeType] is what Google
     * labelled it with. Cached by [GeminiSpeechClient] so a second press costs the user nothing.
     */
    data class Ready(val wav: ByteArray, val mimeType: String) : SpeechResult()

    /** No key on the device, so nothing was sent and the route says nothing about itself. */
    object NoKey : SpeechResult()

    /**
     * The route is blocked at the border, in one of the two ways this app can prove it: a body naming
     * the caller's location (measured wording lives in [isGeoSanctionResponse]), or the anti-sanction
     * resolver answering nothing — [AntiSanctionDns.DNS_FAILURE_HEADLINE_FA], referenced and never
     * copied, exactly as the vision lane treats it. Not the same claim as [Unreachable]: a silent
     * name server says nothing about the internet (docs/ISSUES.md B-45).
     */
    object Blocked : SpeechResult()

    /** A socket or TLS failure with no status behind it. No route to Google, as far as this call knows. */
    object Unreachable : SpeechResult()

    /**
     * Google answered with a status outside 200..299. [code] is that status, or null when no status
     * ever arrived; [detail] is Google's own message when it wrote a documented error object, and the
     * shared "this body did not come from the Gemini API layer" sentence when it did not.
     */
    data class Rejected(val code: Int?, val detail: String) : SpeechResult()

    /**
     * Google answered inside 200..299 and the answer held no audio we could turn into bytes: only a
     * text part, no candidate, an unreadable body, or a base64 payload that did not decode.
     */
    object NoAudio : SpeechResult()
}

// ---- pure: the request body -----------------------------------------------------------------------

/**
 * `internal` rather than private because the serialized shape — not these classes — is what the
 * register pins; keeping them out of the public surface means nobody outside this module mistakes one
 * of them for the chat lane's [GeminiRequestBody].
 */
internal data class SpeechRequestBody(
    @SerializedName("contents") val contents: List<SpeechContent>,
    @SerializedName("generationConfig") val generationConfig: SpeechGenerationConfig,
)

internal data class SpeechContent(
    @SerializedName("role") val role: String = GEMINI_ROLE_USER,
    @SerializedName("parts") val parts: List<SpeechTextPart>,
)

internal data class SpeechTextPart(@SerializedName("text") val text: String)

internal data class SpeechGenerationConfig(
    @SerializedName("responseModalities") val responseModalities: List<String>,
    @SerializedName("speechConfig") val speechConfig: SpeechVoiceHolder,
)

internal data class SpeechVoiceHolder(@SerializedName("voiceConfig") val voiceConfig: SpeechVoiceName)

internal data class SpeechVoiceName(@SerializedName("voice") val voice: String)

/**
 * Pure: the body of one speech request, field for field the request measured in
 * `docs/reports/raw/cloud-voice-reading-contract-2026-10-18.md`.
 *
 * Two names are load-bearing and both come from a measurement, not from the documentation:
 *  - `voice` is the accepted field. The older documented name `voiceConfig.preNamedVoice` is rejected
 *    outright — measured HTTP 400 `Unknown name "preNamedVoice" at
 *    'generation_config.speech_config.voice_config'` — so it appears nowhere in this file;
 *  - `responseModalities = ["AUDIO"]` is what makes the answer carry an `inlineData` part at all.
 *
 * No `temperature`, no `maxOutputTokens`, no `system_instruction`: the chat lane's
 * [GenerationConfig] defaults would add fields this endpoint has no use for, and the spoken text is
 * the words string ([com.rialkhan.app.data.model.ConversionResult.tomanWords]) — PRD §4.4 wants the
 * amount as words, and this voice never re-derives a number (contract design decision 2).
 */
fun speechRequestJson(
    text: String,
    voice: String = SPEECH_VOICE_DEFAULT,
    gson: Gson = Gson(),
): String = gson.toJson(
    SpeechRequestBody(
        contents = listOf(SpeechContent(parts = listOf(SpeechTextPart(text)))),
        generationConfig = SpeechGenerationConfig(
            responseModalities = listOf(SPEECH_MODALITY_AUDIO),
            speechConfig = SpeechVoiceHolder(SpeechVoiceName(voice)),
        ),
    )
)

/** Pure: contract §Agent A.3 — model, voice and text, in that order, so a voice change cannot reuse a stale clip. */
fun speechCacheKey(model: String, voice: String, text: String): String = "$model|$voice|$text"

// ---- pure: the decode seam ------------------------------------------------------------------------

/**
 * The base64 decoder the parser uses. [java.util.Base64] because it is the only one that exists on a
 * bare JVM: `android.util.Base64` in the unit-test jar is a stub that throws, so a default built on it
 * would make [speechAudioOf] untestable without a device or a Robolectric sandbox — the same trade
 * [com.rialkhan.app.auth.Rfc4648Base64] documents for the key path.
 *
 * The one limit the wiring owner must know before shipping: `java.util.Base64` is an API 26 class and
 * this module's `minSdk` is 24 (`app/build.gradle.kts` `minSdk`), so on an API 24/25 handset the caller
 * injects [androidBase64Decode] instead. On the measured device (SM-A155F) the default is fine.
 */
val DEFAULT_BASE64_DECODE: (String) -> ByteArray = { value -> java.util.Base64.getDecoder().decode(value) }

/** The device's own decoder, for the two API levels the default cannot serve. A JVM test must not call it. */
fun androidBase64Decode(value: String): ByteArray =
    android.util.Base64.decode(value, android.util.Base64.DEFAULT)

// ---- pure: reading the audio back -----------------------------------------------------------------

/** One `inlineData` part that carries something to decode. */
private data class InlineAudio(val mimeType: String?, val base64Data: String)

private fun JsonElement.asObjectOrNull(): JsonObject? = takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.childObject(key: String): JsonObject? = get(key)?.asObjectOrNull()

private fun JsonObject.childArray(key: String): JsonArray? = get(key)?.takeIf { it.isJsonArray }?.asJsonArray

private fun JsonObject.childString(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

/**
 * Pure: the audio part of Google's answer, or null when the answer carries none.
 *
 * Walks `candidates[0].content.parts[*].inlineData{mimeType,data}` — the path the measured 200 answers
 * on. A part with no `data`, a blank one, or one that does not decode is passed over rather than
 * claimed as audio, and a body that is not a JSON object at all yields null: [SpeechResult.NoAudio] is
 * the honest answer for "Google replied and there was nothing playable in it", which is a different
 * fact from "Google refused".
 */
fun speechAudioOf(
    json: String,
    gson: Gson = Gson(),
    base64Decode: (String) -> ByteArray = DEFAULT_BASE64_DECODE,
): SpeechResult.Ready? {
    val parts = try {
        // `elementAtOrNull`, because Gson's JsonArray is Iterable and not List — the compiler is what
        // found that, not a guess. An empty `candidates` array is "Google answered with nothing to say".
        json.jsonRootOrNull(gson)?.childArray("candidates")
            ?.elementAtOrNull(0)?.asObjectOrNull()?.childObject("content")?.childArray("parts")
    } catch (_: Exception) {
        null
    } ?: return null

    val payloads = parts.mapNotNull { part -> part.asInlineAudioOrNull() }
    // Prefer a part Google itself labelled as audio; an unlabelled payload is still the measured shape
    // for this model family, so it falls back to the mime type the measurement recorded.
    val chosen = payloads.firstOrNull { it.mimeType.orEmpty().startsWith("audio/") }
        ?: payloads.firstOrNull()
        ?: return null
    val bytes = try {
        base64Decode(chosen.base64Data)
    } catch (_: Exception) {
        null
    } ?: return null
    if (bytes.isEmpty()) return null

    return SpeechResult.Ready(
        wav = bytes,
        mimeType = chosen.mimeType?.takeIf { it.isNotBlank() } ?: SPEECH_WAV_MIME_TYPE,
    )
}

private fun String.jsonRootOrNull(gson: Gson): JsonObject? = try {
    // `?.` and not a bare call: Gson answers null for an empty body instead of throwing, and "Google
    // sent nothing" is read as no audio, never as a crash inside the parser.
    gson.fromJson(this, JsonElement::class.java)?.asObjectOrNull()
} catch (_: Exception) {
    null
}

/**
 * `inlineData` is camelCase in the v1beta JSON the measured 200 sends. The snake_case spelling is read
 * too because this app's own request model ([GeminiPart.InlineDataPart]) names it `inline_data`, and a
 * voice answer built the same way as the picture answer it rides beside must still parse.
 */
private fun JsonElement.asInlineAudioOrNull(): InlineAudio? {
    val part = asObjectOrNull() ?: return null
    val inline = part.childObject("inlineData") ?: part.childObject("inline_data") ?: return null
    val data = inline.childString("data")?.takeIf { it.isNotBlank() } ?: return null
    return InlineAudio(
        mimeType = inline.childString("mimeType") ?: inline.childString("mime_type"),
        base64Data = data,
    )
}

/**
 * Pure: Google's own words for a refusal, following the three-step rule `GeminiClient.interpret` keeps
 * (B-49): the documented `error.message`, else the head of the body when the body *is* a documented
 * error object, else the shared sentence for a body the Gemini API layer never wrote — an HTML edge
 * page or gateway junk contributes no sentence a Persian UI may quote.
 */
fun speechRefusalDetail(code: Int, body: String, model: String, gson: Gson = Gson()): String {
    val apiMessage = body.jsonRootOrNull(gson)?.childObject("error")?.childString("message")
        ?.takeIf { it.isNotBlank() }
    return when {
        apiMessage != null -> apiMessage
        isGeminiApiJsonErrorBody(body) -> body.take(SPEECH_DETAIL_MAX_CHARS)
        else -> geminiRefusalOutsideApiLayerFa(code, model)
    }
}

// ---- pure: what an answer, or a failure, means ----------------------------------------------------

/**
 * One answer as far as the parser cares. `bodyText` is the decoded body — the base64 audio rides inside
 * it as text, which is why the transport reads bytes and decodes them itself rather than trusting a
 * charset off the media type. [transportFailure] is set when no HTTP status ever arrived.
 */
class SpeechRawAnswer(
    val httpCode: Int?,
    val bodyText: String,
    val transportFailure: Throwable? = null,
)

/**
 * The socket seam. Implementations **return** a [SpeechRawAnswer.transportFailure] instead of throwing,
 * so the classification below is the only place a failure turns into a verdict — [GeminiSpeechClient]
 * deliberately does not wrap this call in a second catch.
 */
interface SpeechTransport {
    /** Posts the serialized [json] to [url] with the key in the [GEMINI_API_KEY_HEADER] header. */
    suspend fun post(url: String, apiKey: String, json: String): SpeechRawAnswer
}

/**
 * Pure, and in the order the register demands: sanction first whatever the status line claimed (a
 * geographic block stays a block, with Google's reason — the rule `GeminiClient.interpret:681` keeps),
 * then a refusal quoting Google's own message, then the audio, then the honest "no audio in it".
 */
fun classifySpeechAnswer(
    answer: SpeechRawAnswer,
    model: String = SPEECH_MODEL_DEFAULT,
    gson: Gson = Gson(),
    base64Decode: (String) -> ByteArray = DEFAULT_BASE64_DECODE,
): SpeechResult {
    answer.transportFailure?.let { return classifySpeechTransportFailure(it) }
    val code = answer.httpCode ?: return SpeechResult.Unreachable
    val body = answer.bodyText

    if (isGeoSanctionResponse(body)) return SpeechResult.Blocked

    if (code !in 200..299) return SpeechResult.Rejected(code, speechRefusalDetail(code, body, model, gson))

    return speechAudioOf(body, gson, base64Decode) ?: SpeechResult.NoAudio
}

/**
 * Pure: a failure with no status behind it, sorted by the classifier this app already trusts —
 * [classifyProbeFailure] walks the cause chain because OkHttp buries the real reason one or two levels
 * down, and its resolver needles are [AntiSanctionDns.DNS_FAILURE_HEADLINE_FA] plus the two device
 * phrases, never a keyword list invented here (B-45, B-62, B-73 all filed against exactly that).
 *
 * Resolver silence means "the border, not Google": [SpeechResult.Blocked]. Everything else it reports —
 * socket refused, TLS broke, timeout, an exception the app cannot name — means only that this call never
 * reached a status line: [SpeechResult.Unreachable]. An unlabelled exception is never read as a refusal
 * by Google, because Google never got the chance to refuse. A sanction found in a *body* is a different
 * reading and belongs to [classifySpeechAnswer], which is the only place a body exists to be read.
 */
fun classifySpeechTransportFailure(error: Throwable): SpeechResult =
    when (classifyProbeFailure(error)) {
        GeminiProbeVerdict.DnsResolutionFailed -> SpeechResult.Blocked
        else -> SpeechResult.Unreachable
    }

// ---- the cache body -------------------------------------------------------------------------------

/**
 * Pure: the in-memory body the client keeps its clips in. Access-ordered, and the constructor's own
 * `removeEldestEntry` is the whole eviction rule — [SPEECH_CACHE_MAX_ENTRIES] entries, oldest use
 * first out. Contract §Agent A.3: pressing the button twice must not spend the owner's quota twice.
 */
internal fun newSpeechCache(): LinkedHashMap<String, SpeechResult.Ready> =
    object : LinkedHashMap<String, SpeechResult.Ready>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SpeechResult.Ready>?): Boolean =
            size > SPEECH_CACHE_MAX_ENTRIES
    }

// ---- the transport that really opens a socket -----------------------------------------------------

private val SPEECH_JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/**
 * The route every other Gemini call in this app already takes: the shared client from
 * [AppNetworkManager.getClient], which installs the anti-sanction resolver for **every** host at
 * `AppNetworkManager.kt:464-491`. Building a bare `OkHttpClient` here would put this call outside the
 * route the owner's handset needs, silently and only in production.
 *
 * The key travels in [GEMINI_API_KEY_HEADER] and never as a `?key=` query parameter, for the reason
 * written at `GeminiClient.kt:22-24`: a query string is copied verbatim into proxy, V2Ray/Clash and
 * history logs. The URL itself comes from [geminiGenerateContentUrl], so there is one place that knows
 * the endpoint.
 */
class GeminiHttpSpeechTransport(
    private val networkManager: AppNetworkManager,
) : SpeechTransport {

    override suspend fun post(url: String, apiKey: String, json: String): SpeechRawAnswer =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .post(json.toRequestBody(SPEECH_JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("User-Agent", "RialKhan-Android/1.0")
                .header(GEMINI_API_KEY_HEADER, apiKey)
                .build()
            try {
                networkManager.getClient().newCall(request).execute().use { response ->
                    // bytes(), the way CloudBackupEngine reads a body it intends to hand on as content
                    // (`auth/CloudBackupEngine.kt` `fetch`). A TTS answer is a megabyte of base64 —
                    // measured 777,956 decoded bytes for one Persian sentence — so the read is taken in
                    // full and decoded here, rather than relying on whatever charset the media type claims.
                    val bytes = response.body?.bytes() ?: ByteArray(0)
                    SpeechRawAnswer(httpCode = response.code, bodyText = String(bytes, Charsets.UTF_8))
                }
            } catch (error: Exception) {
                SpeechRawAnswer(httpCode = null, bodyText = "", transportFailure = error)
            }
        }
}

// ---- the client -----------------------------------------------------------------------------------

/**
 * Asks [SPEECH_MODEL_DEFAULT] to say [text] aloud.
 *
 * Every guard that keeps the chat lane honest survives here: no key means no request, blank text means
 * no request, a failure keeps its own name, and a cached line is never asked for twice.
 */
class GeminiSpeechClient(
    networkManager: AppNetworkManager,
    private val transport: SpeechTransport = GeminiHttpSpeechTransport(networkManager),
    private val gson: Gson = Gson(),
    private val base64Decode: (String) -> ByteArray = DEFAULT_BASE64_DECODE,
) {

    private val cache: LinkedHashMap<String, SpeechResult.Ready> = newSpeechCache()

    /**
     * One reading of one line. [text] is expected to be the words string the card already renders
     * (`ConversionResult.tomanWords`, PRD §4.4) — this voice is a voice, not a second opinion about the
     * amount, and it is never handed digits on their own.
     *
     * The two local guards run before any socket: a device with no key gets [SpeechResult.NoKey] rather
     * than an anonymous 400 from Google, and nothing to say gets [SpeechResult.NoAudio] without
     * spending a request.
     */
    suspend fun synthesize(
        apiKey: String,
        text: String,
        model: String = SPEECH_MODEL_DEFAULT,
        voice: String = SPEECH_VOICE_DEFAULT,
    ): SpeechResult {
        if (apiKey.isBlank()) return SpeechResult.NoKey
        if (text.isBlank()) return SpeechResult.NoAudio

        val cacheKey = speechCacheKey(model, voice, text)
        cachedReady(cacheKey)?.let { return it }

        val answer = transport.post(
            url = geminiGenerateContentUrl(model),
            apiKey = apiKey,
            json = speechRequestJson(text, voice, gson),
        )
        val result = classifySpeechAnswer(answer, model, gson, base64Decode)
        if (result is SpeechResult.Ready) remember(cacheKey, result)
        return result
    }

    private fun cachedReady(cacheKey: String): SpeechResult.Ready? =
        synchronized(cache) { cache[cacheKey] }

    private fun remember(cacheKey: String, ready: SpeechResult.Ready) {
        synchronized(cache) { cache[cacheKey] = ready }
    }
}
