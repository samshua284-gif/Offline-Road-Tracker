"""1.97.0: MapLibre GeoJsonSource concrete Feature/FeatureCollection API."""
import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class GeoJsonSourceCompileRegression(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 169',GRADLE)
        self.assertIn('versionName = "1.168.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.168.0")',MAIN)
    def test_no_geojson_interface_constructor_argument(self):
        self.assertNotIn(': org.maplibre.geojson.GeoJson',MAIN)
        self.assertNotIn('GeoJsonSource("go-to-target", targetFeature))\n        fun addBelowDot',MAIN)
        self.assertIn('val targetFeature = org.maplibre.geojson.Feature.fromGeometry',MAIN)
        self.assertIn('val emptyTarget =',MAIN)
        self.assertIn('GeoJsonSource("go-to-target", emptyTarget)',MAIN)
    def test_all_geojson_sources_concrete(self):
        self.assertEqual(MAIN.count('GeoJsonSource('),6)
        self.assertIn('GeoJsonSource("go-to-direction", lineFeature)',MAIN)
        self.assertIn('GeoJsonSource("current-location", feature)',MAIN)
        self.assertIn('GeoJsonSource("recording-route", feature)',MAIN)
if __name__=='__main__': unittest.main()
