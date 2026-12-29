"""1.142.0: after the 1.137.0 blur fix every level went blurry (Hilal).

Cause: declaring all seven stacked clear bands tileSize 256 made
each band request four times the tiles of a 512 band; the tile
cache thrashed and MapLibre fell back to upscaled parent tiles at
every zoom. Fix: restore the proven pre-1.137.0 light stack
(underlay 512, deepest 256) and the proven colour taper, and draw
exactly one sharp 256 copy of the band matching the camera zoom,
in its own one-zoom window, so the centre is native at every
intermediate zoom without seven sharp bands competing.
"""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parent.parent
CLEAR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text(encoding="utf-8")
PKG = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")


class ZoomOutBlurClearBandsTest(unittest.TestCase):
    def test_light_stack_restored_one_sharp_band(self):
        self.assertIn(
            '.put("tileSize", if (sharp || bandZoom >= area.maxZoom) 256 else 512)',
            CLEAR,
        )
        self.assertIn('sourceJson(area, band, sharp = true)', CLEAR)
        self.assertIn('featherSourceId(area.id, band) + "-sharp"', CLEAR)
        self.assertIn('featherLayerId(area.id, band) + "-sharp"', CLEAR)
        # Sharp windows never overlap: [band-1, band).
        self.assertIn('minZoom = (band - 1).toDouble()', CLEAR)
        self.assertIn('maxZoom = band.toDouble()', CLEAR)
        self.assertIn('return light + sharp', CLEAR)

    def test_clear_grade_taper_restored(self):
        self.assertIn('val contrast: Any = taper(0.04, -0.22)', CLEAR)
        self.assertIn(
            'taper(if (layerType == "hybrid") -0.10 else -0.06, -0.24)',
            CLEAR,
        )
        self.assertIn('0.79 else 0.81', CLEAR)
        self.assertIn('.put("raster-resampling", "linear")', CLEAR)

    def test_base_grade_restored_medium_preserved(self):
        self.assertIn(".put(14.0).put(0.06).put(18.0).put(-0.22)", PKG)
        self.assertIn(".put(14.0).put(-0.08).put(18.0).put(-0.28)", PKG)
        self.assertIn(".put(14.0).put(-0.04).put(18.0).put(-0.24)", PKG)
        self.assertIn('if (role == "raster") source.put("tileSize", 256)', PKG)
        self.assertIn('if (installed.layerType == "terrain") 0.0', PKG)

    def test_cached_styles_invalidated(self):
        self.assertIn("MAP_LABEL_RULES_VERSION = 195", PKG)

    def test_version(self):
        self.assertIn("versionCode = 143", GRADLE)
        self.assertIn('versionName = "1.142.0"', GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn('Text("الإصدار 1.142.0")', MAIN)


if __name__ == "__main__":
    unittest.main()
