import unittest
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
BACKUP=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class RouteDirectionNaming(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 166',GRADLE)
        self.assertIn('versionName = "1.165.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.165.0")',MAIN)
        self.assertIn('minSdk = 23',GRADLE)
    def test_details_real_line_breaks_and_metres(self):
        # Hilal screenshot: literal \n separators and 0.22 km.
        self.assertNotIn(r'\\n',MAIN)
        self.assertIn(r'"%s\nالمسافة: %s\nالمدة:',MAIN)
        self.assertIn('tripDistanceText(trip.distanceMeters),',MAIN)
        self.assertIn('if (meters < 1000f) String.format(Locale.US, "%.0f متر", meters)',MAIN)
    def test_recording_named_at_save_and_renamed_later(self):
        self.assertIn('title = { Text("حفظ الطريق المسجل") }',MAIN)
        self.assertIn('label = { Text("اسم الطريق") }',MAIN)
        self.assertIn('fun renameSavedTrip(trip: TripSummary, chosenName: String)',MAIN)
        self.assertIn('title = { Text("إعادة تسمية المسار") }',MAIN)
        self.assertIn('Text("إعادة تسمية المسار", maxLines = 1)',MAIN)
        self.assertGreaterEqual(MAIN.count('tripBeingRenamed = item'),2)
        self.assertIn('persistTripHistory(tripHistory.toMutableList()',MAIN)
    def test_direction_named_at_save_and_renamed_later(self):
        self.assertIn('directionNameDraft = goToTargetName; showDirectionNameDialog = true',MAIN)
        self.assertIn('title = { Text("حفظ الاتجاه") }',MAIN)
        self.assertIn('saveCurrentDirection(directionNameDraft)',MAIN)
        self.assertIn('chosenName.trim().ifBlank { goToTargetName }',MAIN)
        self.assertIn('title = { Text("إعادة تسمية الاتجاه") }',MAIN)
    def test_names_in_search_backup_and_voice(self):
        self.assertIn('"saved-route"',MAIN)
        self.assertIn('"saved-direction"',MAIN)
        self.assertIn('"مسار محفوظ • " + tripDistanceText(trip.distanceMeters)',MAIN)
        self.assertIn('openSavedTrip(trip)',MAIN)
        # Backup/Drive carry both names (same backup file).
        self.assertIn('.put("name", stringValue(item, "name", 200))',BACKUP)
        self.assertGreaterEqual(BACKUP.count('.put("name", name)'),1)
        self.assertIn('بدأ الرجوع بالمسار «',MAIN)
        self.assertIn('وصلت إلى بداية المسار «',MAIN)
if __name__=='__main__':unittest.main()
