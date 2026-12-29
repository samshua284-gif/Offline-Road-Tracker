import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class DelayedLayerFalseAlarmTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.147.0"',GRADLE)
        self.assertIn("versionCode = 148",GRADLE)
        self.assertIn("الإصدار 1.147.0",MAIN)
    def test_watchdog_not_eight_seconds_from_composition(self):
        self.assertNotIn("delay(8000L)\n        if (!mapStyleReady) mapStartupTimedOut = true",MAIN)
        self.assertIn("installedPackagesSignature, mapStyleLoadGeneration",MAIN)
        self.assertIn("now - waitStartedAt >= 30000L",MAIN)
        self.assertIn("now - mapStyleLoadStartedAt >= 30000L",MAIN)
        self.assertIn("val downloadActive = offlineDownloadWorkInfos.any",MAIN)
    def test_first_activation_build_is_progress(self):
        self.assertIn("fun beginMapStyleLoad()",MAIN)
        self.assertIn("beginMapStyleLoad()",MAIN)
        self.assertIn("layerStyleBuildsInFlight",MAIN)
        self.assertIn("buildLayerStyleOnce",MAIN)
        self.assertIn('activeOfflineMapPackageId == null &&\n                        it.layerType == "road" -> 0',MAIN)
    def test_transient_failure_rebuilds_silently(self):
        i=MAIN.index("addOnDidFailLoadingMapListener")
        seg=MAIN[i:i+1800]
        self.assertIn("rebuild silently",seg)
        self.assertIn("mapStartupTimedOut = false",seg)
        self.assertIn("} else if (!mapStyleReady) {",seg)
    def test_genuine_failure_still_shows_card(self):
        self.assertIn("تأخر فتح الطبقة",MAIN)
        self.assertIn("إعادة بناء الطبقة",MAIN)
        self.assertIn("تعذر قراءة هذه الطبقة؛ اختر طبقة أخرى من الطبقات الأربع",MAIN)
if __name__=="__main__": unittest.main()
