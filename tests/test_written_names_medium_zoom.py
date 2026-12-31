import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE = (ROOT/'app/build.gradle.kts').read_text()
MANAGER = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()

class WrittenNamesMediumZoom(unittest.TestCase):
    def test_written_names_from_medium_zoom(self):
        # Hilal 2026-12-31: written names off zoomed-out map,
        # appearing from village zoom (13) in every layer.
        self.assertIn('writtenOverlay.minZoom = 13f', MAIN)
        self.assertIn('Expression.literal("written")', MAIN)
        self.assertIn('user-names-live-labels', MAIN)
    def test_edited_originals_stay_all_zooms(self):
        self.assertIn('editedOverlay.minZoom = 0f', MAIN)
        self.assertIn('Expression.literal("edited-original")', MAIN)
        self.assertIn('user-names-edited-labels', MAIN)
    def test_label_fix_preserved_and_version(self):
        self.assertIn('textFont(arrayOf("NotoSansRegular"))', MAIN)
        self.assertIn('MAP_LABEL_RULES_VERSION = 213', MANAGER)
        self.assertIn('versionName = "1.187.0"', GRADLE)
        self.assertIn('versionCode = 188', GRADLE)

if __name__ == '__main__':
    unittest.main()
