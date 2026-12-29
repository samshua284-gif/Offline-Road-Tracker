"""1.80.0: layer switching delayed (Hilal, honestly).

Cause: every layer style inlined the whole place-label GeoJSON and
the 223 KB world base (twice in satellite/hybrid/terrain through
the road overlay copy), so MapLibre re-parsed megabytes on every
tap; preload also waited 1.2 s then built sequentially, and the
feather tick invalidated all four cached styles.
Fix: labels and world base are local files referenced by path,
labels computed once and shared by all four layers, preload starts
immediately with the active layer first, and the feather tick only
invalidates satellite/hybrid. Place name once in all layers,
Arabic first, English kept without translation: unchanged.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
        / "MainActivity.kt").read_text(encoding="utf-8")
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
       / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class FastLayerSwitchingTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 134", GRADLE)
        self.assertIn('versionName = "1.133.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.133.0")', MAIN)

    def test_labels_file_not_inlined(self):
        self.assertIn("fun placeLabelsFileUrl()", MAIN)
        self.assertIn('"place-labels-"', MAIN)
        self.assertIn('.put("data", labelsUrl)', MAIN)
        self.assertNotIn('.put("data", features)', MAIN)
        # Computed once, shared by all four layer styles.
        self.assertIn("placeLabelsFileCache", MAIN)
        self.assertEqual(MAIN.count("writeMapLabelFeaturesJson("), 1)

    def test_world_base_file_not_inlined(self):
        self.assertIn('"world-base.geojson"', MGR)
        self.assertIn('"file://" + file.absolutePath', MGR)
        self.assertNotIn("JSONObject(text)", MGR)

    def test_preload_after_restored_active_layer(self):
        # Active layer is restored on first frame; every layer
        # preloads as soon as it is ready (1.131.0: the eight
        # second delay made switching very slow, sometimes hung).
        self.assertIn("readLastLayerStyle(restoredPackageId)", MAIN)
        self.assertIn("while (!appResumed || !mapStyleReady) delay(200L)", MAIN)
        self.assertIn("layerStyleCache.keys.retainAll(currentKeys)", MAIN)
        self.assertNotIn("placeImportStatus.hashCode()", MAIN)

    def test_feather_tick_only_imagery_layers(self):
        self.assertIn(
            'val tick = if (layerType in setOf("satellite", "hybrid"))', MAIN)


if __name__ == "__main__":
    unittest.main()
