import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
DB=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text()
CLEAR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
MANIFEST=(ROOT/"app/src/main/AndroidManifest.xml").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class StartupOomMemory(unittest.TestCase):
 def test_version_and_large_heap(self):
  self.assertIn('versionName = "1.177.0"',GRADLE);self.assertIn('versionCode = 178',GRADLE)
  self.assertIn('android:largeHeap="true"',MANIFEST)
 def test_one_prewarm_heap_guarded(self):
  self.assertIn('Sequential, not one async waiter',MAIN)
  self.assertIn('runtime.maxMemory() * 6 / 10',MAIN)
  self.assertIn('delay(1200L)',MAIN)
 def test_bounded_style_caches(self):
  self.assertIn('while (layerStyleCache.size > 1 ||',MAIN)
  self.assertIn('rememberBaseStyle',MGR)
  self.assertIn('styleCache.keys.filter { it != key }',MGR)
 def test_labels_streamed(self):
  self.assertIn('writeMapLabelFeaturesJson(out)',MAIN)
  self.assertIn('fun writeMapLabelFeaturesJson(out: OutputStream)',DB)
  self.assertNotIn('val features = JSONArray()',DB)
 def test_no_full_parse_or_asset_bytes(self):
  self.assertNotIn('val style = JSONObject(json)',MAIN)
  self.assertNotIn('readBytes()',MGR.split('worldBaseData')[1].split('packageLock')[0])
 def test_feather_delayed_one_bitmap(self):
  self.assertIn('Thread.sleep(10000L)',CLEAR)
  self.assertIn('Bitmap.createBitmap(pixels, w, h',CLEAR)
if __name__=="__main__":unittest.main()
