import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class T(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 174",GRADLE)
        self.assertIn('versionName = "1.173.0"',GRADLE)
        self.assertIn("minSdk = 23",GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 204",MGR)
    def test_derived_urls_unique_per_app_version(self):
        # Glyph dir and labels file name carry the app version, so
        # no cache keyed by their file:// URL can serve stale
        # bytes after an install-over upgrade.
        self.assertIn('"bundled-glyphs-v" + MAP_LABEL_RULES_VERSION +\n                        "-" + appVersion',MGR)
        self.assertIn('"|" + currentAppVersionCode(context)',MAIN)
        self.assertIn('private fun currentAppVersionCode(\n    context: android.content.Context',MAIN)
    def test_ambient_cache_cleared_on_upgrade(self):
        self.assertIn("setMaximumAmbientCacheSize(0L",MAIN)
        self.assertIn("mbgl-offline.db",MAIN)
        self.assertIn("finishStartup",MAIN)
        # Saved regions/packs/names are not deleted.
        migration=MAIN[MAIN.index("private fun migrateDerivedCachesOnUpgrade"):
                       MAIN.index("private fun initializeAfterFirstFrame")]
        for keep in ("offline-map-packages","saved_places","trip_history","saved_directions"):
            self.assertNotIn(keep,migration)
    def test_migration_before_maplibre(self):
        self.assertLess(MAIN.index("migrateDerivedCachesOnUpgrade()"),
                        MAIN.index("MapLibre.getInstance(this)"))
if __name__=="__main__": unittest.main()
