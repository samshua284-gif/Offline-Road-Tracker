"""1.54.0: clear area colour matched, feathered boundary (Hilal)."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class FeatheredColourTest(unittest.TestCase):
    def test_matches_base_grading(self):
        self.assertIn('"raster-contrast", 0.06',MGR)
        self.assertIn('-0.08 else -0.04',MGR)
        self.assertIn('0.80 else 0.82',MGR)
    def test_feathered_boundary_full_core(self):
        self.assertIn('FEATHER_INSETS = listOf(0.0, 0.002, 0.004, 0.006, 0.008, 0.010)',MGR)
        self.assertIn('FEATHER_OPACITIES = listOf(0.18, 0.36, 0.54, 0.72, 0.88, 1.0)',MGR)
        self.assertIn('sourcesJson(downloadedAreas)',MAIN)
        self.assertIn('layersJson(layerType, downloadedAreas)',MAIN)
    def test_version(self):
        self.assertIn('versionCode = 56',GRADLE);self.assertIn('versionName = "1.55.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.55.0")',MAIN)
if __name__=="__main__": unittest.main()
