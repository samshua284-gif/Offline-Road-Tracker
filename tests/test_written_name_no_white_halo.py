"""1.131.0: written name with light white shadow/halo, all four layers."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class LightWhiteHaloTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 142',GRADLE)
        self.assertIn('versionName = "1.141.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.141.0")',MAIN)
    def test_written_name_light_white_halo(self):
        block=MAIN.split('val overlay =')[1].split('val suppressed')[0]
        self.assertIn('textHaloWidth(1.35f)',block)
        self.assertIn('textHaloBlur(0.0f)',block)
        self.assertIn('textHaloColor("rgba(255,255,255,0.90)")',block)
        self.assertNotIn('textHaloWidth(2.5f)',MAIN)
    def test_contrast_never_overrides_written_name_halo(self):
        block=MAIN.split('fun applyMapLabelContrast')[1].split('PLACES_SEED_VERSION')[0]
        self.assertIn('it.id != "user-names-live-labels"',block)
    def test_readable_and_preserved(self):
        for text in ('"#4A148C"','textSize(Expression.get("textSize"))','textAllowOverlap(true)',
                     'إخفاء اسمي','إظهار اسمي','existingOverlay.setGeoJson(collection)'):
            self.assertIn(text,MAIN)
if __name__=='__main__': unittest.main()
