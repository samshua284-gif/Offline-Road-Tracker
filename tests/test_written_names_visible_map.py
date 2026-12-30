"""1.131.0: written names draw on map; manager show is name plus pin."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class WrittenNamesVisibleTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 176',GRADLE)
        self.assertIn('versionName = "1.175.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.175.0")',MAIN)
    def test_local_font_and_repair_every_apply(self):
        for text in ('textFont(arrayOf("Noto Sans Regular"))',
                     'style.getLayer("user-names-live-labels") as? SymbolLayer',
                     'overlay.minZoom = 0f','overlay.maxZoom = 24f',
                     'textAllowOverlap(true)','textIgnorePlacement(true)',
                     'existingOverlay.setGeoJson(collection)'):
            self.assertIn(text,MAIN)
        self.assertNotIn('overlay.minZoom = 8f',MAIN)
    def test_manager_show_name_with_pin(self):
        block=MAIN.split('fun openSavedPlace')[1].split('fun centerOnCurrentLocation')[0]
        self.assertIn('applyLiveNames(it)',block)
        self.assertIn('showSearchMarker(map, point, place.name)',block)
        self.assertLess(block.index('applyLiveNames'),block.index('showSearchMarker'))
    def test_preserved(self):
        for text in ('delay(5000)','heightIn(max = 248.dp)','حذف المسار',
                     'دون صوت عند بدء رسم الطريق','طريق جبرين'):
            self.assertIn(text,MAIN)
if __name__=='__main__': unittest.main()
