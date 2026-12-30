"""1.92.0: reopening restores the last layer and last place at once."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class LastLayerPlaceRestoreTest(unittest.TestCase):
    def test_camera_saved_immediately_idle_and_pause(self):
        for text in ("persistLastMapView(map)",
                     "MapLibreMap.OnCameraIdleListener",
                     "persistLastMapView(map, commitNow = true)",
                     "Lifecycle.Event.ON_PAUSE",
                     "Lifecycle.Event.ON_STOP",
                     '"last_map_latitude_bits"',
                     '"last_map_zoom_bits"',
                     '"last_map_bearing_bits"',
                     '"last_map_tilt_bits"'):
            self.assertIn(text, MAIN)
    def test_first_frame_restored_camera_and_saved_layer(self):
        # Anchor at the restored camera itself: go-to also calls
        # getMapAsync earlier in the file now.
        body = MAIN.split("map.cameraPosition = restoredLastCamera()",1)[1] \
            .split("// Ordered: the red search pin",1)[0]
        self.assertIn("map.setStyle(", body)
        for text in ("readLastLayerStyle(restoredPackageId)",
                     "restoredStyleJson ?: emptyStyle",
                     "lastAppliedStyleJson = restoredStyleJson"):
            self.assertIn(text, body)
        # No unconditional default camera after style load.
        self.assertNotIn(".target(LatLng(23.5880, 58.3829))\n                    .zoom(6.0)\n                    .build()\n            }", body)
    def test_layer_choice_committed_and_style_persisted(self):
        self.assertIn('.putString("active_offline_map_package", pack.packageId)', MAIN)
        self.assertIn('"active_offline_map_layer_type"', MAIN)
        self.assertIn("persistLastLayerStyle(selectedPackageId, offlineStyleJson)", MAIN)
        self.assertIn('"last_layer_style_package"', MAIN)
        self.assertIn("tmp.renameTo(file)", MAIN)
    def test_identical_rebuild_does_not_reload_or_flash(self):
        self.assertIn("if (offlineStyleJson == lastAppliedStyleJson &&", MAIN)
        self.assertIn("lastAppliedStyleTick == clearAreaStyleTick", MAIN)
        self.assertIn("now - waitStartedAt >= 30000L", MAIN)
        self.assertIn("while (!appResumed || !mapStyleReady) delay(200L)", MAIN)
    def test_safe_fallback_and_preserved_features(self):
        for text in ("latitude in -90.0..90.0", "zoom.coerceIn(0.0, 20.0)",
                     "clearSearchWriting()", "CoordinateSearch.parse(query)",
                     "حذف اسمي", "إخفاء الأصلي فقط"):
            self.assertIn(text, MAIN)
    def test_version(self):
        self.assertIn("versionCode = 171", GRADLE)
        self.assertIn('versionName = "1.170.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.170.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
