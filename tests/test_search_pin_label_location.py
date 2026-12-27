"""1.30.0 ordered step: search pin 20s, edge labels inside, location first try.

Field reports: red search pin never disappeared; Ja'alan label sat outside
the coast; location did not show on first activation and services delayed
more (old code only read last-known and told the user to retry).
Terrain (judged good 1.26.0) and native 10m satellite (1.27.0) unchanged.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text()
PM = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class SearchPinLabelLocation(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 75", GRADLE)
        self.assertIn('versionName = "1.74.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.74.0")', MAIN)

    def test_search_pin_twenty_seconds(self):
        self.assertIn("fun showSearchMarker", MAIN)
        self.assertIn("handler.postDelayed(removal, 20_000L)", MAIN)
        self.assertIn("showSearchMarker(map, point, place.displayName)", MAIN)
        self.assertIn('showSearchMarker(map, point, "الموقع المحدد")', MAIN)
        # A newer search cancels the previous removal timer.
        self.assertIn("searchMarkerRemoval?.let { handler.removeCallbacks(it) }", MAIN)

    def test_edge_labels_anchor_inside(self):
        self.assertIn('row.lon >= 58.8 && row.lat in 16.0..23.9 -> "right"', DB)
        self.assertIn('row.lat >= 24.0 && row.lon in 51.5..56.8 -> "top"', DB)
        self.assertIn('else -> "center"', DB)
        self.assertIn('.put("anchor", anchor)', DB)
        self.assertIn('.put("text-anchor", JSONArray().put("get").put("anchor"))', MAIN)
        self.assertIn('"text-variable-anchor"', PM)
        # Density/dedupe guards stay.
        self.assertIn('.put("text-allow-overlap", false)', MAIN)
        self.assertIn("keptByName", DB)

    def test_location_first_try_active_request(self):
        self.assertIn("manager.requestLocationUpdates(provider, 0L, 0f, listener", MAIN)
        self.assertIn("manager.getCurrentLocation(", MAIN)
        self.assertIn("LocationManager.FUSED_PROVIDER", MAIN)
        self.assertIn("showLocation(lastKnown)", MAIN)
        self.assertNotIn("انتظر قليلاً ثم أعد المحاولة", MAIN)
        # Listening stops once accurate or on timeout; no permanent drain.
        self.assertIn("if (accuracy <= 30f) stopSearch()", MAIN)
        self.assertIn("handler.postDelayed(timeout, 45_000L)", MAIN)
        self.assertIn("manager.removeUpdates(listener)", MAIN)

    def test_imagery_native_limit_honest(self):
        # .4 packs downloaded, still blurry zoomed far past native 10m/z14:
        # cap imagery zoom, sharpen display, state the limit in settings.
        self.assertIn('layerType in setOf("satellite", "hybrid") -> 18.0', MAIN)
        self.assertIn("map.setMaxZoomPreference(", MAIN)
        self.assertIn("بدقة ١٠ أمتار", MAIN)
        self.assertIn('.put(14.0).put(0.06).put(18.0).put(-0.22)', PM)

if __name__ == "__main__":
    unittest.main()
