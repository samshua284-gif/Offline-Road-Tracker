import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class LayerSwitchNoHangTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.128.0"',GRADLE);self.assertIn("versionCode = 129",GRADLE)
        self.assertIn("الإصدار 1.128.0",MAIN)
    def test_no_global_lock_around_layer_builds(self):
        self.assertIn("styleBuildLocks",MGR)
        self.assertIn("val installInFlight",MGR)
        seg=MGR[MGR.index("fun buildOfflineStyleJson("):MGR.index("private fun worldBaseLayers")]
        # package lock only for install-in-flight path
        self.assertEqual(seg.count("synchronized(packageLock)"),1)
        self.assertIn("synchronized(lock)",seg)
    def test_parallel_prewarm_all_four(self):
        self.assertIn("coroutineScope {",MAIN);self.assertIn("async(Dispatchers.IO)",MAIN);self.assertIn("awaitAll()",MAIN)
        self.assertNotIn("delay(120L)\n            }\n        }",MAIN)
    def test_visible_map_stays_alive_while_switching(self):
        self.assertIn("mapStyleEverReady",MAIN)
        self.assertIn("if (!mapStyleEverReady) mapStyleReady = false",MAIN)
        self.assertIn("if (mapStartupTimedOut) {",MAIN)
    def test_disk_style_cache(self):
        self.assertIn("readDiskLayerStyle(buildKey)",MAIN)
        self.assertIn("writeDiskLayerStyle(buildKey, it)",MAIN)
        self.assertIn("MAP_LABEL_RULES_VERSION",MAIN)
if __name__=="__main__": unittest.main()
