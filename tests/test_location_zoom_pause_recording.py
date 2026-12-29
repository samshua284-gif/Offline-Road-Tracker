"""1.70.0: one location press zooms fully; pause beside stop (Hilal)."""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


def location_zoom_target(current, box_pixels, target_pixels):
    desired = max(current, 15.0)
    if box_pixels <= 0 or target_pixels <= 0:
        return desired
    return min(max(min(desired, current + math.log2(target_pixels / box_pixels)), 2.0), 20.0)


class LocationZoomPauseTest(unittest.TestCase):
    def test_zoom_math(self):
        # Country view zooms to the place.
        self.assertEqual(location_zoom_target(6.0, 0, 0), 15.0)
        # Already closer: never zoom out.
        self.assertEqual(location_zoom_target(17.0, 0, 0), 17.0)
        # Square already filling frame: no enlargement beyond frame.
        self.assertAlmostEqual(location_zoom_target(10.0, 900, 900), 10.0)
        # Square small in frame: zoom in but capped at fit.
        self.assertAlmostEqual(location_zoom_target(10.0, 225, 900), 12.0)

    def test_location_button_zooms_capped_by_square(self):
        start = MAIN.index("fun centerOnCurrentLocation()")
        end = MAIN.index("LaunchedEffect(Unit)", start)
        body = MAIN[start:end]
        self.assertIn("locationZoomTarget(currentZoom, boxPixels, targetPixels)", body)
        self.assertIn(".zoom(targetZoom)", body)
        # One press, full zoom: target computed once, every fix of
        # the search re-applies it immediately; a fresh fix must
        # never re-apply the mid-animation current zoom (that
        # cancelled the zoom-in and took about seven presses).
        self.assertIn("var locationTargetZoom: Double? = null", body)
        self.assertIn("val targetZoom = locationTargetZoom ?: run {", body)
        self.assertIn("locationTargetZoom = computed", body)
        self.assertIn("map.moveCamera(", body)
        self.assertNotIn("locationZoomDone", body)
        self.assertNotIn("map.animateCamera(", body)
        self.assertIn("if (!locationUserMovedMap)", body)
        self.assertIn("internal fun locationZoomTarget(", MAIN)
        self.assertIn("maxOf(currentZoom, 15.0)", MAIN)
        # MapLibreMap width/height are Float; panel height is Int.
        self.assertIn("(map.height - reserved.toFloat()).coerceAtLeast(1f)", body)
        self.assertNotIn("(map.height - reserved).coerceAtLeast(1)", body)

    def test_pause_button_beside_stop_only_when_recording(self):
        self.assertIn("if (tripRecording) {", MAIN)
        self.assertIn('"إيقاف مؤقت"', MAIN)
        self.assertIn('"استئناف"', MAIN)
        self.assertIn("TripTrackingService.ACTION_PAUSE", MAIN)
        self.assertIn("TripTrackingService.ACTION_RESUME", MAIN)
        self.assertIn("Icons.Default.Pause", MAIN)
        # Recording pause button comes after the stop/start button
        # in the row (route-guidance pause is a separate button).
        self.assertLess(MAIN.index('"إيقاف" else "يبدأ"'),
                        MAIN.index('TripTrackingService.ACTION_PAUSE'))

    def test_pause_freezes_duration_and_distance(self):
        self.assertIn("ACTION_PAUSE", SERVICE)
        self.assertIn("ACTION_RESUME", SERVICE)
        self.assertIn('putBoolean("paused", true)', SERVICE)
        self.assertIn("paused_total_ms", SERVICE)
        self.assertIn("pause_started_at", SERVICE)
        # GPS stops on pause and the last point is dropped so resume
        # adds no jump distance.
        pause = SERVICE[SERVICE.index("ACTION_PAUSE ->"):SERVICE.index("ACTION_RESUME ->")]
        self.assertIn("removeUpdates", pause)
        self.assertIn("previousLocation = null", pause)
        # Duration in UI and saved summary excludes paused time.
        self.assertIn("nowMs - startedAt - pausedMs", MAIN)
        self.assertIn("System.currentTimeMillis() - startedAt - pausedMs", SERVICE)
        # Locations arriving while paused are ignored.
        self.assertIn('.getBoolean("paused", false)\n        ) return', SERVICE)

    def test_version(self):
        self.assertIn("versionCode = 147", GRADLE)
        self.assertIn('versionName = "1.146.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.146.0")', MAIN)


if __name__ == "__main__":
    unittest.main()


class PackStallTest(unittest.TestCase):
    def test_no_minute_long_stall(self):
        downloader = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/AtomicFileDownloader.kt").read_text(encoding="utf-8")
        worker = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt").read_text(encoding="utf-8")
        self.assertIn("readTimeoutMs: Int = 15_000", downloader)
        self.assertNotIn("readTimeoutMs: Int = 60_000", downloader)
        self.assertIn("SEGMENT_ATTEMPTS = 12", downloader)
        self.assertIn("minOf(500L * maxOf(1, failuresWithoutProgress), 5_000L)", downloader)
        # Resume fetches only the missing range of each segment.
        self.assertIn('"bytes=$requestedStart-$end"', downloader)
        self.assertEqual(worker.count("BackoffPolicy.LINEAR"), 2)
        self.assertNotIn("BackoffPolicy.EXPONENTIAL", worker)
        # Notification clears when the attempt ends (finish/cancel/retry).
        self.assertIn("clearNotification(applicationContext)", worker)
