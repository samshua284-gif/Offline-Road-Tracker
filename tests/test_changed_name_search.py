"""1.92.0: changed/user names are searchable by new and old name, first."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class ChangedNameSearchTest(unittest.TestCase):
    def test_normalized_bidirectional_matching(self):
        # Full real name finds the shorter written/changed name and
        # vice versa: definite article folds, containment both ways.
        self.assertIn("fun searchKey(raw: String)", MAIN)
        self.assertIn('removePrefix("ال")', MAIN)
        self.assertIn("key.contains(queryKey) || queryKey.contains(key)", MAIN)
        self.assertIn("nameMatches(it.name)", MAIN)
    def test_old_and_new_name_find_changed_first(self):
        self.assertIn("nameMatches(it.customName) || nameMatches(it.originalName)", MAIN)
        self.assertIn("overrideMatches + userMatches + effectiveBuiltIn", MAIN)
        self.assertIn("اسم عدّلته • الأصلي: ", MAIN)
        self.assertIn('"override|" + place.sourceId', MAIN)
    def test_hidden_never_appears(self):
        self.assertIn("!it.hidden && it.customName.isNotBlank()", MAIN)
        self.assertIn("o.hidden -> null", MAIN)
        self.assertIn("o.hidden -> null", DB)
    def test_map_label_matches_changed_name(self):
        self.assertIn("userEdited: Boolean = false", DB)
        self.assertIn("name = o.customName, userEdited = true", DB)
        self.assertIn("row.userEdited -> -2", DB)
    def test_delete_beside_hide_preserved(self):
        for text in ("حذف اسمي", "إخفاء الأصلي فقط", "حذف الإخفاء"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 104", GRADLE)
        self.assertIn('versionName = "1.103.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.103.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
