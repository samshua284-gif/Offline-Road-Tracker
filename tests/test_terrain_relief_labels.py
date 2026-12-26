"""1.24.0: terrain relief flicker on zoom (field video), repeated polygon labels."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()
TERRAIN = (ROOT/"scripts/build_oman_terrain_package.py").read_text()
ROAD = (ROOT/"scripts/build_oman_road_package.py").read_text()
class TerrainReliefLabels(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 25", GRADLE); self.assertIn('versionName = "1.24.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.24.0")', MAIN)
    def test_prerendered_relief_raster_in_pack(self):
        self.assertIn("def render_shaded_relief", TERRAIN)
        self.assertIn('"file": "oman-terrain-relief.pmtiles", "role": "raster"', TERRAIN)
        self.assertIn('+ ".2"', TERRAIN)
        self.assertIn('roles == setOf("raster", "raster-dem")', KT)
    def test_relief_raster_not_tamed_and_crossfades(self):
        self.assertIn('if (installed.layerType == "terrain") 250 else 0', KT)
        self.assertIn('"terrain" -> 1.0', KT)
    def test_one_polygon_label_per_place(self):
        self.assertIn('label.getString("sourceLayer") == "populated_places" -> 140', KT)
        self.assertIn('label.optString("geometryType") == "Polygon" -> 90', KT)
        self.assertIn("PACK_REVISION = 3", ROAD)
if __name__ == "__main__": unittest.main()
