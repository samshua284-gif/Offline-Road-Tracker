import pathlib, re, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE = (ROOT/'app/build.gradle.kts').read_text()

class StaleCrashReportCleared(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 139', GRADLE)
        self.assertIn('versionName = "1.138.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.138.0")', MAIN)
        self.assertIn('minSdk = 23', GRADLE)

    def test_regex_fix_still_present(self):
        self.assertIn(r'Regex("""file://([^"\s]+)""")', MAIN)
        self.assertNotIn(r'file://([^"\]+)', MAIN)

    def test_report_carries_version_code(self):
        self.assertTrue('App versionCode: ${currentAppVersionCode()}' in MAIN)
        self.assertIn('fun currentAppVersionCode()', MAIN)

    def test_old_or_unversioned_report_cleared_not_shown(self):
        self.assertIn('savedCode == null || savedCode < currentAppVersionCode()', MAIN)
        start = MAIN.index('val savedCode'); block = MAIN[start:MAIN.index('startupHandler.post', start)]
        self.assertIn('crashReportFile.delete()', block)
        self.assertIn('null', block)

    def test_retry_deletes_synchronously_and_continues(self):
        self.assertNotIn('Thread { runCatching { crashReportFile.delete() } }.start()', MAIN)
        btn = MAIN[MAIN.index('تشغيل التطبيق الآن')-700:MAIN.index('تشغيل التطبيق الآن')]
        self.assertIn('runCatching { crashReportFile.delete() }', btn)
        self.assertIn('previousCrashReport = null', btn)
        self.assertIn('initializeAfterFirstFrame(startupAttempt)', btn)
        self.assertNotIn('recreate()', btn)

    def test_no_device_model_in_report(self):
        capture = MAIN[MAIN.index('installStartupCrashCapture'):MAIN.index('override fun onCreate')]
        self.assertNotIn('Build.MODEL', capture)

if __name__ == '__main__':
    unittest.main()
