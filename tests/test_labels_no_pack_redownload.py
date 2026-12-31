import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class LabelsNoPackRedownload(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 180", GRADLE)
        self.assertIn('versionName = "1.179.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.179.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

    def test_glyphs_extracted_before_map_composition(self):
        # Field report: names appeared only after redownloading
        # the complete pack. The bundled glyphs are extracted and
        # byte-verified before startup finishes, so the first
        # style MapLibre loads can always fetch its glyph files.
        extract = MAIN.index(".bundledGlyphsDirectory()")
        self.assertLess(extract, MAIN.index("else -> RoadTrackerApp"))
        self.assertIn("glyphsReady = true", MAIN)
        self.assertIn("if (glyphsReady && ambientDone) finishStartup()", MAIN)

    def test_rebuild_tick_reapplies_identical_style(self):
        # A rebuild tick must reapply even an identical style;
        # the old identical-style early return defeated every
        # rebuild and left the session label-less.
        self.assertIn(
            "if (offlineStyleJson == lastAppliedStyleJson &&\n"
            "                lastAppliedStyleTick == clearAreaStyleTick)",
            MAIN,
        )
        self.assertIn("lastAppliedStyleTick = clearAreaStyleTick", MAIN)

    def test_label_watchdog_self_heals_once(self):
        self.assertIn("fun scheduleLabelWatchdog(", MAIN)
        self.assertIn("map.queryRenderedFeatures(rect, *ids).size", MAIN)
        self.assertIn("labelHealAttempted[selectedPackageId] = heals", MAIN)
        self.assertIn("clearGlyphsDirectoryCache()", MAIN)
        # Both the identical-style path and the fresh setStyle
        # path arm the watchdog.
        self.assertEqual(
            MAIN.count("scheduleLabelWatchdog(map, selectedPackageId, cacheKey)"),
            2,
        )

    def test_label_rules_renewed(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 205", MANAGER)


if __name__ == "__main__":
    unittest.main()
