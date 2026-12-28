"""1.124.0: written name visible all layers unless Hilal hides it."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class WrittenNameHideShowTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 125',GRADLE)
        self.assertIn('versionName = "1.124.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.124.0")',MAIN)
    def test_default_visible_persisted_choice(self):
        for text in ('val hidden: Boolean = false','optBoolean("hidden", false)',
                     'put("hidden", place.hidden)','fun setSavedPlaceHidden',
                     'إخفاء اسمي','إظهار اسمي','(مخفي)'):
            self.assertIn(text,MAIN)
        self.assertGreaterEqual(MAIN.count('setSavedPlaceHidden('),3)
    def test_hidden_off_map_and_search_shown_back(self):
        self.assertIn('savedPlaces.filter { it.name.isNotBlank() && !it.hidden }',MAIN)
        self.assertIn('.filter { !it.hidden && nameMatches(it.name) }',MAIN)
        self.assertIn('textFont(arrayOf("Noto Sans Regular"))',MAIN)
    def test_preserved(self):
        for text in ('delay(5000)','heightIn(max = 176.dp)','حذف اسمي','تعديل اسمي'):
            self.assertIn(text,MAIN)
if __name__=='__main__': unittest.main()
