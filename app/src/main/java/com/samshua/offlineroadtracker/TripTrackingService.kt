package com.samshua.offlineroadtracker

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TripTrackingService : Service(), LocationListener {
    private lateinit var locationManager: LocationManager
    private var previousLocation: Location? = null
    // Same stable-fix gate as return/direction: a stale, coarse or
    // impossible-jump fix never moves the recording dot or line.
    private val locationFilter = StableLocationFilter()
    // Still gate for the stored route: standing jitter stores
    // no second point and counts no distance (Hilal screenshot
    // 2026-12-31: a blue tail appeared though he did not move).
    private val movementGate = StationaryMovementGate()
    private var lastRouteSaveAt = 0L
    private var profile: RecordingAccuracy = RecordingAccuracy.BALANCED

    private fun loadProfile(): RecordingAccuracy {
        profile = RecordingAccuracy.fromId(
            getSharedPreferences(RecordingAccuracy.PREFS, MODE_PRIVATE)
                .getString(RecordingAccuracy.KEY, null)
        )
        return profile
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                // Hilal: pause beside stop. GPS listening stops, the
                // duration freezes (pause time is subtracted), distance
                // cannot grow, and the last point is dropped so resume
                // never adds the jump travelled while paused.
                val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                if (prefs.getBoolean("active", false) &&
                    !prefs.getBoolean("paused", false)
                ) {
                    try { locationManager.removeUpdates(this) } catch (_: Exception) { }
                    previousLocation = null; locationFilter.reset(); movementGate.reset()
                    prefs.edit().putBoolean("paused", true)
                        .putLong("pause_started_at", System.currentTimeMillis())
                        .putFloat("speed_kmh", 0f).apply()
                    startForeground(NOTIFICATION_ID, buildNotification(paused = true))
                }
            }
            ACTION_RESUME -> {
                val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                if (prefs.getBoolean("active", false) &&
                    prefs.getBoolean("paused", false)
                ) {
                    val pauseStartedAt = prefs.getLong("pause_started_at", 0L)
                    val pausedTotal = prefs.getLong("paused_total_ms", 0L) +
                        if (pauseStartedAt > 0L) {
                            (System.currentTimeMillis() - pauseStartedAt)
                                .coerceAtLeast(0L)
                        } else 0L
                    previousLocation = null; locationFilter.reset(); movementGate.reset()
                    prefs.edit().putBoolean("paused", false)
                        .putLong("paused_total_ms", pausedTotal)
                        .putLong("pause_started_at", 0L).apply()
                    startForeground(NOTIFICATION_ID, buildNotification())
                    requestGpsUpdates()
                }
            }
            ACTION_UPDATE_PROFILE -> {
                // Accuracy changed mid-recording: re-request GPS updates with
                // the new real interval/distance immediately. While
                // paused nothing listens until resume.
                val livePrefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                if (livePrefs.getBoolean("active", false) &&
                    !livePrefs.getBoolean("paused", false)
                ) {
                    try { locationManager.removeUpdates(this) } catch (_: Exception) { }
                    requestGpsUpdates()
                }
            }
            ACTION_STOP -> {
                finishTrip(intent.getStringExtra(EXTRA_ROUTE_NAME)?.trim().orEmpty(),
                    intent.getStringExtra(EXTRA_ROUTE_MODE).orEmpty())
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCARD -> {
                // Hilal: delete beside save in the stop dialog.
                // Recording stops and the unsaved line and its data
                // are deleted; nothing enters the saved routes.
                discardTrip()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                if (intent?.action == ACTION_START) {
                    prefs.edit().putBoolean("active", true)
                        .putBoolean("paused", false)
                        .putLong("paused_total_ms", 0L)
                        .putLong("pause_started_at", 0L)
                        .putLong("started_at", System.currentTimeMillis())
                        .putFloat("distance_meters", 0f).putFloat("speed_kmh", 0f)
                        .remove("current_lat").remove("current_lon")
                        .putString("route_points", "[]").apply()
                    previousLocation = null; locationFilter.reset(); movementGate.reset()
                } else if (!prefs.getBoolean("active", false)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val pausedNow = prefs.getBoolean("paused", false)
                startForeground(NOTIFICATION_ID, buildNotification(paused = pausedNow))
                if (!pausedNow) requestGpsUpdates()
            }
        }
        return START_STICKY
    }

    private fun requestGpsUpdates() {
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).apply()
            stopForeground(true); stopSelf(); return
        }
        try {
            val active = loadProfile()
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, active.intervalMs, active.minDistanceMeters, this
            )
        } catch (_: Exception) {
            getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).apply()
            stopForeground(true); stopSelf()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                .getBoolean("paused", false)
        ) return
        // Publish the real measured accuracy radius even for a rejected
        // fix, so the interface shows measurement, not a decorative
        // label; but the dot itself moves only on an accepted stable
        // fix. The old code published every fix's coordinates before
        // the accuracy gate, so a coarse far fix jumped the dot.
        getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit()
            .putFloat("accuracy_meters", if (location.hasAccuracy()) location.accuracy else -1f)
            .putLong("accuracy_at", System.currentTimeMillis())
            .putString("accuracy_profile", profile.id)
            .apply()
        locationFilter.maxAccuracyMeters = profile.maxAccuracyMeters
        val fix = stableLocationFix(location) ?: return
        if (!locationFilter.accept(fix, System.currentTimeMillis())) return
        getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit()
            .putFloat("current_lat", location.latitude.toFloat())
            .putFloat("current_lon", location.longitude.toFloat())
            .apply()
        val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
        val previous = previousLocation
        var distance = prefs.getFloat("distance_meters", 0f)
        // Only confirmed real movement counts and is stored:
        // the first fix is the still anchor (one point, no
        // line), jitter after it adds neither segment nor
        // distance, and confirmation counts anchor-to-dot.
        val gate = movementGate.update(
            fix.point,
            if (location.hasSpeed()) location.speed else null,
            fix.accuracyMeters)
        if (gate.segmentMeters in 0.05..500.0) {
            distance += gate.segmentMeters.toFloat()
        }
        if (previous == null || gate.confirmedPoint != null) {
            previousLocation = location
        }
        val now = System.currentTimeMillis()
        val shouldStorePoint = previous == null ||
            gate.confirmedPoint != null
        val editor = prefs.edit()
            .putFloat("distance_meters", distance)
            .putFloat("speed_kmh", if (location.hasSpeed()) location.speed * 3.6f else 0f)
        if (shouldStorePoint) {
            val points = runCatching {
                JSONArray(prefs.getString("route_points", "[]") ?: "[]")
            }.getOrDefault(JSONArray())
            if (points.length() < 15000) {
                points.put(JSONObject().apply {
                    put("lat", location.latitude)
                    put("lon", location.longitude)
                    put("time", now)
                })
                editor.putString("route_points", points.toString())
            }
            lastRouteSaveAt = now
        }
        editor.apply()
    }

    private fun finishTrip(routeName: String = "", routeMode: String = "") {
        try { locationManager.removeUpdates(this) } catch (_: Exception) { }
        val live = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
        val startedAt = live.getLong("started_at", 0L)
        var pausedMs = live.getLong("paused_total_ms", 0L)
        val pauseStartedAt = live.getLong("pause_started_at", 0L)
        if (live.getBoolean("paused", false) && pauseStartedAt > 0L) {
            pausedMs += (System.currentTimeMillis() - pauseStartedAt)
                .coerceAtLeast(0L)
        }
        val duration = ((System.currentTimeMillis() - startedAt - pausedMs) / 1000L)
            .toInt().coerceAtLeast(0)
        val distance = live.getFloat("distance_meters", 0f)
        // Save the route itself, not only a summary: stored points
        // plus the final fix, under the name Hilal chose. Commit
        // synchronously so the saved count is true immediately.
        val points = runCatching {
            JSONArray(live.getString("route_points", "[]") ?: "[]")
        }.getOrDefault(JSONArray())
        previousLocation?.let { last ->
            val lastStored = if (points.length() > 0) {
                points.optJSONObject(points.length() - 1)
            } else null
            val sameAsLast = lastStored != null &&
                kotlin.math.abs(lastStored.optDouble("lat") - last.latitude) < 1e-7 &&
                kotlin.math.abs(lastStored.optDouble("lon") - last.longitude) < 1e-7
            if (!sameAsLast && points.length() < 15000) {
                points.put(JSONObject().apply {
                    put("lat", last.latitude); put("lon", last.longitude)
                    put("time", System.currentTimeMillis())
                })
            }
        }
        if (startedAt > 0L && (duration > 0 || distance > 0f || points.length() > 0)) {
            val average = if (duration > 0) {
                (distance / 1000f) / (duration / 3600f)
            } else 0f
            val history = getSharedPreferences("trip_history", MODE_PRIVATE)
            val array = runCatching { JSONArray(history.getString("items", "[]") ?: "[]") }.getOrDefault(JSONArray())
            val savedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
            val item = JSONObject().apply {
                put("duration", duration); put("distance", distance.toDouble())
                put("averageSpeed", average.toDouble())
                put("savedAt", savedAt)
                put("name", routeName.ifBlank { "طريق $savedAt" })
                // Hilal's chosen coding: walking, car or bicycle.
                // An absent/invalid choice falls back to the
                // average-speed suggestion, never a guess beyond it.
                put("travelMode", validSavedRouteMode(routeMode, average))
                put("routePoints", points)
            }
            val updated = JSONArray().apply {
                put(item)
                for (index in 0 until minOf(array.length(), 29)) put(array.getJSONObject(index))
            }
            history.edit().putString("items", updated.toString()).commit()
        }
        // Hilal: after saving, hide/delete route stayed in the
        // panel with the old distance and duration. The saved
        // route carries its own points in history, so clear the
        // live copy exactly like discard: no line, no stats and
        // no panel buttons until a saved route is opened.
        live.edit().putBoolean("active", false).putBoolean("paused", false)
            .putLong("paused_total_ms", 0L).putLong("pause_started_at", 0L)
            .putLong("started_at", 0L)
            .putFloat("distance_meters", 0f).putFloat("speed_kmh", 0f)
            .putString("route_points", "[]").commit()
        previousLocation = null; locationFilter.reset(); movementGate.reset()
    }

    private fun discardTrip() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) { }
        // Clear every live recording value synchronously so the
        // one-second poll cannot redraw the deleted line, and
        // write nothing to trip_history: the route is not saved.
        getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit()
            .putBoolean("active", false).putBoolean("paused", false)
            .putLong("paused_total_ms", 0L).putLong("pause_started_at", 0L)
            .putLong("started_at", 0L)
            .putFloat("distance_meters", 0f).putFloat("speed_kmh", 0f)
            .putString("route_points", "[]").commit()
        previousLocation = null; locationFilter.reset(); movementGate.reset()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "تسجيل الرحلة", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "إشعار مستمر أثناء تسجيل مسار الرحلة" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(paused: Boolean = false): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setContentTitle("مسجل الطريق")
            .setContentText(
                if (paused) "تسجيل الرحلة موقوف مؤقتًا"
                else "تسجيل موقع الرحلة مستمر في الخلفية"
            )
            .setSmallIcon(android.R.drawable.ic_menu_mylocation).setOngoing(true).build()
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) { }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.samshua.offlineroadtracker.action.START_TRIP"
        const val ACTION_STOP = "com.samshua.offlineroadtracker.action.STOP_TRIP"
        const val ACTION_PAUSE = "com.samshua.offlineroadtracker.action.PAUSE_TRIP"
        const val ACTION_RESUME = "com.samshua.offlineroadtracker.action.RESUME_TRIP"
        const val ACTION_UPDATE_PROFILE = "com.samshua.offlineroadtracker.action.UPDATE_PROFILE"
        const val ACTION_DISCARD = "com.samshua.offlineroadtracker.action.DISCARD_TRIP"
        const val EXTRA_ROUTE_NAME = "route_name"
        const val EXTRA_ROUTE_MODE = "route_mode"
        private const val CHANNEL_ID = "trip_tracking"
        private const val NOTIFICATION_ID = 2001
        private const val LIVE_PREFS = "trip_live"
    }
}
