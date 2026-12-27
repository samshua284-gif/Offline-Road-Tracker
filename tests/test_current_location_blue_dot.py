"""1.34.0: current location blue dot with small white ring, like Guardian.

Field report: location centred the map but drew no blue dot with a small
white circle around it. Root cause: showLocation only animated the
camera; no marker/layer was ever drawn for the current location.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class CurrentLocationBlueDot(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 35", GRADLE)
        self.assertIn('versionName = "1.34.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.34.0")', MAIN)

    def test_blue_dot_white_ring_drawn(self):
        self.assertIn("fun addCurrentLocationDot(style: Style, point: LatLng)", MAIN)
        self.assertIn('CircleLayer("current-location-dot", "current-location")', MAIN)
        self.assertIn('circleColor("#1E88E5")', MAIN)
        self.assertIn('circleStrokeColor("#FFFFFF")', MAIN)
        self.assertIn("circleRadius(8f)", MAIN)
        self.assertIn("circleStrokeWidth(3f)", MAIN)
        # showLocation records the point and draws/updates the dot.
        self.assertIn("currentLocationPoint = point", MAIN)
        self.assertIn("addCurrentLocationDot(style, point)", MAIN)
        self.assertIn("existing.setGeoJson(feature)", MAIN)

    def test_dot_above_all_layers_and_clear_area(self):
        # JSON styles (offline packs incl. clear-area imagery, standalone
        # clear area) get the dot appended as the topmost layer.
        self.assertIn("withCurrentLocationDot(offlineStyleJson, currentLocationPoint)", MAIN)
        self.assertIn("withCurrentLocationDot(styleJson, currentLocationPoint)", MAIN)
        self.assertIn('.put("id", "current-location-dot")', MAIN)
        self.assertIn('.put("circle-color", "#1E88E5")', MAIN)
        self.assertIn('.put("circle-stroke-color", "#FFFFFF")', MAIN)
        # Online style path re-adds it after style load.
        self.assertIn("currentLocationPoint?.let { addCurrentLocationDot(style, it) }", MAIN)

    def test_prior_behaviour_preserved(self):
        # Location first try, red search pin 20s, complete-pack notice.
        self.assertIn("manager.requestLocationUpdates(provider, 0L, 0f, listener", MAIN)
        self.assertIn("handler.postDelayed(removal, 20_000L)", MAIN)
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)
        self.assertNotIn("تنزيل المنطقة الظاهرة", MAIN)

if __name__ == "__main__":
    unittest.main()
