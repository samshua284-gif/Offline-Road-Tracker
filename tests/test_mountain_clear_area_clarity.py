import pathlib,unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
 def test_pale_mountain_rock_not_cloud(self):
  self.assertIn('darkest >= 205',C);self.assertIn('brightest - darkest <= 16',C);self.assertIn('b >= r',C)
  self.assertNotIn('darkest >= 165',C)
 def test_cloud_needs_substantial_cover(self):
  self.assertIn('cloudy * 100 >= pixels.size * 5',C)
  self.assertIn('cloudCore.count { it } * 100 >= pixels.size * 5',C)
 def test_ring_masks_shadow_only(self):
  self.assertIn('substantialCloud && nearCloud[i] && isShadowPixel(pixels[i])',C)
  self.assertNotIn('>= 70 &&',C)
 def test_existing_areas_remigrate_and_version(self):
  self.assertIn('FEATHER_VERSION = 8',C)
  self.assertIn('versionName = "1.218.0"',G);self.assertIn('versionCode = 219',G)
if __name__=='__main__':unittest.main()
