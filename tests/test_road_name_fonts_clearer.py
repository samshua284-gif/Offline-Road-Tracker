import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
BASE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class RoadNameFonts(unittest.TestCase):
    def test_version_and_style_cache_invalidated(self):
        self.assertIn("versionCode = 215", GRADLE)
        self.assertIn('versionName = "1.214.0"', GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 223", BASE)

    def test_road_labels_only_larger_dark_haloed(self):
        self.assertIn('label.getString("sourceLayer") == "roads"', BASE)
        self.assertIn('label.getDouble("textSize") + 2.5', BASE)
        self.assertIn('roadTextSize + 3.5', BASE)
        self.assertIn('roadTextSize + 5.5', BASE)
        self.assertIn('if (isRoadLabel) "#1F1A14"', BASE)
        self.assertIn('if (isRoadLabel) "#FFFFFF"', BASE)
        self.assertIn('if (isRoadLabel) 2.6', BASE)
        self.assertIn('isRoadLabel -> 4', BASE)

    def test_arabic_joining_and_upright_preserved(self):
        self.assertNotIn('"text-letter-spacing"', BASE)
        self.assertIn('.put("text-keep-upright", true)', BASE)
        self.assertIn('label.getString("fontStack").replace(" ", "")', BASE)

if __name__ == "__main__":
    unittest.main()
