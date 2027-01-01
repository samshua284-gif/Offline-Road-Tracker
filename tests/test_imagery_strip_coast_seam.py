import pathlib, unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
O=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
    def test_widest_band_not_drawn_at_country_zoom(self):
        self.assertIn('if (bandZoom <= 12) 9.5',C)
        self.assertIn('.put(9.5).put(0.0).put(11.0).put(opacity)',C)
        self.assertIn('"raster-opacity", effectiveOpacity',C)
        self.assertNotIn('bandZoom <= 12) 0.0',C)
    def test_clear_below_sea_mask_and_coast_cover(self):
        self.assertIn('id == "outside-oman-mask"',A)
        self.assertIn('insertAt = i; break',A)
        self.assertIn('"oman-coast-cover"',O)
        self.assertIn('.put(12.0).put(0.0)',O)
    def test_both_layers_and_version(self):
        self.assertIn('layerType in setOf("satellite", "hybrid")',A)
        self.assertIn('MAP_LABEL_RULES_VERSION = 226',O)
        self.assertIn('versionName = "1.217.0"',G)
        self.assertIn('versionCode = 218',G)
if __name__=='__main__': unittest.main()
