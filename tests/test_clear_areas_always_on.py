"""1.70.0: downloaded clear areas always work, only «عرض المنطقة» (Hilal)."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
MGR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class AlwaysOnTest(unittest.TestCase):
    def test_no_enable_toggle(self):
        self.assertNotIn("إيقاف الواضحة", MAIN)
        self.assertNotIn("activeClearAreaId", MAIN)
        self.assertNotIn("• مفعّلة", MAIN)
        self.assertIn('remove("active_clear_area_id")', MAIN)
        self.assertIn('Text("عرض المنطقة")', MAIN)
        self.assertIn('Text("تسمية المنطقة")', MAIN)

    def test_all_areas_drawn_at_once(self):
        self.assertIn("fun completeAreas(): List<ClearAreaInfo>", MGR)
        self.assertIn("fun sourcesJson(areas: List<ClearAreaInfo>)", MGR)
        self.assertIn("areas.flatMap { layersJson(layerType, it) }", MGR)
        self.assertIn("fun featherLayerId(areaId: String, step: Int)", MGR)
        self.assertIn("clearAreaManager.completeAreas()", MAIN)
        self.assertIn("sourcesJson(downloadedAreas)", MAIN)
        self.assertIn("layersJson(layerType, downloadedAreas)", MAIN)
        self.assertIn("clearAreasSignature", MAIN)

    def test_clarity_reliable_on_return(self):
        # Key carries areas signature + feather tick, so a stale
        # style is a cache miss, never served (no main-thread scan).
        self.assertIn("selectedPackageId + \"|\" + areasSignature", MAIN)
        self.assertIn("layerStyleCache.keys.retainAll(currentKeys)", MAIN)
        self.assertIn("clearAreaStyleTick++", MAIN)

    def test_version(self):
        self.assertIn("versionCode = 152", GRADLE)
        self.assertIn('versionName = "1.151.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.151.0")', MAIN)

if __name__ == "__main__":
    unittest.main()
