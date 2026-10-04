package com.rialkhan.app.auth

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.rialkhan.app.data.local.AppDatabase
import com.rialkhan.app.data.local.entity.ChatMessageEntity
import com.rialkhan.app.data.local.entity.HistoryItemEntity
import com.rialkhan.app.data.network.AppNetworkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException

/** The document format written by both the local and the cloud backup. */
data class BackupPayload(
    @SerializedName("schemaVersion") val schemaVersion: Int = CURRENT_SCHEMA,
    @SerializedName("exportedAtEpochMs") val exportedAtEpochMs: Long = System.currentTimeMillis(),
    @SerializedName("appVersion") val appVersion: String = "2.0.0",
    @SerializedName("history") val history: List<HistoryItemEntity> = emptyList(),
    @SerializedName("chat") val chat: List<ChatMessageEntity> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA = 1
    }
}

sealed class SyncOutcome {
    data class Uploaded(val fileName: String, val bytes: Long) : SyncOutcome()
    data class Restored(val historyCount: Int, val chatCount: Int) : SyncOutcome()
    data class LocalFileWritten(val path: String) : SyncOutcome()
    data class Failed(val reasonFa: String) : SyncOutcome()
    data class Skipped(val reasonFa: String) : SyncOutcome()
}

/**
 * PRD.md §4.6 / TASKS.md §5.5 tab 4 — backup and restore of the financial history.
 *
 * Two routes are offered because they fail differently. The local file route always works and is
 * the one the user can hand to any storage app. The Drive route uploads to the appDataFolder over
 * the same OkHttp client the anti-sanction engine configures, and it refuses to claim success when
 * the platform did not grant a token.
 */
class GoogleDriveSyncManager(
    context: Context,
    private val database: AppDatabase,
    private val networkManager: AppNetworkManager,
    private val authManager: GoogleAuthManager = GoogleAuthManager(context),
    private val gson: Gson = Gson(),
) {

    private val appContext = context.applicationContext
    private val backupDir = File(appContext.filesDir, "backups").apply { mkdirs() }
    private val latestLocalFile = File(backupDir, LATEST_FILE_NAME)

    fun accounts(): List<GoogleAccount> = authManager.availableAccounts()

    /** Serialises the whole database to a JSON document on internal storage. */
    suspend fun exportToLocalFile(): SyncOutcome = withContext(Dispatchers.IO) {
        try {
            val payload = readPayload()
            latestLocalFile.writeText(gson.toJson(payload))
            SyncOutcome.LocalFileWritten(latestLocalFile.absolutePath)
        } catch (error: Exception) {
            SyncOutcome.Failed(" نوشتن فایل پشتیبان محلی ممکن نشد: ${error.localizedMessage}")
        }
    }

    /** A `file://` Uri suitable for the system share sheet. */
    fun latestLocalBackupUri(): Uri? =
        if (latestLocalFile.isFile) Uri.fromFile(latestLocalFile) else null

    suspend fun restoreFromLocalFile(): SyncOutcome = withContext(Dispatchers.IO) {
        if (!latestLocalFile.isFile) {
            return@withContext SyncOutcome.Skipped("هیچ فایل پشتیبان محلی وجود ندارد.")
        }
        importPayload(readJson(latestLocalFile.readText()))
    }

    /** Uploads the current snapshot into the caller's Drive appDataFolder. */
    suspend fun uploadToDrive(accountName: String): SyncOutcome {
        val token = authManager.accessToken(accountName)
        if (token.isNullOrBlank()) {
            return SyncOutcome.Skipped(
                "توکن دسترسی Drive برای این حساب صادر نشد؛ از پشتیبان‌گیری محلی استفاده کنید."
            )
        }
        return withContext(Dispatchers.IO) {
            val file = File(backupDir, "drive_snapshot.json")
            try {
                file.writeText(gson.toJson(readPayload()))
                val body = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart(
                        "metadata",
                        null,
                        gson.toJson(mapOf("name" to DRIVE_FILE_NAME))
                            .toRequestBody("application/json; charset=UTF-8".toMediaType()),
                    )
                    .addFormDataPart("file", DRIVE_FILE_NAME, file.asRequestBody("application/json".toMediaType()))
                    .build()

                val request = Request.Builder()
                    .url(UPLOAD_ENDPOINT)
                    .header("Authorization", "Bearer $token")
                    .post(body)
                    .build()

                networkManager.getClient().newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        SyncOutcome.Uploaded(DRIVE_FILE_NAME, file.length())
                    } else {
                        SyncOutcome.Failed(
                            "آپلود در Drive با کد ${response.code} رد شد. " +
                                "در صورت تحریم منطقه‌ای، سامانه دی‌ان‌اس را در تنظیمات شبکه فعال کنید."
                        )
                    }
                }
            } catch (error: IOException) {
                SyncOutcome.Failed("ارتباط با Drive برقرار نشد: ${error.localizedMessage}")
            } finally {
                file.delete()
            }
        }
    }

    suspend fun downloadFromDrive(accountName: String): SyncOutcome {
        val token = authManager.accessToken(accountName)
            ?: return SyncOutcome.Skipped("توکن دسترسی Drive در دسترس نیست.")
        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url("$LIST_ENDPOINT?q=name%3D%27$DRIVE_FILE_NAME%27&fields=files(id,name)")
                    .header("Authorization", "Bearer $token")
                    .build()
                networkManager.getClient().newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@use SyncOutcome.Failed("دریافت فهرست فایل‌ها با کد ${response.code} رد شد.")
                    }
                    val json = gson.fromJson(response.body?.string(), DriveListResponse::class.java)
                    val id = json?.files?.firstOrNull()?.id
                        ?: return@use SyncOutcome.Skipped("فایل پشتیبانی در Drive این حساب پیدا نشد.")

                    val fileRequest = Request.Builder()
                        .url("$FILES_ENDPOINT/$id?alt=media")
                        .header("Authorization", "Bearer $token")
                        .build()
                    networkManager.getClient().newCall(fileRequest).execute().use { fileResponse ->
                        if (!fileResponse.isSuccessful) {
                            return@use SyncOutcome.Failed("دریافت محتوا با کد ${fileResponse.code} رد شد.")
                        }
                        val text = fileResponse.body?.string().orEmpty()
                        importPayload(readJson(text))
                    }
                }
            } catch (error: IOException) {
                SyncOutcome.Failed("ارتباط با Drive برقرار نشد: ${error.localizedMessage}")
            }
        }
    }

    private suspend fun readPayload(): BackupPayload = withContext(Dispatchers.IO) {
        BackupPayload(
            history = database.historyDao().getAllHistory().first(),
            chat = database.chatDao().getAllMessages().first(),
        )
    }

    private fun readJson(text: String): BackupPayload {
        if (text.isBlank()) throw IOException("فایل پشتیبان خالی است.")
        return gson.fromJson(text, BackupPayload::class.java)
            ?: throw IOException("ساختار فایل پشتیبان قابل خواندن نیست.")
    }

    /**
     * A restore replaces the tables inside one transaction: a half-applied backup would leave the
     * user with a history that silently disagrees with their receipts.
     */
    private suspend fun importPayload(payload: BackupPayload): SyncOutcome = withContext(Dispatchers.IO) {
        if (payload.schemaVersion > BackupPayload.CURRENT_SCHEMA) {
            return@withContext SyncOutcome.Skipped(
                "این فایل برای نسخهٔ جدیدتری از برنامه ساخته شده است (اسکیم ${payload.schemaVersion})."
            )
        }
        return@withContext try {
            database.withTransaction {
                database.historyDao().clearAll()
                database.chatDao().clearAll()
                database.historyDao().insertAll(payload.history)
                database.chatDao().insertAll(payload.chat)
            }
            SyncOutcome.Restored(payload.history.size, payload.chat.size)
        } catch (error: Exception) {
            SyncOutcome.Failed("بازیابی ناموفق بود و داده‌های فعلی حفظ شدند: ${error.localizedMessage}")
        }
    }

    private data class DriveListResponse(@SerializedName("files") val files: List<DriveFile>?)
    private data class DriveFile(@SerializedName("id") val id: String?, @SerializedName("name") val name: String?)

    companion object {
        private const val LATEST_FILE_NAME = "rialkhan_latest.json"
        private const val DRIVE_FILE_NAME = "rialkhan_backup.json"
        private const val UPLOAD_ENDPOINT =
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id"
        private const val LIST_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
        private const val FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
    }
}
