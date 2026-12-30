package com.samshua.offlineroadtracker

import android.location.Location
import org.maplibre.android.geometry.LatLng
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One gate for every live trip fix (recording, return and direction).
 *
 * Hilal's field fault: GPS, network and fused providers all wrote over
 * one another, and every provider's last-known fix was seeded in turn,
 * so an old or far fix could move the blue dot hundreds of metres,
 * enter the travel history and turn the map with a false direction.
 *
 * A fix reaches the dot, guidance and travel history only when it is
 * recent, accurate enough, not older than the accepted fix, and not an
 * impossible jump from it. A genuine new place (for example after a
 * long signal loss) is accepted once repeated fixes agree there.
 */
internal data class StableLocationFix(
    val point: LatLng,
    val timeMs: Long,
    val accuracyMeters: Float
)

internal fun stableLocationFix(location: Location): StableLocationFix? {
    if (!location.latitude.isFinite() || !location.longitude.isFinite() ||
        !location.hasAccuracy() || !location.accuracy.isFinite() ||
        location.accuracy < 0f || location.time <= 0L
    ) return null
    return StableLocationFix(
        LatLng(location.latitude, location.longitude),
        location.time,
        location.accuracy
    )
}

internal class StableLocationFilter(
    var maxAccuracyMeters: Float = 100f,
    private val maxAgeMs: Long = 30_000L
) {
    private var accepted: StableLocationFix? = null
    private var pendingJump: StableLocationFix? = null
    private var pendingJumpCount = 0

    fun reset() {
        accepted = null
        pendingJump = null
        pendingJumpCount = 0
    }

    /** Seed from exactly one recent, accurate last-known fix. */
    fun seed(candidates: List<StableLocationFix>, nowMs: Long): StableLocationFix? {
        reset()
        val best = candidates
            .filter { usable(it, nowMs) }
            .sortedWith(
                compareByDescending<StableLocationFix> { it.timeMs }
                    .thenBy { it.accuracyMeters }
            )
            .firstOrNull() ?: return null
        accepted = best
        return best
    }

    fun accept(candidate: StableLocationFix, nowMs: Long): Boolean {
        if (!usable(candidate, nowMs)) return false
        val previous = accepted
        if (previous == null) {
            accepted = candidate
            clearPending()
            return true
        }
        // Providers race: an older fix never overwrites a newer one,
        // and a much less accurate fix at nearly the same time does
        // not pull the dot away from the accurate one.
        if (candidate.timeMs < previous.timeMs) return false
        val distance = distanceMeters(previous.point, candidate.point)
        val accuracySlack = previous.accuracyMeters + candidate.accuracyMeters
        if (candidate.timeMs - previous.timeMs <= 2_000L &&
            candidate.accuracyMeters > previous.accuracyMeters + 50f &&
            distance > previous.accuracyMeters + 25.0
        ) return false

        val elapsedSeconds =
            ((candidate.timeMs - previous.timeMs).coerceAtLeast(0L)) / 1000.0
        // 55 m/s is faster than any road travel here; the base and
        // accuracy slack absorb ordinary GPS wobble. An 853 m jump
        // in a second is therefore held back, not drawn.
        val reachableMeters = 75.0 + accuracySlack + elapsedSeconds * 55.0
        if (distance <= reachableMeters) {
            accepted = candidate
            clearPending()
            return true
        }

        // Impossible jump: keep the real dot where it is. Accept the
        // new place only after three agreeing fixes there, so a real
        // relocation after signal loss still recovers by itself.
        val pending = pendingJump
        val agreesWithPending = pending != null &&
            candidate.timeMs > pending.timeMs &&
            distanceMeters(pending.point, candidate.point) <=
            50.0 + pending.accuracyMeters + candidate.accuracyMeters
        if (agreesWithPending) {
            pendingJump = candidate
            pendingJumpCount++
        } else {
            pendingJump = candidate
            pendingJumpCount = 1
        }
        if (pendingJumpCount >= 3) {
            accepted = candidate
            clearPending()
            return true
        }
        return false
    }

    private fun usable(fix: StableLocationFix, nowMs: Long): Boolean =
        fix.point.latitude.isFinite() && fix.point.longitude.isFinite() &&
            fix.accuracyMeters.isFinite() &&
            fix.accuracyMeters <= maxAccuracyMeters &&
            fix.timeMs <= nowMs + 5_000L &&
            nowMs - fix.timeMs <= maxAgeMs

    private fun clearPending() {
        pendingJump = null
        pendingJumpCount = 0
    }

    private fun distanceMeters(a: LatLng, b: LatLng): Double {
        val earth = 6371000.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earth * asin(sqrt(h).coerceIn(0.0, 1.0))
    }
}
