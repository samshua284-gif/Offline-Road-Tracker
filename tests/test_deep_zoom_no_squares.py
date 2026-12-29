"""1.70.0: deep-zoom squares fixed, medium appearance preserved (Hilal)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
PKG = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class DeepZoomNoSquaresTest(unittest.TestCase):
    def test_declaration_before_gesture_use(self):
        self.assertLess(MAIN.index("var locationUserMovedMap"),
                        MAIN.index("locationUserMovedMap = true"))
    def test_base_linear_and_crossfade(self):
        self.assertIn('.put("raster-resampling", "linear")', PKG)
        self.assertIn('.put("raster-fade-duration", 100)', PKG)
        self.assertNotIn('"nearest"', PKG)
    def test_base_medium_grade_then_deep_taper(self):
        self.assertIn('.put(14.0).put(0.06).put(18.0).put(-0.10)', PKG)
        self.assertIn('.put(14.0).put(-0.08).put(18.0).put(-0.16)', PKG)
        self.assertIn('.put(14.0).put(-0.04).put(18.0).put(-0.14)', PKG)
    def test_clear_bands_true_maxzoom_and_bounds(self):
        self.assertIn('fun sourceJson(area: ClearAreaInfo, bandZoom: Int', MGR)
        self.assertIn('.put("maxzoom", bandZoom)', MGR)
        self.assertIn('deepWidthKm(widthKm, bandZoom)', MGR)
        self.assertIn('(12..area.maxZoom.coerceAtLeast(12))', MGR)
    def test_clear_deep_taper_full_detail_centre(self):
        # 1.139.0: clear tiles are real at every band zoom, so
        # no contrast/saturation wash taper (it read as blur at
        # intermediate zoom-out); feathered edges keep the
        # square from printing, grade stays at medium values.
        self.assertIn('val contrast: Any = 0.04', MGR)
        self.assertIn('val saturation: Any = if (layerType == "hybrid") -0.10 else -0.06', MGR)
        self.assertIn('.put("raster-resampling", "linear")', MGR)
        self.assertIn('.put("raster-fade-duration", 100)', MGR)
    def test_version(self):
        self.assertIn("versionCode = 140", GRADLE)
        self.assertIn('versionName = "1.139.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.139.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
