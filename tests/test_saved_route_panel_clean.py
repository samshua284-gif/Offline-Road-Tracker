import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text()


class SavedRoutePanelCleanTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 178", GRADLE)
        self.assertIn('versionName = "1.177.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.177.0")', MAIN)

    def test_service_clears_live_copy_after_save(self):
        finish = SERVICE.split("private fun finishTrip", 1)[1].split("private fun discardTrip", 1)[0]
        self.assertIn('.putString("route_points", "[]")', finish)
        self.assertIn('.putFloat("distance_meters", 0f)', finish)
        self.assertIn('.putLong("started_at", 0L)', finish)

    def test_save_confirm_clears_panel_state(self):
        save = MAIN.split("تم إيقاف التسجيل وحفظ الطريق", 1)[0].rsplit("showRouteNameDialog = false", 1)[1]
        self.assertIn("routePoints = emptyList()", save)
        self.assertIn("displayedSavedTrip = null", save)
        self.assertIn("tripDistanceMeters = 0f", save)
        self.assertIn("tripSeconds = 0", save)

    def test_drive_backup_includes_routes_and_directions(self):
        # Same createBackup JSON is uploaded to Google Drive.
        self.assertIn("backupManager.createBackup(backupAppVersion)", MAIN)
        self.assertIn("googleDriveBackupClient.upload(", MAIN)
        self.assertIn('readArray(prefs("trip_history"), "items")', BACKUP)
        self.assertIn('readArray(prefs("saved_directions"), "items")', BACKUP)
        self.assertIn('"savedRoutes"', BACKUP)
        self.assertIn('"savedDirections"', BACKUP)
        self.assertIn('"routePoints"', BACKUP)

    def test_panel_buttons_only_for_opened_saved_trip(self):
        self.assertIn(
            "displayedSavedTrip != null && routePoints.size >= 2", MAIN)


if __name__ == "__main__":
    unittest.main()
