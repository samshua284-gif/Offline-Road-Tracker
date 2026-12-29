"""1.131.0: folded name list keeps last two added; sizes 14/16/18/22."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
BACKUP = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class NameManagerLastTwoSizesTest(unittest.TestCase):
    def manager(self):
        start = MAIN.index('title = { Text("إدارة أسماء الخريطة") }')
        end = MAIN.index('savedPlacePendingDelete?.let', start)
        return MAIN[start:end]

    def test_folded_by_default_last_two_added_visible(self):
        self.assertIn("var showAllSavedNames by remember { mutableStateOf(false) }", MAIN)
        seg = self.manager()
        self.assertIn("else -> savedPlaces.takeLast(2)", seg)
        self.assertIn("savedPlaces.isEmpty() -> nameOverrides.takeLast(2)", seg)
        self.assertIn("يظهر آخر اسمين أضفتهما فقط", seg)
        self.assertIn("مخفية من القائمة", seg)
        # Opening the manager starts folded again.
        self.assertIn('savedPlaceFilter = ""; showAllSavedNames = false;', MAIN)
        # New written names append, so last two are the last added.
        self.assertIn("savedPlaces + SavedPlace(newId, name,", MAIN)

    def test_show_all_and_fold_again_control(self):
        seg = self.manager()
        self.assertIn("showAllSavedNames = !showAllSavedNames", seg)
        self.assertIn('"إظهار كل الأسماء"', seg)
        self.assertIn('"إخفاء الأسماء والاكتفاء بآخر اسمين"', seg)
        self.assertIn("searchingSavedNames || showAllSavedNames -> matchingPlaces", seg)
        self.assertIn("searchingSavedNames || showAllSavedNames -> matchingOverrides", seg)

    def test_search_reveals_every_match(self):
        seg = self.manager()
        self.assertIn("val searchingSavedNames = filterText.isNotEmpty()", seg)
        self.assertIn("it.name.contains(filterText, ignoreCase = true)", seg)
        self.assertIn("o.customName.contains(filterText, ignoreCase = true)", seg)
        self.assertIn("o.originalName.contains(filterText, ignoreCase = true)", seg)
        self.assertIn("matchingPlaces.isEmpty() && matchingOverrides.isEmpty()", seg)

    def test_sizes_exactly_14_16_18_22_old_28_migrates_to_22(self):
        self.assertIn("WRITTEN_NAME_SIZES = listOf(14f, 16f, 18f, 22f)", MAIN)
        self.assertNotIn("listOf(14f, 18f, 22f, 28f)", MAIN)
        self.assertIn("listOf(14.0, 16.0, 18.0, 22.0)", BACKUP)
        self.assertNotIn("listOf(14.0, 18.0, 22.0, 28.0)", BACKUP)
        # Nearest-size validation maps former 28 to 22 in app and backup.
        self.assertIn("WRITTEN_NAME_SIZES.minByOrNull", MAIN)
        self.assertIn(".minByOrNull { kotlin.math.abs(it - value) }", BACKUP)
        seg = self.manager()
        self.assertIn("WRITTEN_NAME_SIZES.forEach { size ->", seg)
        self.assertIn("setSavedPlaceStyle(place, size, place.colorHex)", seg)

    def test_colour_compact_cards_and_map_preserved(self):
        seg = self.manager()
        self.assertIn("padding(horizontal = 6.dp, vertical = 4.dp)", seg)
        self.assertIn("setSavedPlaceStyle(place, place.textSizeSp, hex)", seg)
        self.assertIn('addNumberProperty("textSize", place.textSizeSp)', MAIN)
        self.assertIn('addStringProperty("color", place.colorHex)', MAIN)
        self.assertIn('.put("textSizeSp", writtenNameSize(item))', BACKUP)
        self.assertIn('textHaloColor("rgba(255,255,255,0.90)")', MAIN)
        self.assertIn("textHaloWidth(1.35f)", MAIN)
        self.assertIn("textHaloBlur(0.0f)", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 145", GRADLE)
        self.assertIn('versionName = "1.144.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.144.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
