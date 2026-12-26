package com.samshua.offlineroadtracker

/**
 * Real recording-accuracy profiles. The numbers shown in the dialog are the
 * exact values handed to LocationManager and to the route-point filter:
 * a fix is requested every [intervalMs] / [minDistanceMeters], fixes whose
 * reported accuracy radius exceeds [maxAccuracyMeters] are rejected, and a
 * route point is stored when the device moved [minDistanceMeters] or
 * [intervalMs] elapsed since the last stored point.
 */
enum class RecordingAccuracy(
    val id: String,
    val intervalMs: Long,
    val minDistanceMeters: Float,
    val maxAccuracyMeters: Float
) {
    HIGH("high", 3_000L, 5f, 25f),
    BALANCED("balanced", 5_000L, 10f, 50f),
    BATTERY_SAVER("battery_saver", 15_000L, 30f, 100f);

    val intervalSeconds: Long get() = intervalMs / 1000L

    companion object {
        const val PREFS = "app_settings"
        const val KEY = "recording_accuracy"

        fun fromId(id: String?): RecordingAccuracy =
            entries.firstOrNull { it.id == id } ?: BALANCED
    }
}
