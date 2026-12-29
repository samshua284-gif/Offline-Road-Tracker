import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
class PortraitRotationNoBlack(unittest.TestCase):
 def test_rotation_keeps_map_and_repaints(self):
  manifest=(ROOT/'app/src/main/AndroidManifest.xml').read_text()
  main=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
  self.assertIn('android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|density"',manifest)
  self.assertIn('LocalConfiguration.current',main)
  self.assertIn('mapView.requestLayout()',main);self.assertIn('mapView.invalidate()',main)
  self.assertIn('versionName = "1.147.0"',(ROOT/'app/build.gradle.kts').read_text())
if __name__=="__main__":unittest.main()
