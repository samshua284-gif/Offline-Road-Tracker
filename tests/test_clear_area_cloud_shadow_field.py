import pathlib,unittest
M=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
def cloud(r,g,b):
 d,br=min(r,g,b),max(r,g,b)
 return (d>=95 and br-d<=34 and b*100>=r*88) or (d>=150 and br-d<=42 and b*100>=r*84)
def shadow(r,g,b):
 return max(r,g,b)<=85 and max(r,g,b)-min(r,g,b)<=30
class T(unittest.TestCase):
 def test_measured_pixels(self):
  self.assertTrue(cloud(187,183,174)); self.assertTrue(cloud(131,129,116))
  self.assertTrue(shadow(11,16,10)); self.assertTrue(shadow(55,57,44)); self.assertTrue(shadow(30,31,25))
  self.assertFalse(cloud(149,134,113))  # sand survives
 def test_migration(self):
  self.assertIn('FEATHER_VERSION = 6',M)
  self.assertIn('FEATHER_VERSION - 1 downTo 3',M)  # never opaque originals while migrating
  self.assertIn('area.storagePath.takeIf',M.split('fun ensureFeatheredAsync')[1][:600])
  self.assertIn('shadowOnly',M); self.assertIn('repeat(24)',M)
 def test_version(self):
  self.assertIn('versionName = "1.194.0"',G); self.assertIn('versionCode = 195',G)
if __name__=='__main__': unittest.main()
