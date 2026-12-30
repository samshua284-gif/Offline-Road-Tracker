"""1.131.0: heading-up map on return/direction/recording and the
screen stays awake while they run (Hilal field report: on return
the map did not turn with the route so the route ahead was not in
front of him, and the screen turned off during recording, return
and direction)."""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def angle_diff(frm, to):
    return ((to - frm + 540.0) % 360.0) - 180.0


def smooth(current, desired):
    diff = angle_diff(current, desired)
    if abs(diff) < 1.5:
        return desired % 360.0
    if abs(diff) >= 60.0:
        return desired % 360.0
    step = max(-30.0, min(30.0, diff * 0.4))
    return (current + step) % 360.0


class HeadingUpScreenAwakeTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.167.0"', GRADLE)
        self.assertIn("versionCode = 168", GRADLE)
        self.assertIn("الإصدار 1.167.0", MAIN)

    def test_smoothing_measured(self):
        # Turns toward the route, capped, no spin from jitter,
        # wraps across north the short way, settles on target.
        self.assertAlmostEqual(smooth(0.0, 90.0), 90.0)
        self.assertAlmostEqual(smooth(0.0, 10.0), 4.0)
        self.assertAlmostEqual(smooth(350.0, 10.0), 358.0)
        self.assertAlmostEqual(smooth(10.0, 350.0), 2.0)
        self.assertAlmostEqual(smooth(44.0, 45.0), 45.0)
        bearing = 0.0
        for _ in range(12):
            bearing = smooth(bearing, 180.0)
        self.assertLess(abs(angle_diff(bearing, 180.0)), 1.5)
        # The shipped constants match the measured model.
        self.assertIn("kotlin.math.abs(diff) < 1.5", MAIN)
        self.assertIn("(diff * 0.4).coerceIn(-30.0, 30.0)", MAIN)

    def test_route_ahead_bearing_sources(self):
        self.assertIn("fun routeLookaheadBearing(", MAIN)
        self.assertIn("ahead < 60.0", MAIN)
        self.assertIn("fun travelBearing(", MAIN)
        self.assertIn("minMeters: Double = 15.0", MAIN)
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        # Return and direction face along their route; recording
        # faces the travel direction; no-route direction faces the
        # target itself.
        self.assertIn("point, returnFullRoutePoints, returnNearestIndex,", follow)
        self.assertIn("goToRoutePoints, goToNearestIndex", follow)
        self.assertIn("travelBearing(routePoints, point)", follow)
        self.assertIn(".bearing(bearing)", follow)
        self.assertIn(".target(headingUpCameraTarget(point, bearing, aheadMeters))", follow)
        self.assertIn("map.cameraPosition.zoom", follow)
        self.assertIn("headingUpBearing = null", follow)

    def test_screen_awake_only_while_active(self):
        self.assertIn("fun keepScreenAwakeActive(", MAIN)
        self.assertIn("(recording && !recordingPaused) || returnActive", MAIN)
        self.assertIn("(directionActive && !directionPaused)", MAIN)
        self.assertIn("FLAG_KEEP_SCREEN_ON", MAIN)
        self.assertIn("addFlags(", MAIN)
        self.assertIn("clearFlags(", MAIN)
        # Released on dispose/stop/pause, not a permanent wake lock.
        awake = MAIN[MAIN.index("val keepScreenAwake ="):
                     MAIN.index("// Heading-up follow")]
        self.assertIn("DisposableEffect(keepScreenAwake)", awake)
        self.assertIn("onDispose", awake)
        self.assertNotIn("WakeLock", MAIN)


if __name__ == "__main__":
    unittest.main()
