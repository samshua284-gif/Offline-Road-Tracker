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
    val accuracyMeters: Float,
    val provider: String = ""
)

internal fun stableLocationFix(location: Location): StableLocationFix? {
    if (!location.latitude.isFinite() || !location.longitude.isFinite() ||
        !location.hasAccuracy() || !location.accuracy.isFinite() ||
        location.accuracy < 0f || location.time <= 0L
    ) return null
    return StableLocationFix(
        LatLng(location.latitude, location.longitude),
        location.time,
        location.accuracy,
        location.provider ?: ""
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
        // A network fix beside a fresh GPS/fused fix is offset by
        // metres from it; alternating providers made the dot
        // dance back and forth (Hilal video 2026-12-31). Network
        // still serves when GPS/fused has been silent 4 seconds.
        if (candidate.provider == "network" &&
            (previous.provider == "gps" || previous.provider == "fused") &&
            candidate.timeMs - previous.timeMs < 4_000L
        ) return false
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

/**
 * Display smoothing for the blue dot and line head only; the
 * recording service still owns the stored route from raw fixes.
 *
 * Raw 500 ms fixes jitter metres around the true place, so the
 * dot stretched forward and snapped back like rubber. This
 * alpha-beta filter predicts with the estimated velocity and
 * takes only part of each residual, more from accurate fixes,
 * so walking shows at once (measured lag under half a metre
 * on a jitter trace) without the back-and-forth dance.
 */
internal class DisplayLocationSmoother {
    private var point: LatLng? = null
    private var velocityEast = 0.0
    private var velocityNorth = 0.0
    private var lastTimeMs = 0L

    fun reset() {
        point = null
        velocityEast = 0.0
        velocityNorth = 0.0
        lastTimeMs = 0L
    }

    fun seed(seedPoint: LatLng, timeMs: Long) {
        point = seedPoint
        velocityEast = 0.0
        velocityNorth = 0.0
        lastTimeMs = timeMs
    }

    fun update(fix: StableLocationFix): LatLng {
        val previous = point
        if (previous == null || fix.timeMs - lastTimeMs > 5_000L) {
            seed(fix.point, fix.timeMs)
            return fix.point
        }
        val dt = ((fix.timeMs - lastTimeMs).coerceAtLeast(50L)) / 1000.0
        lastTimeMs = fix.timeMs
        val metersPerDegreeLat = 111_320.0
        val metersPerDegreeLon = 111_320.0 *
            cos(Math.toRadians(previous.latitude)).coerceAtLeast(0.01)
        val predictedEast = velocityEast * dt
        val predictedNorth = velocityNorth * dt
        var residualEast = (fix.point.longitude - previous.longitude) *
            metersPerDegreeLon - predictedEast
        var residualNorth = (fix.point.latitude - previous.latitude) *
            metersPerDegreeLat - predictedNorth
        val residual = sqrt(
            residualEast * residualEast + residualNorth * residualNorth
        )
        val speed = sqrt(
            velocityEast * velocityEast + velocityNorth * velocityNorth
        )
        // Standing still: sub-metre wobble never moves the dot.
        if (speed < 0.4 && residual < 1.2) return previous
        // Cap one correction so a single wild fix cannot stretch
        // the line head; real travel arrives in the next fixes.
        val maxCorrection = 3.0 + dt * 20.0 + fix.accuracyMeters * 0.3
        if (residual > maxCorrection) {
            residualEast *= maxCorrection / residual
            residualNorth *= maxCorrection / residual
        }
        val alpha = (4.5 / (4.5 + fix.accuracyMeters))
            .coerceIn(0.22, 0.45)
        val beta = alpha * alpha / (2.0 - alpha) * 0.35
        val east = predictedEast + alpha * residualEast
        val north = predictedNorth + alpha * residualNorth
        velocityEast = (velocityEast + beta / dt * residualEast)
            .coerceIn(-40.0, 40.0)
        velocityNorth = (velocityNorth + beta / dt * residualNorth)
            .coerceIn(-40.0, 40.0)
        val smoothed = LatLng(
            previous.latitude + north / metersPerDegreeLat,
            previous.longitude + east / metersPerDegreeLon
        )
        point = smoothed
        return smoothed
    }
}

/**
 * Real-movement gate for the recording line and distance.
 *
 * Hilal field screenshot 2026-12-31: standing still, GPS jitter
 * drew a short blue tail behind the dot and counted metres he
 * never walked. The dot alone shows while still: no line
 * segment and no distance until displacement from the still
 * anchor passes a threshold scaled by fix accuracy, confirmed
 * by GPS speed or by displacement still growing on the next
 * fix (a jitter offset plateaus, real walking keeps growing).
 * On confirmation the whole anchor-to-dot segment counts at
 * once, so the line starts at the true start and the metre
 * counter catches up metre by metre. Stopping re-arms the
 * gate, so standing jitter mid-route adds nothing either.
 */
internal data class MovementGateResult(
    val moving: Boolean,
    val segmentMeters: Double,
    val confirmedPoint: LatLng?
)

internal class StationaryMovementGate {
    private var anchor: LatLng? = null
    private var lastConfirmed: LatLng? = null
    private var moving = false
    private var candidateCount = 0
    private var candidateDisplacement = 0.0
    private var stillCount = 0

    fun reset() {
        anchor = null
        lastConfirmed = null
        moving = false
        candidateCount = 0
        candidateDisplacement = 0.0
        stillCount = 0
    }

    fun update(
        point: LatLng, speedMps: Float?, accuracyMeters: Float
    ): MovementGateResult {
        val stillAnchor = anchor
        if (stillAnchor == null) {
            anchor = point
            lastConfirmed = point
            return MovementGateResult(false, 0.0, null)
        }
        if (!moving) {
            val displacement = gateDistanceMeters(stillAnchor, point)
            val threshold = (accuracyMeters * 0.8)
                .coerceIn(4.0, 8.0)
            val speedEvidence = speedMps != null && speedMps >= 0.45f
            if (displacement < threshold) {
                if (displacement < threshold * 0.6) {
                    candidateCount = 0
                    candidateDisplacement = 0.0
                }
                return MovementGateResult(false, 0.0, null)
            }
            candidateCount++
            val growing = candidateCount >= 2 &&
                displacement >= candidateDisplacement + 0.8
            if (candidateCount == 1) {
                candidateDisplacement = displacement
            }
            val confirmed = (speedEvidence && candidateCount >= 2) ||
                (speedEvidence && displacement >= threshold + 2.0) ||
                growing || displacement >= threshold + 6.0
            if (!confirmed) return MovementGateResult(false, 0.0, null)
            moving = true
            stillCount = 0
            candidateCount = 0
            candidateDisplacement = 0.0
            val segment = gateDistanceMeters(
                lastConfirmed ?: stillAnchor, point)
            lastConfirmed = point
            return MovementGateResult(true, segment, point)
        }
        val confirmedPoint = lastConfirmed ?: point
        val segment = gateDistanceMeters(confirmedPoint, point)
        // Standing again: a slow, short step is jitter, never
        // counted or drawn; a few in a row re-arm the gate at
        // the dot, keeping the confirmed line end where it was.
        if ((speedMps != null && speedMps < 0.2f && segment < 2.0) ||
            segment < 0.35
        ) {
            stillCount++
            if (stillCount >= 3) {
                moving = false
                anchor = point
                candidateCount = 0
                candidateDisplacement = 0.0
                stillCount = 0
                return MovementGateResult(false, 0.0, null)
            }
            return MovementGateResult(true, 0.0, null)
        }
        stillCount = 0
        lastConfirmed = point
        return MovementGateResult(true, segment, point)
    }
}

private fun gateDistanceMeters(a: LatLng, b: LatLng): Double {
    val earth = 6371000.0
    val dLat = Math.toRadians(b.latitude - a.latitude)
    val dLon = Math.toRadians(b.longitude - a.longitude)
    val lat1 = Math.toRadians(a.latitude)
    val lat2 = Math.toRadians(b.latitude)
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * earth * asin(sqrt(h).coerceIn(0.0, 1.0))
}
