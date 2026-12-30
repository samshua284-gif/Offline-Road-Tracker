"""1.52.0: square keeps shown size after pressing download (Hilal)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class SquareSizePinnedTest(unittest.TestCase):
    def test_fit_never_zooms_in_to_fill(self):
        self.assertNotIn("targetPixels * 0.82", MAIN)
        self.assertIn("selectionFitZoom(currentZoom, boxPixels, targetPixels)", MAIN)
    def test_download_press_freezes_fit(self):
        owner = MAIN.index("val startSelectionDownload")
        press = MAIN.index("selectionInitialFitDone = true", owner)
        self.assertIn("clearAreaRunning = true", MAIN[press:press+200])
        start = MAIN.index("ClearAreaDownloadService.start(", press)
        self.assertLess(press, start)
    def test_reopen_restores_exact_download_zoom(self):
        self.assertIn("ClearAreaImageryManager.downloadZoom!!", MAIN)
        self.assertIn("zoom = mapInstance?.cameraPosition?.zoom", MAIN)
    def test_panel_height_reserved_before_download(self):
        self.assertIn("Box(Modifier.fillMaxWidth().height(52.dp))", MAIN)
        self.assertIn("Box(Modifier.fillMaxWidth().height(24.dp))", MAIN)
    def test_version(self):
        self.assertIn("versionCode = 178", GRADLE)
        self.assertIn('versionName = "1.177.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.177.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
