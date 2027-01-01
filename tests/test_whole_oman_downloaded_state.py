import pathlib, unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
 def test_atomic_index_with_backup(self):
  self.assertIn('meta.json.tmp',C); self.assertIn('meta.json.bak',C)
  self.assertIn('writeMetaAtomic(dir,',C)
 def test_recover_from_files(self):
  self.assertIn('dir.name == WHOLE_OMAN_ID',C)
  self.assertIn('val (counted, countedBytes) = actualTiles(dir)',C)
  self.assertIn('Looper.myLooper() != Looper.getMainLooper()',C)
 def test_no_button_when_complete(self):
  self.assertIn('} else if (wholeArea?.complete == true) {',A)
  self.assertIn('استئناف تنزيل عُمان كاملة',A)
 def test_version(self):
  self.assertIn('versionName = "1.224.0"',G); self.assertIn('versionCode = 225',G)
  self.assertIn('Text("الإصدار 1.224.0")',A)
if __name__=='__main__': unittest.main()
