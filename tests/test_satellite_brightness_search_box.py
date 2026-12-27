import pathlib,unittest
ROOT=pathlib.Path(__file__).resolve().parent.parent
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
MGR=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text(encoding='utf-8')
class SatelliteBrightnessSearchBoxTest(unittest.TestCase):
 def test_version(self):
  self.assertIn('versionCode = 53',GRADLE);self.assertIn('versionName = "1.52.0"',GRADLE)
 def test_satellite_highlights_tamed(self):
  self.assertIn('"terrain" -> 1.0; "hybrid" -> 0.80; else -> 0.82',MGR)
  self.assertIn('"terrain" -> 0.0; "hybrid" -> -0.08; else -> -0.04',MGR)
 def test_search_result_no_auto_box(self):
  self.assertEqual(MAIN.count('selectedMapCoordinate = coordinate'),1)
  self.assertNotIn('selectedMapCoordinate = point',MAIN)
  self.assertGreaterEqual(MAIN.count('selectedMapCoordinate = null'),3)
if __name__=='__main__':unittest.main()
