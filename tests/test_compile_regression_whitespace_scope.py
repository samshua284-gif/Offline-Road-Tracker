"""1.131.0: whitespace regex scope compile regression."""
import pathlib, re, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
DB=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class WhitespaceScope(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 156',GRADLE)
        self.assertIn('versionName = "1.155.0"',GRADLE)
    def test_top_level_regex_defined_before_use(self):
        self.assertIn('private val whitespaceRegex = Regex("\\\\s+")',DB)
        self.assertLess(DB.index('private val whitespaceRegex'),DB.index('fun cleanBuiltInMapName'))
        # top-level cleaner must not use the function-local whitespace
        cleaner=DB[DB.index('fun cleanBuiltInMapName'):DB.index('internal data class OfflineAlternateName')]
        self.assertNotRegex(cleaner,r'\.replace\(whitespace,')
        self.assertEqual(cleaner.count('.replace(whitespaceRegex,'),2)
if __name__=='__main__': unittest.main()
