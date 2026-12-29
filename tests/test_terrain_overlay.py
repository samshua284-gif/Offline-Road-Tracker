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
        self.assertIn("buildOfflineStyleJsonLocked(it.packageId, overImagery = true, reliefBase", MANAGER_KT)
        self.assertIn('layer.optString("type") == "background") continue', MANAGER_KT)

    def test_dem_tile_size_256_raster_256_true(self):
        # True 256: declaring 512 covered the camera with a DEM tile one
        # zoom coarser, so relief faded on zoom-out (still in 1.14.0).
        self.assertIn('if (role == "raster-dem") source.put("tileSize", 256)',
                      MANAGER_KT)
        self.assertNotIn('source.put("tileSize", 512)', MANAGER_KT)
        self.assertIn('if (role == "raster") source.put("tileSize", 256)',
                      MANAGER_KT)

    def test_hillshade_visible_to_zoom_24(self):
        self.assertIn('.put("minzoom", 0.0).put("maxzoom", 24.0)', MANAGER_KT)

    def test_version_and_engine(self):
        self.assertIn("versionCode = 138", GRADLE)
        self.assertIn('versionName = "1.137.0"', GRADLE)
        self.assertIn("org.maplibre.gl:android-sdk:13.8.1", GRADLE)

    def test_relief_visible_when_zoomed_out(self):
        # Fixed exaggeration faded out on zoom-out (field video): now
        # exaggeration interpolates by zoom, strongest zoomed out, with a
        # low-zoom booster layer and deep shadow colours.
        self.assertIn('"interpolate"', MANAGER_KT)
        self.assertIn("0.0 to 0.0, 4.5 to 0.0, 6.5 to 1.25, 9.0 to 1.0", MANAGER_KT)
        self.assertNotIn("offline-terrain-hillshade-boost", MANAGER_KT)
        self.assertIn("12.0 to 0.55, 15.0 to 0.40, 24.0 to 0.34", MANAGER_KT)
        self.assertIn('"hillshade-shadow-color", "#4E3822"', MANAGER_KT)
        self.assertNotIn('"hillshade-exaggeration", 0.65', MANAGER_KT)

    def test_labels_once_and_search_fallback(self):
        db=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
        main=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("<= 0.30", db)
        self.assertIn("normalized_name LIKE", db)
        self.assertIn('removePrefix("ال")', db)
        self.assertIn('.put("text-padding", 4))', main)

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


class TerrainReliefZoomOut115Test(unittest.TestCase):
    def test_color_relief_under_hillshade_all_zooms(self):
        self.assertIn('"offline-terrain-color-relief"', MANAGER_KT)
        self.assertIn('.put("type", "color-relief")', MANAGER_KT)
        self.assertIn('JSONArray().put("elevation")', MANAGER_KT)
        self.assertLess(MANAGER_KT.index("offline-terrain-color-relief"),
                        MANAGER_KT.index("offline-terrain-hillshade"))
        self.assertIn('.put(4.5).put(0.0).put(6.5).put(0.97).put(10.0).put(0.97)', MANAGER_KT)

    def test_overlay_fills_do_not_cover_relief(self):
        self.assertIn("reliefBase: Boolean = false", MANAGER_KT)
        self.assertIn('reliefBase = installed.layerType == "terrain"', MANAGER_KT)
        self.assertIn("reliefBase -> 0.08", MANAGER_KT)

    def test_terrain_pack_tiles_from_zoom_zero(self):
        script = (ROOT / "scripts/build_oman_terrain_package.py").read_text(encoding="utf-8")
        self.assertIn('"MINZOOM=0"', script)
        self.assertIn('"MAXZOOM=12"', script); self.assertIn("gdaladdo", script)


class SearchExactHideBack115Test(unittest.TestCase):
    def test_exact_phrase_first_always(self):
        db = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
              / "OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
        self.assertIn("Exact normalized phrase first, always", db)
        self.assertLess(db.index("Exact normalized phrase first"),
                        db.index("places_fts MATCH"))
        self.assertIn("matchedPlaces.none { it.first == cursor.getLong(9) }", db)

    def test_hide_search_and_back_closes_panels_first(self):
        main = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
                / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertIn("fun hideSearch()", main)
        self.assertIn("BackHandler(enabled = showSearch", main)
        self.assertIn("showSearch -> hideSearch()", main)
        # 1.92.0: the edge mark clears the writing (only while text
        # is present); hiding stays on the magnifier and Back.
        self.assertIn('contentDescription = "حذف الكتابة من البحث"', main)
        self.assertIn("if (showSearch) hideSearch() else showSearch = true", main)
        self.assertIn("LaunchedEffect(searchText, showSearch)", main)
        self.assertIn("searchMapLocation(autoSelectSingle = false)", main)


class SearchMagnifier115Test(unittest.TestCase):
    def test_no_magnifier_inside_search_box_smaller_below(self):
        main = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
                / "MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn('contentDescription = "بحث عن مكان أو إحداثيات"', main)
        self.assertIn("if (showSearch) hideSearch() else showSearch = true", main)
        self.assertIn("Modifier.size(44.dp)", main)


class TerrainZoomOut117Test(unittest.TestCase):
    def test_dem_source_minzoom_zero_and_pack_overviews_nearest(self):
        self.assertIn('source.put("minzoom", tileMinZoom)', MANAGER_KT)
        script=(ROOT/"scripts/build_oman_terrain_package.py").read_text(encoding="utf-8")
        self.assertIn('"RESAMPLING=nearest"', script)
        self.assertIn('"MINZOOM=0"', script)
        self.assertIn('reliefBase -> 0.08', MANAGER_KT)


class NamesOnMap117Test(unittest.TestCase):
    def test_all_searchable_names_draw_on_map(self):
        db=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
        main=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
        self.assertNotIn("WHERE category LIKE 'place:%'", db)
        self.assertIn("listOf(4, 5, 6, 7, 8, 9, 10, 11, 12)", main)
        self.assertIn('.put("text-padding", 4))', main)


class TerrainSquare118Test(unittest.TestCase):
    """Field screenshot: one brown relief square moving with every zoom,
    flat background around it. Causes addressed together: minzoom 0
    declared for a pack whose tiles start higher, color-relief and
    hillshade sharing one DEM tile cache, and no explicit DEM bounds."""
    def test_true_dem_minzoom_not_zero(self):
        self.assertIn('source.put("minzoom", tileMinZoom)', MANAGER_KT)
        self.assertNotIn('if (role == "raster-dem") 0 else tileMinZoom', MANAGER_KT)
    def test_color_relief_own_dem_source(self):
        self.assertIn('val reliefSourceId = "$sourceId-relief"', MANAGER_KT)
        self.assertIn('sources.put(reliefSourceId, JSONObject(source.toString()))', MANAGER_KT)
        self.assertIn('.put("source", reliefSourceId)', MANAGER_KT)
        # hillshade keeps the original source
        self.assertIn('"offline-terrain-hillshade"', MANAGER_KT)
    def test_explicit_dem_bounds_from_header(self):
        self.assertIn('pmtilesBounds(file)', MANAGER_KT)
        self.assertIn('source.put("bounds", JSONArray(bounds))', MANAGER_KT)
        self.assertIn('int32(102) / 1e7', MANAGER_KT)
