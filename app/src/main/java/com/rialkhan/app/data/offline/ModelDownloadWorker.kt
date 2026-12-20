package com.rialkhan.app.data.offline

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.rialkhan.app.domain.offline.GemmaModelCatalog
import com.rialkhan.app.domain.offline.GemmaModelSpec
import com.rialkhan.app.domain.offline.downloadSpeedEn
import com.rialkhan.app.util.ThemePreferencesManager
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * تصمیم تلاش دوباره برای خطاهای موقت (شبکه/سرور) تا سقف [ModelDownloadWorker.MAX_RETRY_ATTEMPTS]؛
 * خطاهای دائمی و لغو عمدی هرگز دوباره تلاش نمی‌شوند.
 */
internal fun retryDecisionOf(error: Throwable, runAttemptCount: Int): Boolean =
    isRetryableDownloadFailure(error) && runAttemptCount < ModelDownloadWorker.MAX_RETRY_ATTEMPTS

/**
 * کارگر دانلود پس‌زمینهٔ مدل آفلاین با اعلان پیشرفت و ادامه‌پذیری از `.part`.
 *
 * پس از موفقیت، اگر مدل فعالی انتخاب نشده یا مدل فعال قبلی نصب نیست، مدل تازه را فعال می‌کند.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val modelId = inputData.getString(KEY_MODEL_ID).orEmpty()
        val spec = GemmaModelCatalog.byId(modelId)
        val refusal = downloadRefusalReasonFa(spec)
        if (refusal != null) {
            return Result.failure(workDataOf(KEY_ERROR_FA to refusal))
        }
        val model = spec ?: return Result.failure(workDataOf(KEY_ERROR_FA to UNKNOWN_MODEL_FA))

        ensureNotificationChannel()
        val preferences = ThemePreferencesManager(applicationContext)
        val repository = GemmaModelRepository(applicationContext, preferences)
        var lastPercent = -1

        try {
            setForeground(createForegroundInfo(model, 0))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // اعلان پیش‌زمینه در برخی نسخه‌ها/شرایط ممکن نیست؛ دانلود بدون آن هم ادامه می‌یابد.
        }

        val savedBytes = repository.partialBytes(modelId)
        val savedPercent = if (model.sizeBytes > 0L) {
            ((savedBytes * 100L) / model.sizeBytes).toInt().coerceIn(0, 100)
        } else {
            0
        }
        setProgressAsync(
            workDataOf(
                KEY_BYTES_DOWNLOADED to savedBytes,
                KEY_TOTAL_BYTES to model.sizeBytes,
                KEY_PERCENT to savedPercent,
                KEY_SPEED_BYTES_PER_SECOND to 0L,
            )
        )
        val speedMeter = DownloadSpeedMeter(
            initialBytes = savedBytes,
            nowMs = SystemClock::elapsedRealtime,
        )
        var speedBps = 0L
        var lastEmitMs = 0L
        var lastNotifyMs = 0L

        return try {
            repository.performDownload(model) { bytes, total, percent ->
                val now = SystemClock.elapsedRealtime()
                speedBps = speedMeter.update(bytes)
                if (lastEmitMs == 0L || percent == 100 || now - lastEmitMs >= PROGRESS_INTERVAL_MS) {
                    lastEmitMs = now
                    setProgressAsync(
                        workDataOf(
                            KEY_BYTES_DOWNLOADED to bytes,
                            KEY_TOTAL_BYTES to total,
                            KEY_PERCENT to percent,
                            KEY_SPEED_BYTES_PER_SECOND to speedBps,
                        )
                    )
                }
                if (percent != lastPercent || now - lastNotifyMs >= 1_000L) {
                    lastPercent = percent
                    lastNotifyMs = now
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                        ContextCompat.checkSelfPermission(
                            applicationContext,
                            Manifest.permission.POST_NOTIFICATIONS,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        try {
                            NotificationManagerCompat.from(applicationContext)
                                .notify(NOTIFICATION_ID, buildNotification(model, percent, speedBps))
                        } catch (_: Exception) {
                            // به‌روزرسانی اعلان اختیاری است و نباید دانلود را متوقف کند.
                        }
                    }
                }
            }
            val installed = repository.installedModelIds()
            val currentActive = preferences.current().activeOfflineModelId
            val nextActive = OfflineModelSelection.afterDownload(currentActive, installed, modelId)
            if (nextActive != currentActive) {
                preferences.update { it.copy(activeOfflineModelId = nextActive) }
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (retryDecisionOf(e, runAttemptCount)) {
                return Result.retry()
            }
            val message = e.message?.takeIf { it.isNotBlank() } ?: FALLBACK_ERROR_FA
            Result.failure(workDataOf(KEY_ERROR_FA to message))
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME_FA,
                NotificationManager.IMPORTANCE_LOW,
            )
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        model: GemmaModelSpec,
        percent: Int,
        speedBps: Long = 0L,
    ): Notification {
        val speedText = downloadSpeedEn(speedBps)
        val baseText = "دانلود ${model.displayNameFa} — $percent درصد"
        val contentText = if (speedText != null) "$baseText ($speedText)" else baseText
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(NOTIFICATION_TITLE_FA)
            .setContentText(contentText)
            .setProgress(100, percent.coerceIn(0, 100), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createForegroundInfo(model: GemmaModelSpec, percent: Int): ForegroundInfo {
        val notification = buildNotification(model, percent)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_MODEL_ID = "model_id"
        const val KEY_BYTES_DOWNLOADED = "bytes_downloaded"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_PERCENT = "percent"
        const val KEY_SPEED_BYTES_PER_SECOND = "speed_bytes_per_second"
        const val KEY_ERROR_FA = "error_fa"
        const val MAX_RETRY_ATTEMPTS = 3

        const val CHANNEL_ID = "gemma_model_download"

        private const val CHANNEL_NAME_FA = "دانلود مدل آفلاین"
        private const val NOTIFICATION_ID = 4101
        private const val NOTIFICATION_TITLE_FA = "در حال دانلود مدل آفلاین"
        private const val FALLBACK_ERROR_FA = "دانلود مدل آفلاین با خطا روبه‌رو شد."
        private const val UNKNOWN_MODEL_FA = "مدل آفلاین ناشناخته است."

        fun workName(modelId: String): String = "gemma_model_download_$modelId"

        fun enqueue(context: Context, modelId: String) {
            val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                .setInputData(workDataOf(KEY_MODEL_ID to modelId))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.SECONDS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(modelId),
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context, modelId: String) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(modelId))
        }
    }
}
