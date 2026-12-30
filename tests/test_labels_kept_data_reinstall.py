import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MGR=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class T(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 163",GRADLE)
        self.assertIn('versionName = "1.162.0"',GRADLE)
        self.assertIn("minSdk = 23",GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 204",MGR)
    def test_ambient_clear_every_launch_awaited(self):
        # Kept data keeps the migration marker, so the clear must
        # not be gated on an upgrade, and startup must finish
        # only after it completes (or a timeout), never racing
        # the first glyph fetch.
        self.assertNotIn("if (derivedCachesMigrated)",MAIN)
        clear=MAIN.index("setMaximumAmbientCacheSize(0L")
        self.assertLess(MAIN.index("fun finishStartup()"),clear)
        self.assertIn("if (startupFinished) ambientCacheClearedTick++",MAIN)
        self.assertIn("postDelayed({ finishStartup() }, 20000L)",MAIN)
        self.assertEqual(MAIN.count("startupReady = true"),1)
    def test_ambient_files_purged_before_marker_gate(self):
        migration=MAIN[MAIN.index("private fun migrateDerivedCachesOnUpgrade"):
                       MAIN.index("private fun initializeAfterFirstFrame")]
        self.assertLess(migration.index('file.name.startsWith("mbgl-cache.db")'),
                        migration.index("derived_cache_app_version"))
        for keep in ("offline-map-packages","saved_places","trip_history","saved_directions"):
            self.assertNotIn(keep,migration)
if __name__=="__main__": unittest.main()
