import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MGR = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
UI = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()

class Lifecycle(unittest.TestCase):
    def test_meta_written_at_start_and_periodically(self):
        self.assertIn("writeMeta(\n                    resumable?.tileCount", MGR)
        self.assertIn("now - lastMeta >= 5_000", MGR)
        self.assertLess(MGR.index("resumable?.tileCount"), MGR.index("for (pass in 0..5)"))
    def test_process_wide_state(self):
        for token in ["@Volatile var downloadRunning","@Volatile var downloadProgress",
                      "@Volatile var downloadStatus","downloadCenterLat"]:
            self.assertIn(token, MGR)
        self.assertIn("ClearAreaImageryManager.downloadRunning", UI)
    def test_only_explicit_cancel(self):
        # Explicit cancel in expanded panel and collapsed bar only.
        self.assertEqual(UI.count("ClearAreaDownloadService.cancel(context)"), 2)
        self.assertIn("val complete = failures.get() == 0 && !cancelled", MGR)
    def test_double_start_guard(self):
        self.assertIn("if (downloadRunning)", MGR)
    def test_go_to_map_only_while_running_and_wording(self):
        self.assertIn("if (clearAreaRunning) OutlinedButton", UI)
        self.assertNotIn("كالحارس", UI)
        self.assertIn("مناطق واضحة", UI)
    def test_resume_partial(self):
        self.assertIn("val resumableArea = list().firstOrNull", MGR)
        self.assertIn("isValidJpeg(file)", MGR)

if __name__ == "__main__":
    unittest.main()

class CompactSettingsAfterComplete(unittest.TestCase):
    def test_layer_details_hidden_when_complete(self):
        self.assertIn("عُمان كاملة مثبتة • الطبقات الأربع دون إنترنت", UI)
        self.assertIn("if (installedOmanLayers < 4) installedMapPackages.forEach", UI)
        self.assertIn('if (installedOmanLayers < 4) listOf("road"', UI)
        self.assertIn("المصادر: $shortAttribution", UI)
