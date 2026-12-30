"""1.131.0: layer switching very slow now, sometimes hangs (Hilal).

Audit of the recent startup/layers fixes found the causes:
- prebuilding other layers waited 8 s, spaced builds 750 ms,
  skipped the active layer, and gave up forever if the screen
  was off or the style was not ready at that one moment;
- style/label cache keys carried the import status text, so its
  appearance and clearing invalidated every cached style and
  rescanned the whole places database;
- the switch effect keyed on the installed list identity, so a
  rescan finding the same packs restarted it;
- every style build read/parsed all manifests under the package
  lock and walked package trees for glyphs;
- road/terrain builds scanned downloaded clear areas they never
  draw.
Fix: prebuild all four as soon as the restored layer is ready,
yielding to a user switch; caches key on a data version bumped
only when place data changes, remembered across restarts; stable
installed signature; stamp-keyed manager cache with lock-free hit;
glyphs cached; clear areas read only for satellite/hybrid.
Startup shell, screen-off relief, written names and travel modes
are preserved.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        / "MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
       / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class LayerSwitchFastAgainTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 172", GRADLE)
        self.assertIn('versionName = "1.171.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.171.0")', MAIN)

    def test_prebuild_all_four_without_giving_up(self):
        self.assertIn("delay(1200L)", MAIN)
        self.assertIn("while (!appResumed || !mapStyleReady) delay(200L)", MAIN)
        self.assertIn('installedMapPackages.filter { it.region == "OM" }', MAIN)
        self.assertIn("layerStyleCache.keys.retainAll(currentKeys)", MAIN)
        # The eight second wait survives only as the watchdog.
        self.assertEqual(MAIN.count("delay(8000L)"), 0)  # false-alarm watchdog removed
        self.assertNotIn("delay(750L)", MAIN)

    def test_cache_keys_ignore_status_text(self):
        self.assertNotIn("placeImportStatus.hashCode()", MAIN)
        self.assertIn("placeLabelsVersion", MAIN)
        self.assertIn("bumpPlaceLabelsVersion()", MAIN)
        self.assertIn('"place_labels_file_key"', MAIN)

    def test_switch_effect_stable_signature(self):
        self.assertIn("val installedPackagesSignature", MAIN)
        self.assertIn(
            "installedMapPackagesLoaded, installedPackagesSignature,", MAIN)

    def test_manager_cache_lock_free_hit(self):
        self.assertIn("private fun installedStamp()", MGR)
        self.assertIn("styleCache[key]?.let { return it }", MGR)
        self.assertIn("glyphsDirectoryCache", MGR)

    def test_clear_areas_only_for_imagery(self):
        self.assertIn(
            'if (layerType in setOf("satellite", "hybrid")) {\n'
            "                                clearAreaManager.completeAreas()",
            MAIN)

    def test_preserved_features(self):
        for text in ("جارٍ فتح آخر طبقة ومكان", "إخفاء اسمي",
                     "طريق جبرين", "goToTravelMode"):
            self.assertIn(text, MAIN)


if __name__ == "__main__":
    unittest.main()
