import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
CLEAR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
class SwitchLabelsResumeHang(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.142.0"',GRADLE)
        self.assertIn('versionCode = 143',GRADLE)
        self.assertIn('minSdk = 23',GRADLE)
        self.assertIn('Text("الإصدار 1.142.0")',MAIN)
    def test_blur_fix_preserved(self):
        self.assertIn('featherLayerId(area.id, band) + "-sharp"',CLEAR)
        self.assertIn('val contrast: Any = taper(0.04, -0.22)',CLEAR)
    def test_never_apply_labelless_style(self):
        self.assertNotIn('.getOrDefault(baseStyle)',MAIN)
        self.assertIn('return@runCatching null',MAIN)
        self.assertIn('style.toString().takeIf { styleHasAllLabels(it) }',MAIN)
        self.assertIn('deferred.complete(valid)',MAIN)
        self.assertIn('clearGlyphsDirectoryCache()',MAIN)
        self.assertIn('fun clearGlyphsDirectoryCache()',MGR)
    def test_all_label_buckets_validated(self):
        self.assertIn('(4..12).all { bucket ->',MAIN)
        self.assertIn('MAP_LABEL_RULES_VERSION = 195',MGR)
    def test_one_style_resident_prewarm_cancelled_on_switch(self):
        self.assertIn('layerStyleCache.size > 1',MAIN)
        self.assertIn('activeOfflineMapPackageId\n    ) {',MAIN)
        self.assertIn('delay(1200L)',MAIN)
    def test_generation_guard_and_resume_recovery(self):
        self.assertIn('val loadGeneration = mapStyleLoadGeneration',MAIN)
        self.assertIn('loadGeneration != mapStyleLoadGeneration',MAIN)
        self.assertIn('LaunchedEffect(appResumed)',MAIN)
        self.assertIn('mapStyleLoadStartedAt >= 10000L',MAIN)
if __name__=="__main__":unittest.main()
