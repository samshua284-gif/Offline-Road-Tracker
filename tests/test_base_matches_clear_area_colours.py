import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
BASE=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
CLEAR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class T(unittest.TestCase):
 def test_version_and_style_cache_invalidated(self):
  self.assertIn("versionCode = 216",GRADLE);self.assertIn('versionName = "1.215.0"',GRADLE)
  self.assertIn("MAP_LABEL_RULES_VERSION = 224",BASE)
 def test_base_graded_to_clear_area_measured(self):
  self.assertIn("204/162/116",BASE);self.assertIn("130/119/82",BASE)
  self.assertIn(".put(14.0).put(0.38).put(18.0).put(0.22)",BASE)
  self.assertIn(".put(14.0).put(-0.28).put(18.0).put(-0.14)",BASE)
  self.assertIn(".put(14.0).put(0.76).put(18.0).put(0.82)",BASE)
  self.assertIn('.put("raster-opacity",\n                                    1.0)',BASE)
 def test_clear_area_untouched_natural(self):
  self.assertIn("val contrast: Any = taper(0.18, 0.02)",CLEAR)
  self.assertIn('"hybrid") 0.18 else 0.22',CLEAR)
  self.assertIn('"raster-brightness-max",\n                        1.0',CLEAR)
 def test_terrain_unchanged(self):
  self.assertIn('if (installed.layerType == "terrain") 0.0',BASE)
  self.assertIn('if (installed.layerType == "terrain") 1.0',BASE)
if __name__=="__main__":unittest.main()
