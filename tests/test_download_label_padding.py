"""1.27.0: download failed 0/4 (padding 90 vs validator max 16) + blur: clearer packs must merge and satellite pack must publish."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MANAGER=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
ROAD=(ROOT/'scripts/build_oman_road_package.py').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
class DownloadLabelPadding(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 166',GRADLE);self.assertIn('versionName = "1.165.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.165.0")',MAIN)
    def test_published_padding_accepted(self):
        # Road/hybrid manifests ship textPadding 90; style uses 90/140 for polygons.
        self.assertIn('"textPadding": 90',ROAD)
        self.assertIn('padding in 0..256',MANAGER)
        self.assertNotIn('padding in 0..16',MANAGER)
    def test_polygon_padding_kept(self):
        self.assertIn('-> 140',MANAGER);self.assertIn('-> 90',MANAGER)
if __name__=='__main__': unittest.main()

class BlurPackMerge(unittest.TestCase):
    def test_all_layers_merge_after_bundle(self):
        main=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
        self.assertIn('pack.layerType in setOf("road", "satellite", "hybrid", "terrain")',main)
    def test_satellite_pack_publishable(self):
        sat=(ROOT/'scripts/build_oman_satellite_package.py').read_text()
        self.assertIn('"QUALITY=85"',sat); self.assertIn('MAX_PACKAGE_BYTES = 1280',sat)
        self.assertIn('RESOLUTION_METRES = 10',sat); self.assertIn('MAX_TILE_ZOOM = 14',sat)
