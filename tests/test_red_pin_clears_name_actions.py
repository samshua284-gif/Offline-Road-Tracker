"""1.97.0: red pin never sticks after hide/restore or other name actions."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class RedPinClearsNameActions(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 148", GRADLE)
        self.assertIn('versionName = "1.147.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.147.0")', MAIN)

    def test_one_owner_and_timer(self):
        self.assertIn("fun clearSearchPin()", MAIN)
        self.assertIn("searchMarkerGeneration++", MAIN)
        self.assertIn("handler.postDelayed(removal, 20_000L)", MAIN)
        self.assertIn("searchMarkerGeneration == generation", MAIN)
        # Saved-place opening uses the timed owner, not a bare marker.
        self.assertIn("showSearchMarker(map, point, place.name)", MAIN)
        self.assertEqual(MAIN.count("map.addMarker(MarkerOptions()"), 1)

    def test_name_actions_clear_pin(self):
        saved = MAIN.split("fun persistSavedPlaces", 1)[1].split("fun persistNameOverrides", 1)[0]
        overrides = MAIN.split("fun persistNameOverrides", 1)[1].split("fun overrideKeyFor", 1)[0]
        self.assertIn("clearSearchPin()", saved)
        self.assertIn("clearSearchPin()", overrides)
        # Hide/restore/edit/delete all persist through those two owners.
        self.assertIn("setBuiltInOverride(builtIn, \"\", true)", MAIN)
        self.assertIn("persistNameOverrides(removeExactlyOne(nameOverrides, existingOverride))", MAIN)
        self.assertIn("persistSavedPlaces(removeExactlyOne(savedPlaces, place))", MAIN)

    def test_search_clear_uses_same_owner(self):
        clear = MAIN.split("fun clearSearchWriting()", 1)[1].split("BackHandler", 1)[0]
        self.assertIn("clearSearchPin()", clear)

if __name__ == "__main__":
    unittest.main()
