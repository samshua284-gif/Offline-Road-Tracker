import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE = (ROOT/'app/build.gradle.kts').read_text()
MANAGER = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()

class WrittenNamesMediumZoom(unittest.TestCase):
    def test_written_names_from_medium_zoom(self):
        # Hilal 2026-12-31: written names off zoomed-out map,
        # appearing from first video level (11) in every layer;
        # 12 hid them until deep zoom past that frame (video).
        self.assertIn('writtenOverlay.minZoom = 11f', MAIN)
        self.assertIn('Expression.literal("written")', MAIN)
        self.assertIn('user-names-live-labels', MAIN)
    def test_edited_originals_stay_all_zooms(self):
        self.assertIn('editedOverlay.minZoom = 0f', MAIN)
        self.assertIn('Expression.literal("edited-original")', MAIN)
        self.assertIn('user-names-edited-labels', MAIN)
    def test_label_fix_preserved_and_version(self):
        self.assertIn('textFont(arrayOf("NotoSansRegular"))', MAIN)
        self.assertIn('MAP_LABEL_RULES_VERSION = 218', MANAGER)
        self.assertIn('versionName = "1.192.0"', GRADLE)
        self.assertIn('versionCode = 193', GRADLE)

if __name__ == '__main__':
    unittest.main()


class WrittenNamesZoomSimulation(unittest.TestCase):
    def test_zoom_levels(self):
        import re
        m = re.search(r'writtenOverlay\.minZoom = ([0-9.]+)f', MAIN)
        self.assertIsNotNone(m)
        min_zoom = float(m.group(1))
        # absent zoomed out, present at village level and above
        for zoom, visible in [(5, False), (6, False), (10.9, False),
                              (11, True), (12, True), (15, True), (18, True)]:
            self.assertEqual(zoom >= min_zoom, visible, zoom)
    def test_overlay_layers_recreated_fresh(self):
        # stale saved-style layer cannot hide written names
        self.assertIn('style.removeLayer(it)', MAIN)
        self.assertIn('writtenOverlay.maxZoom = 24f', MAIN)
