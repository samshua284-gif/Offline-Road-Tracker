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
        self.assertIn("versionCode = 14", GRADLE)
        self.assertIn('versionName = "1.13.0"', GRADLE)
        self.assertIn("org.maplibre.gl:android-sdk:13.8.1", GRADLE)


if __name__ == "__main__":
    unittest.main()
