import pathlib, unittest
C = pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
A = pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
S = pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaDownloadService.kt').read_text()
O = pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
G = pathlib.Path('app/build.gradle.kts').read_text()

class T(unittest.TestCase):
    def test_whole_oman_plan(self):
        self.assertIn('WHOLE_OMAN_MAX_ZOOM = 15', C)
        self.assertIn('WHOLE_OMAN_BOUNDS = doubleArrayOf(51.8, 16.6, 60.0, 26.5)', C)
        self.assertIn('for (zoom in MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM)', C)
        self.assertIn('planWholeOman()', C)
        self.assertIn('tileCap = if (wholeOman) Int.MAX_VALUE else MAX_TILES', C)
        # Square remains default/capped.
        self.assertIn('const val MAX_TILES = 25_000', C)
        self.assertIn('تنزيل المربع المحدد', A)

    def test_estimate_confirmation_progress_cancel_resume(self):
        self.assertIn('estimatedWholeOmanBytes', C)
        self.assertIn('حجم تقديري', A)
        self.assertIn('(تقدير فقط؛ الحجم الفعلي يُقاس أثناء التنزيل)', A)
        self.assertIn('wholeOmanConfirm', A)
        self.assertIn('أؤكد تنزيل عُمان كاملة', A)
        self.assertIn('إلغاء التنزيل', A)
        self.assertIn('استئناف تنزيل عُمان كاملة', A)
        self.assertIn('الاستئناف للناقص فقط', A)
        # Existing foreground service: progress, cancel, persisted resume.
        self.assertIn('savePending', S)
        self.assertIn('ACTION_CANCEL', S)
        self.assertIn('onProgress', S)

    def test_offline_both_layers_no_feather_merge(self):
        self.assertIn('if (isWholeOman(area)) return raw', C)
        self.assertIn('!isWholeOman(area) && area.tileCount > 0', C)
        self.assertIn('isWholeOman(a) || isWholeOman(b)', C)
        self.assertIn('areas.flatMap { layersJson(layerType, it) }', C)
        self.assertIn('pending.chunked(4096)', C)

    def test_version(self):
        self.assertIn('MAP_LABEL_RULES_VERSION = 232', O)
        self.assertIn('versionName = "1.225.0"', G)
        self.assertIn('versionCode = 226', G)
        self.assertIn('Text("الإصدار 1.225.0")', A)

if __name__ == '__main__':
    unittest.main()
