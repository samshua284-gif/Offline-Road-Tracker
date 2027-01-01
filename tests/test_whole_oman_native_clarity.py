import pathlib,unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
O=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
 def test_native_bands_no_gate_no_upscale(self):
  self.assertIn('for (band in MIN_ZOOM..WHOLE_OMAN_MAX_ZOOM)',C)
  self.assertIn('sourceJson(area, band, sharp = true)',C)
  self.assertIn('.put("minzoom", if (wholeOman) bandZoom else area.minZoom)',C)
  self.assertIn('.put("maxzoom", bandZoom)',C)
  self.assertIn('Exactly one native band per camera zoom',C)
  self.assertIn('minZoom = band.toDouble()',C)
  self.assertIn('(band + 1).toDouble()',C)
  self.assertIn('val effectiveOpacity: Any = if (wholeOman) opacity',C)
  self.assertIn('val b = if (wholeOman) rawBounds',C)
 def test_labels_above_and_both_layers(self):
  self.assertIn('if (layerType in setOf("satellite", "hybrid"))',A)
  self.assertIn('clearAreaManager.layersJson(layerType, downloadedAreas)',A)
 def test_version(self):
  self.assertIn('MAP_LABEL_RULES_VERSION = 232',O)
  self.assertIn('versionName = "1.225.0"',G);self.assertIn('versionCode = 226',G)
  self.assertIn('Text("الإصدار 1.225.0")',A)
if __name__=='__main__':unittest.main()
