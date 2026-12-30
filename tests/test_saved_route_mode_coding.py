"""1.172.0: Hilal asked to code a saved route as walking, car or
bicycle, then clarified: at save the coding is immediate and
automatic (from the recorded average speed, no choice delaying
the save), and he edits it to any mode afterwards in Settings.
Shown in details, both lists and search, and carried by the
backup / Google Drive copy. Older routes derive the suggestion."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def suggested(avg):
    return "driving" if avg > 25 else "cycling" if avg > 7 else "walking"


class SavedRouteModeCodingTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.172.0"', GRADLE)
        self.assertIn("versionCode = 173", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.172.0", MAIN)

    def test_suggestion_from_average_speed(self):
        self.assertEqual(suggested(3.5), "walking")
        self.assertEqual(suggested(7.0), "walking")
        self.assertEqual(suggested(15.0), "cycling")
        self.assertEqual(suggested(25.0), "cycling")
        self.assertEqual(suggested(60.0), "driving")
        self.assertIn("fun suggestedSavedRouteMode(", MAIN)
        self.assertIn("averageSpeedKmh > 25f", MAIN)
        self.assertIn("averageSpeedKmh > 7f", MAIN)
        for label in ("المشي", "السيارة", "الدراجة"):
            self.assertIn(label, MAIN)

    def test_automatic_at_save_no_choice_delay(self):
        self.assertIn("routeModeDraft = suggestedSavedRouteMode(", MAIN)
        # No mode choice in the save dialog: coding is immediate.
        self.assertNotIn("اختر أنت الصحيح", MAIN)
        self.assertNotIn("onClick = { routeModeDraft = modeKey }", MAIN)
        self.assertIn("سيُرمَّز المسار تلقائيًا", MAIN)
        self.assertIn("من الإعدادات بعد الحفظ", MAIN)
        self.assertIn("EXTRA_ROUTE_MODE, routeModeDraft", MAIN)
        self.assertIn('put("travelMode", validSavedRouteMode(routeMode, average))',
                      SERVICE)

    def test_changeable_beside_rename(self):
        # Settings saved-routes list and saved-trips list both
        # expose name+mode editing with a clear label.
        self.assertEqual(MAIN.count('Text("الاسم والتصنيف")'), 2)
        self.assertIn("إعادة تسمية المسار وتصنيفه", MAIN)
        self.assertIn("renameSavedTrip(trip, tripRenameDraft, tripRenameModeDraft)",
                      MAIN)
        self.assertEqual(MAIN.count("tripRenameModeDraft = item.travelMode"), 2)
        self.assertEqual(MAIN.count("tripRenameModeDraft = trip.travelMode"), 1)

    def test_shown_details_lists_search(self):
        self.assertIn("التصنيف: %s", MAIN)
        self.assertEqual(MAIN.count("savedRouteModeLabel(item.travelMode)"), 2)
        self.assertIn('"مسار محفوظ • " + savedRouteModeLabel(trip.travelMode)',
                      MAIN)

    def test_mode_buttons_show_full_words(self):
        # Hilal: السيارة وليس السيار — default button padding
        # clipped the final ة of السيارة/الدراجة on his phone.
        self.assertIn("contentPadding = PaddingValues(", MAIN)
        self.assertIn("horizontal = 2.dp", MAIN)
        self.assertIn("softWrap = false", MAIN)
        self.assertIn('"driving" -> "السيارة"', MAIN)
        self.assertIn('"cycling" -> "الدراجة"', MAIN)
        self.assertNotIn('"السيار"', MAIN)
        self.assertNotIn('"الدراج"', MAIN)

    def test_backup_and_drive_carry_coding(self):
        self.assertIn('.put("travelMode", validSavedRouteMode(', BACKUP)
        self.assertIn('put("travelMode", item.travelMode)', MAIN)
        self.assertIn('validSavedRouteMode(item.optString("travelMode")', MAIN)


if __name__ == "__main__":
    unittest.main()
