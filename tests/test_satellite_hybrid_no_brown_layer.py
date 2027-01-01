import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class T(unittest.TestCase):
 def test_version(self):
  self.assertIn("versionCode = 212",GRADLE);self.assertIn('versionName = "1.211.0"',GRADLE)
 def test_full_opacity_no_fade(self):
  self.assertIn('.put("raster-opacity",\n                                    if (installed.layerType == "hybrid") 0.94 else 1.0)',MGR)
  self.assertNotIn('.put(4.5).put(0.0).put(6.5)\n                                    .put(if (installed.layerType == "hybrid")',MGR)
 def test_natural_colour_no_brown_wash(self):
  self.assertIn('"terrain" -> 1.0; "hybrid" -> 1.0; else -> 1.0',MGR)
  self.assertIn('.put(14.0).put(0.12)',MGR);self.assertIn('.put(14.0).put(0.15)',MGR);self.assertIn('.put(14.0).put(0.10)',MGR)
  self.assertNotIn('else -> 0.82',MGR)
 def test_overzoom_source_range(self):
  self.assertIn('source.put("minzoom", tileMinZoom)',MGR);self.assertIn('.put("maxzoom", tileMaxZoom)',MGR)
if __name__=="__main__":unittest.main()
