import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class LabelsUpdateKeptData(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 165", GRADLE)
        self.assertIn('versionName = "1.164.0"', GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.164.0")', MAIN)

    def test_fresh_derived_urls_and_reseed_on_update(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 204", MGR)
        self.assertIn("PLACES_SEED_VERSION = 125", MAIN)

    def test_migration_marker_only_after_verified_deletion(self):
        self.assertIn("getExternalFilesDir(null)", MAIN)
        self.assertIn("if (remaining.isNotEmpty()) return@runCatching true", MAIN)
        self.assertLess(MAIN.index("remaining.isNotEmpty"),
                        MAIN.index('putLong("derived_cache_app_version"'))

    def test_ambient_clear_waits_and_late_clear_rebuilds_style(self):
        self.assertIn("postDelayed({ finishStartup() }, 20000L)", MAIN)
        self.assertIn("if (startupFinished) ambientCacheClearedTick++", MAIN)
        self.assertIn("LaunchedEffect(ambientCacheClearedTick)", MAIN)
        self.assertIn("ambientCacheClearedTick: Int", MAIN)
        self.assertIn(
            "ambientCacheClearedTick = ambientCacheClearedTick", MAIN)
        self.assertIn("setMaximumAmbientCacheSize(0L", MAIN)

    def test_exact_tap_selection_preserved(self):
        self.assertIn("selectedUserPlaceId = pointSelection?.first", MAIN)
        self.assertNotIn("<= 0.03", MAIN)

if __name__ == "__main__":
    unittest.main()
