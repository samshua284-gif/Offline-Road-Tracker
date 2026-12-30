import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class SettingsOverlayAfterLockTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 163", GRADLE)
        self.assertIn('versionName = "1.162.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.162.0")', MAIN)
        self.assertIn("minSdk = 23", GRADLE)

    def test_settings_is_in_activity_overlay_not_dialog_window(self):
        # Hilal: locking the phone during a download brought the
        # settings Dialog window back clipped over the map.
        self.assertNotIn("DialogProperties(usePlatformDefaultWidth = false)", MAIN)
        self.assertIn("key(settingsResumeTick) {", MAIN)
        self.assertIn("settingsResumeTick++", MAIN)
        self.assertIn("val settingsScrollState = rememberScrollState()", MAIN)
        self.assertIn(".verticalScroll(settingsScrollState)", MAIN)

    def test_layers_and_accuracy_are_in_activity_overlays(self):
        self.assertNotIn("ModalBottomSheet(", MAIN)
        self.assertNotIn("Dialog(onDismissRequest = { showAccuracySettings", MAIN)
        self.assertIn(".clickable { showLayers = false }", MAIN)
        self.assertIn(".clickable { showAccuracySettings = false }", MAIN)

    def test_download_state_survives_overlay_remount(self):
        # Download ownership stays outside the settings overlay, so
        # remounting it on unlock never cancels or restarts a download.
        settings = MAIN.index("key(settingsResumeTick) {")
        self.assertNotIn("OfflineAssetDownloadWorker.cancel", MAIN[settings:settings + 2000])


if __name__ == "__main__":
    unittest.main()
