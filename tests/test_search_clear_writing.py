"""1.86.0: clear mark at the edge of the search box (Hilal).

One press deletes the writing/coordinate from the first press; the
mark appears only while writing/coordinate is in the box.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class SearchClearWritingTest(unittest.TestCase):
    def test_mark_only_when_writing_present(self):
        self.assertIn("if (searchText.isNotEmpty()) {", MAIN)
        self.assertIn('contentDescription = "حذف الكتابة من البحث"', MAIN)
        # The old always-visible hide-search X is gone from the field.
        self.assertNotIn('contentDescription = "إخفاء البحث"', MAIN)
    def test_one_press_clears_text_results_pin(self):
        self.assertIn("IconButton(onClick = { clearSearchWriting() })", MAIN)
        body = MAIN.split("fun clearSearchWriting() {", 1)[1].split("\n    }", 1)[0]
        for text in ('searchText = ""',
                     "offlineSearchResults = emptyList()",
                     'searchStatus = ""',
                     "handler.removeCallbacks(it)",
                     "map.removeMarker(marker)"):
            self.assertIn(text, body)
    def test_focus_kept_for_new_writing(self):
        self.assertIn(".focusRequester(searchFocusRequester)", MAIN)
        self.assertIn("searchFocusRequester.requestFocus()", MAIN)
    def test_stale_results_do_not_reappear_after_clear(self):
        self.assertIn("if (searchText.trim() != query) return@post", MAIN)
        self.assertIn("if (it.isBlank()) {", MAIN)
    def test_coordinate_and_changed_name_search_preserved(self):
        for text in ("CoordinateSearch.parse(query)", "اسم عدّلته • الأصلي: ",
                     "حذف اسمي", "إخفاء الأصلي فقط"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 87", GRADLE)
        self.assertIn('versionName = "1.86.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.86.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
