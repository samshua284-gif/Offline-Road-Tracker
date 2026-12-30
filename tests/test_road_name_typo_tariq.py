"""1.131.0: source road typo طيرق جبرين corrected to طريق جبرين
in saved directions, search/display, router and map labels in all
four layers; user custom names untouched."""
import pathlib
import unittest

from scripts.build_oman_places_dataset import clean_builtin_name

ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
PKG = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class RoadNameTypoTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 172", GRADLE)
        self.assertIn('versionName = "1.171.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.171.0")', MAIN)

    def test_cleaner_corrects_road_typo_only(self):
        self.assertEqual(
            clean_builtin_name("طيرق جبرين - بسياء - الحبي - أدم", "road:primary"),
            "طريق جبرين - بسياء - الحبي - أدم")
        self.assertEqual(clean_builtin_name("طيرق جبرين", ""), "طريق جبرين")
        self.assertEqual(clean_builtin_name("الطيرق الكبير", "road:"), "الطريق الكبير")
        # A non-road name carrying the word elsewhere is untouched.
        self.assertEqual(clean_builtin_name("اسم طيرق خاص", "place"), "اسم طيرق خاص")

    def test_saved_direction_migration_and_save(self):
        self.assertIn("correctRoadNameTypo(item.optString(\"name\"))", MAIN)
        self.assertIn('rawItems.contains("طيرق")', MAIN)
        self.assertIn("persistSavedDirections(loaded)", MAIN)
        self.assertIn("correctRoadNameTypo(chosenName.trim().ifBlank { goToTargetName })", MAIN)
        # Rename draft is the user's own words: not corrected.
        self.assertIn("val name = savedDirectionNameDraft.trim()", MAIN)

    def test_map_labels_all_layers_and_router(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 204", PKG)
        self.assertIn('setOf("waterways", "roads")', PKG)
        self.assertIn('"طيرق "', PKG)
        self.assertIn('"طريق "', PKG)
        self.assertIn("correctRoadNameTypo(", ROUTER)
        self.assertIn("fun correctRoadNameTypo", DB)
        # User names never pass through the cleaner.
        self.assertIn('nameSource == "user"', DB)


if __name__ == "__main__":
    unittest.main()
