"""1.36.0: smaller luminous current-location dot with white ring.

Field order: the blue circle works; make it a little smaller and luminous.
The dot shrinks from radius 8 to 6.5, then to 4.5 at Hilal's 2026-12-30 request (glow 12 to 8.5), brightens to #00A6FF, keeps a small
white ring, and gains a subtle blurred glow beneath it on every style path.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class CurrentLocationBlueDot(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 173", GRADLE)
        self.assertIn('versionName = "1.172.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.172.0")', MAIN)

    def test_smaller_luminous_dot_white_ring_drawn(self):
        self.assertIn("fun addCurrentLocationDot(style: Style, point: LatLng)", MAIN)
        self.assertIn('CircleLayer("current-location-glow", "current-location")', MAIN)
        self.assertIn('CircleLayer("current-location-dot", "current-location")', MAIN)
        self.assertIn("circleRadius(4.5f)", MAIN)
        self.assertNotIn("circleRadius(8f)", MAIN)
        self.assertIn('circleColor("#00A6FF")', MAIN)
        self.assertIn('circleColor("#29B6F6")', MAIN)
        self.assertIn("circleOpacity(0.35f)", MAIN)
        self.assertIn("circleBlur(0.8f)", MAIN)
        self.assertIn("circleStrokeWidth(2f)", MAIN)
        self.assertIn('circleStrokeColor("#FFFFFF")', MAIN)
        # showLocation records the point and draws/updates the dot.
        self.assertIn("currentLocationPoint = point", MAIN)
        self.assertIn("addCurrentLocationDot(style, point)", MAIN)
        self.assertIn("existing.setGeoJson(feature)", MAIN)

    def test_dot_above_all_layers_and_clear_area(self):
        # JSON styles (offline packs incl. clear-area imagery, standalone
        # clear area) get glow then dot appended as the topmost layers.
        self.assertIn("currentLocationPoint?.let { addCurrentLocationDot(style, it) }", MAIN)
        self.assertNotIn("withCurrentLocationDot(offlineStyleJson", MAIN)
        self.assertIn('.put("id", "current-location-glow")', MAIN)
        self.assertIn('.put("id", "current-location-dot")', MAIN)
        self.assertLess(MAIN.index('.put("id", "current-location-glow")'),
                        MAIN.index('.put("id", "current-location-dot")'))
        self.assertIn('.put("circle-radius", 4.5)', MAIN)
        self.assertIn('.put("circle-color", "#00A6FF")', MAIN)
        self.assertIn('.put("circle-color", "#29B6F6")', MAIN)
        self.assertIn('.put("circle-opacity", 0.35)', MAIN)
        self.assertIn('.put("circle-blur", 0.8)', MAIN)
        self.assertIn('.put("circle-stroke-width", 2)', MAIN)
        self.assertIn('.put("circle-stroke-color", "#FFFFFF")', MAIN)
        # Online style path re-adds it after style load.
        self.assertIn("currentLocationPoint?.let { addCurrentLocationDot(style, it) }", MAIN)

    def test_prior_behaviour_preserved(self):
        # Location first try, red search pin 20s, complete-pack notice,
        # selection download button fix from 1.34.0.
        self.assertIn("manager.requestLocationUpdates(provider, 500L, 0f, listener", MAIN)
        self.assertIn("handler.postDelayed(removal, 20_000L)", MAIN)
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)
        self.assertNotIn("تنزيل المنطقة الظاهرة", MAIN)
        self.assertIn("تنزيل المربع المحدد", MAIN)

if __name__ == "__main__":
    unittest.main()
