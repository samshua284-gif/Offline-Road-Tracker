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
    private var lastRouteSaveAt = 0L

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishTrip()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
                if (intent?.action == ACTION_START) {
                    prefs.edit().putBoolean("active", true)
                        .putLong("started_at", System.currentTimeMillis())
                        .putFloat("distance_meters", 0f).putFloat("speed_kmh", 0f)
                        .putString("route_points", "[]").apply()
                    previousLocation = null
                } else if (!prefs.getBoolean("active", false)) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForeground(NOTIFICATION_ID, buildNotification())
                requestGpsUpdates()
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
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        } catch (_: Exception) {
            getSharedPreferences(LIVE_PREFS, MODE_PRIVATE).edit().putBoolean("active", false).apply()
            stopForeground(true); stopSelf()
        }
    }

    override fun onLocationChanged(location: Location) {
        if (!location.hasAccuracy() || location.accuracy > 50f) return
        val prefs = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
        val previous = previousLocation
        var distance = prefs.getFloat("distance_meters", 0f)
        if (previous != null) {
            val segment = previous.distanceTo(location)
            if (segment in 1f..500f) distance += segment
        }
        previousLocation = location
        val now = System.currentTimeMillis()
        val shouldStorePoint = previous == null ||
            previous.distanceTo(location) >= 8f || now - lastRouteSaveAt >= 10_000L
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

    private fun finishTrip() {
        try { locationManager.removeUpdates(this) } catch (_: Exception) { }
        val live = getSharedPreferences(LIVE_PREFS, MODE_PRIVATE)
        val startedAt = live.getLong("started_at", 0L)
        val duration = ((System.currentTimeMillis() - startedAt) / 1000L).toInt().coerceAtLeast(0)
        val distance = live.getFloat("distance_meters", 0f)
        if (startedAt > 0L && duration > 0) {
            val average = (distance / 1000f) / (duration / 3600f)
            val history = getSharedPreferences("trip_history", MODE_PRIVATE)
            val array = runCatching { JSONArray(history.getString("items", "[]") ?: "[]") }.getOrDefault(JSONArray())
            val item = JSONObject().apply {
                put("duration", duration); put("distance", distance.toDouble())
                put("averageSpeed", average.toDouble())
                put("savedAt", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date()))
            }
            val updated = JSONArray().apply {
                put(item)
                for (index in 0 until minOf(array.length(), 29)) put(array.getJSONObject(index))
            }
            history.edit().putString("items", updated.toString()).apply()
        }
        live.edit().putBoolean("active", false).putFloat("speed_kmh", 0f).apply()
        previousLocation = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "تسجيل الرحلة", NotificationManager.IMPORTANCE_LOW)
                .apply { description = "إشعار مستمر أثناء تسجيل مسار الرحلة" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID)
        else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setContentTitle("مسجل الطريق")
            .setContentText("تسجيل موقع الرحلة مستمر في الخلفية")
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
        private const val CHANNEL_ID = "trip_tracking"
        private const val NOTIFICATION_ID = 2001
        private const val LIVE_PREFS = "trip_live"
    }
}
