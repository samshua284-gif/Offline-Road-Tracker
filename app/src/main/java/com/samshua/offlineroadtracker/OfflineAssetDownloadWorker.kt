package com.samshua.offlineroadtracker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.URL
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ForegroundInfo
import androidx.work.OutOfQuotaPolicy

/**
 * Downloads verified offline assets into app-private storage.
 * Enqueue through enqueue() so the request always has a connected-network constraint
 * and a unique name per destination.
 */
class OfflineAssetDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    @Volatile private var finished = false

    // ListenableWorker.onStopped() is final in the bundled WorkManager:
    // cancellation is observed through isStopped in the download loop and
    // the finally block in doWork clears the notification on every exit.

    override suspend fun doWork(): Result {
        val sourceUrl = inputData.getString(KEY_SOURCE_URL) ?: return Result.failure()
        val relativePath = inputData.getString(KEY_RELATIVE_PATH) ?: return Result.failure()
        val expectedSha256 = inputData.getString(KEY_EXPECTED_SHA256)
        val expectedLayerType = inputData.getString(KEY_EXPECTED_LAYER_TYPE)
        val isCountryBundle = inputData.getBoolean(KEY_COUNTRY_BUNDLE, false)
        val expectedRegion = inputData.getString(KEY_EXPECTED_REGION) ?: "OM"

        if (!isSafeHttpsSourceUrl(sourceUrl)) return Result.failure()
        if (isCountryBundle && (!expectedRegion.matches(Regex("[A-Z]{2}")) || expectedLayerType != null ||
                !relativePath.endsWith(".zip", ignoreCase = true) ||
                expectedSha256?.matches(Regex("[a-fA-F0-9]{64}")) != true)) return Result.failure()
        if (expectedLayerType != null &&
            (expectedLayerType !in SUPPORTED_PACKAGE_LAYERS ||
                !relativePath.endsWith(".zip", ignoreCase = true) ||
                expectedSha256?.matches(Regex("[a-fA-F0-9]{64}")) != true)) return Result.failure()
        if (relativePath.isBlank() || relativePath.startsWith("/") ||
            relativePath.split('/').any { it.isBlank() || it == "." || it == ".." ||
                !it.matches(Regex("[A-Za-z0-9._-]+")) }) {
            return Result.failure()
        }

        val workStartedAt = System.currentTimeMillis()
        runCatching { setForeground(getForegroundInfo()) }
        return try {
            val root = File(applicationContext.filesDir, DOWNLOAD_DIRECTORY)
            if (!root.exists() && !root.mkdirs()) {
                throw IOException("Cannot create offline data directory")
            }
            val destination = File(root, relativePath)
            val canonicalRoot = root.canonicalFile
            val canonicalDestination = destination.canonicalFile
            val rootPath = canonicalRoot.path
            val destinationPath = canonicalDestination.path
            if (canonicalDestination == canonicalRoot ||
                !destinationPath.startsWith(rootPath + File.separator)) {
                return Result.failure()
            }

            var lastProgressTimeMs = 0L
            var lastProgressBytes = 0L
            var speedSampleTimeMs = 0L
            var speedSampleBytes = 0L
            var measuredSpeedBps = 0L
            var lastNotifiedPercent = -1
            var lastNotifiedMs = 0L
            val progressLock = Any()
            // No zero progress here: on a retry it would erase the
            // resumed byte count from the screen and look like a
            // restart. The downloader reports the bytes already on
            // the phone, then a heartbeat every few seconds.
            val downloaded = AtomicFileDownloader.download(
                sourceUrl = sourceUrl,
                destination = canonicalDestination,
                expectedSha256 = expectedSha256,
                maxBytes = if (isCountryBundle) MAX_COUNTRY_DOWNLOAD_BYTES else MAX_DOWNLOAD_BYTES,
                shouldContinue = { !isStopped },
                onProgress = { downloadedBytes, totalBytes ->
                  synchronized(progressLock) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val timeElapsed = now - lastProgressTimeMs >= PROGRESS_MIN_INTERVAL_MS
                    val bytesAdvanced = downloadedBytes - lastProgressBytes >= PROGRESS_MIN_BYTES
                    val downloadComplete = totalBytes >= 0L && downloadedBytes >= totalBytes
                    if (timeElapsed || bytesAdvanced || downloadComplete) {
                        // Real measured speed from bytes actually received.
                        if (speedSampleTimeMs > 0L && now > speedSampleTimeMs &&
                            downloadedBytes >= speedSampleBytes) {
                            measuredSpeedBps = (downloadedBytes - speedSampleBytes) * 1000L /
                                (now - speedSampleTimeMs)
                        }
                        speedSampleTimeMs = now
                        speedSampleBytes = downloadedBytes
                        // Hilal: the top notification counter did not
                        // advance. Updating through setForegroundAsync
                        // on every callback re-entered WorkManager's
                        // foreground service each time and the excess
                        // updates were dropped, freezing the counter.
                        // The foreground notification is now updated
                        // directly, at most once a second and whenever
                        // the percent changes, so the bar and the
                        // counter always move together.
                        val percent = if (totalBytes > 0) {
                            (downloadedBytes * 100 / totalBytes).toInt()
                        } else -1
                        if (!finished && (percent != lastNotifiedPercent ||
                                now - lastNotifiedMs >= NOTIFICATION_MIN_INTERVAL_MS ||
                                downloadComplete)) {
                            lastNotifiedPercent = percent
                            lastNotifiedMs = now
                            runCatching {
                                NotificationManagerCompat.from(applicationContext).notify(
                                    NOTIFICATION_ID,
                                    buildNotification(
                                        downloadedBytes, totalBytes,
                                        STAGE_DOWNLOADING, measuredSpeedBps
                                    )
                                )
                            }
                        }
                        setProgressAsync(
                            Data.Builder()
                                .putString(KEY_PROGRESS_STAGE, STAGE_DOWNLOADING)
                                .putLong(KEY_PROGRESS_STARTED_AT, workStartedAt)
                                .putLong(KEY_PROGRESS_BYTES, downloadedBytes)
                                .putLong(KEY_PROGRESS_TOTAL_BYTES, totalBytes)
                                .putLong(KEY_PROGRESS_SPEED_BPS, measuredSpeedBps)
                                .build()
                        )
                        lastProgressTimeMs = now
                        lastProgressBytes = downloadedBytes
                    }
                  }
                }
            )
            // A downloaded map-package ZIP is validated and installed in this same
            // work request. The package manager stages, verifies and atomically activates
            // it; the previously installed layer remains available if validation fails.
            val installedPackages = if (relativePath.endsWith(".zip", ignoreCase = true)) {
                // The notification must not sit frozen at the last
                // download percent while the package installs.
                if (!finished) runCatching {
                    NotificationManagerCompat.from(applicationContext).notify(
                        NOTIFICATION_ID,
                        buildNotification(
                            downloaded.bytesDownloaded, downloaded.bytesDownloaded,
                            STAGE_INSTALLING, 0L
                        )
                    )
                }
                setProgress(
                    Data.Builder()
                        .putString(KEY_PROGRESS_STAGE, STAGE_INSTALLING)
                        .putLong(KEY_PROGRESS_STARTED_AT, workStartedAt)
                        .putLong(KEY_PROGRESS_BYTES, downloaded.bytesDownloaded)
                        .putLong(KEY_PROGRESS_TOTAL_BYTES, downloaded.bytesDownloaded)
                        .build()
                )
                FileInputStream(canonicalDestination).use {
                    if (isCountryBundle) {
                        OfflineMapPackageManager(applicationContext).importCountryBundle(it, expectedRegion)
                    } else {
                        listOf(OfflineMapPackageManager(applicationContext).importPackage(it, expectedLayerType))
                    }
                }
            } else null

            // The verified package has been atomically installed in app-private storage.
            // Remove the downloaded ZIP to avoid retaining a second multi-gigabyte copy.
            val archiveCleaned = installedPackages != null && canonicalDestination.delete()

            // Publish a final 100% value only after any requested package installation succeeds.
            setProgress(
                Data.Builder()
                    .putLong(KEY_PROGRESS_STARTED_AT, workStartedAt)
                    .putLong(KEY_PROGRESS_BYTES, downloaded.bytesDownloaded)
                    .putLong(KEY_PROGRESS_TOTAL_BYTES, downloaded.bytesDownloaded)
                    .build()
            )
            Result.success(
                Data.Builder()
                    .putString(KEY_RESULT_PATH, relativePath)
                    .putLong(KEY_RESULT_STARTED_AT, workStartedAt)
                    .putLong(KEY_RESULT_BYTES, downloaded.bytesDownloaded)
                    .putString(KEY_RESULT_SHA256, downloaded.sha256)
                    .putBoolean(KEY_RESULT_ARCHIVE_CLEANED, archiveCleaned)
                    .apply {
                        installedPackages?.let { installed ->
                            putString(KEY_RESULT_PACKAGE_ID, installed.firstOrNull()?.packageId ?: "")
                            putString(KEY_RESULT_LAYER_TYPE, if (isCountryBundle) "country" else installed.firstOrNull()?.layerType ?: "")
                            putString(KEY_RESULT_REGION, installed.firstOrNull()?.region ?: expectedRegion)
                            putInt(KEY_RESULT_PACKAGE_COUNT, installed.size)
                        }
                    }
                    .build()
            )
        } catch (error: java.util.concurrent.CancellationException) {
            // Explicit cancel: partial segments stay for resume and
            // WorkManager must not retry a cancelled download.
            throw error
        } catch (error: IllegalArgumentException) {
            failure(error, workStartedAt)
        } catch (error: SecurityException) {
            failure(error, workStartedAt)
        } catch (error: Exception) {
            if (runAttemptCount < MAX_RETRIES) Result.retry() else failure(error, workStartedAt)
        } finally {
            // Completed, cancelled, retrying or finally failed: the
            // foreground notification must not linger with a spinner
            // after this attempt ends. A retry re-posts it when the
            // next attempt actually runs.
            finished = true
            clearNotification(applicationContext)
        }
    }

    private fun failure(error: Throwable, workStartedAt: Long): Result =
        Result.failure(
            Data.Builder()
                .putLong(KEY_RESULT_STARTED_AT, workStartedAt)
                .putString(KEY_RESULT_ERROR, (error.message ?: error.javaClass.simpleName).take(500))
                .build()
        )

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(0, -1, STAGE_DOWNLOADING)

    private fun foregroundInfo(bytes: Long, total: Long, stage: String): ForegroundInfo {
        val notification = buildNotification(bytes, total, stage, 0L)
        return if (Build.VERSION.SDK_INT >= 34) {
            ForegroundInfo(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(
        bytes: Long, total: Long, stage: String, speedBps: Long
    ): android.app.Notification {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "تنزيل حزم الخرائط",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val percent = if (total > 0) (bytes * 100 / total).toInt() else 0
        val speedText = if (speedBps > 0) {
            " • ${"%.1f".format(speedBps / 1048576.0)} MB/s"
        } else ""
        val text = if (stage == STAGE_INSTALLING) {
            "اكتمل التنزيل • جارٍ تثبيت الحزمة والتحقق منها..."
        } else if (total > 0) {
            "تم تنزيل ${bytes / (1024 * 1024)} من ${total / (1024 * 1024)} MB • $percent%$speedText"
        } else {
            "جارٍ تنزيل الحزمة في الخلفية..."
        }
        val uniqueName = inputData.getString(KEY_UNIQUE_NAME).orEmpty()
        val cancelIntent = PendingIntent.getBroadcast(
            applicationContext, uniqueName.hashCode(),
            Intent(applicationContext, DownloadCancelReceiver::class.java)
                .putExtra(DownloadCancelReceiver.EXTRA_UNIQUE_NAME, uniqueName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("مسجل الطريق • حزمة خرائط")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(if (total > 0 && stage != STAGE_INSTALLING) "$percent%" else null)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setProgress(
                100, percent.coerceIn(0, 100),
                total <= 0 || stage == STAGE_INSTALLING
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "إلغاء التنزيل", cancelIntent
            )
            .build()
    }

    companion object {
        const val KEY_SOURCE_URL = "source_url"
        const val KEY_RELATIVE_PATH = "relative_path"
        const val KEY_EXPECTED_SHA256 = "expected_sha256"
        const val KEY_EXPECTED_LAYER_TYPE = "expected_layer_type"
        const val KEY_COUNTRY_BUNDLE = "country_bundle"
        const val KEY_EXPECTED_REGION = "expected_region"
        const val KEY_RESULT_PACKAGE_COUNT = "result_package_count"
        const val KEY_RESULT_PATH = "result_path"
        const val KEY_RESULT_BYTES = "result_bytes"
        const val KEY_RESULT_SHA256 = "result_sha256"
        const val KEY_RESULT_ARCHIVE_CLEANED = "result_archive_cleaned"
        const val KEY_RESULT_PACKAGE_ID = "result_package_id"
        const val KEY_RESULT_LAYER_TYPE = "result_layer_type"
        const val KEY_RESULT_REGION = "result_region"
        const val KEY_RESULT_ERROR = "result_error"
        const val KEY_RESULT_STARTED_AT = "result_started_at"
        const val KEY_PROGRESS_STARTED_AT = "progress_started_at"
        const val KEY_PROGRESS_STAGE = "progress_stage"
        const val STAGE_DOWNLOADING = "downloading"
        const val STAGE_INSTALLING = "installing"
        const val KEY_PROGRESS_BYTES = "progress_bytes"
        const val KEY_PROGRESS_TOTAL_BYTES = "progress_total_bytes"
        const val KEY_PROGRESS_SPEED_BPS = "progress_speed_bps"
        const val KEY_UNIQUE_NAME = "unique_name"
        private const val CHANNEL_ID = "map-pack-download"
        private const val NOTIFICATION_ID = 4202

        /** Removes the pack-download foreground notification. */
        fun clearNotification(context: Context) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            }
        }

        const val TAG_OFFLINE_ASSET_DOWNLOAD = "offline-asset-download"
        const val TAG_LAYER_PREFIX = "offline-layer-"
        const val TAG_REQUESTED_AT_PREFIX = "offline-requested-at-"
        private const val DOWNLOAD_DIRECTORY = "offline-data"
        // Segment files persist between attempts, so a retry resumes only
        // missing bytes; more attempts let a stalled tail recover
        // without the user pressing download again.
        private const val MAX_RETRIES = 8
        // Matches the package manager's 2 GiB package plus 64 MiB wrapper allowance.
        private const val MAX_DOWNLOAD_BYTES = 2L * 1024 * 1024 * 1024 + 64L * 1024 * 1024
        private const val MAX_COUNTRY_DOWNLOAD_BYTES = 8L * 1024 * 1024 * 1024
        private val SUPPORTED_PACKAGE_LAYERS = setOf("road", "satellite", "hybrid", "terrain")
        private const val PROGRESS_MIN_INTERVAL_MS = 250L
        private const val PROGRESS_MIN_BYTES = 256L * 1024L
        private const val NOTIFICATION_MIN_INTERVAL_MS = 1_000L

        private fun isSafeHttpsSourceUrl(value: String): Boolean =
            runCatching {
                URL(value).let { url ->
                    url.protocol.equals("https", ignoreCase = true) &&
                        !url.host.isNullOrBlank() && url.userInfo == null
                }
            }.getOrDefault(false)

        /** Cancels the complete country-bundle download; partial
         *  segments stay on the phone and resume on the next start. */
        fun cancelCountryBundle(context: Context, region: String = "OM") {
            WorkManager.getInstance(context)
                .cancelUniqueWork("offline-country-bundle-$region")
        }

        /** Cancels one individual layer download, partial preserved. */
        fun cancelLayer(context: Context, layerType: String) {
            WorkManager.getInstance(context)
                .cancelUniqueWork("offline-asset-packages-$layerType.zip")
        }

        fun enqueueCountryBundle(
            context: Context,
            sourceUrl: String,
            sha256: String,
            relativePath: String = "packages/oman-country-bundle.zip",
            region: String = "OM"
        ) {
            require(isSafeHttpsSourceUrl(sourceUrl) && region.matches(Regex("[A-Z]{2}")) &&
                sha256.matches(Regex("[a-fA-F0-9]{64}")) &&
                relativePath.endsWith(".zip", ignoreCase = true)) {
                "Country bundle requires a trusted HTTPS URL, ISO alpha-2 region and pinned SHA-256"
            }
            val input = Data.Builder()
                .putString(KEY_SOURCE_URL, sourceUrl)
                .putString(KEY_RELATIVE_PATH, relativePath)
                .putString(KEY_EXPECTED_SHA256, sha256)
                .putBoolean(KEY_COUNTRY_BUNDLE, true)
                .putString(KEY_EXPECTED_REGION, region)
                .putString(KEY_UNIQUE_NAME, "offline-country-bundle-$region")
                .build()
            val request = OneTimeWorkRequestBuilder<OfflineAssetDownloadWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(TAG_OFFLINE_ASSET_DOWNLOAD)
                .addTag(TAG_LAYER_PREFIX + "country")
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                // Quick retry after a stall: WorkManager's minimum
                // backoff, linear, instead of 30 s exponential silence.
                // Partial segments stay, so only missing bytes resume.
                .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR, 10,
                    java.util.concurrent.TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                // KEEP: a second tap while this download runs must not
                // queue a duplicate that wastes the user's balance.
                "offline-country-bundle-$region", ExistingWorkPolicy.KEEP, request
            )
        }

        fun enqueue(
            context: Context,
            sourceUrl: String,
            relativePath: String,
            expectedSha256: String? = null,
            expectedLayerType: String? = null
        ) {
            require(isSafeHttpsSourceUrl(sourceUrl)) {
                "Offline asset downloads require a valid HTTPS URL without embedded credentials"
            }
            require(expectedLayerType == null ||
                (expectedLayerType in SUPPORTED_PACKAGE_LAYERS &&
                    relativePath.endsWith(".zip", ignoreCase = true) &&
                    expectedSha256?.matches(Regex("[a-fA-F0-9]{64}")) == true)) {
                "Package downloads require a supported layer type and a pinned SHA-256"
            }
            val input = Data.Builder()
                .putString(KEY_SOURCE_URL, sourceUrl)
                .putString(KEY_RELATIVE_PATH, relativePath)
                .apply {
                    putString(
                        KEY_UNIQUE_NAME,
                        "offline-asset-${relativePath.replace('/', '-')}"
                    )
                    if (expectedSha256 != null) putString(KEY_EXPECTED_SHA256, expectedSha256)
                    if (expectedLayerType != null) putString(KEY_EXPECTED_LAYER_TYPE, expectedLayerType)
                }
                .build()

            val requestedAt = System.currentTimeMillis()
            val request = OneTimeWorkRequestBuilder<OfflineAssetDownloadWorker>()
                .setInputData(input)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(TAG_OFFLINE_ASSET_DOWNLOAD)
                .addTag(TAG_REQUESTED_AT_PREFIX + requestedAt)
                .apply { expectedLayerType?.let { addTag(TAG_LAYER_PREFIX + it) } }
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.LINEAR,
                    10,
                    java.util.concurrent.TimeUnit.SECONDS
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                "offline-asset-${relativePath.replace('/', '-')}",
                // KEEP: repeated requests for the same destination while
                // one is running are duplicates, not new work.
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
