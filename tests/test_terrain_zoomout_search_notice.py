"""1.21.0 terrain zoom-out + no search notice."""
import pathlib,unittest
R=pathlib.Path(__file__).resolve().parents[1]
MAIN=(R/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SCRIPT=(R/"scripts/build_oman_terrain_package.py").read_text()
GRADLE=(R/"app/build.gradle.kts").read_text()
class T(unittest.TestCase):
 def test_version(self):
  self.assertIn("versionCode = 112",GRADLE);self.assertIn('versionName = "1.111.0"',GRADLE)
  self.assertIn('Text("الإصدار 1.111.0")',MAIN)
 def test_pack_from_zoom0_revision(self):
  self.assertIn('"MINZOOM=0"',SCRIPT);self.assertIn('tile_info["minZoom"] != 0',SCRIPT)
  self.assertIn('+ ".4"',SCRIPT)
 def test_no_search_notice(self):
  self.assertNotIn("من قاعدة البيانات المحلية",MAIN)
  self.assertNotIn("تم الانتقال إلى الإحداثيات",MAIN)
if __name__=="__main__":unittest.main()
