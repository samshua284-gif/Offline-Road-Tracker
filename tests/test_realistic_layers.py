import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
KT=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
class RealisticLayersTest(unittest.TestCase):
 def test_terrain_not_metallic(self):
  self.assertNotIn('offline-terrain-hillshade-boost',KT)
  self.assertNotIn('"hillshade-highlight-color", "#FFFFFF"',KT)
  self.assertIn('"hillshade-highlight-color", "#E8D3AC"',KT)
  self.assertIn('"hillshade-shadow-color", "#4E3822"',KT)
  self.assertIn('0.0 to 0.0, 4.5 to 0.0, 6.5 to 1.25, 9.0 to 1.0',KT)
  self.assertIn('12.0 to 0.55, 15.0 to 0.40, 24.0 to 0.34',KT)
  self.assertIn('.put(13.0).put(0.94).put(16.0).put(0.90)',KT)
 def test_all_layers_natural(self):
  self.assertIn('"raster-contrast", if (installed.layerType == "terrain") 0.0 else 0.06',KT)
  self.assertIn('"hybrid" -> -0.08; else -> -0.04',KT)
  self.assertIn('"#A8C8D8"',KT);self.assertIn('"#D9C2A3"',KT)
  self.assertIn('sourceLayer == "populated_places" && (onImagery || reliefBase) -> 0.08',KT);self.assertIn('"background-color", "#A9C9DA"',KT)
 def test_version(self):
  self.assertIn('versionCode = 54',GRADLE);self.assertIn('versionName = "1.53.0"',GRADLE)
if __name__=='__main__':unittest.main()
