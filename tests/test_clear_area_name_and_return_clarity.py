"""1.54.0: named clear areas, clarity returns with the area (Hilal)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class ClearAreaNameReturnTest(unittest.TestCase):
    def test_nearest_named_place_default(self):
        self.assertIn("fun nearestPlaceName", DB)
        self.assertIn("place:city", DB)
        self.assertIn("nearestPlaceName(centerLat, centerLon)", MGR)
        self.assertIn('.put("placeName", areaPlaceName)', MGR)

    def test_user_rename_persisted_and_preserved(self):
        self.assertIn("fun rename(id: String, customName: String)", MGR)
        self.assertIn('.put("customName", areaCustomName)', MGR)
        self.assertIn("val displayName: String", MGR)
        self.assertIn("customName.ifBlank { placeName.ifBlank { name } }", MGR)
        self.assertIn('Text("تسمية المنطقة")', MAIN)
        self.assertIn("area.displayName", MAIN)
        self.assertIn("setPlaceName(area.id, it)", MAIN)

    def test_clarity_rebuilt_on_return_and_switch(self):
        self.assertIn("clearAreaStyleTick++", MAIN)
        self.assertIn("fun cachedLayerStyle(", MAIN)
        # Key carries areas signature + feather tick, so a stale
        # style is a cache miss, never served (no main-thread scan).
        self.assertIn("selectedPackageId + \"|\" + areasSignature", MAIN)
        self.assertIn("layerStyleCache.keys.retainAll(currentKeys)", MAIN)
        self.assertIn("buildLayerStyle(selectedPackageId, clearAreasSignature)", MAIN)
        self.assertIn("if (area.complete) {", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 174", GRADLE)
        self.assertIn('versionName = "1.173.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.173.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
