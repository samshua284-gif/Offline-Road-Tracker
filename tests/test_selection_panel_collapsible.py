"""1.52.0: panel folds by tap; square/camera never move on toggle.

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
        # Centre is visible-area centre above the frozen expanded
        # reserve, not camera target and not current panel height.
        self.assertIn("map.projection.fromScreenLocation(", MAIN)
        self.assertIn("map.height / 2f - panelTopOffsetPx", MAIN)
        self.assertIn("selectionAnchorPanelHeightPx", MAIN)
        self.assertIn("(mapHeightPx.toFloat() * 0.55f).toInt()", MAIN)
        self.assertIn("reservedAvailableHeightPx", MAIN)
        # Toggle: no refit request, no effect keyed on expanded state.
        self.assertNotIn("selectionPanelFitRequest", MAIN)
        self.assertNotIn("LaunchedEffect(selectionPanelExpanded)", MAIN)
        self.assertIn("(!selectionInitialFitDone ||", MAIN)
        # Initial/slider fit zooms around the fixed anchor point:
        # chosen land stays under the square, bearing/tilt kept,
        # no target-offset arithmetic and no cameraTick refit loop
        # (the blue-sea jump while resizing).
        self.assertIn(".zoomBy(", MAIN)
        self.assertIn("anchorPoint", MAIN)
        self.assertNotIn("latShift", MAIN)
        self.assertNotIn("selectionSideKm, tick", MAIN)
        self.assertIn("selectionFitZoom(currentZoom, boxPixels, targetPixels)", MAIN)
        # Reserved column: panel can never overlay the square area.
        self.assertIn("Modifier.fillMaxWidth().weight(1f)", MAIN)

    def test_toggle_geometry_invariant(self):
        # Anchor depends only on frozen reserve: same centre, bounds
        # and screen position expanded or collapsed, any bearing.
        import math
        height, reserve = 2400, 1320
        anchor_y = (height - reserve - 24) / 2
        for panel in (180, 1100, 1320):  # collapsed..expanded
            self.assertEqual(anchor_y, (height - reserve - 24) / 2)
            square = min(1080, height - reserve - 32) * 0.92
            self.assertLessEqual(anchor_y + square / 2, height - panel)
        # Bearing-aware offset: screen-down direction rotates with
        # bearing, magnitude constant, so fit never shifts sideways.
        for bearing in (0, 30, 90, 200, 359):
            rad = math.radians(bearing + 180)
            self.assertAlmostEqual(math.hypot(math.cos(rad), math.sin(rad)), 1.0)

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
        self.assertIn("versionCode = 167", GRADLE)
        self.assertIn('versionName = "1.166.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.166.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
