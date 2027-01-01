import pathlib, unittest
s=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
class T(unittest.TestCase):
 def test_debounced_plan(self):
  self.assertIn('delay(300)',s); self.assertIn('remember(plannedTiles)',s)
  self.assertIn('setAllGesturesEnabled(true)',s)
 def test_version(self):
  self.assertIn('1.222.0',pathlib.Path('app/build.gradle.kts').read_text())
if __name__=='__main__': unittest.main()
