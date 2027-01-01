import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class SettingsFreshInstallUi(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 212', GRADLE)
        self.assertIn('versionName = "1.211.0"', GRADLE)
    def test_clear_area_buttons_wrap_delete_visible(self):
        i = MAIN.index('FlowRow(')
        seg = MAIN[i:MAIN.index('Divider(Modifier.padding(vertical = 8.dp))', i)]
        for label in ('استئناف تنزيل الناقص', 'تسمية المنطقة', 'حذف'):
            self.assertIn(label, seg)
        self.assertIn('ExperimentalLayoutApi::class', MAIN)
    def test_settings_above_navigation_bar(self):
        i = MAIN.index('.verticalScroll(settingsScrollState)')
        seg = MAIN[max(0,i-200):i+300]
        self.assertIn('.navigationBarsPadding()', seg)
        self.assertIn('bottom = 56.dp', seg)
    def test_fresh_install_status_honest(self):
        self.assertIn('clearAreaDisplayStatus', MAIN)
        self.assertIn('غير مكتملة، استأنف تنزيل الناقص منها', MAIN)
        self.assertIn('!it.complete', MAIN)
        # actual tiles + resume remain
        self.assertIn('بلاطة موجودة فعليًا', MAIN)
        self.assertIn('استئناف تنزيل الناقص', MAIN)
    def test_braces_balanced(self):
        self.assertEqual(MAIN.count('{'), MAIN.count('}'))

if __name__ == '__main__':
    unittest.main()
