"""1.97.0: selection panel says what the download is for (Hilal).

Screenshot order: clarify at the bottom that this download is to
increase the clarity of the hybrid and satellite maps. The note is
visible expanded (very bottom) and collapsed (under the header).
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
NOTE = "هذا التنزيل لزيادة وضوح الخرائط الهجينة وخرائط الأقمار"

class ClearAreaDownloadPurposeNoteTest(unittest.TestCase):
    def test_note_expanded_and_collapsed(self):
        self.assertEqual(MAIN.count(NOTE), 2)
        # Collapsed: guarded by !selectionPanelExpanded, before progress.
        collapsed = MAIN.index("if (!selectionPanelExpanded) {")
        self.assertLess(collapsed, MAIN.index(NOTE))
        self.assertLess(MAIN.index(NOTE), MAIN.index("if (!selectionPanelExpanded && clearAreaRunning)", collapsed))
        # Expanded: last item, after download/close row and status.
        last = MAIN.rindex(NOTE)
        self.assertGreater(last, MAIN.index('Text("إغلاق التحديد")'))
        self.assertGreater(last, MAIN.index("clearAreaStatus.isNotBlank()"))

    def test_panel_behaviour_preserved(self):
        self.assertIn("selectionPanelExpanded = !selectionPanelExpanded", MAIN)
        self.assertIn('"تنزيل المربع المحدد"', MAIN)
        self.assertIn("selectionAnchorPanelHeightPx", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 137", GRADLE)
        self.assertIn('versionName = "1.136.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.136.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
