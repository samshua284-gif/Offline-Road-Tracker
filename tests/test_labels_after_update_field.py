import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
class LabelsAfterUpdateField(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 181", GRADLE)
        self.assertIn('versionName = "1.180.0"', GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 206", MGR)
    def test_style_glyph_path_current_version(self):
        self.assertIn('"bundled-glyphs-v" + MAP_LABEL_RULES_VERSION', MAIN)
        self.assertIn('currentAppVersionCode(context)', MAIN)
    def test_watchdog_repeats_and_clears_memory(self):
        self.assertIn("mutableMapOf<String, Int>()", MAIN)
        self.assertIn("layerStyleCache.remove(cacheKey)", MAIN)
        self.assertNotIn("clearAmbientCache", MAIN)
        self.assertIn("attempt < 20", MAIN)
if __name__ == "__main__":
    unittest.main()
