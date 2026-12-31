import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
BACKUP_RULES = (ROOT / "app/src/main/res/xml/backup_rules.xml").read_text()
EXTRACTION_RULES = (ROOT / "app/src/main/res/xml/data_extraction_rules.xml").read_text()


class LabelsCloseOpenAmbientDisabled(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 181", GRADLE)
        self.assertIn('versionName = "1.180.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.180.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

    def test_ambient_cache_left_at_default(self):
        # Field report 2026-12-31: map empty after update.
        # Disabling/clearing the ambient cache starved glyph
        # fetches; versioned URLs already prevent stale entries.
        self.assertNotIn("setMaximumAmbientCacheSize", MAIN)
        self.assertNotIn("clearAmbientCache", MAIN)

    def test_finish_startup_defined_before_gate(self):
        # Kotlin local functions must be declared before use:
        # maybeFinishStartup calls finishStartup, so its
        # definition must come first and exactly once
        # (compile error: unresolved reference finishStartup).
        self.assertEqual(MAIN.count("fun finishStartup()"), 1)
        self.assertLess(
            MAIN.index("fun finishStartup()"),
            MAIN.index("fun maybeFinishStartup()"),
        )

    def test_label_rules_renewed(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 206", MANAGER)

    def test_derived_prefs_never_auto_restored(self):
        # app_settings carries derived-cache markers and absolute
        # paths to rebuildable label/style files; auto-backup must
        # not restore them onto a fresh install.
        self.assertIn('<exclude domain="sharedpref" path="app_settings.xml" />', BACKUP_RULES)
        self.assertEqual(EXTRACTION_RULES.count('path="app_settings.xml"'), 2)


if __name__ == "__main__":
    unittest.main()
