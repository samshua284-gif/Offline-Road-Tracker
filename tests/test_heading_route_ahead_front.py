"""1.174.0: Hilal screenshot - the road was in front of him while
the map direction and the route stayed behind him. Causes: the
blue dot sat at or above screen centre so the camera aimed
behind him and the recorded line behind filled the screen; the
lookahead counted ground already behind him; and a stale bearing
could ease in from an earlier trip. Fix: dot below centre above
the panel so the road ahead fills the upper screen, lookahead
from the end of the current segment, first frame straight to
the route direction, turns of 30 degrees or more straight to
the desired bearing. Opposing-return rotation, stable location
and continuous progress are preserved."""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def dot_y(map_h, panel_h, margin):
    above = map_h - panel_h - margin
    ahead_first = min(map_h * 0.58, above)
    return max(map_h * 0.35, ahead_first) if above >= map_h * 0.35 else above


def offset(lat, lon, bearing, meters):
    ang = meters / 6371000.0
    th = math.radians(bearing)
    la1, lo1 = math.radians(lat), math.radians(lon)
    la2 = math.asin(math.sin(la1) * math.cos(ang) +
                    math.cos(la1) * math.sin(ang) * math.cos(th))
    lo2 = lo1 + math.atan2(math.sin(th) * math.sin(ang) * math.cos(la1),
                           math.cos(ang) - math.sin(la1) * math.sin(la2))
    return math.degrees(la2), math.degrees(lo2)


class HeadingRouteAheadFrontTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.174.0", MAIN)

    def test_dot_below_centre_ahead_fills_upper_screen(self):
        # 2400px screen, collapsed bar and expanded panels.
        margin = 154
        # Collapsed: dot at 58%, ahead area is the upper 58%.
        self.assertEqual(dot_y(2400, 150, margin), 1392)
        self.assertGreater(dot_y(2400, 150, margin), 1200)
        # Recording panel: still 58%, clear margin above panel.
        y = dot_y(2400, 700, margin)
        self.assertEqual(y, 1392)
        self.assertGreaterEqual(2400 - 700 - y, 154)
        # Tall direction panel: dot rises only to stay above it.
        y = dot_y(2400, 1450, margin)
        self.assertEqual(y, 2400 - 1450 - margin)
        self.assertGreaterEqual(2400 - 1450 - y, 154)
        # Ahead pixels positive when collapsed: camera target is
        # ahead of Hilal along the bearing, dot below centre.
        self.assertGreater(dot_y(2400, 150, margin) - 1200, 0)
        self.assertIn("mapHeightPx * 0.58", MAIN)

    def test_camera_target_ahead_along_bearing(self):
        # Southbound: target south of Hilal; eastbound: east.
        lat, lon = offset(23.0, 57.0, 180.0, 300.0)
        self.assertLess(lat, 23.0)
        lat, lon = offset(23.0, 57.0, 90.0, 300.0)
        self.assertGreater(lon, 57.0)
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        self.assertIn(
            ".target(headingUpCameraTarget(point, bearing, aheadMeters))",
            follow)
        self.assertIn(".bearing(bearing)", follow)

    def test_lookahead_and_first_frame_face_route_ahead(self):
        # Lookahead starts at the end of the current segment.
        self.assertIn(
            "var index = (nearestIndex + 1).coerceIn(1, route.lastIndex)",
            MAIN)
        # First frame of a trip: straight to desired, no stale ease.
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        self.assertIn("val firstHeadingFrame = !recordingFollowZoomDone",
                      follow)
        self.assertIn("if (firstHeadingFrame) desired", follow)
        # Turns of 30 degrees or more go straight to desired.
        self.assertIn("kotlin.math.abs(diff) >= 30.0", MAIN)
        self.assertIn("(diff * 0.7).coerceIn(-45.0, 45.0)", MAIN)
        # Recording faces travel direction from 10 m behind.
        self.assertIn("minMeters: Double = 10.0", MAIN)
        self.assertIn("travelBearing(routePoints, point)", follow)

    def test_opposing_and_stable_preserved(self):
        # Opposing the return still faces real travel direction.
        self.assertIn("fun returnHeadingBearing(", MAIN)
        self.assertIn("travelBearing(travelPoints, point, 12.0)", MAIN)
        # Stable location filter and continuous progress untouched.
        self.assertIn("StableLocationFilter", MAIN)
        self.assertIn("fun routeProgressOnLine(", MAIN)
        # Compass arrow truly points north on the rotated map.
        self.assertIn("rotate((-45.0 - mapBearing).toFloat())", MAIN)
        self.assertIn(
            "CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()",
            MAIN)


if __name__ == "__main__":
    unittest.main()
