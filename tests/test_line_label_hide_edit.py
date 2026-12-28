"""1.92.0: hide/edit line labels (waterway/road/railway) chosen segment or all matching."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class LineLabelHideEditTest(unittest.TestCase):
    def test_style_filter_applies_to_vector_line_labels(self):
        self.assertIn("applyLiveNames(style)", MAIN)
        self.assertIn('setOf("waterways", "roads", "railways")', MAIN)
        self.assertIn('JSONArray().put("not").put(matchOf(it))', MAIN)
        # edited line name replaces text-field, original expression kept as fallback
        self.assertIn('layout.put("text-field", case)', MAIN)
        self.assertIn("case.put(oldField)", MAIN)
    def test_chosen_segment_by_feature_id_and_all_matching_by_name(self):
        self.assertIn('"all-name"', MAIN)
        self.assertIn('"feature"', MAIN)
        self.assertIn('featureMatch(pair.second.third)', MAIN)
        self.assertIn('nameMatch(pair.first.originalName)', MAIN)
        for field in ('"name_ar"', '"name"', '"name_en"'):
            self.assertIn(field, MAIN)
    def test_legacy_hide_takes_effect(self):
        # A hide made before this version is keyed by the HOT source and
        # carries the same feature id the tiles carry.
        self.assertIn('"hot-osm-oman-waterways|" to "waterways"', MAIN)
        self.assertIn('"hot-osm-oman-roads|" to "roads"', MAIN)
    def test_long_press_asks_rendered_map_for_drawn_name(self):
        self.assertIn("queryRenderedFeatures(rect, *labelLayerIds.toTypedArray())", MAIN)
        self.assertIn('"waterway-names"', MAIN)
        self.assertIn('"road-names"', MAIN)
        for text in ("إخفاء هذا المقطع", "إخفاء كل الاسم",
                     "تعديل هذا المقطع", "تعديل كل الاسم",
                     "استعادة الأصلي", "حذف الإخفاء"):
            self.assertIn(text, MAIN)
    def test_persisted_and_searchable(self):
        for field in ('"sourceLayer"', '"scope"', '"featureId"'):
            self.assertIn(field, MAIN)
        self.assertIn('o.scope == "all-name"', MAIN)
        self.assertIn('o.scope == "all-name"', DB)
        self.assertIn("كل المقاطع", MAIN)
        self.assertIn("مقطع واحد", MAIN)
    def test_restored_first_frame_style_transformed(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 191", (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text())
    def test_version(self):
        self.assertIn("versionCode = 117", GRADLE)
        self.assertIn('versionName = "1.116.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.116.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
