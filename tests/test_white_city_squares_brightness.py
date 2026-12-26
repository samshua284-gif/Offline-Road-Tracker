"""1.27.0: white city squares hybrid/terrain, satellite still bright."""
import pathlib, unittest
R=pathlib.Path(__file__).resolve().parents[1]
KT=(R/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE=(R/"app/build.gradle.kts").read_text()
MAIN=(R/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SAT=(R/"scripts/build_oman_satellite_package.py").read_text()
HYB=(R/"scripts/build_oman_hybrid_package.py").read_text()
class T(unittest.TestCase):
  def test_version(self):
    self.assertIn("versionCode = 28",GRADLE);self.assertIn('versionName = "1.27.0"',GRADLE)
    self.assertIn('Text("الإصدار 1.27.0")',MAIN)
  def test_no_white_city_squares(self):
    self.assertIn('sourceLayer == "populated_places" && (onImagery || reliefBase) -> 0.08',KT)
    self.assertIn('onImagery && sourceLayer == "buildings" -> 0.55',KT)
    self.assertIn('onImagery -> 0.28',KT)
    self.assertNotIn("onImagery) 0.72",KT)
  def test_satellite_brightness_tamed_in_app(self):
    self.assertIn('"terrain" -> 1.0; "hybrid" -> 0.74; else -> 0.76',KT)
    self.assertIn('"raster-contrast", if (installed.layerType == "terrain") 0.0 else -0.04',KT)
  def test_satellite_pack_highlight_rolloff_merged(self):
    self.assertIn("tone * (1.0 - 0.25 * (tone / 255.0) ** 2)",SAT)
    self.assertIn('strftime("%Y.%m.%d") + ".4"',SAT)
    # rolloff math: highlights compressed, shadows near-untouched
    f=lambda x: x*(1-0.25*(x/255)**2)
    self.assertAlmostEqual(f(255),191.25,places=1)
    self.assertGreater(f(64),62.9)
  def test_hybrid_carries_highest_revision(self):
    self.assertIn("max(revisions)",HYB)
if __name__=="__main__": unittest.main()
