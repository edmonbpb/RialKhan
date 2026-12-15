package com.rialkhan.app.data.offline

import com.rialkhan.app.data.network.GEMINI_ROLE_MODEL
import com.rialkhan.app.data.network.GEMINI_ROLE_USER
import com.rialkhan.app.data.network.GeminiHistoryTurn
import com.rialkhan.app.data.network.GeminiResult
import com.rialkhan.app.domain.vision.ReadingEngine
import com.rialkhan.app.domain.vision.VisionUnavailableReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class LocalGemmaClientTest {

    private lateinit var tempDir: File
    private lateinit var cacheDir: File
    private lateinit var modelFile: File

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "gemma-client-test-${UUID.randomUUID()}")
        tempDir.mkdirs()
        cacheDir = File(tempDir, "cache")
        modelFile = File(tempDir, "model.litertlm").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun client(
        factory: FakeEngineFactory,
        fileProvider: () -> File? = { modelFile },
        decode: (String) -> ByteArray = DEFAULT_GEMMA_BASE64_DECODE,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined,
    ): LocalGemmaClient = LocalGemmaClient(
        modelFileProvider = fileProvider,
        cacheDirProvider = { cacheDir },
        engineFactory = factory,
        base64Decode = decode,
        ioDispatcher = dispatcher,
    )

    @Test
    fun gpuSuccess_opensOnceWithGpuAndReportsOfflineEngine() {
        val factory = FakeEngineFactory()
        val client = client(factory)
        assertEquals(ReadingEngine.OfflineGemma, client.engine)

        val result = runBlocking {
            client.generateResponse(apiKey = "", prompt = "مبلغ رسید چند است؟")
        }

        assertTrue(result is GeminiResult.Success)
        val success = result as GeminiResult.Success
        assertEquals("پاسخ:مبلغ رسید چند است؟", success.text)
        assertEquals(GEMMA_OFFLINE_MODEL_USED, success.modelUsed)
        assertEquals(0, success.usageTokens)
        assertEquals(1, factory.calls.size)
        assertTrue(factory.calls.single().useGpu)
        assertEquals(modelFile.absolutePath, factory.calls.single().path)
        assertEquals(cacheDir.absolutePath, factory.calls.single().cacheDir)
        assertEquals(1, factory.sessions.single().generateCount)
        assertFalse(factory.sessions.single().closed)
    }

    @Test
    fun gpuFailure_fallsBackToCpuInOrder() {
        val factory = FakeEngineFactory(failGpu = true)
        val client = client(factory)

        val result = runBlocking {
            client.generateResponse(apiKey = "", prompt = "سلام")
        }

        assertTrue(result is GeminiResult.Success)
        assertEquals(listOf(true, false), factory.calls.map { it.useGpu })
        assertEquals(1, factory.sessions.size)
        assertEquals(1, factory.sessions.single().generateCount)
    }

    @Test
    fun bothBackendsFail_returnsErrorAndRetriesNextCall() {
        val factory = FakeEngineFactory(failGpu = true, failCpu = true)
        val client = client(factory)

        val first = runBlocking {
            client.generateResponse(apiKey = "", prompt = "سلام")
        }

        assertTrue(first is GeminiResult.Error)
        val error = first as GeminiResult.Error
        assertTrue(error.errorMessage.isNotBlank())
        assertTrue(error.errorMessage.contains("CPU unavailable"))
        assertFalse(error.isSanctionBlocked)
        assertNull(error.httpCode)
        assertEquals(listOf(true, false), factory.calls.map { it.useGpu })
        assertTrue(factory.sessions.isEmpty())

        factory.failGpu.set(false)
        factory.failCpu.set(false)
        val second = runBlocking {
            client.generateResponse(apiKey = "", prompt = "دوباره")
        }

        assertTrue(second is GeminiResult.Success)
        assertEquals(listOf(true, false, true), factory.calls.map { it.useGpu })
        assertEquals(1, factory.sessions.size)
    }

    @Test
    fun modelSwitch_closesOldSessionAndOpensNew() {
        val secondModel = File(tempDir, "second.litertlm").apply { writeBytes(byteArrayOf(9, 8)) }
        val factory = FakeEngineFactory()
        var current: File = modelFile
        val client = client(factory, fileProvider = { current })

        runBlocking { client.generateResponse(apiKey = "", prompt = "اول") }
        assertEquals(1, factory.sessions.size)
        assertFalse(factory.sessions[0].closed)

        current = secondModel
        val result = runBlocking { client.generateResponse(apiKey = "", prompt = "دوم") }

        assertTrue(result is GeminiResult.Success)
        assertTrue(factory.sessions[0].closed)
        assertEquals(2, factory.sessions.size)
        assertFalse(factory.sessions[1].closed)
        assertEquals(
            listOf(modelFile.absolutePath, secondModel.absolutePath),
            factory.calls.map { it.path },
        )
        assertEquals(1, factory.sessions[0].generateCount)
        assertEquals(1, factory.sessions[1].generateCount)
    }

    @Test
    fun samePath_reusesOpenSession() {
        val factory = FakeEngineFactory()
        val client = client(factory)

        runBlocking {
            client.generateResponse(apiKey = "", prompt = "یک")
            client.generateResponse(apiKey = "", prompt = "دو")
        }

        assertEquals(1, factory.calls.size)
        assertEquals(1, factory.sessions.size)
        assertEquals(2, factory.sessions.single().generateCount)
        assertFalse(factory.sessions.single().closed)
    }

    @Test
    fun missingOrEmptyModel_preflightReportsMissingAndGenerateNeverOpensFactory() {
        val factory = FakeEngineFactory()
        var current: File? = null
        val client = client(factory, fileProvider = { current })

        val nullPreflight = client.preflightUnavailable()
        assertNotNull(nullPreflight)
        assertEquals(VisionUnavailableReason.OfflineModelMissing, nullPreflight!!.reason)
        assertTrue(nullPreflight.detailFa.isNotBlank())
        val nullResult = runBlocking { client.generateResponse(apiKey = "", prompt = "سلام") }
        assertTrue(nullResult is GeminiResult.Error)
        assertTrue((nullResult as GeminiResult.Error).errorMessage.isNotBlank())

        current = File(tempDir, "does-not-exist.litertlm")
        val missingPreflight = client.preflightUnavailable()
        assertNotNull(missingPreflight)
        assertEquals(VisionUnavailableReason.OfflineModelMissing, missingPreflight!!.reason)
        assertTrue(runBlocking { client.generateResponse(apiKey = "", prompt = "سلام") } is GeminiResult.Error)

        current = File(tempDir, "empty.litertlm").apply { writeBytes(ByteArray(0)) }
        val emptyPreflight = client.preflightUnavailable()
        assertNotNull(emptyPreflight)
        assertEquals(VisionUnavailableReason.OfflineModelMissing, emptyPreflight!!.reason)
        assertTrue(runBlocking { client.generateResponse(apiKey = "", prompt = "سلام") } is GeminiResult.Error)

        assertTrue(factory.calls.isEmpty())
    }

    @Test
    fun readyModel_preflightReturnsNull() {
        val factory = FakeEngineFactory()
        val client = client(factory)

        assertNull(client.preflightUnavailable())
        assertTrue(factory.calls.isEmpty())
    }

    @Test
    fun imageBase64_decodedBytesPassedToSessionAndNullStaysNull() {
        val factory = FakeEngineFactory()
        val client = client(factory)
        val imageBytes = byteArrayOf(10, 20, 30, 40, -1)
        val encoded = Base64.getEncoder().encodeToString(imageBytes)

        val withImage = runBlocking {
            client.generateResponse(
                apiKey = "",
                prompt = "تصویر",
                imageBase64 = encoded,
                imageMimeType = "image/jpeg",
            )
        }
        assertTrue(withImage is GeminiResult.Success)
        assertArrayEquals(imageBytes, factory.sessions.single().lastImage)

        val withoutImage = runBlocking {
            client.generateResponse(apiKey = "", prompt = "متن")
        }
        assertTrue(withoutImage is GeminiResult.Success)
        assertNull(factory.sessions.single().lastImage)
    }

    @Test
    fun invalidBase64_returnsErrorWithoutOpeningFactory() {
        val factory = FakeEngineFactory()
        val client = client(factory)

        val result = runBlocking {
            client.generateResponse(
                apiKey = "",
                prompt = "تصویر خراب",
                imageBase64 = "%%%not-base64%%%",
            )
        }

        assertTrue(result is GeminiResult.Error)
        assertTrue((result as GeminiResult.Error).errorMessage.isNotBlank())
        assertTrue(factory.calls.isEmpty())
        assertTrue(factory.sessions.isEmpty())
    }

    @Test
    fun close_closesSessionAndNextCallReopens() {
        val factory = FakeEngineFactory()
        val client = client(factory)

        runBlocking { client.generateResponse(apiKey = "", prompt = "یک") }
        client.close()
        assertTrue(factory.sessions[0].closed)

        val result = runBlocking { client.generateResponse(apiKey = "", prompt = "دو") }

        assertTrue(result is GeminiResult.Success)
        assertEquals(2, factory.calls.size)
        assertEquals(2, factory.sessions.size)
        assertFalse(factory.sessions[1].closed)
        assertEquals(1, factory.sessions[1].generateCount)
    }

    @Test
    fun closeWithoutOpenSession_isSafeAndIdempotent() {
        val factory = FakeEngineFactory()
        val client = client(factory)

        client.close()
        client.close()
        assertTrue(factory.calls.isEmpty())

        val result = runBlocking { client.generateResponse(apiKey = "", prompt = "سلام") }
        assertTrue(result is GeminiResult.Success)
        assertEquals(1, factory.calls.size)
    }

    @Test
    fun concurrentCalls_openOneSessionAndSerializeGeneration() {
        val factory = FakeEngineFactory()
        val active = AtomicInteger(0)
        val maxActive = AtomicInteger(0)
        factory.generate = { prompt, _, _ ->
            val now = active.incrementAndGet()
            maxActive.updateAndGet { maxOf(it, now) }
            try {
                Thread.sleep(30)
            } finally {
                active.decrementAndGet()
            }
            "همگام:$prompt"
        }
        val client = client(factory, dispatcher = Dispatchers.Default)

        val results = runBlocking {
            val first = async(Dispatchers.Default) {
                client.generateResponse(apiKey = "", prompt = "یک")
            }
            val second = async(Dispatchers.Default) {
                client.generateResponse(apiKey = "", prompt = "دو")
            }
            listOf(first.await(), second.await())
        }

        assertTrue(results.all { it is GeminiResult.Success })
        assertEquals(1, maxActive.get())
        assertEquals(1, factory.calls.size)
        assertEquals(1, factory.sessions.size)
        assertEquals(2, factory.sessions.single().generateCount)
        val texts = results.map { (it as GeminiResult.Success).text }.toSet()
        assertEquals(setOf("همگام:یک", "همگام:دو"), texts)
    }

    @Test
    fun historyAndPrompt_passedThroughToSession() {
        val factory = FakeEngineFactory()
        val client = client(factory)
        val history = listOf(
            GeminiHistoryTurn(GEMINI_ROLE_USER, "سلام"),
            GeminiHistoryTurn(GEMINI_ROLE_MODEL, "پاسخ قبلی"),
        )

        val result = runBlocking {
            client.generateResponse(
                apiKey = "ignored-key",
                prompt = "سوال تازه",
                history = history,
            )
        }

        assertTrue(result is GeminiResult.Success)
        val session = factory.sessions.single()
        assertEquals("سوال تازه", session.lastPrompt)
        assertEquals(history, session.lastHistory)
        assertNull(session.lastImage)
    }

    @Test
    fun generationFailure_closesSessionAndReturnsError() {
        val factory = FakeEngineFactory()
        val shouldFail = AtomicBoolean(true)
        factory.generate = { prompt, _, _ ->
            if (shouldFail.getAndSet(false)) throw IllegalStateException("generation broke")
            "درست:$prompt"
        }
        val client = client(factory)

        val first = runBlocking { client.generateResponse(apiKey = "", prompt = "یک") }

        assertTrue(first is GeminiResult.Error)
        assertTrue((first as GeminiResult.Error).errorMessage.isNotBlank())
        assertTrue(factory.sessions[0].closed)

        val second = runBlocking { client.generateResponse(apiKey = "", prompt = "دو") }

        assertTrue(second is GeminiResult.Success)
        assertEquals(2, factory.calls.size)
        assertEquals(2, factory.sessions.size)
        assertFalse(factory.sessions[1].closed)
    }

    @Test
    fun defaultBase64Decode_decodesValidBase64() {
        val bytes = byteArrayOf(0, 1, 2, 127, -128, -1)
        val encoded = Base64.getEncoder().encodeToString(bytes)

        assertArrayEquals(bytes, DEFAULT_GEMMA_BASE64_DECODE(encoded))
    }
}

private class FakeEngineFactory(
    failGpu: Boolean = false,
    failCpu: Boolean = false,
) : LocalGemmaEngineFactory {

    data class OpenCall(val path: String, val cacheDir: String, val useGpu: Boolean)

    val failGpu = AtomicBoolean(failGpu)
    val failCpu = AtomicBoolean(failCpu)

    @Volatile
    var generate: (suspend (String, ByteArray?, List<GeminiHistoryTurn>) -> String)? = null

    private val lock = Any()
    private val recordedCalls = mutableListOf<OpenCall>()
    private val recordedSessions = mutableListOf<FakeSession>()

    val calls: List<OpenCall>
        get() = synchronized(lock) { recordedCalls.toList() }

    val sessions: List<FakeSession>
        get() = synchronized(lock) { recordedSessions.toList() }

    override fun open(modelPath: String, cacheDir: String, useGpu: Boolean): LocalGemmaSession {
        synchronized(lock) { recordedCalls += OpenCall(modelPath, cacheDir, useGpu) }
        if (useGpu && failGpu.get()) throw IllegalStateException("GPU unavailable")
        if (!useGpu && failCpu.get()) throw IllegalStateException("CPU unavailable")
        return synchronized(lock) {
            val session = FakeSession(recordedSessions.size + 1) { prompt, image, history ->
                val handler = generate
                if (handler != null) handler(prompt, image, history) else "پاسخ:$prompt"
            }
            recordedSessions += session
            session
        }
    }
}

private class FakeSession(
    val index: Int,
    private val respond: suspend (String, ByteArray?, List<GeminiHistoryTurn>) -> String,
) : LocalGemmaSession {

    @Volatile
    var closed = false

    @Volatile
    var generateCount = 0

    @Volatile
    var lastPrompt: String? = null

    @Volatile
    var lastImage: ByteArray? = null

    @Volatile
    var lastHistory: List<GeminiHistoryTurn> = emptyList()

    override suspend fun generate(
        prompt: String,
        imageJpegBytes: ByteArray?,
        history: List<GeminiHistoryTurn>,
    ): String {
        generateCount += 1
        lastPrompt = prompt
        lastImage = imageJpegBytes
        lastHistory = history
        return respond(prompt, imageJpegBytes, history)
    }

    override fun close() {
        closed = true
    }
}
