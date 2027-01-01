import pathlib,unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
O=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
 def test_sharp_band_native_at_camera_zoom(self):
  # Band b must draw in [b,b+1): tileSize 256 then requests
  # native zoom-b tiles. [b-1,b) left zoom-16 tiles at camera 17.
  self.assertIn('minZoom = band.toDouble()',C)
  self.assertIn('maxZoom = (band + 1).toDouble()',C)
  self.assertNotIn('minZoom = (band - 1).toDouble()',C)
  self.assertIn('if (sharp || bandZoom >= area.maxZoom) 256 else 512',C)
  self.assertIn('return light + sharp',C)
 def test_deepest_band_and_gate_kept(self):
  self.assertIn('bandZooms(area).filter { it < area.maxZoom }',C)
  self.assertIn('.put(12.5).put(0.0).put(14.0).put(opacity)',C)
  self.assertIn('MAP_LABEL_RULES_VERSION = 230',O)
 def test_version(self):
  self.assertIn('versionName = "1.222.0"',G);self.assertIn('versionCode = 223',G)
  self.assertIn('Text("الإصدار 1.222.0")',A)
if __name__=='__main__':unittest.main()
