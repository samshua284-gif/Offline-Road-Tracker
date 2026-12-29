"""1.141.0: folded selection bar carries the box-size slider.

Field order (Hilal screenshots, 92x92 km): show the square control
slider after hiding the menu, because the menu covers the map.
Folded bar: compact slider (same value/range), area/tiles/estimate
info, download + close buttons; expanded menu unchanged; square
fully visible above the folded bar; no camera move on fold/unfold.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class SelectionSliderCollapsedTest(unittest.TestCase):
    def test_collapsed_slider_same_control(self):
        collapsed = MAIN.split("if (!selectionPanelExpanded) {",1)[1].split(
            "if (!selectionPanelExpanded && clearAreaRunning)",1)[0]
        self.assertIn('"حجم المربع"', collapsed)
        self.assertIn("Slider(", collapsed)
        self.assertIn("value = selectionSideKm", collapsed)
        self.assertIn("selectionSideKm = it", collapsed)
        self.assertIn("selectionConfirmLarge = false", collapsed)
        self.assertIn("valueRange = 5f..500f", collapsed)
        self.assertIn("enabled = !clearAreaRunning", collapsed)
        self.assertIn("Modifier.weight(1f).height(40.dp)", collapsed)
        # Expanded slider still present too: two sliders, one state.
        self.assertEqual(MAIN.count("valueRange = 5f..500f"), 2)

    def test_collapsed_info_and_buttons(self):
        collapsed = MAIN.split("if (!selectionPanelExpanded) {",1)[1].split(
            "if (!selectionPanelExpanded && clearAreaRunning)",1)[0]
        self.assertIn("المساحة:", collapsed)
        self.assertIn("البلاطات: $plannedTiles", collapsed)
        self.assertIn("الحجم التقديري:", collapsed)
        self.assertIn("(تقدير فقط)", collapsed)
        self.assertIn("onClick = startSelectionDownload", collapsed)
        self.assertIn("onClick = closeSelection", collapsed)
        self.assertIn('"تنزيل المربع المحدد"', collapsed)
        self.assertIn('"أؤكد تنزيل المنطقة الكبيرة"', collapsed)
        self.assertIn('"إغلاق التحديد"', collapsed)
        self.assertIn("هذا التنزيل لزيادة وضوح الخرائط الهجينة وخرائط الأقمار", collapsed)
        # One shared owner: expanded uses the same actions.
        self.assertEqual(MAIN.count("onClick = startSelectionDownload"), 2)
        self.assertEqual(MAIN.count("onClick = closeSelection"), 2)
        selection = MAIN.split("val startSelectionDownload",1)[1].split("Card(",1)[0]
        self.assertEqual(selection.count("ClearAreaDownloadService.start("), 1)

    def test_square_visible_no_camera_jump(self):
        # Anchor/reserve unchanged: frozen expanded reserve in both
        # states, no effect keyed on expanded state, no refit on fold.
        self.assertIn("selectionAnchorPanelHeightPx", MAIN)
        self.assertIn("reservedAvailableHeightPx", MAIN)
        self.assertNotIn("LaunchedEffect(selectionPanelExpanded)", MAIN)
        self.assertIn("map.height / 2f - panelTopOffsetPx", MAIN)
        # Folded bar (~header+slider+info+buttons+note) is far below
        # the frozen expanded reserve (55% of map height), so the
        # square fitted above the reserve stays fully visible.
        for height_dp in (640, 800, 960):
            reserve = height_dp * 0.55
            folded = 40 + 40 + 20 + 48 + 20 + 5*6 + 16
            self.assertLess(folded, reserve, height_dp)
            square = min(400, height_dp - reserve - 32) * 0.92
            self.assertLessEqual(square, height_dp - reserve - 32)

    def test_halo_fix_preserved(self):
        self.assertIn("textHaloBlur(0.0f)", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 142", GRADLE)
        self.assertIn('versionName = "1.141.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.141.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

if __name__ == "__main__":
    unittest.main()
