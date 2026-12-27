"""1.41.0: square and map pinned while download runs; close note."""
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
        self.assertIn("cameraZoom = mapInstance?.cameraPosition?.zoom", MAIN)

    def test_square_pinned_to_download_bounds_not_camera(self):
        self.assertIn("val pinnedBounds = if (clearAreaRunning)", MAIN)
        self.assertIn("val areaBounds = pinnedBounds ?:", MAIN)

    def test_map_pinned_while_running(self):
        self.assertIn("map.uiSettings.setAllGesturesEnabled(false)", MAIN)
        self.assertIn("map?.uiSettings?.setAllGesturesEnabled(true)", MAIN)
        # No refit zoom while running; camera restored deterministically.
        self.assertIn("if (!clearAreaRunning && map != null", MAIN)
        self.assertIn("ClearAreaImageryManager.downloadZoom", MAIN)

    def test_close_note_beside_close_button(self):
        note = MAIN.index("إغلاق التحديد والتنزيل يستمر في الإعدادات")
        close = MAIN.index('Text("إغلاق التحديد")')
        self.assertLess(close, note)
        self.assertLess(note - close, 600)

    def test_version(self):
        self.assertIn("versionCode = 42", GRADLE)
        self.assertIn('versionName = "1.41.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.41.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
