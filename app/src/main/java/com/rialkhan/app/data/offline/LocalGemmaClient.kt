package com.rialkhan.app.data.offline

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import com.rialkhan.app.auth.Rfc4648Base64
import com.rialkhan.app.data.network.GEMINI_ROLE_MODEL
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.domain.offline.GatewayAvailability
import com.rialkhan.app.domain.offline.VisionTextGateway
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.VisionUnavailableReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** سقف توکن خروجی مدل آفلاین برای هر پاسخ. */
const val MAX_OUTPUT_TOKENS = 2048

/** دمای نمونه‌گیری پاسخ‌های چت آفلاین. */
const val CHAT_TEMPERATURE = 0.3

/** برچسب مدلی که در [GeminiResult.Success.modelUsed] برمی‌گردد. */
const val GEMMA_OFFLINE_MODEL_USED = "gemma-offline"

private const val GEMMA_TOP_K = 40
private const val GEMMA_TOP_P = 0.95
private const val GEMMA_SEED = 0
private const val DEFAULT_GEMMA_SYSTEM_INSTRUCTION =
    "You are a careful, honest assistant. Follow the user's instructions exactly."

private const val MISSING_MODEL_FA =
    "فایل مدل آفلاین Gemma پیدا نشد؛ از تنظیمات هوش مصنوعی یک مدل دانلود و فعال کنید."
private const val INVALID_IMAGE_FA =
    "تصویر رسید برای مدل آفلاین آماده نشد؛ داده‌های تصویر خوانا نبود."
private const val RUNTIME_ERROR_FA = "اجرای مدل آفلاین Gemma روی این دستگاه ممکن نشد."
private const val GENERATION_ERROR_FA = "مدل آفلاین Gemma نتوانست به این درخواست پاسخ دهد."

/**
 * رمزگشای پیش‌فرض تصویر Base64. کدک خالص [Rfc4648Base64] است و به `java.util.Base64` (که از API 26
 * می‌آید) یا `android.util.Base64` (که در آزمون JVM یک پوشش پرتاب‌کننده است) وابسته نیست؛ بنابراین
 * هم روی JVM خالی کار می‌کند و هم روی همهٔ APIهای پشتیبانی‌شده با `minSdk` ۲۴. ورودی نامعتبر خطا
 * می‌دهد تا [LocalGemmaClient] آن را به `INVALID_IMAGE_FA` نگاشت کند.
 */
val DEFAULT_GEMMA_BASE64_DECODE: (String) -> ByteArray = { value ->
    Rfc4648Base64.decode(value) ?: throw IllegalArgumentException("invalid base64")
}

/** یک نشست باز مدل محلی؛ پیاده‌سازی واقعی روی LiteRT-LM و نسخهٔ آزمون جعلی است. */
interface LocalGemmaSession : AutoCloseable {
    suspend fun generate(
        prompt: String,
        imageJpegBytes: ByteArray?,
        history: List<GeminiHistoryTurn>,
    ): String
}

/** باز کردن موتور محلی برای یک مسیر مدل؛ در آزمون‌های JVM با کارخانهٔ جعلی جایگزین می‌شود. */
fun interface LocalGemmaEngineFactory {
    fun open(modelPath: String, cacheDir: String, useGpu: Boolean): LocalGemmaSession
}

/** کارخانهٔ واقعی LiteRT-LM برای اجرای مدل Gemma روی دستگاه. */
class LiteRtGemmaEngineFactory(
    private val systemInstruction: String = DEFAULT_GEMMA_SYSTEM_INSTRUCTION,
    private val maxOutputToken: Int = MAX_OUTPUT_TOKENS,
    private val temperature: Double = CHAT_TEMPERATURE,
) : LocalGemmaEngineFactory {

    override fun open(modelPath: String, cacheDir: String, useGpu: Boolean): LocalGemmaSession {
        File(cacheDir).mkdirs()
        val backend = if (useGpu) Backend.GPU() else Backend.CPU()
        val config = EngineConfig(
            modelPath = modelPath,
            backend = backend,
            visionBackend = backend,
            cacheDir = cacheDir,
        )
        val engine = Engine(config)
        try {
            engine.initialize()
        } catch (failure: Throwable) {
            try {
                engine.close()
            } catch (_: Throwable) {
                // بستن موتورِ نیمه‌ساخته نباید خطای راه‌اندازی را بپوشاند.
            }
            throw failure
        }
        return LiteRtGemmaSession(
            engine = engine,
            systemInstruction = systemInstruction,
            maxOutputToken = maxOutputToken,
            temperature = temperature,
        )
    }
}

private class LiteRtGemmaSession(
    private val engine: Engine,
    private val systemInstruction: String,
    private val maxOutputToken: Int,
    private val temperature: Double,
) : LocalGemmaSession {

    private var closed = false

    override suspend fun generate(
        prompt: String,
        imageJpegBytes: ByteArray?,
        history: List<GeminiHistoryTurn>,
    ): String {
        val initialMessages = history.map { turn ->
            if (turn.role == GEMINI_ROLE_MODEL) {
                Message.model(turn.text)
            } else {
                Message.user(turn.text)
            }
        }
        val config = ConversationConfig(
            systemInstruction = Contents.of(systemInstruction),
            initialMessages = initialMessages,
            samplerConfig = SamplerConfig(
                topK = GEMMA_TOP_K,
                topP = GEMMA_TOP_P,
                temperature = temperature,
                seed = GEMMA_SEED,
            ),
            maxOutputToken = maxOutputToken,
        )
        val conversation = engine.createConversation(config)
        try {
            val input = if (imageJpegBytes != null) {
                Contents.of(Content.Text(prompt), Content.ImageBytes(imageJpegBytes))
            } else {
                Contents.of(Content.Text(prompt))
            }
            val message = conversation.sendMessage(input)
            return message.contents.contents
                .filterIsInstance<Content.Text>()
                .joinToString("") { it.text }
        } finally {
            try {
                conversation.close()
            } catch (_: Throwable) {
                // بستن گفت‌وگو نباید پاسخ یا خطای اصلی را بپوشاند.
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        engine.close()
    }
}

/**
 * درگاه محلی مدل Gemma: موتور LiteRT را تنبل و فقط یک‌بار باز می‌کند، ابتدا GPU و در صورت شکست
 * CPU را امتحان می‌کند و همهٔ فراخوانی‌ها را با `Mutex` سریال نگه می‌دارد.
 */
class LocalGemmaClient(
    private val modelFileProvider: () -> File?,
    private val cacheDirProvider: () -> File,
    private val engineFactory: LocalGemmaEngineFactory = LiteRtGemmaEngineFactory(),
    private val base64Decode: (String) -> ByteArray = DEFAULT_GEMMA_BASE64_DECODE,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : VisionTextGateway, AutoCloseable {

    override val engine: ReadingEngine = ReadingEngine.OfflineGemma

    private val mutex = Mutex()
    private var session: LocalGemmaSession? = null
    private var openPath: String? = null

    override fun preflightUnavailable(): GatewayAvailability? {
        val file = modelFileProvider()
        if (file == null || !file.isFile || file.length() <= 0L) {
            return GatewayAvailability(
                reason = VisionUnavailableReason.OfflineModelMissing,
                detailFa = MISSING_MODEL_FA,
            )
        }
        return null
    }

    override suspend fun generateResponse(
        apiKey: String,
        prompt: String,
        imageBase64: String?,
        imageMimeType: String,
        model: String,
        history: List<GeminiHistoryTurn>,
    ): GeminiResult = withContext(ioDispatcher) {
        val file = modelFileProvider()
        if (file == null || !file.isFile || file.length() <= 0L) {
            return@withContext GeminiResult.Error(MISSING_MODEL_FA)
        }
        val imageBytes: ByteArray? = if (imageBase64 == null) {
            null
        } else {
            try {
                base64Decode(imageBase64)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                return@withContext GeminiResult.Error(INVALID_IMAGE_FA)
            }
        }
        mutex.withLock {
            val (activeSession, initFailure) = ensureSessionLocked(file)
            if (activeSession == null) {
                val detail = initFailure?.message?.trim().orEmpty()
                val message = if (detail.isEmpty()) RUNTIME_ERROR_FA else "$RUNTIME_ERROR_FA ($detail)"
                return@withLock GeminiResult.Error(message, isSanctionBlocked = false, httpCode = null)
            }
            try {
                val text = activeSession.generate(prompt, imageBytes, history)
                GeminiResult.Success(
                    text = text,
                    usageTokens = 0,
                    modelUsed = GEMMA_OFFLINE_MODEL_USED,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                closeSessionLocked()
                val detail = failure.message?.trim().orEmpty()
                val message = if (detail.isEmpty()) GENERATION_ERROR_FA else "$GENERATION_ERROR_FA ($detail)"
                GeminiResult.Error(message, isSanctionBlocked = false, httpCode = null)
            }
        }
    }

    override fun close() {
        runBlocking {
            mutex.withLock { closeSessionLocked() }
        }
    }

    private fun ensureSessionLocked(file: File): Pair<LocalGemmaSession?, Throwable?> {
        val path = file.absolutePath
        val existing = session
        if (existing != null && openPath == path) return existing to null
        if (existing != null) closeSessionLocked()

        val cacheDir = cacheDirProvider().absolutePath
        try {
            val opened = engineFactory.open(path, cacheDir, true)
            session = opened
            openPath = path
            return opened to null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // شکست GPU عادی است؛ همین مدل روی CPU دوباره امتحان می‌شود.
        }

        return try {
            val opened = engineFactory.open(path, cacheDir, false)
            session = opened
            openPath = path
            opened to null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            closeSessionLocked()
            null to failure
        }
    }

    private fun closeSessionLocked() {
        val old = session
        session = null
        openPath = null
        if (old != null) {
            try {
                old.close()
            } catch (_: Throwable) {
                // بستن نشست قدیمی نباید مانع باز کردن نشست جدید یا پایان کار شود.
            }
        }
    }
}
