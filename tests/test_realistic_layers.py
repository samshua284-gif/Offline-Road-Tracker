import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
KT=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
class RealisticLayersTest(unittest.TestCase):
 def test_terrain_not_metallic(self):
  self.assertNotIn('offline-terrain-hillshade-boost',KT)
  self.assertNotIn('"hillshade-highlight-color", "#FFFFFF"',KT)
  self.assertIn('"hillshade-highlight-color", "#F2E4C8"',KT)
  self.assertIn('"hillshade-shadow-color", "#6B543A"',KT)
  self.assertIn('0.0 to 1.15, 5.0 to 1.05, 9.0 to 0.85',KT)
  self.assertIn('12.0 to 0.55, 15.0 to 0.40, 24.0 to 0.34',KT)
  self.assertIn('.put(13.0).put(0.84).put(16.0).put(0.78)',KT)
 def test_all_layers_natural(self):
  self.assertIn('"raster-contrast", 0.04',KT)
  self.assertIn('if (installed.layerType == "hybrid") -0.12 else -0.08',KT)
  self.assertIn('"#A8C8D8"',KT);self.assertIn('"#D9C2A3"',KT)
  self.assertIn('if (onImagery) 0.72',KT);self.assertIn('"terrain" -> "#E7D9B8"',KT)
 def test_version(self):
  self.assertIn('versionCode = 18',GRADLE);self.assertIn('versionName = "1.17.0"',GRADLE)
if __name__=='__main__':unittest.main()
