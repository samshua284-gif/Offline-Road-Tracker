import pathlib, unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
O=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
 def test_indexed_no_scan(self):
  self.assertIn('val (actualCount, actualBytes) = if (wholeOman)',C)
  self.assertIn('metaTiles to metaBytes',C)
 def test_single_lazy_layer(self):
  self.assertIn('Native sharp band per downloaded zoom',C)
  self.assertIn('wholeOman = true',C)
  self.assertIn('val effectiveOpacity: Any = if (wholeOman) opacity',C)
 def test_version(self):
  self.assertIn('MAP_LABEL_RULES_VERSION = 232',O)
  self.assertIn('versionName = "1.225.0"',G); self.assertIn('versionCode = 226',G)
  self.assertIn('Text("الإصدار 1.225.0")',A)
if __name__=='__main__': unittest.main()
