package com.samshua.offlineroadtracker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Foreground service owning a clear-area download, so leaving the
 * app for chat, switching apps or turning the screen off does not
 * stop it. The request is persisted: if Android kills the process,
 * the sticky restart (or the next app open) resumes the same square
 * and the manager fetches only the tiles still missing, never
 * restarting from zero. A failed pass retries automatically with
 * growing backoff instead of asking the user to press again; only
 * the explicit cancel (button or notification action) stops it.
 */
class ClearAreaDownloadService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var retryAttempt = 0
    private var retryRunnable: Runnable? = null
    private var active = false
    @Volatile private var terminal = false
    private val notifyLock = Any()
    private var lastNotifiedPercent = -1
    private var lastNotifiedMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                retryRunnable?.let { handler.removeCallbacks(it) }
                retryRunnable = null
                clearPending(this)
                ClearAreaImageryManager(this).cancelDownload()
                if (!ClearAreaImageryManager.downloadRunning) {
                    finishAndClearNotification()
                }
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val west = intent.getDoubleExtra(EXTRA_WEST, Double.NaN)
                val south = intent.getDoubleExtra(EXTRA_SOUTH, Double.NaN)
                val east = intent.getDoubleExtra(EXTRA_EAST, Double.NaN)
                val north = intent.getDoubleExtra(EXTRA_NORTH, Double.NaN)
                val zoom = intent.getDoubleExtra(EXTRA_ZOOM, Double.NaN)
                if (listOf(west, south, east, north).any { it.isNaN() }) {
                    finishAndClearNotification()
                    return START_NOT_STICKY
                }
                savePending(this, west, south, east, north, zoom)
                retryAttempt = 0
                startDownload(west, south, east, north, zoom)
            }
            else -> {
                // Sticky restart after process death: resume the
                // persisted square, missing tiles only.
                val pending = loadPending(this)
                if (pending == null) {
                    finishAndClearNotification()
                    return START_NOT_STICKY
                }
                startDownload(
                    pending[0], pending[1], pending[2], pending[3], pending[4]
                )
            }
        }
        return START_STICKY
    }

    private fun startDownload(
        west: Double, south: Double, east: Double, north: Double, zoom: Double
    ) {
        terminal = false
        startForegroundCompat(buildNotification("جارٍ تنزيل المنطقة الواضحة...", 0, true))
        if (active || ClearAreaImageryManager.downloadRunning) return
        active = true
        ClearAreaImageryManager(this).downloadBounds(
            west = west, south = south, east = east, north = north,
            cameraZoom = zoom.takeUnless { it.isNaN() },
            onProgress = { done, total, bytes, speed ->
                // Same counter freeze as the pack notification:
                // tile threads reported together and Android dropped
                // the excess updates. At most one update a second,
                // and whenever the percent changes, with the percent
                // written in the text beside the counter.
                val percent = if (total > 0) done * 100 / total else 0
                val now = android.os.SystemClock.elapsedRealtime()
                val shouldNotify = synchronized(notifyLock) {
                    if (percent != lastNotifiedPercent ||
                        now - lastNotifiedMs >= 1_000L ||
                        (total > 0 && done >= total)) {
                        lastNotifiedPercent = percent
                        lastNotifiedMs = now
                        true
                    } else false
                }
                if (shouldNotify) notify(
                    buildNotification(
                        "تم تنزيل $done من $total بلاطة • $percent% • " +
                            "${bytes / (1024 * 1024)} MB • " +
                            "${"%.1f".format(speed / 1048576.0)} MB/s",
                        percent, true
                    )
                )
            },
            onDone = { area ->
                active = false
                clearPending(this)
                ClearAreaImageryManager.downloadStatus =
                    "اكتمل المربع الواضح • ${area.tileCount} بلاطة • دون إنترنت الآن"
                finishAndClearNotification()
            },
            onError = { message ->
                active = false
                if (ClearAreaImageryManager.downloadCancelled) {
                    clearPending(this)
                    ClearAreaImageryManager.downloadStatus =
                        "أُلغي التنزيل؛ الجزء المنزّل محفوظ للاستئناف"
                    finishAndClearNotification()
                } else {
                    // Auto-resume: partial tiles stay, only the
                    // missing ones fetch on the next attempt, with
                    // growing backoff so a throttling server rests.
                    retryAttempt++
                    val waitSeconds = when (retryAttempt) {
                        1 -> 30L; 2 -> 60L; 3 -> 120L; else -> 300L
                    }
                    ClearAreaImageryManager.downloadStatus =
                        "تعذر إكمال بعض البلاطات؛ المنطقة الجزئية محفوظة، " +
                            "وسيُستأنف الناقص تلقائيًا بعد $waitSeconds ثانية دون ضغط منك."
                    notify(
                        buildNotification(
                            "المنطقة الجزئية محفوظة؛ استئناف تلقائي للناقص بعد $waitSeconds ثانية",
                            (ClearAreaImageryManager.downloadProgress * 100).toInt(), true
                        )
                    )
                    val runnable = Runnable {
                        retryRunnable = null
                        if (loadPending(this) != null) {
                            startDownload(west, south, east, north, zoom)
                        }
                    }
                    retryRunnable = runnable
                    handler.postDelayed(runnable, waitSeconds * 1000)
                }
            }
        )
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID, notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notify(notification: Notification) {
        if (terminal) return
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification)
    }

    /**
     * Terminal state (completed, cancelled or nothing to resume):
     * the foreground service stops and its notification is removed
     * at once, never detached to linger with a download spinner
     * after the download has finished.
     */
    private fun finishAndClearNotification() {
        terminal = true
        retryRunnable?.let { handler.removeCallbacks(it) }
        retryRunnable = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "تنزيل المناطق الواضحة",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "تقدم تنزيل مربع التحديد في الخلفية" }
            )
        }
    }

    private fun buildNotification(text: String, percent: Int, ongoing: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("مسجل الطريق • منطقة واضحة")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText("$percent%")
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setShowWhen(false)
            .setContentIntent(openIntent)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(100, percent.coerceIn(0, 100), false)
        if (ongoing) {
            val cancelIntent = PendingIntent.getService(
                this, 1,
                Intent(this, ClearAreaDownloadService::class.java)
                    .setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "إلغاء التنزيل", cancelIntent
            )
        }
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "clear-area-download"
        private const val NOTIFICATION_ID = 4201
        private const val ACTION_START = "clear-area-download-start"
        private const val ACTION_CANCEL = "clear-area-download-cancel"
        private const val EXTRA_WEST = "west"
        private const val EXTRA_SOUTH = "south"
        private const val EXTRA_EAST = "east"
        private const val EXTRA_NORTH = "north"
        private const val EXTRA_ZOOM = "zoom"
        private const val PREFS = "clear_area_download"

        fun start(
            context: Context, west: Double, south: Double,
            east: Double, north: Double, zoom: Double? = null
        ) {
            val intent = Intent(context, ClearAreaDownloadService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_WEST, west).putExtra(EXTRA_SOUTH, south)
                .putExtra(EXTRA_EAST, east).putExtra(EXTRA_NORTH, north)
                .putExtra(EXTRA_ZOOM, zoom ?: Double.NaN)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            context.startService(
                Intent(context, ClearAreaDownloadService::class.java)
                    .setAction(ACTION_CANCEL)
            )
        }

        /** Resume a persisted download when the app reopens. */
        fun resumeIfPending(context: Context): Boolean {
            if (loadPending(context) == null) {
                // No download pending: clear any notification left
                // over from a finished download.
                if (!ClearAreaImageryManager.downloadRunning) {
                    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
                }
                return false
            }
            if (ClearAreaImageryManager.downloadRunning) return true
            ContextCompat.startForegroundService(
                context, Intent(context, ClearAreaDownloadService::class.java)
            )
            return true
        }

        fun hasPending(context: Context): Boolean = loadPending(context) != null

        private fun savePending(
            context: Context, west: Double, south: Double,
            east: Double, north: Double, zoom: Double
        ) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("bounds", "$west,$south,$east,$north,$zoom")
                .apply()
        }

        private fun loadPending(context: Context): DoubleArray? {
            val raw = context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("bounds", null) ?: return null
            val parts = raw.split(",").mapNotNull { it.toDoubleOrNull() }
            return if (parts.size == 5) parts.toDoubleArray() else null
        }

        private fun clearPending(context: Context) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .remove("bounds").apply()
        }
    }
}
