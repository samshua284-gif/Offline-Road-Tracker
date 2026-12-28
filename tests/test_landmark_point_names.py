"""1.70.0: landmark point names shown, collision-free (Hilal).

Field screenshot: purple cultural-place dots clustered with no names.
Dots must be named-only, start with their labels, and labels must use
viewport rotation + eight variable anchors beside the dot with a wide
collision box, so names overlap neither each other nor map place names.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
SCRIPT = (ROOT/"scripts/build_oman_road_package.py").read_text(encoding="utf-8")

class LandmarkPointNamesTest(unittest.TestCase):
    def test_named_point_layers(self):
        for layer in ("cultural_places", "points_of_interest",
                      "health_facilities", "education_facilities",
                      "financial_services", "airports", "sea_ports"):
            self.assertIn(f'"{layer}"', KT)
        self.assertIn("namedPointLayers", KT)
        self.assertIn("namedPointMinZoom", KT)
    def test_dot_only_when_named_arabic_first(self):
        self.assertIn('hasSourceName("name_ar")', KT)
        self.assertIn('hasSourceName("name")', KT)
        self.assertIn('hasSourceName("name_en")', KT)
        # dot zoom aligned with its label zoom
        self.assertIn("maxOf(minZoom, namedPointMinZoom)", KT)
    def test_cultural_names_start_with_dots(self):
        self.assertIn('label.getString("sourceLayer") == "cultural_places"', KT)
        self.assertIn("minOf(label.getDouble(\"minZoom\"), 8.0)", KT)
        self.assertIn('"minZoom": 8, "textSize": 11, "priority": 30', SCRIPT)
    def test_collision_free_placement(self):
        self.assertIn('.put("text-rotation-alignment", "viewport")', KT)
        for anchor in ("right", "left", "top", "bottom",
                       "top-right", "top-left", "bottom-right", "bottom-left"):
            self.assertIn(f'.put("{anchor}")', KT)
        self.assertIn('.put("text-radial-offset", 0.85)', KT)
        self.assertIn('.put("text-max-width", 9.0)', KT)
        self.assertIn('.remove("text-anchor")', KT)
        self.assertIn('label.getString("sourceLayer") in namedPointLayers -> 30', KT)
        self.assertIn('.put("text-allow-overlap", false)', KT)
        self.assertIn('.put("text-ignore-placement", false)', KT)
    def test_version(self):
        self.assertIn("versionCode = 109", GRADLE)
        self.assertIn('versionName = "1.108.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.108.0")', MAIN)
if __name__ == "__main__":
    unittest.main()
