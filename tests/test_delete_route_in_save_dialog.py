import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class DeleteRouteInSaveDialogTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 150", GRADLE)
        self.assertIn('versionName = "1.149.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.149.0")', MAIN)

    def test_delete_beside_save_with_confirmation(self):
        # Hilal: at recording stop the save dialog appears; add
        # delete route there too, confirmed before discarding.
        save = MAIN.index('title = { Text("حفظ الطريق المسجل") }')
        delete_button = MAIN.index("showDiscardRouteDialog = true", save)
        cancel = MAIN.index('Text("إلغاء")', delete_button)
        self.assertLess(delete_button, cancel)
        self.assertIn("if (showDiscardRouteDialog)", MAIN)
        self.assertIn("دون حفظه في الطرق المحفوظة، ولا يمكن استرجاعه", MAIN)
        self.assertIn("TripTrackingService.ACTION_DISCARD", MAIN)
        self.assertIn('locationMessage = "تم حذف المسار دون حفظ"', MAIN)

    def test_discard_stops_and_clears_without_saving(self):
        self.assertIn("ACTION_DISCARD ->", SERVICE)
        discard = SERVICE[SERVICE.index("private fun discardTrip()"):]
        discard = discard[:discard.index("private fun createNotificationChannel()")]
        self.assertIn("locationManager.removeUpdates(this)", discard)
        self.assertIn('.putBoolean("active", false)', discard)
        self.assertIn('.putString("route_points", "[]")', discard)
        self.assertIn('.putFloat("distance_meters", 0f)', discard)
        self.assertNotIn('getSharedPreferences("trip_history"', discard)
        self.assertNotIn("finishTrip", discard)

    def test_save_path_preserved(self):
        self.assertIn("TripTrackingService.ACTION_STOP", MAIN)
        self.assertIn('Text("حفظ الطريق")', MAIN)
        self.assertIn("private fun finishTrip", SERVICE)

if __name__ == "__main__":
    unittest.main()
