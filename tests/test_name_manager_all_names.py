"""1.92.0: name manager lists every user/edited/hidden name, scrolls, no squeezed buttons."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
MGR = MAIN[MAIN.index('title = { Text("إدارة أسماء الخريطة") }'):]
MGR = MGR[:MGR.index("savedPlacePendingDelete?.let")]

class NameManagerAllNamesTest(unittest.TestCase):
    def test_manager_scrolls_so_second_name_is_reachable(self):
        self.assertIn("heightIn(max = 520.dp).verticalScroll(rememberScrollState())", MGR)
    def test_all_names_listed_and_searchable(self):
        self.assertIn("visibleOverrides", MGR)
        self.assertIn("o.customName.contains(filterText", MGR)
        self.assertIn("o.originalName.contains(filterText", MGR)
        self.assertIn("كل أسمائك:", MGR)
        self.assertIn("matchingPlaces.isEmpty() && matchingOverrides.isEmpty()", MGR)
    def test_no_dedupe_loss_same_name_allowed(self):
        self.assertNotIn("يوجد مكان محفوظ بهذا الاسم", MAIN)
        self.assertIn("never drop one", MAIN)
    def test_buttons_two_rows_not_squeezed_vertical(self):
        # user card: show/edit row then copy/delete row
        self.assertGreaterEqual(MGR.count("Row(horizontalArrangement = Arrangement.spacedBy(4.dp))"), 4)
        for text in ("عرض على الخريطة", "تعديل الاسم", "نسخ الإحداثيات", "حذف اسمي",
                     "استعادة الأصلي", "حذف الإخفاء", "حذف التعديل"):
            self.assertIn(text, MGR)
    def test_override_show_edit_restore_delete_each(self):
        self.assertIn("overrideBeingEdited = o", MGR)
        self.assertIn("it.copy(customName = name, hidden = false)", MAIN)
        self.assertIn("overridePendingDelete = o", MGR)
    def test_version(self):
        self.assertIn("versionCode = 169", GRADLE)
        self.assertIn('versionName = "1.168.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.168.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
