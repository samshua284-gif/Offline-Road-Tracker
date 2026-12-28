"""1.126.0: written name without white shadow/halo, all four layers."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class NoWhiteHaloTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 127',GRADLE)
        self.assertIn('versionName = "1.126.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.126.0")',MAIN)
    def test_written_name_zero_halo(self):
        block=MAIN.split('val overlay =')[1].split('val suppressed')[0]
        self.assertIn('textHaloWidth(0f)',block)
        self.assertIn('textHaloBlur(0f)',block)
        self.assertNotIn('textHaloColor("#FFFFFF")',block)
        self.assertNotIn('textHaloWidth(2.5f)',MAIN)
    def test_contrast_never_readds_halo(self):
        block=MAIN.split('fun applyMapLabelContrast')[1].split('PLACES_SEED_VERSION')[0]
        self.assertIn('it.id != "user-names-live-labels"',block)
    def test_readable_and_preserved(self):
        for text in ('"#4A148C"','textSize(Expression.get("textSize"))','textAllowOverlap(true)',
                     'إخفاء اسمي','إظهار اسمي','existingOverlay.setGeoJson(collection)'):
            self.assertIn(text,MAIN)
if __name__=='__main__': unittest.main()
