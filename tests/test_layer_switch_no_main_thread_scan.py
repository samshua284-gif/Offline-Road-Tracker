import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class LayerSwitchNoMainThreadScan(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.140.0"',GRADLE)
        self.assertIn('versionCode = 141',GRADLE)
        self.assertIn('Text("الإصدار 1.140.0")',MAIN)
    def test_cached_lookup_is_constant_time(self):
        body=MAIN.split("fun cachedLayerStyle(")[1].split("fun diskLayerStyleFile")[0]
        self.assertNotIn("styleHasAllLabels",body)
        self.assertNotIn("styleFileReferencesExist",body)
        self.assertNotIn("featherLayerId",body)
        self.assertIn("synchronized(layerStyleCache) { layerStyleCache[key] }",body)
    def test_validation_once_at_entry(self):
        body=MAIN.split("suspend fun buildLayerStyle(")[1].split("LaunchedEffect(\n        installedPackagesSignature")[0]
        self.assertIn("styleHasAllLabels(built)",body)
        self.assertIn("styleFileReferencesExist(built)",body)
    def test_four_layer_lru_bounded(self):
        self.assertIn("java.util.LinkedHashMap<String, String>(\n                8, 0.75f, true",MAIN)
        self.assertIn("layerStyleCache.size > 4",MAIN)
        self.assertIn("sumOf { it.length } > 8_000_000",MAIN)
    def test_prewarm_soon_includes_active_last(self):
        self.assertIn("delay(400L)",MAIN)
        self.assertIn("if (it.packageId == activeOfflineMapPackageId) 1 else 0",MAIN)
        self.assertIn("runtime.maxMemory() * 7 / 10",MAIN)
    def test_disk_styles_survive_cache_clear(self):
        body=MAIN.split("fun diskLayerStyleFile")[1].split("suspend fun readDiskLayerStyle")[0]
        self.assertIn("context.filesDir",body)
        self.assertIn("context.cacheDir, primary.name",MAIN)
    def test_fresh_style_no_override_skips_filter_rewrite(self):
        self.assertIn("if (freshStyle && nameOverrides.isEmpty()) return",MAIN)
if __name__=="__main__":unittest.main()
