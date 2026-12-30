"""Square pinned to download bounds; map moves freely (1.42.0)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class PinnedSelectionTest(unittest.TestCase):
    def test_download_bounds_and_zoom_remembered(self):
        for name in ("downloadWest", "downloadSouth", "downloadEast",
                     "downloadNorth", "downloadSideKm", "downloadZoom"):
            self.assertIn(name, MGR)
        self.assertIn("downloadWest = areaBounds?.get(0)", MGR)
        self.assertIn("zoom = mapInstance?.cameraPosition?.zoom", MAIN)

    def test_square_pinned_to_download_bounds_not_camera(self):
        self.assertIn("val pinnedBounds = if (clearAreaRunning)", MAIN)
        self.assertIn("val areaBounds = pinnedBounds ?:", MAIN)

    def test_map_moves_freely_while_running(self):
        # 1.42.0: gestures stay enabled; no camera restore fighting user.
        self.assertNotIn("setAllGesturesEnabled(false)", MAIN)
        self.assertIn("map?.uiSettings?.setAllGesturesEnabled(true)", MAIN)
        # Fit once above panel on reopen, then never refit while running.
        self.assertIn("selectionAnchorPanelHeightPx > 0", MAIN)
        self.assertIn("(!clearAreaRunning && boxPixels > targetPixels)", MAIN)

    def test_close_note_beside_close_button(self):
        note = MAIN.index("إغلاق التحديد أو مغادرة التطبيق والتنزيل يستمر في الخلفية")
        # Expanded close button (folded bar has one too, 1.146.0).
        close = MAIN.rindex('Text("إغلاق التحديد")', 0, note)
        self.assertLess(close, note)
        self.assertLess(note - close, 600)

    def test_version(self):
        self.assertIn("versionCode = 163", GRADLE)
        self.assertIn('versionName = "1.162.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.162.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
