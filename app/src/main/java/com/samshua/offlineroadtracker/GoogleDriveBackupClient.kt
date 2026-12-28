package com.samshua.offlineroadtracker

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Optional Google Drive backup in the hidden application-data folder.
 * Only the drive.appdata scope is requested, so the app cannot see the
 * user's other Drive files. The access token is used for one operation
 * and is never stored or logged. Android OAuth is matched by package name
 * and signing-certificate SHA-1; there is no client secret in the app.
 */
internal class GoogleDriveBackupClient(context: Context) {
    private val appContext = context.applicationContext
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    companion object {
        const val DRIVE_APPDATA_SCOPE =
            "https://www.googleapis.com/auth/drive.appdata"
        const val BACKUP_FILE_NAME = "offline-road-tracker-backup-v1.json"
        private const val DRIVE_FILES_URL =
            "https://www.googleapis.com/drive/v3/files"
        private const val DRIVE_UPLOAD_URL =
            "https://www.googleapis.com/upload/drive/v3/files"
        private const val DRIVE_ABOUT_URL =
            "https://www.googleapis.com/drive/v3/about"
    }

    fun authorize(
        activity: Activity,
        onToken: (String) -> Unit,
        onResolution: (PendingIntent) -> Unit,
        onError: (String) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE)))
            .build()
        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                val pendingIntent = result.pendingIntent
                val token = result.accessToken
                when {
                    result.hasResolution() && pendingIntent != null ->
                        onResolution(pendingIntent)
                    !token.isNullOrBlank() -> onToken(token)
                    else -> onError(setupMessage())
                }
            }
            .addOnFailureListener { error ->
                onError(authorizationError(error))
            }
    }

    fun authorizationResult(
        activity: Activity,
        data: Intent?,
        onToken: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (data == null) {
            onError("أُلغي اختيار حساب Google؛ لم يتم تغيير أي بيانات")
            return
        }
        runCatching {
            Identity.getAuthorizationClient(activity)
                .getAuthorizationResultFromIntent(data)
        }.fold(
            onSuccess = { result ->
                val token = result.accessToken
                if (token.isNullOrBlank()) onError(setupMessage())
                else onToken(token)
            },
            onFailure = { error -> onError(authorizationError(error)) }
        )
    }

    /**
     * Blocking; call from a background thread. Returns the connected
     * account email for display only, using the same drive.appdata token:
     * no email/profile scope is requested and no other Drive file is read.
     * Any failure returns null so a successful backup/restore never fails
     * merely because Google did not return the address.
     */
    fun connectedAccountEmail(accessToken: String): String? = runCatching {
        val request = Request.Builder()
            .url("$DRIVE_ABOUT_URL?fields=user(emailAddress)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@runCatching null
            val email = JSONObject(response.body?.string().orEmpty())
                .optJSONObject("user")
                ?.optString("emailAddress")
                ?.trim()
                .orEmpty()
            email.takeIf {
                it.length in 3..254 && it.count { c -> c == '@' } == 1 &&
                    it.none { c -> c.isWhitespace() } &&
                    it.substringAfter('@').contains('.')
            }
        }
    }.getOrNull()

    /** Blocking; call from a background thread. Returns Drive modified time. */
    fun upload(accessToken: String, backupJson: String): String {
        val existing = findBackup(accessToken)
        val boundary = "offline-road-tracker-" + System.currentTimeMillis()
        val metadata = JSONObject()
            .put("name", BACKUP_FILE_NAME)
            .put("mimeType", "application/json")
        if (existing == null) {
            metadata.put(
                "parents",
                org.json.JSONArray().put("appDataFolder")
            )
        }
        val bodyText = buildString {
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(metadata.toString()).append("\r\n")
            append("--").append(boundary).append("\r\n")
            append("Content-Type: application/json; charset=UTF-8\r\n\r\n")
            append(backupJson).append("\r\n")
            append("--").append(boundary).append("--\r\n")
        }
        val url = if (existing == null) {
            "$DRIVE_UPLOAD_URL?uploadType=multipart" +
                "&fields=id,name,modifiedTime,size"
        } else {
            "$DRIVE_UPLOAD_URL/${existing.first}?uploadType=multipart" +
                "&fields=id,name,modifiedTime,size"
        }
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .method(
                if (existing == null) "POST" else "PATCH",
                bodyText.toRequestBody(
                    "multipart/related; boundary=$boundary".toMediaType()
                )
            )
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw driveError(response.code, text)
            return JSONObject(text).optString("modifiedTime")
        }
    }

    /** Blocking; call from a background thread. */
    fun download(accessToken: String): ByteArray {
        val existing = findBackup(accessToken)
            ?: throw IllegalStateException(
                "لا توجد نسخة احتياطية لهذا التطبيق في حساب Google المختار"
            )
        val request = Request.Builder()
            .url("$DRIVE_FILES_URL/${existing.first}?alt=media")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw driveError(response.code, response.body?.string().orEmpty())
            }
            val body = response.body
                ?: throw IllegalStateException("وصلت نسخة Google Drive فارغة")
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    require(output.size() <= BackupManager.MAX_BACKUP_BYTES) {
                        "نسخة Google Drive أكبر من الحد المسموح"
                    }
                }
            }
            return output.toByteArray()
        }
    }

    private fun findBackup(accessToken: String): Pair<String, String>? {
        val query = URLEncoder.encode(
            "name = '$BACKUP_FILE_NAME' and trashed = false",
            "UTF-8"
        )
        val url = "$DRIVE_FILES_URL?spaces=appDataFolder&q=$query" +
            "&fields=files(id,name,modifiedTime,size)" +
            "&orderBy=modifiedTime%20desc&pageSize=10"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw driveError(response.code, text)
            val files = JSONObject(text).optJSONArray("files")
                ?: return null
            if (files.length() == 0) return null
            val newest = files.getJSONObject(0)
            return newest.getString("id") to newest.optString("modifiedTime")
        }
    }

    private fun driveError(code: Int, body: String): IllegalStateException {
        val detail = runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")
        }.getOrNull().orEmpty()
        return IllegalStateException(
            when (code) {
                401, 403 -> setupMessage() +
                    if (detail.isBlank()) "" else " ($detail)"
                404 -> "لم يعثر Google Drive على النسخة الاحتياطية"
                429 -> "Google Drive مشغول الآن؛ حاول لاحقًا"
                in 500..599 -> "تعذر الاتصال بخدمة Google Drive الآن"
                else -> "رفض Google Drive العملية (رمز $code)" +
                    if (detail.isBlank()) "" else ": $detail"
            }
        )
    }

    private fun authorizationError(error: Throwable): String {
        val message = error.message.orEmpty()
        return if (
            message.contains("10") ||
            message.contains("developer", ignoreCase = true) ||
            message.contains("not configured", ignoreCase = true) ||
            message.contains("unknown", ignoreCase = true)
        ) {
            setupMessage()
        } else {
            "تعذر تفويض Google Drive: " +
                message.ifBlank { "أُلغي الاختيار أو لا توجد خدمة Google" }
        }
    }

    fun setupMessage(): String =
        "Google Drive غير مهيأ بعد لهذا التوقيع. يحتاج مالك التطبيق إلى " +
            "تفعيل Drive API وإنشاء عميل OAuth لأندرويد بالحزمة " +
            appContext.packageName +
            " وبصمة SHA-1 لشهادة التوقيع الثابتة، مع نطاق drive.appdata فقط. " +
            "النسخ بملف يعمل الآن دون حساب."

    fun signingSha1(): String = runCatching {
        val packageManager = appContext.packageManager
        val signatureBytes: ByteArray = if (Build.VERSION.SDK_INT >= 28) {
            val info = packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            info.signingInfo?.apkContentsSigners
                ?.firstOrNull()?.toByteArray()
                ?: throw IllegalStateException("لا توجد شهادة توقيع")
        } else {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_SIGNATURES
            )
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
                ?: throw IllegalStateException("لا توجد شهادة توقيع")
        }
        MessageDigest.getInstance("SHA-1")
            .digest(signatureBytes)
            .joinToString(":") { "%02X".format(it) }
    }.getOrDefault("غير متاحة")
}
