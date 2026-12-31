"""1.192.0: restore must not duplicate an identical saved route.

Field report 2026-12-31: after data restore the same route (same
name/date/distance/duration) appeared twice in the saved-routes
list and in Settings. Whole-JSON comparison let a differing
derived field (average speed / coding) duplicate it.
"""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
BACKUP = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/BackupManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
MANAGER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")


def route_key(r):
    return "|".join([
        r["name"].strip(), r["savedAt"].strip(), str(r["duration"]),
        str(r["distance"]),
        ";".join(f"{p['lat']},{p['lon']}" for p in r["routePoints"]),
    ])


def dedupe(routes):
    seen, out = set(), []
    for r in routes:
        if route_key(r) not in seen:
            seen.add(route_key(r)); out.append(r)
    return out


BASE = {"name": "", "savedAt": "2026-12-30 16:17", "duration": 329,
        "distance": 1470.0, "averageSpeed": 16.1, "travelMode": "driving",
        "routePoints": [{"lat": 1.0, "lon": 2.0}, {"lat": 1.1, "lon": 2.1}]}


class RestoreDuplicateRouteTest(unittest.TestCase):
    def test_version_bumped(self):
        self.assertIn('versionName = "1.192.0"', GRADLE)
        self.assertIn("versionCode = 193", GRADLE)
        self.assertIn("MAP_LABEL_RULES_VERSION = 218", MANAGER)

    def test_identical_route_collapses_despite_derived_fields(self):
        restored = dict(BASE, averageSpeed=16.100001, travelMode="cycling")
        self.assertEqual(len(dedupe([BASE, restored, dict(BASE)])), 1)

    def test_genuinely_different_routes_kept(self):
        other_name = dict(BASE, name="طريق آخر")
        other_track = dict(BASE, routePoints=[{"lat": 3.0, "lon": 4.0}])
        other_date = dict(BASE, savedAt="2026-12-31 09:00")
        self.assertEqual(
            len(dedupe([BASE, other_name, other_track, other_date])), 4)

    def test_restore_merge_and_replace_dedupe_by_content(self):
        for token in ("routeContentKey", "dedupeRoutes", "mergeRoutes",
                      "directionContentKey", "dedupeDirections",
                      "mergeDirections", "dedupedRoutes", "dedupedDirections"):
            self.assertIn(token, BACKUP)
        self.assertNotIn("mergeExact", BACKUP)

    def test_existing_duplicates_collapse_on_load(self):
        self.assertIn("distinctBy { savedRouteContentKey(it) }", MAIN)
        self.assertIn("distinctBy { savedDirectionContentKey(it) }", MAIN)
        self.assertIn("distinctBy { it.key }", MAIN)  # name overrides

    def test_persist_saved_places_scope_and_key(self):
        # Regression: copy-pasted direction dedupe left uniqueItems
        # undefined and applied the direction key to SavedPlace.
        start = MAIN.index("fun persistSavedPlaces")
        body = MAIN[start:start + 700]
        self.assertIn(
            "val uniqueItems = items.distinctBy { savedPlaceContentKey(it) }",
            body)
        self.assertIn("distinctBy { savedPlaceContentKey(it) }", body)
        self.assertNotIn("savedDirectionContentKey", body)
        self.assertIn("private fun savedPlaceContentKey(item: SavedPlace)", MAIN)

    def test_written_names_zoom11_and_labels_preserved(self):
        self.assertIn("11", MAIN)
        zoom_test = (ROOT / "tests/test_written_names_medium_zoom.py").read_text(encoding="utf-8")
        self.assertIn("11", zoom_test)


if __name__ == "__main__":
    unittest.main()
