package com.samshua.offlineroadtracker

import android.system.Os
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads a file to a sibling temporary file and atomically replaces the destination
 * only after the response and optional SHA-256 digest have been verified.
 *
 * Call from a background worker/thread; this method performs blocking network I/O.
 */
object AtomicFileDownloader {
    data class Result(val file: File, val bytesDownloaded: Long, val sha256: String)

    @Throws(Exception::class)
    fun download(
        sourceUrl: String,
        destination: File,
        expectedSha256: String? = null,
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 60_000,
        maxBytes: Long = Long.MAX_VALUE,
        onProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ): Result {
        require(isSafeHttpsUrl(sourceUrl)) {
            "A valid HTTPS URL without embedded credentials is required"
        }
        require(connectTimeoutMs > 0 && readTimeoutMs > 0) {
            "Timeouts must be positive"
        }
        require(maxBytes > 0L) { "Maximum download size must be positive" }
        expectedSha256?.let {
            require(it.matches(Regex("[0-9a-fA-F]{64}"))) { "Invalid SHA-256 digest" }
        }

        val parent = destination.absoluteFile.parentFile
            ?: throw IllegalArgumentException("Destination must have a parent directory")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IllegalStateException("Could not create destination directory")
        }
        require(!destination.exists() || destination.isFile) {
            "Destination is not a regular file"
        }

        val temporary = File.createTempFile(".${destination.name}.", ".part", parent)
        var connection: HttpURLConnection? = null
        try {
            var currentUrl = URL(sourceUrl)
            var redirectCount = 0
            while (true) {
                require(currentUrl.protocol.equals("https", ignoreCase = true)) {
                    "Redirects must remain on HTTPS"
                }
                connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                }
                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect response has no Location")
                    if (redirectCount >= MAX_REDIRECTS) {
                        throw IllegalStateException("Too many redirects")
                    }
                    val nextUrl = URL(currentUrl, location)
                    connection.disconnect()
                    connection = null
                    require(isSafeHttpsUrl(nextUrl)) {
                        "Redirects must use a valid HTTPS URL without embedded credentials"
                    }
                    currentUrl = nextUrl
                    redirectCount++
                    continue
                }
                if (status !in 200..299) {
                    throw IllegalStateException("Download failed with HTTP $status")
                }
                break
            }

            val finalConnection = checkNotNull(connection)
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            val declaredLength = finalConnection.contentLengthLong
            require(declaredLength < 0L || declaredLength <= maxBytes) {
                "Download exceeds the permitted file size"
            }
            finalConnection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(downloaded <= maxBytes - count) {
                            "Download exceeds the permitted file size"
                        }
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        downloaded += count
                        onProgress?.invoke(downloaded, declaredLength)
                    }
                    output.fd.sync()
                }
            }

            if (declaredLength >= 0 && downloaded != declaredLength) {
                throw IllegalStateException("Incomplete download")
            }

            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (expectedSha256 != null && !actualSha256.equals(expectedSha256, true)) {
                throw SecurityException("Downloaded file SHA-256 mismatch")
            }

            // POSIX rename on the same filesystem atomically replaces an existing file.
            Os.rename(temporary.absolutePath, destination.absolutePath)
            return Result(destination, downloaded, actualSha256)
        } finally {
            connection?.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun isSafeHttpsUrl(value: String): Boolean =
        runCatching { isSafeHttpsUrl(URL(value)) }.getOrDefault(false)

    private fun isSafeHttpsUrl(url: URL): Boolean =
        url.protocol.equals("https", ignoreCase = true) &&
            !url.host.isNullOrBlank() && url.userInfo == null

    private const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
}
