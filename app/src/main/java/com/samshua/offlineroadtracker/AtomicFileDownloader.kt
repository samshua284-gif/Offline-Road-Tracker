package com.samshua.offlineroadtracker

import android.system.Os
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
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
    // Consecutive failures with no meaningful progress. A segment that
    // keeps advancing resets this count, so a long download is never
    // abandoned merely for having reconnected several times.
    private const val SEGMENT_ATTEMPTS = 12
    private const val PROGRESS_MIN_INTERVAL_MS = 250L
    // Hilal: the complete pack sat at 87% (1292/1475 MB, speed 0):
    // seven of eight segments were done and the last connection was
    // dead or trickling, so the 15 s read timeout never fired. A
    // segment that gains less than 256 KiB in 20 s is disconnected
    // and reconnected for its missing bytes only.
    private const val STALL_WINDOW_MS = 20_000L
    private const val STALL_MEANINGFUL_BYTES = 256L * 1024L
    private const val PROGRESS_RESET_BYTES = 1024L * 1024L
    private const val WATCHDOG_INTERVAL_MS = 5_000L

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

        val states = segments.map { SegmentState() }
        val pool = Executors.newFixedThreadPool(segmentCount)
        val watchdog = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "pack-download-watchdog").apply { isDaemon = true }
        }
        try {
            // One watchdog owns stall detection, prompt cancel of a
            // blocked read, and the progress heartbeat that lets the
            // shown speed fall honestly to zero instead of freezing.
            watchdog.scheduleAtFixedRate({
                progress.heartbeat()
                states.forEach { state ->
                    if (!shouldContinue() || state.stalled(System.currentTimeMillis())) {
                        state.abort()
                    }
                }
            }, WATCHDOG_INTERVAL_MS, WATCHDOG_INTERVAL_MS, TimeUnit.MILLISECONDS)
            val completion = ExecutorCompletionService<Unit>(pool)
            val futures = segments.mapIndexed { i, file ->
                completion.submit(Callable {
                    downloadSegment(sourceUrl, file, bounds[i].first, bounds[i].second,
                        rangesSupported, connectTimeoutMs, readTimeoutMs, maxBytes, progress,
                        shouldContinue, states[i])
                })
            }
            try {
                repeat(segmentCount) { completion.take().get() }
            } catch (error: java.util.concurrent.ExecutionException) {
                // Unwrap so an explicit cancel is not mistaken for a
                // retryable failure; segment files stay for resume.
                // Stop sibling segments at once instead of waiting on
                // each in turn while one has already failed.
                states.forEach { it.abort() }
                futures.forEach { it.cancel(true) }
                val cause = error.cause
                if (cause is java.util.concurrent.CancellationException) throw cause
                throw error
            }
        } finally {
            watchdog.shutdownNow()
            pool.shutdownNow()
        }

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
        fun heartbeat() {
            synchronized(lock) {
                val shown = done.get().coerceAtMost(if (total > 0) total else done.get())
                lastSentMs = System.currentTimeMillis()
                lastSentValue = shown
                onProgress?.invoke(shown, total)
            }
        }
        fun finish(written: Long) {
            synchronized(lock) {
                lastSentValue = written
                onProgress?.invoke(written, if (total > 0) total else written)
            }
        }
    }

    private class RetryableHttpException(val retryAfterMs: Long, status: Int) :
        IllegalStateException("Download failed with HTTP $status")

    private class SegmentState {
        @Volatile var connection: HttpURLConnection? = null
        @Volatile private var meaningfulBytes = 0L
        @Volatile private var meaningfulAtMs = System.currentTimeMillis()
        @Volatile var complete = false

        fun beginAttempt(have: Long) {
            meaningfulBytes = have
            meaningfulAtMs = System.currentTimeMillis()
        }
        fun record(segmentBytes: Long) {
            if (segmentBytes - meaningfulBytes >= STALL_MEANINGFUL_BYTES) {
                meaningfulBytes = segmentBytes
                meaningfulAtMs = System.currentTimeMillis()
            }
        }
        fun touch() { meaningfulAtMs = System.currentTimeMillis() }
        fun stalled(nowMs: Long): Boolean =
            !complete && connection != null && nowMs - meaningfulAtMs >= STALL_WINDOW_MS
        fun abort() { runCatching { connection?.disconnect() } }
    }

    private fun downloadSegment(
        sourceUrl: String, file: File, start: Long, end: Long, rangesSupported: Boolean,
        connectTimeoutMs: Int, readTimeoutMs: Int, maxBytes: Long, progress: ProgressReporter,
        shouldContinue: () -> Boolean, state: SegmentState
    ) {
        val expected = if (end >= 0) end - start + 1 else -1L
        var failuresWithoutProgress = 0
        while (true) {
            val have = if (file.exists()) file.length() else 0L
            if (expected >= 0 && have >= expected) { state.complete = true; return }
            if (!shouldContinue()) {
                throw java.util.concurrent.CancellationException("Download cancelled")
            }
            state.beginAttempt(have)
            try {
                val requestedStart = (if (rangesSupported) start else 0L) + have
                val rangeHeader = when {
                    rangesSupported && end >= 0 -> "bytes=$requestedStart-$end"
                    have > 0L -> "bytes=$have-"
                    else -> null
                }
                val connection = openFollowingRedirects(
                    sourceUrl, connectTimeoutMs, readTimeoutMs, rangeHeader
                ) { state.connection = it }
                try {
                    val status = connection.responseCode
                    if (status == 429 || status == 503) {
                        val retryAfterSec = connection.getHeaderField("Retry-After")
                            ?.trim()?.toLongOrNull() ?: 5L
                        throw RetryableHttpException(
                            retryAfterSec.coerceIn(1L, 60L) * 1_000L, status
                        )
                    }
                    if (status !in 200..299) {
                        throw IllegalStateException("Download failed with HTTP $status")
                    }
                    if (status == 206) {
                        // Never append bytes from the wrong offset: a
                        // mismatched Content-Range would corrupt the
                        // segment silently and only fail the final hash.
                        val contentRange = connection.getHeaderField("Content-Range")
                        val rangeStart = contentRange
                            ?.substringAfter("bytes", "")?.trim()
                            ?.substringBefore('-')?.trim()?.toLongOrNull()
                        if (rangeStart != null && rangeStart != requestedStart) {
                            throw IllegalStateException(
                                "Download range mismatch: $rangeStart != $requestedStart"
                            )
                        }
                    }
                    var segmentBytes = have
                    connection.inputStream.buffered(BUFFER_BYTES).use { input ->
                        if (status == 200 && requestedStart > 0L) {
                            // Server ignored the range and sent the file
                            // from byte zero. Skip what is already on
                            // the phone instead of truncating the
                            // segment and downloading it again.
                            skipFully(input, requestedStart, shouldContinue, state)
                        }
                        BufferedOutputStream(
                            FileOutputStream(file, have > 0L), BUFFER_BYTES
                        ).use { output ->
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
                                state.record(segmentBytes)
                                progress.add(count.toLong())
                                if (expected >= 0 && segmentBytes >= expected) break
                            }
                            output.flush()
                        }
                    }
                } catch (error: Exception) {
                    connection.disconnect()
                    throw error
                } finally {
                    if (state.connection === connection) state.connection = null
                }
                // Fully consumed stream: connection returns to the
                // keep-alive pool instead of a fresh TLS handshake.
                val nowHave = if (file.exists()) file.length() else 0L
                if (expected < 0 || nowHave >= expected) { state.complete = true; return }
                // Stream ended early: count it as a failure only when
                // it brought no meaningful progress.
                failuresWithoutProgress =
                    if (nowHave - have >= PROGRESS_RESET_BYTES) 0
                    else failuresWithoutProgress + 1
                if (failuresWithoutProgress >= SEGMENT_ATTEMPTS) {
                    throw IllegalStateException("Incomplete download")
                }
                Thread.sleep(minOf(500L * maxOf(1, failuresWithoutProgress), 5_000L))
            } catch (error: java.util.concurrent.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!shouldContinue()) {
                    throw java.util.concurrent.CancellationException("Download cancelled")
                }
                val nowHave = if (file.exists()) file.length() else 0L
                failuresWithoutProgress =
                    if (nowHave - have >= PROGRESS_RESET_BYTES) 0
                    else failuresWithoutProgress + 1
                if (failuresWithoutProgress >= SEGMENT_ATTEMPTS) throw error
                // Reconnect and resume this segment from its saved
                // length only; completed segments are never refetched.
                val waitMs = if (error is RetryableHttpException) error.retryAfterMs
                    else minOf(500L * maxOf(1, failuresWithoutProgress), 5_000L)
                Thread.sleep(waitMs)
            }
        }
    }

    private fun skipFully(
        input: java.io.InputStream, bytes: Long,
        shouldContinue: () -> Boolean, state: SegmentState
    ) {
        var remaining = bytes
        val buffer = ByteArray(BUFFER_BYTES)
        while (remaining > 0L) {
            if (!shouldContinue()) {
                throw java.util.concurrent.CancellationException("Download cancelled")
            }
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (count < 0) throw IllegalStateException("Incomplete download while skipping")
            remaining -= count
            state.touch()
        }
    }

    private fun openFollowingRedirects(
        sourceUrl: String, connectTimeoutMs: Int, readTimeoutMs: Int, rangeHeader: String?,
        onConnection: ((HttpURLConnection) -> Unit)? = null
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
            // Register before connecting so the watchdog can abort a
            // connection that stalls before the first byte arrives.
            onConnection?.invoke(connection)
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
