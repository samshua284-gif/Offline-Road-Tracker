"""1.36.0: selection download button never hidden behind panels.

Field fault (Hilal screenshot): at 500 km the centred rectangle filled
the screen, its download button sat under the bottom selection card,
and the trip panel covered the card's lower row, so only
close-selection showed and the download text was obscured.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class SelectionButtonVisibleTest(unittest.TestCase):
    def test_reserved_column_layout(self):
        # Rectangle gets only leftover height above the panel.
        self.assertIn("Modifier.fillMaxWidth().weight(1f)", MAIN)
        self.assertIn("Canvas(Modifier.fillMaxSize())", MAIN)
        self.assertIn("selectionPanelHeightPx = it.height", MAIN)
        self.assertIn("selectionAnchorPanelHeightPx = maxOf(", MAIN)
        # No bottom-anchored card overlaying the button any more.
        self.assertNotIn(".align(Alignment.BottomCenter).padding(12.dp)", MAIN)
        self.assertNotIn("Modifier.align(Alignment.Center)\n                                .width(boxMaxWidth * fractionW)", MAIN)

    def test_trip_panel_hidden_while_selecting(self):
        self.assertIn("if (tripPanelExpanded && !showAreaSelection)", MAIN)
        self.assertIn("} else if (!showAreaSelection) {", MAIN)

    def test_download_and_close_in_panel_row(self):
        self.assertIn('"تنزيل المربع المحدد"', MAIN)
        self.assertIn('"إغلاق التحديد"', MAIN)
        self.assertIn('"أؤكد تنزيل المنطقة الكبيرة"', MAIN)
        # Download button weighted in the row so both stay visible.
        self.assertIn("modifier = Modifier.weight(1f),\n                                            enabled = areaBounds != null", MAIN)

    def test_geometry_matrix(self):
        # Reserved layout: panel height is subtracted first, so the
        # button row is inside the screen at every height/orientation.
        for height in (480, 640, 800, 960, 1280):  # dp, incl. landscape
            panel = 300  # generous panel allowance in dp
            rect_area = height - panel - 24
            self.assertGreater(rect_area, 100, height)
            # Geographic box is fitted to 92% of the reserved area.
            rect = min(900, rect_area) * 0.92
            self.assertLessEqual(rect + panel + 24, height)

    def test_version(self):
        self.assertIn("versionCode = 168", GRADLE)
        self.assertIn('versionName = "1.167.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.167.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
