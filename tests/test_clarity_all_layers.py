"""1.21.0: dedicated anti-blur step, landmarks clear zoom in/out, four layers."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
KT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
DB = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
SAT = (ROOT/"scripts/build_oman_satellite_package.py").read_text(encoding="utf-8")
TER = (ROOT/"scripts/build_oman_terrain_package.py").read_text(encoding="utf-8")
ROAD = (ROOT/"scripts/build_oman_road_package.py").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")
class ClarityAllLayersTest(unittest.TestCase):
    def test_retina_tile_sizes_all_layers(self):
        # Half-size declaration pulls one zoom level deeper of tiles at the
        # same camera zoom in every layer, so nothing is upscaled on zoom-out.
        self.assertIn('if (role == "raster") source.put("tileSize", 256)', KT)
        self.assertIn('if (role == "raster-dem") source.put("tileSize", 256)', KT)
        self.assertIn('if (role == "vector") source.put("tileSize", 256)', KT)
        self.assertNotIn('source.put("tileSize", 512)', KT)
    def test_landmarks_appear_at_lower_zooms(self):
        for frag in ('"buildings" -> listOf("#D9C2A3", "#A98A68", "#8A6A42", 8.0)',
                     '"points_of_interest" -> listOf("#FBE8CF", "#B96F1E", "#7A4308", 8.0)',
                     '"airports" -> listOf("#D7DEE8", "#7E93AD", "#33506E", 6.0)'):
            self.assertIn(frag, KT)
        self.assertIn('row.category == "place:city" -> Triple(5, 1, 15.0)', DB)
        self.assertIn('row.category == "place:village" -> Triple(9, 4, 12.0)', DB)
    def test_satellite_pack_can_actually_build(self):
        # Root cause the clearer pack never published: the Oman grid at
        # 30 m exceeds the old 650M pixel cap, so the build refused itself.
        self.assertIn("RESOLUTION_METRES = 10", SAT)
        self.assertIn("MAX_TILE_ZOOM = 14", SAT)
        self.assertIn("MAX_OUTPUT_PIXELS = 12_000_000_000", SAT)
        self.assertIn("TILE_FORMAT=JPEG", SAT)
        self.assertIn("QUALITY=85", SAT)
        self.assertIn("RESAMPLING=AVERAGE", SAT)
        self.assertIn("Resampling.cubic", SAT)
        self.assertIn('header[99] != 3', SAT)
    def test_terrain_pack_native_grid_deeper_zoom(self):
        self.assertIn('"-tr", "30", "30"', TER)
        self.assertIn('"MAXZOOM=12"', TER); self.assertIn("gdaladdo", TER)
        self.assertIn('"processingResolutionMetres": 30', TER)
        self.assertIn("Window(0, row, src.width, height)", TER)  # strip encode, bounded memory
    def test_road_labels_lower_zooms_and_revision(self):
        self.assertIn("PACK_REVISION = 3", ROAD)
        self.assertIn('"classification": "highway", "minZoom": 7', ROAD)
        self.assertIn('"classification": "building", "minZoom": 10', ROAD)
    def test_label_density_and_arabic_first(self):
        main=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn('.put("text-allow-overlap", false)', main)
        self.assertNotIn('.put("text-allow-overlap", true)', main)
        for frag in ('mountain:") -> Triple(9, 3','valley:") -> Triple(10, 8','waterway:") -> Triple(10, 9','relief:") -> Triple(10, 10'):
            self.assertIn(frag, DB)
        self.assertIn("arabicAlternate", DB)
        self.assertIn("alternate_names FROM places", DB)
    def test_version(self):
        self.assertIn("versionCode = 130", GRADLE)
        self.assertIn('versionName = "1.129.0"', GRADLE)
if __name__ == "__main__": unittest.main()
