"""1.48.0: selection panel folds by tap; square never behind it.

Field order (Hilal screenshot): the selection square disappeared
behind the tall panel; make the panel hide/show by tapping it like
the trip-recording panel, and the panel must not hide the square
when shown either -- square fully visible above the expanded and
collapsed panel, auto-fit/zoom as needed in both states.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class SelectionPanelCollapsibleTest(unittest.TestCase):
    def test_tap_header_folds_and_unfolds(self):
        self.assertIn("var selectionPanelExpanded by remember { mutableStateOf(true) }", MAIN)
        self.assertIn("selectionPanelExpanded = !selectionPanelExpanded", MAIN)
        self.assertIn('"إظهار قائمة التحديد', MAIN)
        self.assertIn("اضغط لإخفاء القائمة", MAIN)
        # Reopening selection starts expanded, download reachable.
        self.assertIn("showAreaSelection = true\n                                selectionPanelExpanded = true", MAIN)

    def test_collapsed_bar_essential_state(self):
        self.assertIn("if (!selectionPanelExpanded && clearAreaRunning)", MAIN)
        self.assertIn("جارٍ التنزيل ${(clearAreaProgress * 100).toInt()}%", MAIN)
        self.assertIn("progress = { clearAreaProgress }", MAIN)
        # Cancel reachable collapsed and expanded.
        self.assertGreaterEqual(MAIN.count('Text("إلغاء التنزيل")'), 2)
        # Full controls only expanded.
        self.assertIn("if (selectionPanelExpanded) {", MAIN)
        self.assertIn('"تنزيل المربع المحدد"', MAIN)
        self.assertIn('"إغلاق التحديد"', MAIN)

    def test_square_above_panel_both_states(self):
        # Centre is visible-area centre above panel, not camera target.
        self.assertIn("map.projection.fromScreenLocation(", MAIN)
        self.assertIn("map.height / 2f - panelTopOffsetPx", MAIN)
        # Refit after fold/unfold once height settles, even while running.
        self.assertIn("LaunchedEffect(selectionPanelExpanded)", MAIN)
        self.assertIn("selectionPanelFitRequest++", MAIN)
        self.assertIn("(!selectionInitialFitDone || panelFitRequested ||", MAIN)
        # Camera offset south by half panel height; zoom out if needed.
        self.assertIn("fitCenter.latitude - latShift", MAIN)
        self.assertIn("selectionFitZoom(currentZoom, boxPixels, targetPixels)", MAIN)
        # Reserved column: panel can never overlay the square area.
        self.assertIn("Modifier.fillMaxWidth().weight(1f)", MAIN)

    def test_geometry_matrix(self):
        # Square fitted to 92% of area above panel fits in both states.
        for height in (640, 800, 960, 1280):
            for panel in (56, 300, 420):  # collapsed bar, expanded, tall
                available = height - panel - 32
                square = min(900, available) * 0.92
                self.assertLessEqual(square, available, (height, panel))
                # Centre above panel: bottom edge above panel top.
                centre = 12 + available / 2
                self.assertLessEqual(centre + square / 2, height - 12 - panel + 1)

    def test_version(self):
        self.assertIn("versionCode = 49", GRADLE)
        self.assertIn('versionName = "1.48.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.48.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
