"""1.42.0: go-to-map button beside square download; no «كالحارس» wording."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class GoToMapClearAreaTest(unittest.TestCase):
    def test_no_guardian_wording_user_facing(self):
        self.assertNotIn("كالحارس", MAIN)
        self.assertIn('Text("مناطق واضحة"', MAIN)

    def test_go_to_map_button_beside_selection(self):
        self.assertIn('Text("الذهاب إلى الخريطة")', MAIN)
        sel = MAIN.index('Text("تحديد مربع على الخريطة وتنزيله")')
        go = MAIN.index('Text("الذهاب إلى الخريطة")')
        self.assertLess(sel, go)
        # Same settings row: both weighted buttons.
        row = MAIN.rindex("Row(", 0, sel)
        self.assertIn("Modifier.weight(1f)", MAIN[row:go])

    def test_go_to_map_reopens_same_square_uninterrupted(self):
        # Download centre remembered at download start.
        self.assertIn("clearAreaDownloadCenterLat = center?.latitude", MAIN)
        self.assertIn("clearAreaDownloadCenterLon = center?.longitude", MAIN)
        go = MAIN.index('Text("الذهاب إلى الخريطة")')
        block = MAIN[max(0, go - 1600):go]
        # Reopens selection panel on the map; never cancels the download.
        self.assertIn("showAreaSelection = true", block)
        self.assertIn("showSettings = false", block)
        self.assertNotIn("cancelDownload", block)
        # Complete-pack notice preserved when nothing is downloading.
        self.assertIn("installedOmanLayers < 4 && !clearAreaRunning", block)
        self.assertIn("completePackNoticeTick++", block)

    def test_go_to_map_only_while_running(self):
        self.assertIn("if (clearAreaRunning) OutlinedButton(", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 142", GRADLE)
        self.assertIn('versionName = "1.141.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.141.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
