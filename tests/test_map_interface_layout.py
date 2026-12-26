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
    def test_location_icon_physical_far_left(self):
        self.assertIn('LocalLayoutDirection provides LayoutDirection.Ltr',MAIN)
        loc=MAIN.index('Icons.Default.MyLocation')
        self.assertLess(MAIN.index('LocalLayoutDirection provides LayoutDirection.Ltr'),loc)
        self.assertIn('horizontalArrangement = Arrangement.Start',MAIN)
    def test_settings_layers_grey_transparent_white(self):
        self.assertEqual(MAIN.count('containerColor = Color.White.copy(alpha = 0.55f)'),2)
        self.assertEqual(MAIN.count('contentColor = Color(0xFF616161)'),2)
        self.assertEqual(MAIN.count('tint = Color(0xFF616161)'),2)
    def test_version(self):
        self.assertIn('versionCode = 6',GRADLE); self.assertIn('versionName = "1.5.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.5.0")',MAIN)
if __name__=='__main__': unittest.main()
