import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
MANIFEST = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class ClearAreaSurvivesReinstall(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.176.0"', GRADLE)
        self.assertIn("versionCode = 177", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)

    def test_keep_data_prompt_and_external_root(self):
        self.assertIn('android:hasFragileUserData="true"', MANIFEST)
        self.assertIn("getExternalFilesDir(null)", MGR)
        # Legacy internal areas are still discovered and resumed.
        self.assertIn("legacyRoot", MGR)
        self.assertIn("private val roots", MGR)

    def test_actual_tiles_not_metadata(self):
        self.assertIn("actualTiles(dir)", MGR)
        self.assertIn("verifiedComplete", MGR)
        self.assertIn("actualCount > 0", MGR)
        self.assertIn("tileCount = actualCount", MGR)
        self.assertIn("plannedTiles = planned", MGR)

    def test_resume_missing_button(self):
        self.assertIn("استئناف تنزيل الناقص", MAIN)
        self.assertIn("موجودة فعليًا", MAIN)
        self.assertIn("ClearAreaDownloadService.start", MAIN)

    def test_delete_and_rename_cover_both_roots(self):
        self.assertIn("private fun areaDirs", MGR)
        self.assertIn("dirs.all { it.deleteRecursively() }", MGR)


if __name__ == "__main__":
    unittest.main()
