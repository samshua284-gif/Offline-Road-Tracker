package com.samshua.offlineroadtracker

import android.system.Os
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Fast, resumable download: large files are fetched over several parallel
 * byte-range connections (a single connection is throttled by many CDNs),
 * each segment resumes from its own length after an interruption instead of
 * restarting the whole file, buffers are large, and progress callbacks are
 * throttled. The destination is replaced atomically only after size and
 * optional SHA-256 verification. Call from a background worker/thread.
 */
object AtomicFileDownloader {
    data class Result(val file: File, val bytesDownloaded: Long, val sha256: String)

    private const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private const val PARALLEL_CONNECTIONS = 8
    private const val PARALLEL_MIN_BYTES = 8L * 1024 * 1024
    private const val BUFFER_BYTES = 256 * 1024
    private const val SEGMENT_ATTEMPTS = 6
    private const val PROGRESS_MIN_INTERVAL_MS = 250L

    @Throws(Exception::class)
    fun download(
        sourceUrl: String,
        destination: File,
        expectedSha256: String? = null,
        // Hilal: the complete pack stalled at 87% with speed 0 for
        // about a minute. A 60 s read timeout meant a dead connection
        // sat silent that long before retrying. Fifteen seconds of no
        // bytes now breaks the connection and the segment reconnects,
        // resuming only its missing bytes.
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 15_000,
        maxBytes: Long = Long.MAX_VALUE,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null,
        shouldContinue: () -> Boolean = { true }
    ): Result {
        require(isSafeHttpsUrl(sourceUrl)) { "A valid HTTPS URL without embedded credentials is required" }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) { "Timeouts must be positive" }
        require(maxBytes > 0L) { "Maximum download size must be positive" }
        expectedSha256?.let { require(it.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid SHA-256 digest" } }
        val parent = destination.absoluteFile.parentFile
            ?: throw IllegalArgumentException("Destination must have a parent directory")
        if (!parent.exists() && !parent.mkdirs()) throw IllegalStateException("Could not create destination directory")
        require(!destination.exists() || destination.isFile) { "Destination is not a regular file" }

        // Probe with a 1-byte range request: learns total size and range support.
        val probe = openFollowingRedirects(sourceUrl, connectTimeoutMs, readTimeoutMs, "bytes=0-0")
        val total: Long
        val rangesSupported: Boolean
        try {
            val range = probe.getHeaderField("Content-Range")
            if (probe.responseCode == 206 && range != null && range.contains('/')) {
                total = range.substringAfter('/').trim().toLongOrNull() ?: -1L
                rangesSupported = total > 0L
            } else {
                total = probe.contentLengthLong
                rangesSupported = false
            }
        } finally { probe.disconnect() }
        require(total < 0L || total <= maxBytes) { "Download exceeds the permitted file size" }

        val progress = ProgressReporter(total, onProgress)
        val segmentCount = if (rangesSupported && total >= PARALLEL_MIN_BYTES) PARALLEL_CONNECTIONS else 1
        // Deterministic segment files beside the destination: a retry or a
        // restarted worker resumes each segment where it stopped.
        val stamp = MessageDigest.getInstance("SHA-256")
            .digest((sourceUrl + "|" + total).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)
        val segments = (0 until segmentCount).map { i ->
            File(parent, ".${destination.name}.$stamp.seg$i.part")
        }
        val bounds = (0 until segmentCount).map { i ->
            if (segmentCount == 1) 0L to (if (total > 0) total - 1 else -1L)
            else {
                val size = total / segmentCount
                val start = i * size
                val end = if (i == segmentCount - 1) total - 1 else start + size - 1
                start to end
            }
        }
        // Drop stale segments of a different shape so resume never mixes files.
        segments.forEachIndexed { i, file ->
            val expected = if (bounds[i].second >= 0) bounds[i].second - bounds[i].first + 1 else -1L
            if (file.exists() && expected >= 0 && file.length() > expected) file.delete()
        }
        val alreadyHave = segments.sumOf { if (it.exists()) it.length() else 0L }
        progress.add(alreadyHave)

        val pool = Executors.newFixedThreadPool(segmentCount)
        try {
            val futures = segments.mapIndexed { i, file ->
                pool.submit(Callable {
                    downloadSegment(sourceUrl, file, bounds[i].first, bounds[i].second,
                        rangesSupported, connectTimeoutMs, readTimeoutMs, maxBytes, progress,
                        shouldContinue)
                })
            }
            try {
                futures.forEach { it.get() }
            } catch (error: java.util.concurrent.ExecutionException) {
                // Unwrap so an explicit cancel is not mistaken for a
                // retryable failure; segment files stay for resume.
                val cause = error.cause
                if (cause is java.util.concurrent.CancellationException) throw cause
                throw error
            }
        } finally { pool.shutdownNow() }

        // Assemble segments in order, hashing as we go, then atomic rename.
        val temporary = File.createTempFile(".${destination.name}.", ".part", parent)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var written = 0L
            BufferedOutputStream(FileOutputStream(temporary), BUFFER_BYTES).use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                for (segment in segments) {
                    segment.inputStream().buffered(BUFFER_BYTES).use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            written += count
                        }
                    }
                }
                output.flush()
            }
            if (total >= 0 && written != total) throw IllegalStateException("Incomplete download")
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && !actualSha256.equals(expectedSha256, true)) {
                segments.forEach { it.delete() }  // corrupt bytes must not resume
                throw SecurityException("Downloaded file SHA-256 mismatch")
            }
            Os.rename(temporary.absolutePath, destination.absolutePath)
            segments.forEach { it.delete() }
            progress.finish(written)
            return Result(destination, written, actualSha256)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private class ProgressReporter(
        private val total: Long,
        private val onProgress: ((Long, Long) -> Unit)?
    ) {
        private val done = AtomicLong(0L)
        private val lock = Any()
        private var lastSentMs = 0L
        private var lastSentValue = -1L
        fun add(bytes: Long) {
            // Hilal: the top notification counter did not advance.
            // Eight segment threads raced this throttle unsynchronised,
            // so bursts of callbacks passed together, Android dropped
            // the excess notification updates, and an older value could
            // overwrite a newer one, freezing the counter. One lock,
            // one monotonic value, at most one callback per interval.
            val value = done.addAndGet(bytes)
            synchronized(lock) {
                val now = System.currentTimeMillis()
                val shown = value.coerceAtMost(if (total > 0) total else value)
                if (onProgress != null && shown > lastSentValue &&
                    (now - lastSentMs >= PROGRESS_MIN_INTERVAL_MS ||
                        (total > 0 && value >= total))) {
                    lastSentMs = now
                    lastSentValue = shown
                    onProgress.invoke(shown, total)
                }
            }
        }
        fun finish(written: Long) {
            synchronized(lock) {
                lastSentValue = written
                onProgress?.invoke(written, if (total > 0) total else written)
            }
        }
    }

    private fun downloadSegment(
        sourceUrl: String, file: File, start: Long, end: Long, rangesSupported: Boolean,
        connectTimeoutMs: Int, readTimeoutMs: Int, maxBytes: Long, progress: ProgressReporter,
        shouldContinue: () -> Boolean
    ) {
        val expected = if (end >= 0) end - start + 1 else -1L
        var attempt = 0
        while (true) {
            attempt++
            val have = if (file.exists()) file.length() else 0L
            if (expected >= 0 && have >= expected) return
            try {
                val rangeHeader = when {
                    rangesSupported && end >= 0 -> "bytes=${start + have}-$end"
                    have > 0L -> "bytes=$have-"
                    else -> null
                }
                val connection = openFollowingRedirects(sourceUrl, connectTimeoutMs, readTimeoutMs, rangeHeader)
                try {
                    val status = connection.responseCode
                    if (status !in 200..299) throw IllegalStateException("Download failed with HTTP $status")
                    // Server ignored the range: restart this segment from zero.
                    val append = have > 0L && status == 206
                    if (have > 0L && !append) progress.add(-have)
                    var segmentBytes = if (append) have else 0L
                    connection.inputStream.buffered(BUFFER_BYTES).use { input ->
                        BufferedOutputStream(FileOutputStream(file, append), BUFFER_BYTES).use { output ->
                            val buffer = ByteArray(BUFFER_BYTES)
                            while (true) {
                                // Cooperative cancel: segment files stay
                                // on the phone, so resuming later only
                                // fetches the missing bytes.
                                if (!shouldContinue()) {
                                    throw java.util.concurrent.CancellationException(
                                        "Download cancelled"
                                    )
                                }
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(segmentBytes <= maxBytes - count) {
                                    "Download exceeds the permitted file size"
                                }
                                output.write(buffer, 0, count)
                                segmentBytes += count
                                progress.add(count.toLong())
                                if (expected >= 0 && segmentBytes >= expected) break
                            }
                            output.flush()
                        }
                    }
                } catch (error: Exception) {
                    connection.disconnect()
                    throw error
                }
                // Fully consumed stream: connection returns to the
                // keep-alive pool instead of a fresh TLS handshake.
                val nowHave = if (file.exists()) file.length() else 0L
                if (expected < 0 || nowHave >= expected) return
                if (attempt >= SEGMENT_ATTEMPTS) throw IllegalStateException("Incomplete download")
            } catch (error: java.util.concurrent.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (attempt >= SEGMENT_ATTEMPTS) throw error
                // Quick retry: short capped wait, then reconnect and
                // resume this segment from its saved length only.
                Thread.sleep(minOf(500L * attempt, 3_000L))
            }
        }
    }

    private fun openFollowingRedirects(
        sourceUrl: String, connectTimeoutMs: Int, readTimeoutMs: Int, rangeHeader: String?
    ): HttpURLConnection {
        var currentUrl = URL(sourceUrl)
        var redirectCount = 0
        while (true) {
            require(currentUrl.protocol.equals("https", ignoreCase = true)) { "Redirects must remain on HTTPS" }
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                instanceFollowRedirects = false
                requestMethod = "GET"
                setRequestProperty("Accept-Encoding", "identity")
                if (rangeHeader != null) setRequestProperty("Range", rangeHeader)
            }
            val status = connection.responseCode
            if (status in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                    ?: throw IllegalStateException("Redirect response has no Location")
                if (redirectCount >= MAX_REDIRECTS) throw IllegalStateException("Too many redirects")
                val nextUrl = URL(currentUrl, location)
                connection.disconnect()
                require(isSafeHttpsUrl(nextUrl)) {
                    "Redirects must use a valid HTTPS URL without embedded credentials"
                }
                currentUrl = nextUrl
                redirectCount++
                continue
            }
            return connection
        }
    }

    private fun isSafeHttpsUrl(value: String): Boolean =
        runCatching { isSafeHttpsUrl(URL(value)) }.getOrDefault(false)

    private fun isSafeHttpsUrl(url: URL): Boolean =
        url.protocol.equals("https", ignoreCase = true) &&
            !url.host.isNullOrBlank() && url.userInfo == null
}
