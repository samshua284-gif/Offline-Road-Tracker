import pathlib, unittest
M=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
def cloud(r,g,b):
    return min(r,g,b)>=165 and max(r,g,b)-min(r,g,b)<=24 and b*100>=r*96
class T(unittest.TestCase):
    def test_partial_real_tiles_drawn_and_migrated(self):
        self.assertIn('it.tileCount > 0 && it.east > it.west',M)
        self.assertIn('clearAreas.filter { it.tileCount > 0 }',A)
        self.assertIn('FEATHER_VERSION = 8',M)
        self.assertIn('area.tileCount > 0 && area.east > area.west',M)
    def test_pale_ground_not_erased(self):
        self.assertFalse(cloud(187,183,174))
        self.assertFalse(cloud(149,134,113))
        self.assertTrue(cloud(220,222,225))
        self.assertIn('substantialCloud',M)
        self.assertIn('substantialCloud && nearCloud[i] && isShadowPixel(pixels[i])',M)
    def test_seam_and_colour(self):
        self.assertIn('(sideKm * 0.08).coerceIn(0.25, 1.5)',M)
        self.assertIn('(d + featherKm) / (2.0 * featherKm)',M)
        self.assertIn('rawBounds[0] - tileDegrees',M)
        self.assertIn('val contrast: Any = 0.0',M)
        self.assertIn('val saturation: Any = 0.0',M)
        self.assertIn('"raster-opacity", effectiveOpacity',M)
    def test_version(self):
        self.assertIn('versionName = "1.219.0"',G)
        self.assertIn('versionCode = 220',G)
if __name__=='__main__': unittest.main()
