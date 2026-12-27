"""1.42.0: cancel pack/layer downloads, no conflicts, delete guard."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
WORKER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt").read_text(encoding="utf-8")
DL = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/AtomicFileDownloader.kt").read_text(encoding="utf-8")

class CancelGuardTest(unittest.TestCase):
    def test_cancel_button_for_pack_and_layers(self):
        self.assertIn("cancelWorkById(workInfo.id)", MAIN)
        self.assertIn('Text("إلغاء التنزيل")', MAIN)
        self.assertIn("STAGE_INSTALLING", MAIN)
        self.assertIn("fun cancelCountryBundle", WORKER)
        self.assertIn("fun cancelLayer", WORKER)

    def test_cancel_is_cooperative_and_resumable(self):
        self.assertIn("shouldContinue = { !isStopped }", WORKER)
        self.assertIn("CancellationException", DL)
        # Partial segments are not deleted on cancel.
        cancel_block = DL[DL.index("Cooperative cancel"):DL.index("Cooperative cancel")+400]
        self.assertNotIn("delete()", cancel_block)

    def test_compile_regressions_337(self):
        # Build #337: downloadSegment must declare shouldContinue, and
        # RATE_LIMITED must be defined where fetchTile returns it.
        self.assertIn("progress: ProgressReporter,\n        shouldContinue: () -> Boolean", DL)
        self.assertIn("private const val RATE_LIMITED = -2L", MGR)

    def test_no_conflicting_duplicate_downloads(self):
        self.assertIn("packDownloadActive", MAIN)
        self.assertGreaterEqual(MAIN.count("!packDownloadActive"), 4)
        self.assertEqual(WORKER.count("ExistingWorkPolicy.KEEP"), 2)
        self.assertNotIn("APPEND_OR_REPLACE", WORKER)

    def test_delete_hidden_for_downloading_area(self):
        self.assertIn("downloadAreaId", MGR)
        self.assertIn("if (downloadRunning && id == downloadAreaId) return false", MGR)
        self.assertIn("isDownloadingArea", MAIN)
        self.assertIn("if (!isDownloadingArea)", MAIN)

    def test_delete_other_areas_needs_confirmation(self):
        self.assertIn("clearAreaPendingDelete", MAIN)
        self.assertIn("حذف المنطقة الواضحة نهائياً؟", MAIN)

    def test_square_visible_above_panel_and_map_free(self):
        self.assertIn("val pinnedBounds = if (clearAreaRunning)", MAIN)
        self.assertNotIn("setAllGesturesEnabled(false)", MAIN)
        self.assertIn("selectionInitialFitDone = false", MAIN)
        self.assertIn("إغلاق التحديد أو مغادرة التطبيق والتنزيل يستمر في الخلفية", MAIN)

if __name__ == "__main__":
    unittest.main()
