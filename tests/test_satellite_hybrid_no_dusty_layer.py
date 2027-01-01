import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
BASE=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
CLEAR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE=(ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class T(unittest.TestCase):
 def test_version_and_style_cache_invalidated(self):
  self.assertIn("versionCode = 213",GRADLE);self.assertIn('versionName = "1.212.0"',GRADLE)
  self.assertIn("MAP_LABEL_RULES_VERSION = 221",BASE)
 def test_base_natural_clear_colours(self):
  self.assertIn('.put("raster-opacity",\n                                    1.0)',BASE)
  self.assertIn(".put(14.0).put(0.18).put(18.0).put(0.02)",BASE)
  self.assertIn(".put(14.0).put(0.22).put(18.0).put(0.04)",BASE)
  self.assertNotIn("0.94 else 1.0",BASE)
 def test_clear_area_no_dust_grade(self):
  self.assertIn("val opacity = 1.0",CLEAR)
  self.assertIn("val contrast: Any = taper(0.18, 0.02)",CLEAR)
  self.assertIn('"hybrid") 0.18 else 0.22',CLEAR)
  self.assertIn('"raster-hue-rotate", 0.0',CLEAR)
  self.assertNotIn("0.79 else 0.81",CLEAR);self.assertNotIn("-0.10 else -0.06",CLEAR)
if __name__=="__main__":unittest.main()
