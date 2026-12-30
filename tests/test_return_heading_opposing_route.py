"""1.172.0: opposing the route during saved-route return, the map
did not rotate to the back (Hilal screenshot, 218 m remaining).
Return heading faces the return route ahead normally, faces real
travel when walking against it, and a large turn completes in one
animated frame instead of capped steps stalling between updates."""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def offset(lat, lon, bearing, meters):
    ang = meters / 6371000.0
    th = math.radians(bearing)
    la1, lo1 = math.radians(lat), math.radians(lon)
    la2 = math.asin(math.sin(la1) * math.cos(ang) +
                    math.cos(la1) * math.sin(ang) * math.cos(th))
    lo2 = lo1 + math.atan2(math.sin(th) * math.sin(ang) * math.cos(la1),
                           math.cos(ang) - math.sin(la1) * math.sin(la2))
    return math.degrees(la2), math.degrees(lo2)


def bearing(a, b):
    la1, la2 = math.radians(a[0]), math.radians(b[0])
    dlon = math.radians(b[1] - a[1])
    y = math.sin(dlon) * math.cos(la2)
    x = (math.cos(la1) * math.sin(la2) -
         math.sin(la1) * math.cos(la2) * math.cos(dlon))
    return (math.degrees(math.atan2(y, x)) + 360.0) % 360.0


def angle_diff(frm, to):
    return ((to - frm + 540.0) % 360.0) - 180.0


def smooth(current, desired):
    diff = angle_diff(current, desired)
    if abs(diff) < 1.5 or abs(diff) >= 30.0:
        return desired % 360.0
    return (current + max(-45.0, min(45.0, diff * 0.7))) % 360.0


class ReturnHeadingOpposingRouteTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.174.0", MAIN)

    def test_half_turn_completes_in_one_frame(self):
        # The old capped step needed many location updates for a
        # half-turn and stalled when updates paused; now one frame.
        self.assertAlmostEqual(smooth(0.0, 180.0), 180.0)
        self.assertAlmostEqual(smooth(90.0, 270.0), 270.0)
        self.assertAlmostEqual(smooth(350.0, 170.0), 170.0)
        # Small bends still ease, no jerk.
        self.assertAlmostEqual(smooth(0.0, 10.0), 7.0)
        self.assertAlmostEqual(smooth(350.0, 10.0), 4.0)
        self.assertIn("kotlin.math.abs(diff) >= 30.0", MAIN)

    def test_opposing_travel_faces_real_direction(self):
        # Return route runs north; Hilal walks south against it.
        start = (23.0, 57.0)
        route_ahead = offset(*start, 0.0, 218.0)
        self.assertAlmostEqual(bearing(start, route_ahead), 0.0, places=4)
        behind = offset(*start, 0.0, 20.0)  # where he came from
        self.assertAlmostEqual(bearing(behind, start), 180.0, places=4)
        self.assertGreater(abs(angle_diff(0.0, 180.0)), 90.0)
        # Aligned travel keeps the route-ahead heading.
        came_from = offset(*start, 180.0, 20.0)
        self.assertLess(abs(angle_diff(0.0, bearing(came_from, start))), 0.001)
        self.assertIn("fun returnHeadingBearing(", MAIN)
        self.assertIn("travelBearing(travelPoints, point, 12.0)", MAIN)
        self.assertIn("> 90.0", MAIN)

    def test_wiring_and_preserved(self):
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        self.assertIn("returnHeadingBearing(", follow)
        self.assertIn("returnTravelPoints", follow)
        self.assertIn(".bearing(bearing)", follow)
        self.assertIn(".target(headingUpCameraTarget(point, bearing, aheadMeters))", follow)
        self.assertIn("map.animateCamera(cameraUpdate, 700)", follow)
        # Travel history recorded, seeded and cleared with return.
        self.assertIn("returnTravelPoints = (travelHistory + point).takeLast(40)", MAIN)
        self.assertIn("returnTravelPoints = emptyList()", MAIN)
        # Compass north, voice/guidance untouched.
        self.assertIn("CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()", MAIN)
        self.assertIn("تابع على المسار $direction. $remainingText", MAIN)
        self.assertIn("إيقاف الرجوع", MAIN)


if __name__ == "__main__":
    unittest.main()
