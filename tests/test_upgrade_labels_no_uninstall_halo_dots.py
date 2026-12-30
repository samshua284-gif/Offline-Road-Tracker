import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class UpgradeLabelsNoUninstallHaloDots(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 152", GRADLE)
        self.assertIn('versionName = "1.151.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.151.0")', MAIN)
        self.assertIn("MAP_LABEL_RULES_VERSION = 199", MGR)
        self.assertIn("minSdk = 23", GRADLE)

    def test_upgrade_migrates_derived_caches_before_maplibre(self):
        self.assertIn("migrateDerivedCachesOnUpgrade()", MAIN)
        self.assertLess(MAIN.index("migrateDerivedCachesOnUpgrade()\n            val engineReady"),
                        MAIN.index("MapLibre.getInstance(this)"))
        for marker in ("derived_cache_app_version", "derived_cache_rules_version",
                       "last-offline-layer-style.json", "layer-style-",
                       "place-labels-", "bundled-glyphs", "mbgl-cache.db"):
            self.assertIn(marker, MAIN)
        # User data is not a derived cache.
        migration = MAIN[MAIN.index("private fun migrateDerivedCachesOnUpgrade"):
                         MAIN.index("private fun initializeAfterFirstFrame")]
        for keep in ("offline-map-packages", "saved_places", "trip_history",
                     "saved_directions", "mbgl-offline"):
            self.assertNotIn(keep, migration)

    def test_glyphs_exact_and_versioned(self):
        self.assertIn('"bundled-glyphs-v" + MAP_LABEL_RULES_VERSION', MGR)
        self.assertIn('MessageDigest.getInstance("SHA-256")', MGR)
        self.assertIn("bundledGlyphsVerifiedDir", MGR)
        self.assertIn("Exact verification once per process", MGR)

    def test_labels_file_key_includes_rules(self):
        self.assertIn("PLACES_SEED_VERSION + \"|\" + MAP_LABEL_RULES_VERSION", MAIN)

    def test_restored_names_deduped_and_halo_light(self):
        self.assertIn("private fun dedupePlaces", BACKUP)
        self.assertIn("val dedupedPlaces = dedupePlaces(finalPlaces)", BACKUP)
        self.assertIn("uniqueSavedPlaceIds(parsed).distinctBy", MAIN)
        self.assertIn('textHaloColor("rgba(255,255,255,0.82)")', MAIN)
        self.assertIn("textHaloWidth(0.9f)", MAIN)
        self.assertIn("textHaloBlur(0.0f)", MAIN)

if __name__ == "__main__":
    unittest.main()
