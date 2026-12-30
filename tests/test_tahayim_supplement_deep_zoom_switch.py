"""1.80.0: At-Tahayim + census localities + small sites around it,
and faster deep-zoom layer switching (Hilal field reports)."""
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
DB = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text()
CLEAR = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt").read_text()
PKG = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class TahayimSupplementDeepZoomSwitchTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 173", GRADLE)
        self.assertIn('versionName = "1.172.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.172.0")', MAIN)

    def test_tahayim_variants(self):
        for variant in ["الطحايم", "الطحائم", "Tahayem", "Al Tahayem", "Al Tahayam"]:
            self.assertIn(variant, DB)
        self.assertIn("ensureSupplementalPlaces", DB)
        self.assertIn("ensureSupplementalPlaces", MAIN)
        self.assertIn("PLACES_SEED_VERSION = 125", MAIN)

    def test_census_localities_added(self):
        for name in ["الغملول", "الغينة", "الخويرة", "العقدة", "السبيط",
                     "الصريمة", "الطوي", "عين المشارفة", "حمدة", "مرافس",
                     "مصلى المشايخ", "قليعة", "طوي عامر محمد", "طوي خميس",
                     "طوي سالم", "المنتجه", "العواد"]:
            self.assertIn(name, DB)

    def test_small_sites_deep_zoom_only(self):
        for name in ["أم يموم", "سيح النمر", "طوي مكمش", "ركبة الأرانب",
                     "الغريفة", "قحد الحي", "اللسك"]:
            self.assertIn(name, DB)
        # Small sites are isolated dwellings: label minZoom 12.
        self.assertIn('"place:isolated_dwelling"', DB)
        self.assertIn("place:isolated_dwelling\" -> Triple(12", DB)

    def test_dedupe_and_no_pack_redownload(self):
        self.assertIn("name_source = ? AND source_id = ?", DB)
        self.assertIn("latitude BETWEEN", DB)
        self.assertIn("no map pack is re-downloaded", MAIN)

    def test_deep_zoom_switch_lighter(self):
        # Labels GeoJSON indexed to zoom 14 only, smaller buffer.
        self.assertIn('.put("maxzoom", 14)', MAIN)
        self.assertIn('.put("buffer", 64)', MAIN)
        # Raster cross-fade shorter so a switch shows at once.
        self.assertIn('.put("raster-fade-duration", 100)', PKG)
        self.assertIn('.put("raster-fade-duration", 100)', CLEAR)
        # 1.146.0: light underlay bands restored (512) with
        # exactly one sharp 256 band in its camera window;
        # seven sharp bands thrashed the tile cache and every
        # level fell back to upscaled parent tiles.
        self.assertIn('if (sharp || bandZoom >= area.maxZoom) 256 else 512', CLEAR)
        self.assertIn('maxZoom = band.toDouble()', CLEAR)


if __name__ == "__main__":
    unittest.main()
