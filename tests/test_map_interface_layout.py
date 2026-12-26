import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class MapInterfaceLayoutTest(unittest.TestCase):
    def test_no_top_bar_or_title(self):
        self.assertNotIn('TopAppBar', MAIN)
        self.assertNotIn('"مسجل الطريق"', MAIN)
    def test_three_controls_only_in_settings(self):
        settings=MAIN.index('Text("الأماكن والمسار"')
        for label in ['استيراد بيانات الأماكن','الأماكن المحفوظة (${savedPlaces.size})']:
            self.assertEqual(MAIN.count(label),1,label)
            self.assertGreater(MAIN.index(label),settings)
        # hide-track also remains in trip-details dialog, but map copy is gone:
        self.assertEqual(MAIN.count('Text(if (routeVisible) "إخفاء المسار"'),2)
        self.assertGreater(MAIN.rindex('Text(if (routeVisible) "إخفاء المسار"'),settings)
    def test_settings_and_layers_still_reachable(self):
        self.assertIn('onClick = { showSettings = true }',MAIN)
        self.assertIn('onClick = { showLayers = true }',MAIN)
        self.assertIn('regionPendingDelete?.let',MAIN)
    def test_version(self):
        self.assertIn('versionCode = 5',GRADLE); self.assertIn('versionName = "1.4.0"',GRADLE)
if __name__=='__main__': unittest.main()
