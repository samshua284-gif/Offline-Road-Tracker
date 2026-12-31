import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class LabelsCloseReopenLaunchUrls(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 188", GRADLE)
        self.assertIn('versionName = "1.187.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.187.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 213", MANAGER)

    def test_per_launch_label_urls(self):
        # Field report 2026-12-31: labels on first open after
        # update, gone after close/reopen of same version.
        self.assertIn("object LabelLaunchStamp", MANAGER)
        self.assertIn("labelLaunchSymlink", MANAGER)
        self.assertIn("LabelLaunchStamp.value", MANAGER)
        self.assertIn("place-labels-launch-", MAIN)
        self.assertIn("LabelLaunchStamp.value", MAIN)

    def test_previous_launch_links_cleaned(self):
        self.assertIn("isSymbolicLink", MAIN)
        self.assertIn("bundled-label-font-v", MAIN)

    def test_startup_gates_glyphs_and_font(self):
        self.assertIn("manager.bundledGlyphsDirectory()", MAIN)
        self.assertIn("manager.bundledLabelFontFile()", MAIN)

    def test_watchdog_waits_do_not_burn_attempts(self):
        self.assertIn("fun checkLabels(attempt: Int, waits: Int = 0)", MAIN)
        self.assertIn("waits < 200", MAIN)

    def test_preserved_features(self):
        # Transliteration reverted by Hilal 2026-12-31; written-name
        # medium zoom and Arabic shaping preserved.
        self.assertFalse((ROOT / "app/src/main/java/com/samshua/offlineroadtracker/NameTransliteration.kt").exists())
        self.assertIn("U+0000-024F", MANAGER)


if __name__ == "__main__":
    unittest.main()
