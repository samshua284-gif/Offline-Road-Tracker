"""Regression tests for the 1.2.0 terrain field fault fixed in 1.3.0.

Zooming the terrain layer lost landmarks and labels and the map looked
incomplete: the terrain package carries only raster-dem relief, and the
DEM source declared tileSize 256, pushing the hillshade covering zoom one
level past the camera zoom and deeper past the package maximum.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
MANAGER_KT = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
              / "OfflineMapPackageManager.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class TerrainOverlayTest(unittest.TestCase):
    def test_road_landmarks_merged_above_terrain_and_satellite(self):
        self.assertIn(
            'installed.layerType in setOf("terrain", "satellite", "hybrid")',
            MANAGER_KT)
        self.assertIn('it.layerType == "road"', MANAGER_KT)
        self.assertIn("buildOfflineStyleJsonLocked(it.packageId, overImagery = true)", MANAGER_KT)
        self.assertIn('layer.optString("type") == "background") continue', MANAGER_KT)

    def test_dem_tile_size_512_raster_256(self):
        self.assertIn('if (role == "raster-dem") source.put("tileSize", 512)',
                      MANAGER_KT)
        self.assertIn('if (role == "raster") source.put("tileSize", 256)',
                      MANAGER_KT)

    def test_hillshade_visible_to_zoom_24(self):
        self.assertIn('.put("minzoom", 0.0).put("maxzoom", 24.0)', MANAGER_KT)

    def test_version_and_engine(self):
        self.assertIn("versionCode = 15", GRADLE)
        self.assertIn('versionName = "1.14.0"', GRADLE)
        self.assertIn("org.maplibre.gl:android-sdk:13.8.1", GRADLE)

    def test_relief_visible_when_zoomed_out(self):
        # Fixed exaggeration faded out on zoom-out (field video): now
        # exaggeration interpolates by zoom, strongest zoomed out, with a
        # low-zoom booster layer and deep shadow colours.
        self.assertIn('"interpolate"', MANAGER_KT)
        self.assertIn("0.0 to 1.0, 5.0 to 1.0, 9.0 to 0.95", MANAGER_KT)
        self.assertIn("offline-terrain-hillshade-boost", MANAGER_KT)
        self.assertIn("10.0 to 0.55, 12.0 to 0.0", MANAGER_KT)
        self.assertIn('"hillshade-shadow-color", "#3E2F1E"', MANAGER_KT)
        self.assertNotIn('"hillshade-exaggeration", 0.65', MANAGER_KT)

    def test_labels_once_and_search_fallback(self):
        db=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
        main=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("<= 0.30", db)
        self.assertIn("normalized_name LIKE", db)
        self.assertIn('removePrefix("ال")', db)
        self.assertIn('.put("text-padding", 8))', main)

    def test_search_box_top_and_keys_search(self):
        main=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("ImeAction.Search", main)
        self.assertIn("onSearch = { searchMapLocation() }", main)
        self.assertIn("onDone = { searchMapLocation() }", main)
        self.assertIn("fillMaxWidth(0.92f)", main)
        self.assertLess(main.index("Search box at the very top"),
                        main.index("Inspiration layout"))


if __name__ == "__main__":
    unittest.main()
