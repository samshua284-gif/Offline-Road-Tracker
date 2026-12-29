"""1.70.0: pinch zoom stays; location button keeps zoom/square size (Hilal)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class LocationZoomStaysTest(unittest.TestCase):
    def test_location_centres_without_forced_zoom(self):
        start = MAIN.index("fun centerOnCurrentLocation()")
        end = MAIN.index("LaunchedEffect(Unit)", start)
        body = MAIN[start:end]
        self.assertNotIn("newLatLngZoom", body)
        self.assertIn(".Builder(map.cameraPosition)", body)
        self.assertIn(".target(point)", body)
    def test_user_gesture_stops_camera_pullback(self):
        self.assertIn("REASON_API_GESTURE", MAIN)
        self.assertIn("locationUserMovedMap = true", MAIN)
        self.assertIn("if (!locationUserMovedMap)", MAIN)
        self.assertIn("locationUserMovedMap = false", MAIN)
    def test_version(self):
        self.assertIn("versionCode = 137", GRADLE)
        self.assertIn('versionName = "1.136.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.136.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
