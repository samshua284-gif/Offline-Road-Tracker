"""1.151.0: heading-up during a direction trip (Hilal asked
whether the map will head along the route line during the trip).
Route ahead points up-screen from the first frame, smoothly after,
blue dot centred above the trip panel, zoom preserved, compass
still returns north, upgrade labels/halo preserved."""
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


class HeadingUpDirectionTripTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.174.0", MAIN)

    def test_camera_target_ahead_measured(self):
        # Southbound route: camera aims south of Hilal, so he sits
        # below centre (above panel) and route ahead fills top.
        lat, lon = offset(23.0, 57.0, 180.0, 500.0)
        self.assertLess(lat, 23.0)
        self.assertAlmostEqual(lon, 57.0, places=6)
        lat, lon = offset(23.0, 57.0, 90.0, 500.0)
        self.assertGreater(lon, 57.0)
        self.assertIn("fun headingUpCameraTarget(", MAIN)
        self.assertIn("headingUpAheadPixels(", MAIN)
        self.assertIn(".target(headingUpCameraTarget(point, bearing, aheadMeters))", MAIN)

    def test_first_frame_route_direction_then_smooth(self):
        follow = MAIN[MAIN.index("// Heading-up follow"):
                      MAIN.index("val locationPermission")]
        self.assertIn("previousBearing?.let { smoothHeadingBearing(it, desired) }", follow)
        self.assertIn("?: desired", follow)
        self.assertIn("goToRoutePoints, goToNearestIndex", follow)
        self.assertIn("point, returnFullRoutePoints, returnNearestIndex,", follow)
        self.assertIn("goToNearestIndex, mapStyleTick", follow)
        self.assertIn(".bearing(bearing)", follow)
        self.assertIn("map.cameraPosition.zoom", follow)
        self.assertIn("map.moveCamera(cameraUpdate)", follow)

    def test_compass_north_and_preserved(self):
        self.assertIn("CameraPosition.Builder(map.cameraPosition).bearing(0.0).build()", MAIN)
        self.assertIn("rotate((-45.0 - mapBearing).toFloat())", MAIN)
        # 1.147 upgrade labels / halo fixes preserved.
        mgr=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
        self.assertIn("MAP_LABEL_RULES_VERSION = 204", mgr)


if __name__ == "__main__":
    unittest.main()
