"""1.105.0: written/edited/hidden/deleted names reflect at once."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text(encoding='utf-8')
DB=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt').read_text(encoding='utf-8')
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class LiveNameUpdatesInstantTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 121',GRADLE)
        self.assertIn('versionName = "1.120.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.120.0")',MAIN)
    def test_no_style_rebuild_on_name_actions(self):
        self.assertNotIn('clearAreaStyleTick, userNamesTick',MAIN)
        self.assertNotIn('userNamesSignature()',MAIN.split('fun layerStyleCacheKey')[1].split('fun placeLabelsFileUrl')[0])
        self.assertIn('offlinePlaceDatabase.mapLabelFeaturesJson()',MAIN)
    def test_live_overlay_and_filters(self):
        for text in ('user-names-live','fun applyLiveNames(style: Style, force: Boolean = false)',
                     'existingOverlay.setGeoJson(collection)',
                     'Expression.not(Expression.any(*matches))',
                     'Expression.switchCase(',
                     'mapInstance?.style?.let { applyLiveNames(it) }'):
            self.assertIn(text,MAIN)
        self.assertGreaterEqual(MAIN.count('mapInstance?.style?.let { applyLiveNames(it) }'),2)
    def test_label_key_properties(self):
        self.assertIn('.put("nameKey", nameKey(row.name))',DB)
        self.assertIn('.put("lat", row.lat)',DB)
    def test_preserved(self):
        for text in ('delay(5000)','دون صوت عند بدء رسم الطريق','الاتجاه إلى هنا',
                     'هذا التنزيل لزيادة وضوح الخرائط الهجينة وخرائط الأقمار'):
            self.assertIn(text,MAIN)
if __name__=='__main__': unittest.main()
