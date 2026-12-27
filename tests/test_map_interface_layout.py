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
        self.assertIn('horizontalArrangement = Arrangement.SpaceBetween',MAIN)
        self.assertLess(loc,MAIN.index('Icons.Default.Menu'))
    def test_settings_layers_grey_transparent_white(self):
        self.assertEqual(MAIN.count('containerColor = Color.White.copy(alpha = 0.55f)'),5)
        self.assertEqual(MAIN.count('contentColor = Color(0xFF616161)'),5)
        self.assertGreaterEqual(MAIN.count('tint = Color(0xFF616161)'),4)
    def test_version(self):
        self.assertIn('versionCode = 57',GRADLE); self.assertIn('versionName = "1.56.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.56.0")',MAIN)
        self.assertIn('contentDescription = "البوصلة"',MAIN)
        self.assertIn('addOnCameraMoveListener',MAIN)
        self.assertIn('.bearing(0.0)',MAIN)
    def test_inspiration_interface(self):
        for label in ['"نوع الخريطة"','"خريطة الطريق"','"القمر الصناعي"','"هجين"','"التضاريس"',
                      '"الطرق المحفوظة (${tripHistory.size})"','"يبدأ"','Icons.Default.Menu',
                      'Icons.Default.PlayArrow','Color(0xFF0A9D2E)']:
            self.assertIn(label,MAIN,label)
    def test_downloads_and_saved_paths_in_settings_not_layers(self):
        settings=MAIN.index('if (showSettings)')
        layers=MAIN.index('if (showLayers)')
        for label in ['تحديد مربع على الخريطة وتنزيله','استيراد حزمة خرائط ZIP','Text("المناطق المحفوظة"',
                      'المسارات المحفوظة','تنزيل عُمان كاملة']:
            self.assertGreater(MAIN.index(label),settings,label)
            self.assertLess(MAIN.index(label),layers,label)
        sheet=MAIN[layers:]
        for label in ['تحديد مربع على الخريطة وتنزيله','استيراد حزمة خرائط ZIP','SHA-256']:
            self.assertNotIn(label,sheet,label)
        self.assertIn('تنزيل الخرائط والحزم في الإعدادات',sheet)
    def test_only_own_n_compass_under_layers(self):
        # MapLibre built-in compass (black circle) disabled so it cannot
        # appear behind the location button; own N compass stays under Layers.
        self.assertIn('map.uiSettings.isCompassEnabled = false',MAIN)
        loc=MAIN.index('Icons.Default.MyLocation')
        layers=MAIN.index('Icons.Default.Layers')
        compass=MAIN.index('contentDescription = "البوصلة"')
        self.assertLess(loc,layers); self.assertLess(layers,compass)
        self.assertLess(MAIN.index('Text("N"'),compass)
if __name__=='__main__': unittest.main()
