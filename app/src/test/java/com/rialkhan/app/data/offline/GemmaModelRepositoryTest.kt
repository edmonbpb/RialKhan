package com.rialkhan.app.data.offline

import com.rialkhan.app.domain.offline.GemmaModelCatalog
import com.rialkhan.app.domain.offline.GemmaModelSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

class GemmaModelRepositoryTest {

    private lateinit var tempDir: File
    private lateinit var modelsDir: File
    private lateinit var storage: GemmaModelStorage

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "gemma-test-${UUID.randomUUID()}")
        modelsDir = File(tempDir, "models")
        modelsDir.mkdirs()
        storage = GemmaModelStorage(modelsDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun freshDownload_writesVerifiedFileAndReportsFinalProgress() {
        runBlocking {
            val bytes = sampleBytes(3_000)
            val spec = testSpec("fresh", bytes)
            val source = RecordingSource { _, _ -> response(bytes, append = false) }
            val engine = ModelDownloadEngine(storage, source)
            val progress = mutableListOf<Triple<Long, Long, Int>>()

            val file = engine.download(spec) { b, t, p -> progress += Triple(b, t, p) }

            assertTrue(file.isFile)
            assertEquals(storage.finalFile(spec.id), file)
            assertArrayEquals(bytes, file.readBytes())
            assertFalse(storage.partFile(spec.id).exists())
            assertEquals(1, source.calls.size)
            assertEquals(0L, source.calls.single().second)
            assertEquals(Triple(bytes.size.toLong(), bytes.size.toLong(), 100), progress.last())
        }
    }

    @Test
    fun resumeDownload_requestsRemainderAndCompletesFile() {
        runBlocking {
            val bytes = sampleBytes(2_000)
            val alreadyOnDisk = 700
            val spec = testSpec("resume", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, alreadyOnDisk))
            val source = RecordingSource { _, _ ->
                response(
                    bytes.copyOfRange(alreadyOnDisk, bytes.size),
                    append = true,
                    totalBytes = bytes.size.toLong(),
                )
            }
            val engine = ModelDownloadEngine(storage, source)

            val file = engine.download(spec) { _, _, _ -> }

            assertEquals(alreadyOnDisk.toLong(), source.calls.single().second)
            assertArrayEquals(bytes, file.readBytes())
            assertFalse(storage.partFile(spec.id).exists())
            assertTrue(storage.hasInstalled(spec.id))
        }
    }

    @Test
    fun serverIgnoringRange_truncatesPartAndRewritesFromStart() {
        runBlocking {
            val bytes = sampleBytes(1_500)
            val existingPart = 500
            val spec = testSpec("ignored-range", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, existingPart))
            val source = RecordingSource { _, _ -> response(bytes, append = false) }
            val engine = ModelDownloadEngine(storage, source)

            val file = engine.download(spec) { _, _, _ -> }

            assertEquals(existingPart.toLong(), source.calls.single().second)
            assertArrayEquals(bytes, file.readBytes())
            assertFalse(storage.partFile(spec.id).exists())
        }
    }

    @Test
    fun sha256Mismatch_discardsPartAndThrows() {
        runBlocking {
            val bytes = sampleBytes(800)
            val spec = testSpec("bad-sha", bytes).copy(sha256 = "0".repeat(64))
            val source = RecordingSource { _, _ -> response(bytes, append = false) }
            val engine = ModelDownloadEngine(storage, source)

            val error = runCatching { engine.download(spec) { _, _, _ -> } }.exceptionOrNull()

            assertTrue(error is ModelDownloadException)
            assertFalse(storage.partFile(spec.id).exists())
            assertFalse(storage.finalFile(spec.id).exists())
        }
    }

    @Test
    fun cancellationMidDownload_keepsWrittenBytesAndPropagates() {
        runBlocking {
            val bytes = sampleBytes(1_000)
            val keep = 300
            val spec = testSpec("cancel", bytes)
            val stream = object : InputStream() {
                private var pos = 0
                override fun read(): Int = throw UnsupportedOperationException("not used")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos >= keep) throw CancellationException("canceled in test")
                    val count = minOf(len, keep - pos)
                    bytes.copyInto(b, off, pos, pos + count)
                    pos += count
                    return count
                }
            }
            val source = RecordingSource { _, _ ->
                DownloadResponse(false, bytes.size.toLong(), stream, Closeable { })
            }
            val engine = ModelDownloadEngine(storage, source)

            val error = runCatching { engine.download(spec) { _, _, _ -> } }.exceptionOrNull()

            assertTrue(error is CancellationException)
            assertEquals(keep.toLong(), storage.partFile(spec.id).length())
            assertFalse(storage.finalFile(spec.id).exists())
        }
    }

    @Test
    fun progressIsThrottledMonotonicAndEndsAtHundredPercent() {
        runBlocking {
            val totalSize = 1_000
            val chunk = 10
            val bytes = sampleBytes(totalSize)
            val spec = testSpec("progress", bytes)
            val chunked = object : InputStream() {
                private var pos = 0
                override fun read(): Int = throw UnsupportedOperationException("not used")
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos >= bytes.size) return -1
                    val count = minOf(len, chunk, bytes.size - pos)
                    bytes.copyInto(b, off, pos, pos + count)
                    pos += count
                    return count
                }
            }
            val source = RecordingSource { _, _ ->
                DownloadResponse(false, bytes.size.toLong(), chunked, Closeable { })
            }
            val engine = ModelDownloadEngine(
                storage = storage,
                source = source,
                progressStepBytes = 100L,
            )
            val progress = mutableListOf<Triple<Long, Long, Int>>()

            engine.download(spec) { b, t, p -> progress += Triple(b, t, p) }

            assertTrue(progress.size < totalSize / chunk)
            assertTrue(progress.size >= 2)
            val reportedBytes = progress.map { it.first }
            assertEquals(reportedBytes.sorted(), reportedBytes)
            assertTrue(progress.all { it.second == totalSize.toLong() })
            assertEquals(Triple(totalSize.toLong(), totalSize.toLong(), 100), progress.last())
        }
    }

    @Test
    fun refusalPolicy_refusesGatedAndUnknownModels() {
        val gated = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA3N_E2B)
        val gatedReason = downloadRefusalReasonFa(gated)
        assertNotNull(gatedReason)
        assertTrue(gatedReason!!.isNotBlank())

        val unknownReason = downloadRefusalReasonFa(GemmaModelCatalog.byId("unknown-model-id"))
        assertNotNull(unknownReason)
        assertTrue(unknownReason!!.isNotBlank())
        assertNotEquals(gatedReason, unknownReason)

        runBlocking {
            val source = RecordingSource { _, _ -> error("source must not be opened") }
            val engine = ModelDownloadEngine(storage, source)
            val error = runCatching { engine.download(gated) { _, _, _ -> } }.exceptionOrNull()
            assertTrue(error is ModelDownloadException)
            assertTrue(source.calls.isEmpty())
        }

        val outcome: DownloadRequestOutcome = DownloadRequestOutcome.Refused(unknownReason)
        assertTrue(outcome is DownloadRequestOutcome.Refused)
        assertEquals(unknownReason, (outcome as DownloadRequestOutcome.Refused).reasonFa)
    }

    @Test
    fun storage_promoteDeletePartialBytesAndInstalledIds() {
        val dir = File(tempDir, "storage-test")
        dir.mkdirs()
        val store = GemmaModelStorage(dir)

        store.partFile("a").writeBytes(ByteArray(12) { it.toByte() })
        assertEquals(12L, store.partialBytes("a"))
        assertFalse(store.hasInstalled("a"))

        store.promote("a")
        assertTrue(store.hasInstalled("a"))
        assertFalse(store.partFile("a").exists())
        assertEquals(12L, store.finalFile("a").length())

        store.partFile("b").writeBytes(ByteArray(3) { it.toByte() })
        assertEquals(listOf("a"), store.installedIds(listOf("a", "b", "missing")))

        store.partFile("a").writeBytes(ByteArray(5) { it.toByte() })
        store.delete("a")
        assertFalse(store.hasInstalled("a"))
        assertFalse(store.partFile("a").exists())
        assertEquals(0L, store.partialBytes("a"))

        store.discardPart("b")
        assertEquals(0L, store.partialBytes("b"))

        val missingPromote = runCatching { store.promote("missing") }.exceptionOrNull()
        assertTrue(missingPromote is IOException)
    }

    @Test
    fun selection_afterDownloadAndAfterDelete() {
        assertEquals("m1", OfflineModelSelection.afterDownload("", setOf("m1"), "m1"))
        assertEquals("m1", OfflineModelSelection.afterDownload("gone", setOf("m1"), "m1"))
        assertEquals(
            "m1",
            OfflineModelSelection.afterDownload("m1", setOf("m1", "m2"), "m2"),
        )

        assertEquals("", OfflineModelSelection.afterDelete("m1", "m1"))
        assertEquals("m1", OfflineModelSelection.afterDelete("m1", "m2"))
    }

    @Test
    fun okHttpSource_sendsRangeHeaderAndParses206() {
        runBlocking {
            val payload = sampleBytes(100)
            val factory = FakeCallFactory { req ->
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes 100-199/200")
                    .body(payload.toResponseBody(MEDIA_TYPE))
                    .build()
            }
            val source = OkHttpDownloadSource(factory)

            val response = source.open("https://example.test/model.litertlm", 100)

            val request = factory.lastRequest
            assertNotNull(request)
            assertEquals("bytes=100-", request!!.header("Range"))
            assertEquals("identity", request.header("Accept-Encoding"))
            assertTrue(response.append)
            assertEquals(200L, response.totalBytes)
            assertArrayEquals(payload, response.input.readBytes())
            response.close.close()
        }
    }

    @Test
    fun okHttpSource_parses200AsRestartAndThrowsOn404() {
        runBlocking {
            val payload = sampleBytes(120)
            val factoryOk = FakeCallFactory { req ->
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody(MEDIA_TYPE))
                    .build()
            }
            val okSource = OkHttpDownloadSource(factoryOk)
            val response = okSource.open("https://example.test/model.litertlm", 42)
            assertFalse(response.append)
            assertArrayEquals(payload, response.input.readBytes())
            response.close.close()

            val factory404 = FakeCallFactory { req ->
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body(ByteArray(0).toResponseBody(MEDIA_TYPE))
                    .build()
            }
            val missingSource = OkHttpDownloadSource(factory404)
            val error = runCatching {
                missingSource.open("https://example.test/model.litertlm", 0)
            }.exceptionOrNull()
            assertTrue(error is IOException)
            assertTrue(error!!.message.orEmpty().contains("404"))
        }
    }

    @Test
    fun partMetadata_savesReadsAndClearsOnDiscardOrPromote() {
        val full = PartMetadata(
            etag = "\"abc\"",
            lastModified = "Wed, 21 Oct 2015 07:28:00 GMT",
            totalBytes = 1234L,
        )
        storage.savePartMeta("meta-full", full)
        assertEquals(full, storage.readPartMeta("meta-full"))
        assertEquals(
            File(modelsDir, "meta-full.litertlm.part.meta"),
            storage.partMetaFile("meta-full"),
        )

        storage.savePartMeta("meta-null", PartMetadata())
        assertEquals(PartMetadata(null, null, null), storage.readPartMeta("meta-null"))
        storage.savePartMeta("meta-partial", PartMetadata(etag = "\"only-etag\""))
        assertEquals(PartMetadata("\"only-etag\"", null, null), storage.readPartMeta("meta-partial"))
        assertEquals(null, storage.readPartMeta("never-saved"))

        storage.partFile("discard-me").writeBytes(ByteArray(10))
        storage.savePartMeta("discard-me", full)
        storage.discardPart("discard-me")
        assertFalse(storage.partMetaFile("discard-me").exists())
        assertEquals(null, storage.readPartMeta("discard-me"))

        storage.partFile("promote-me").writeBytes(ByteArray(10))
        storage.savePartMeta("promote-me", full)
        storage.promote("promote-me")
        assertTrue(storage.hasInstalled("promote-me"))
        assertFalse(storage.partMetaFile("promote-me").exists())
        assertEquals(null, storage.readPartMeta("promote-me"))
    }

    @Test
    fun resumeWithChangedEtagOrLastModified_discardsStalePartAndRedownloadsFromZero() {
        runBlocking {
            val bytes = sampleBytes(1_500)
            val alreadyOnDisk = 600
            val spec = testSpec("etag-changed", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, alreadyOnDisk))
            storage.savePartMeta(
                spec.id,
                PartMetadata(
                    etag = "\"v1\"",
                    lastModified = "Mon, 01 Jan 2024 00:00:00 GMT",
                    totalBytes = bytes.size.toLong(),
                ),
            )
            val source = RecordingSource { _, start ->
                if (start > 0L) {
                    response(
                        bytes.copyOfRange(alreadyOnDisk, bytes.size),
                        append = true,
                        totalBytes = bytes.size.toLong(),
                        etag = "\"v2\"",
                        lastModified = "Mon, 01 Jan 2024 00:00:00 GMT",
                    )
                } else {
                    response(
                        bytes,
                        append = false,
                        totalBytes = bytes.size.toLong(),
                        etag = "\"v2\"",
                        lastModified = "Mon, 01 Jan 2024 00:00:00 GMT",
                    )
                }
            }
            val engine = ModelDownloadEngine(storage, source)

            val file = engine.download(spec) { _, _, _ -> }

            assertEquals(listOf(alreadyOnDisk.toLong(), 0L), source.calls.map { it.second })
            assertArrayEquals(bytes, file.readBytes())
            assertTrue(storage.hasInstalled(spec.id))
            assertFalse(storage.partFile(spec.id).exists())
            assertFalse(storage.partMetaFile(spec.id).exists())

            // تغییر فقط Last-Modified هم باید فایل موقت را باطل کند.
            val bytes2 = sampleBytes(900)
            val disk2 = 300
            val spec2 = testSpec("last-modified-changed", bytes2)
            storage.partFile(spec2.id).writeBytes(bytes2.copyOfRange(0, disk2))
            storage.savePartMeta(
                spec2.id,
                PartMetadata(
                    etag = "\"same\"",
                    lastModified = "Mon, 01 Jan 2024 00:00:00 GMT",
                    totalBytes = bytes2.size.toLong(),
                ),
            )
            val source2 = RecordingSource { _, start ->
                if (start > 0L) {
                    response(
                        bytes2.copyOfRange(disk2, bytes2.size),
                        append = true,
                        totalBytes = bytes2.size.toLong(),
                        etag = "\"same\"",
                        lastModified = "Tue, 02 Jan 2024 00:00:00 GMT",
                    )
                } else {
                    response(
                        bytes2,
                        append = false,
                        totalBytes = bytes2.size.toLong(),
                        etag = "\"same\"",
                        lastModified = "Tue, 02 Jan 2024 00:00:00 GMT",
                    )
                }
            }

            val file2 = ModelDownloadEngine(storage, source2).download(spec2) { _, _, _ -> }

            assertEquals(listOf(disk2.toLong(), 0L), source2.calls.map { it.second })
            assertArrayEquals(bytes2, file2.readBytes())
            assertFalse(storage.partMetaFile(spec2.id).exists())
        }
    }

    @Test
    fun resumeWithMismatchedContentRangeTotal_discardsStalePartAndRedownloadsFromZero() {
        runBlocking {
            val bytes = sampleBytes(1_200)
            val alreadyOnDisk = 400
            val spec = testSpec("range-mismatch", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, alreadyOnDisk))
            storage.savePartMeta(
                spec.id,
                PartMetadata(etag = "\"v1\"", totalBytes = bytes.size.toLong()),
            )
            val source = RecordingSource { _, start ->
                if (start > 0L) {
                    response(
                        bytes.copyOfRange(alreadyOnDisk, bytes.size),
                        append = true,
                        totalBytes = bytes.size.toLong() + 500L,
                        etag = "\"v1\"",
                    )
                } else {
                    response(
                        bytes,
                        append = false,
                        totalBytes = bytes.size.toLong(),
                        etag = "\"v1\"",
                    )
                }
            }
            val engine = ModelDownloadEngine(storage, source)

            val file = engine.download(spec) { _, _, _ -> }

            assertEquals(listOf(alreadyOnDisk.toLong(), 0L), source.calls.map { it.second })
            assertArrayEquals(bytes, file.readBytes())
            assertEquals(spec.sha256, sha256OfFile(file))
            assertFalse(storage.partFile(spec.id).exists())
            assertFalse(storage.partMetaFile(spec.id).exists())
        }
    }

    @Test
    fun serverReturning416OnResume_discardsStalePartAndThrowsRetryable() {
        runBlocking {
            val bytes = sampleBytes(1_000)
            val existingPart = 400
            val spec = testSpec("http-416", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, existingPart))
            storage.savePartMeta(
                spec.id,
                PartMetadata(etag = "\"v1\"", totalBytes = bytes.size.toLong()),
            )
            val factory = FakeCallFactory { req ->
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(416)
                    .message("Range Not Satisfiable")
                    .body(ByteArray(0).toResponseBody(MEDIA_TYPE))
                    .build()
            }
            val engine = ModelDownloadEngine(storage, OkHttpDownloadSource(factory))

            val error = runCatching { engine.download(spec) { _, _, _ -> } }.exceptionOrNull()

            assertTrue(error is ModelDownloadException)
            assertTrue((error as ModelDownloadException).retryable)
            assertEquals(2, factory.requests.size)
            assertEquals("bytes=$existingPart-", factory.requests[0].header("Range"))
            assertEquals("bytes=0-", factory.requests[1].header("Range"))
            assertFalse(storage.partFile(spec.id).exists())
            assertFalse(storage.partMetaFile(spec.id).exists())
            assertFalse(storage.finalFile(spec.id).exists())
        }
    }

    @Test
    fun serverIgnoringRange_reportsZeroResetBeforeFullRewrite() {
        runBlocking {
            val bytes = sampleBytes(1_500)
            val existingPart = 500
            val spec = testSpec("ignored-range-progress", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, existingPart))
            storage.savePartMeta(
                spec.id,
                PartMetadata(etag = "\"v1\"", totalBytes = bytes.size.toLong()),
            )
            val source = RecordingSource { _, start ->
                assertEquals(existingPart.toLong(), start)
                response(
                    bytes,
                    append = false,
                    totalBytes = bytes.size.toLong(),
                    etag = "\"v2\"",
                )
            }
            val engine = ModelDownloadEngine(storage, source)
            val progress = mutableListOf<Triple<Long, Long, Int>>()

            val file = engine.download(spec) { b, t, p -> progress += Triple(b, t, p) }

            assertEquals(Triple(0L, bytes.size.toLong(), 0), progress.first())
            assertEquals(Triple(bytes.size.toLong(), bytes.size.toLong(), 100), progress.last())
            assertArrayEquals(bytes, file.readBytes())
            assertFalse(storage.partFile(spec.id).exists())
            assertFalse(storage.partMetaFile(spec.id).exists())
        }
    }

    @Test
    fun isRetryableDownloadFailure_classifiesTransientVsPermanentErrors() {
        runBlocking {
            assertTrue(isRetryableDownloadFailure(IOException("network drop")))
            assertFalse(isRetryableDownloadFailure(CancellationException("canceled")))

            for (code in listOf(429, 500, 503)) {
                val error = httpFailure(code)
                assertTrue("HTTP $code should be retryable", isRetryableDownloadFailure(error))
            }
            for (code in listOf(401, 403, 404, 410)) {
                val error = httpFailure(code)
                assertFalse("HTTP $code should be permanent", isRetryableDownloadFailure(error))
            }

            val bytes = sampleBytes(300)
            val badSpec = testSpec("retry-bad-sha", bytes).copy(sha256 = "0".repeat(64))
            val checksumError = runCatching {
                ModelDownloadEngine(storage, RecordingSource { _, _ -> response(bytes, append = false) })
                    .download(badSpec) { _, _, _ -> }
            }.exceptionOrNull()
            assertFalse(isRetryableDownloadFailure(checksumError!!))

            val gated = GemmaModelCatalog.requireById(GemmaModelCatalog.ID_GEMMA3N_E2B)
            val gatedError = runCatching {
                ModelDownloadEngine(storage, RecordingSource { _, _ -> error("must not open") })
                    .download(gated) { _, _, _ -> }
            }.exceptionOrNull()
            assertFalse(isRetryableDownloadFailure(gatedError!!))

            val smallSpec = testSpec("retry-too-large", ByteArray(100) { 1 })
            val tooLargeError = runCatching {
                ModelDownloadEngine(
                    storage,
                    RecordingSource { _, _ ->
                        response(ByteArray(200) { 2 }, append = false, totalBytes = 200L)
                    },
                ).download(smallSpec) { _, _, _ -> }
            }.exceptionOrNull()
            assertFalse(isRetryableDownloadFailure(tooLargeError!!))
        }
    }

    @Test
    fun retryDecisionOf_retriesOnlyTransientErrorsBelowAttemptCap() {
        assertTrue(retryDecisionOf(IOException("network drop"), 0))
        assertTrue(retryDecisionOf(IOException("network drop"), 1))
        assertTrue(retryDecisionOf(IOException("network drop"), 2))
        assertFalse(retryDecisionOf(IOException("network drop"), ModelDownloadWorker.MAX_RETRY_ATTEMPTS))
        assertFalse(
            retryDecisionOf(
                ModelDownloadException("permanent failure", retryable = false),
                0,
            )
        )
        assertTrue(
            retryDecisionOf(
                ModelDownloadException("transient failure", retryable = true),
                0,
            )
        )
        assertFalse(retryDecisionOf(CancellationException("canceled in test"), 0))
    }

    @Test
    fun earlyEof_truncatedStreamThrowsRetryableAndKeepsPart() {
        runBlocking {
            val bytes = sampleBytes(1_000)
            val spec = testSpec("early-eof", bytes)
            val source = RecordingSource { _, _ ->
                response(bytes.copyOfRange(0, 300), append = false, totalBytes = bytes.size.toLong())
            }
            val engine = ModelDownloadEngine(storage, source)

            val error = runCatching { engine.download(spec) { _, _, _ -> } }.exceptionOrNull()

            assertTrue(error is ModelDownloadException)
            assertTrue("early EOF must be retryable", (error as ModelDownloadException).retryable)
            assertTrue(storage.partFile(spec.id).isFile)
            assertEquals(300L, storage.partialBytes(spec.id))
            assertFalse(storage.finalFile(spec.id).exists())
        }
    }

    @Test
    fun resumeMetaMerge_preservesExistingEtagAndLastModifiedWhenResponseOmitsThem() {
        runBlocking {
            val bytes = sampleBytes(1_000)
            val alreadyOnDisk = 200
            val spec = testSpec("meta-merge", bytes)
            storage.partFile(spec.id).writeBytes(bytes.copyOfRange(0, alreadyOnDisk))
            val existingMeta = PartMetadata(
                etag = "\"v1\"",
                lastModified = "Mon, 01 Jan 2024 00:00:00 GMT",
                totalBytes = bytes.size.toLong(),
            )
            storage.savePartMeta(spec.id, existingMeta)
            val source = RecordingSource { _, start ->
                response(
                    bytes.copyOfRange(alreadyOnDisk, alreadyOnDisk + 100),
                    append = true,
                    totalBytes = bytes.size.toLong(),
                    etag = null,
                    lastModified = null,
                )
            }
            val engine = ModelDownloadEngine(storage, source)

            val error = runCatching { engine.download(spec) { _, _, _ -> } }.exceptionOrNull()

            assertTrue(error is ModelDownloadException)
            assertTrue((error as ModelDownloadException).retryable)
            assertEquals(existingMeta, storage.readPartMeta(spec.id))

            // دانلود تازه با ETag جدید باید همان ETag پاسخ را ذخیره کند.
            val bytes2 = sampleBytes(1_000)
            val freshSpec = testSpec("meta-fresh", bytes2)
            val freshSource = RecordingSource { _, _ ->
                response(
                    bytes2.copyOfRange(0, 150),
                    append = false,
                    totalBytes = bytes2.size.toLong(),
                    etag = "\"v2\"",
                    lastModified = "Tue, 02 Jan 2024 00:00:00 GMT",
                )
            }
            val freshError = runCatching {
                ModelDownloadEngine(storage, freshSource).download(freshSpec) { _, _, _ -> }
            }.exceptionOrNull()

            assertTrue(freshError is ModelDownloadException)
            assertEquals(
                PartMetadata(
                    etag = "\"v2\"",
                    lastModified = "Tue, 02 Jan 2024 00:00:00 GMT",
                    totalBytes = bytes2.size.toLong(),
                ),
                storage.readPartMeta(freshSpec.id),
            )
        }
    }

    @Test
    fun sourceGuard_requestDownloadTreatsOversizedPartialAsZeroForPreflight() {
        val code = sourceOf("data/offline/GemmaModelRepository.kt").readText()
        val start = code.indexOf("fun requestDownload(")
        val end = code.indexOf("fun partialBytes(", start)
        assertTrue("requestDownload must exist", start >= 0)
        assertTrue("partialBytes must follow requestDownload", end > start)

        val body = code.substring(start, end)

        assertTrue("requestDownload must read raw partial bytes", body.contains("partialBytes(modelId)"))
        assertTrue(
            "requestDownload must guard partial > modelSpec.sizeBytes",
            body.contains("> modelSpec.sizeBytes"),
        )
        assertTrue("requestDownload must treat corrupt partial as 0L", body.contains("0L"))
    }

    @Test
    fun sourceGuard_pauseDownloadKeepsPartWhileCancelDownloadDiscardsPart() {
        val code = sourceOf("data/offline/GemmaModelRepository.kt").readText()
        val pauseStart = code.indexOf("fun pauseDownload(")
        val cancelStart = code.indexOf("fun cancelDownload(")
        val deleteStart = code.indexOf("fun deleteModel(")
        assertTrue("pauseDownload must exist", pauseStart >= 0)
        assertTrue("cancelDownload must exist", cancelStart >= 0)
        assertTrue("deleteModel must exist", deleteStart > cancelStart)
        assertTrue("pauseDownload must be declared before cancelDownload", pauseStart < cancelStart)

        val pauseBlock = code.substring(pauseStart, cancelStart)
        val cancelBlock = code.substring(cancelStart, deleteStart)

        assertTrue(pauseBlock.contains("ModelDownloadWorker.cancel("))
        assertFalse(pauseBlock.contains("discardPart("))
        assertTrue(cancelBlock.contains("ModelDownloadWorker.cancel("))
        assertTrue(cancelBlock.contains("discardPart("))
    }

    @Test
    fun sourceGuard_workerUsesBackoffAndRetainedPartialProgress() {
        val code = sourceOf("data/offline/ModelDownloadWorker.kt").readText()
        assertTrue(code.contains(".setBackoffCriteria("))
        assertTrue(code.contains("Result.retry()"))
        assertTrue(code.contains("retryDecisionOf("))

        val partialIndex = code.indexOf("repository.partialBytes(modelId)")
        val downloadIndex = code.indexOf("repository.performDownload(")
        assertTrue("worker must report saved partial bytes", partialIndex >= 0)
        assertTrue("worker must start the download", downloadIndex >= 0)
        assertTrue(
            "saved partial progress must be reported before performDownload",
            partialIndex < downloadIndex,
        )
    }

    @Test
    fun speedMeter_ignoresPreExistingBytesOnResume() {
        var now = 0L
        val meter = DownloadSpeedMeter(initialBytes = 1_000_000L, nowMs = { now })

        now = 1_000L
        assertEquals(0L, meter.update(1_000_000L))

        now = 2_000L
        assertEquals(2_000_000L, meter.update(3_000_000L))
    }

    @Test
    fun speedMeter_waitsForMinimumWindowAndSmoothsWithEma() {
        var now = 0L
        val meter = DownloadSpeedMeter(smoothingAlpha = 0.35, nowMs = { now })

        now = 200L
        assertEquals(0L, meter.update(1_000_000L))

        now = 1_000L
        assertEquals(1_000_000L, meter.update(1_000_000L))

        now = 2_000L
        assertEquals(1_700_000L, meter.update(4_000_000L))
    }

    @Test
    fun speedMeter_defaultsToInstantaneousSpeedWithoutLag() {
        var now = 0L
        val meter = DownloadSpeedMeter(nowMs = { now })

        now = 1_000L
        assertEquals(1_000_000L, meter.update(1_000_000L))

        now = 2_000L
        assertEquals(3_000_000L, meter.update(4_000_000L))

        now = 2_500L
        assertEquals(500_000L, meter.update(4_250_000L))
    }

    @Test
    fun speedMeter_keepsPreviousSpeedDuringSubWindowCallback() {
        var now = 0L
        val meter = DownloadSpeedMeter(nowMs = { now })

        now = 1_000L
        assertEquals(1_000_000L, meter.update(1_000_000L))

        now = 1_100L
        assertEquals(1_000_000L, meter.update(1_500_000L))
    }

    @Test
    fun speedMeter_resetsCleanlyWhenDownloadRestartsFromZero() {
        var now = 0L
        val meter = DownloadSpeedMeter(nowMs = { now })

        now = 1_000L
        assertEquals(3_000_000L, meter.update(3_000_000L))

        now = 2_000L
        assertEquals(0L, meter.update(50_000L))

        now = 3_000L
        assertEquals(1_000_000L, meter.update(1_050_000L))
    }

    @Test
    fun sourceGuard_workerPublishesSpeedKey() {
        val code = sourceOf("data/offline/ModelDownloadWorker.kt").readText()
        assertTrue(code.contains("DownloadSpeedMeter("))
        assertTrue(code.contains("KEY_SPEED_BYTES_PER_SECOND"))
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

    private suspend fun httpFailure(code: Int): Throwable {
        val factory = FakeCallFactory { req ->
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("status")
                .body(ByteArray(0).toResponseBody(MEDIA_TYPE))
                .build()
        }
        return runCatching {
            OkHttpDownloadSource(factory).open("https://example.test/model.litertlm", 0)
        }.exceptionOrNull()!!
    }

    private class RecordingSource(
        private val handler: (url: String, rangeStart: Long) -> DownloadResponse,
    ) : DownloadSource {
        val calls = mutableListOf<Pair<String, Long>>()
        override suspend fun open(url: String, rangeStart: Long): DownloadResponse {
            calls += url to rangeStart
            return handler(url, rangeStart)
        }
    }

    private fun response(
        bytes: ByteArray,
        append: Boolean,
        totalBytes: Long? = bytes.size.toLong(),
        etag: String? = null,
        lastModified: String? = null,
    ): DownloadResponse = DownloadResponse(
        append = append,
        totalBytes = totalBytes,
        input = ByteArrayInputStream(bytes),
        close = Closeable { },
        etag = etag,
        lastModified = lastModified,
    )

    private fun testSpec(id: String, bytes: ByteArray): GemmaModelSpec = GemmaModelSpec(
        id = id,
        displayNameFa = "مدل آزمایشی",
        familyLabel = "آزمایشی",
        fileName = "$id.litertlm",
        downloadUrl = "https://example.test/$id.litertlm",
        sizeBytes = bytes.size.toLong(),
        sha256 = sha256Hex(bytes),
        recommendedRamGb = 1,
    )

    private fun sampleBytes(size: Int): ByteArray = ByteArray(size) { i ->
        ((i * 31 + 17) % 251).toByte()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { b ->
            (b.toInt() and 0xFF).toString(16).padStart(2, '0')
        }
    }

    private class FakeCallFactory(
        private val handler: (Request) -> Response,
    ) : Call.Factory {
        var lastRequest: Request? = null
        val requests = mutableListOf<Request>()
        override fun newCall(request: Request): Call {
            lastRequest = request
            requests += request
            return FakeCall(request, handler(request))
        }
    }

    private class FakeCall(
        private val request: Request,
        private val response: Response,
    ) : Call {
        override fun request(): Request = request
        override fun execute(): Response = response
        override fun enqueue(responseCallback: Callback) {
            throw UnsupportedOperationException("not used in tests")
        }
        override fun cancel() = Unit
        override fun isExecuted(): Boolean = false
        override fun isCanceled(): Boolean = false
        override fun timeout(): Timeout = Timeout.NONE
        override fun clone(): Call = FakeCall(request, response)
    }

    private companion object {
        val MEDIA_TYPE = "application/octet-stream".toMediaType()
    }
}
