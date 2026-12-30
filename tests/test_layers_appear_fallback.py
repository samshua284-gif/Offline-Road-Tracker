import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
MGR=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
CLEAR=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
class LayersAppearFallback(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.171.0"',GRADLE)
        self.assertIn('versionCode = 172',GRADLE)
        self.assertIn('minSdk = 23',GRADLE)
        self.assertIn('Text("الإصدار 1.171.0")',MAIN)
        self.assertIn('MAP_LABEL_RULES_VERSION = 204',MGR)
    def test_blur_fix_preserved(self):
        self.assertIn('featherLayerId(area.id, band) + "-sharp"',CLEAR)
        self.assertIn('val contrast: Any = taper(0.04, -0.22)',CLEAR)
    def test_labels_failure_never_hides_layer(self):
        self.assertIn('Appearance first',MAIN)
        self.assertIn('val result = valid ?: built',MAIN)
        self.assertIn('deferred.complete(result)',MAIN)
        self.assertNotIn('?: return@runCatching null\n                            style.put("glyphs"',MAIN)
        self.assertIn('if (labelsUrl != null) run {',MAIN)
    def test_labels_failure_not_poisoned_and_repair_prewarm(self):
        self.assertIn('Never poison the cache with a failure',MAIN)
        self.assertIn('!styleHasAllLabels(cachedStyle)',MAIN)
if __name__=='__main__':unittest.main()
