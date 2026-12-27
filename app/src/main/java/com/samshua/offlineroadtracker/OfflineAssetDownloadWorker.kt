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

/**
 * Downloads verified offline assets into app-private storage.
 * Enqueue through enqueue() so the request always has a connected-network constraint
 * and a unique name per destination.
 */
class OfflineAssetDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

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
            setProgress(
                Data.Builder()
                    .putString(KEY_PROGRESS_STAGE, STAGE_DOWNLOADING)
                    .putLong(KEY_PROGRESS_STARTED_AT, workStartedAt)
                    .putLong(KEY_PROGRESS_BYTES, 0L)
                    .putLong(KEY_PROGRESS_TOTAL_BYTES, -1L)
                    .build()
            )
            val downloaded = AtomicFileDownloader.download(
                sourceUrl = sourceUrl,
                destination = canonicalDestination,
                expectedSha256 = expectedSha256,
                maxBytes = if (isCountryBundle) MAX_COUNTRY_DOWNLOAD_BYTES else MAX_DOWNLOAD_BYTES,
                shouldContinue = { !isStopped },
                onProgress = { downloadedBytes, totalBytes ->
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
            )
            // A downloaded map-package ZIP is validated and installed in this same
            // work request. The package manager stages, verifies and atomically activates
            // it; the previously installed layer remains available if validation fails.
            val installedPackages = if (relativePath.endsWith(".zip", ignoreCase = true)) {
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
        }
    }

    private fun failure(error: Throwable, workStartedAt: Long): Result =
        Result.failure(
            Data.Builder()
                .putLong(KEY_RESULT_STARTED_AT, workStartedAt)
                .putString(KEY_RESULT_ERROR, (error.message ?: error.javaClass.simpleName).take(500))
                .build()
        )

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

        const val TAG_OFFLINE_ASSET_DOWNLOAD = "offline-asset-download"
        const val TAG_LAYER_PREFIX = "offline-layer-"
        const val TAG_REQUESTED_AT_PREFIX = "offline-requested-at-"
        private const val DOWNLOAD_DIRECTORY = "offline-data"
        private const val MAX_RETRIES = 4
        // Matches the package manager's 2 GiB package plus 64 MiB wrapper allowance.
        private const val MAX_DOWNLOAD_BYTES = 2L * 1024 * 1024 * 1024 + 64L * 1024 * 1024
        private const val MAX_COUNTRY_DOWNLOAD_BYTES = 8L * 1024 * 1024 * 1024
        private val SUPPORTED_PACKAGE_LAYERS = setOf("road", "satellite", "hybrid", "terrain")
        private const val PROGRESS_MIN_INTERVAL_MS = 250L
        private const val PROGRESS_MIN_BYTES = 256L * 1024L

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
                .build()
            val request = OneTimeWorkRequestBuilder<OfflineAssetDownloadWorker>()
                .setInputData(input)
                .addTag(TAG_OFFLINE_ASSET_DOWNLOAD)
                .addTag(TAG_LAYER_PREFIX + "country")
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 30,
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
                    if (expectedSha256 != null) putString(KEY_EXPECTED_SHA256, expectedSha256)
                    if (expectedLayerType != null) putString(KEY_EXPECTED_LAYER_TYPE, expectedLayerType)
                }
                .build()

            val requestedAt = System.currentTimeMillis()
            val request = OneTimeWorkRequestBuilder<OfflineAssetDownloadWorker>()
                .setInputData(input)
                .addTag(TAG_OFFLINE_ASSET_DOWNLOAD)
                .addTag(TAG_REQUESTED_AT_PREFIX + requestedAt)
                .apply { expectedLayerType?.let { addTag(TAG_LAYER_PREFIX + it) } }
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .setBackoffCriteria(
                    androidx.work.BackoffPolicy.EXPONENTIAL,
                    30,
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
