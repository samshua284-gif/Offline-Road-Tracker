"""1.20.0: mountains gone from terrain, blurry squares satellite/hybrid."""
import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
KT=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class SquaresTest(unittest.TestCase):
 def test_true_tile_sizes_no_128(self):
  self.assertIn('if (role == "raster") source.put("tileSize", 256)',KT)
  self.assertIn('if (role == "raster-dem") source.put("tileSize", 256)',KT)
  self.assertNotIn('source.put("tileSize", 128)',KT)
 def test_mountains_strong_relief(self):
  self.assertIn('"hillshade-shadow-color", "#4E3822"',KT)
  self.assertIn("0.0 to 1.15, 5.0 to 1.05, 9.0 to 0.85",KT)
  self.assertIn('.put(13.0).put(0.94).put(16.0).put(0.90)',KT)
 def test_imagery_detail_not_washed(self):
  self.assertIn('.put("raster-contrast", 0.08)',KT)
  self.assertIn('.put("raster-resampling", "linear")',KT)
 def test_version(self):
  self.assertIn("versionCode = 21",GRADLE);self.assertIn('versionName = "1.20.0"',GRADLE)
if __name__=="__main__":unittest.main()
