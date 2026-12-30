import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class ExactNameTapSelection(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 178", GRADLE)
        self.assertIn('versionName = "1.177.0"', GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.177.0")', MAIN)

    def test_written_overlay_carries_exact_id(self):
        self.assertIn('addStringProperty("kind", "written")', MAIN)
        self.assertIn('addNumberProperty("userPlaceId", place.id)', MAIN)
        self.assertIn('addStringProperty("kind", "edited-original")', MAIN)

    def test_press_queries_rendered_point_labels_near_finger(self):
        self.assertIn('layer.id == "user-names-live-labels"', MAIN)
        self.assertIn('layer.id.startsWith("offline-place-labels-")', MAIN)
        self.assertIn("screen.x - 140f, screen.y - 56f", MAIN)
        self.assertIn("minByOrNull { it.first }", MAIN)

    def test_written_section_only_for_pressed_written_label(self):
        self.assertIn("selectedUserPlaceId = pointSelection?.first", MAIN)
        self.assertIn("val nearestUserPlace = savedPlaces.firstOrNull {", MAIN)
        self.assertIn("it.id == selectedUserPlaceId", MAIN)
        # The old ~3 km nearest-written pull-in is gone.
        self.assertNotIn("<= 0.03", MAIN)

    def test_original_press_suppresses_written_and_vice_versa(self):
        self.assertIn("nearestLineLabel = if (selectedUserPlaceId != null)", MAIN)
        self.assertIn("selectedUserPlaceId == null &&", MAIN)
        self.assertIn("selectedBuiltInLabel!!.second", MAIN)

    def test_plain_tap_on_any_exact_name_opens_card(self):
        self.assertIn("pointSelection == null", MAIN)

if __name__ == "__main__":
    unittest.main()
