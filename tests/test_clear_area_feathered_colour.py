"""1.70.0: true alpha feather, measured colour match (Hilal)."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class FeatheredColourTest(unittest.TestCase):
    def test_measured_colour_match(self):
        self.assertIn('val contrast: Any = taper(0.04, -0.22)',MGR)  # proven taper restored 1.146.0
        self.assertIn('if (layerType == "hybrid") -0.10 else -0.06',MGR)
        self.assertIn('0.79 else 0.81',MGR)
        self.assertIn('"raster-hue-rotate", -2.0',MGR)
    def test_true_alpha_feather_wide(self):
        self.assertNotIn('FEATHER_INSETS',MGR)
        self.assertIn('(sideKm * 0.25).coerceIn(1.0, 5.0)',MGR)
        self.assertIn('ensureFeatheredAsync',MGR)
        self.assertIn('Bitmap.CompressFormat.PNG',MGR)
        self.assertIn('t * t * (3 - 2 * t)',MGR)
        self.assertIn('ensureFeatheredAsync(areas)',MAIN)
        self.assertIn('sourcesJson(downloadedAreas)',MAIN)
        self.assertIn('layersJson(layerType, downloadedAreas)',MAIN)
    def test_version(self):
        self.assertIn('versionCode = 164',GRADLE);self.assertIn('versionName = "1.163.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.163.0")',MAIN)
if __name__=="__main__": unittest.main()
