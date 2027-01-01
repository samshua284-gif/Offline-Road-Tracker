import pathlib, unittest
C=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/ClearAreaImageryManager.kt').read_text()
O=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
A=pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
G=pathlib.Path('app/build.gradle.kts').read_text()
class T(unittest.TestCase):
    def test_no_clear_band_below_gate(self):
        # Every band gated, not only the widest: nothing below
        # 12.5, full strength by 14 (1.218.0 strip regression).
        self.assertIn('.put(12.5).put(0.0).put(14.0).put(opacity)',C)
        self.assertIn('val gatedMinZoom = maxOf(',C)
        self.assertIn('minZoom ?: (bandZoom - 1).toDouble(), 12.5',C)
        self.assertIn('.put("minzoom", gatedMinZoom)',C)
        self.assertNotIn('.put(9.5)',C)
        self.assertNotIn('bandZoom <= 12',C)
        # Sharp windows never invert under the gate.
        self.assertIn('maxOf(it, gatedMinZoom + 0.5)',C)
    def test_sea_mask_and_coast_opaque_to_gate(self):
        self.assertIn('id == "outside-oman-mask"',A)
        self.assertIn('insertAt = i; break',A)
        self.assertIn('"oman-coast-cover"',O)
        # Mask and coast cover fully opaque to 12.5, gone by 14:
        # no black pack sea through a fading mask.
        self.assertEqual(O.count('.put(12.5).put(1.0).put(14.0).put(0.0)'),2)
        self.assertNotIn('.put(9.0).put(1.0).put(12.0).put(0.0)',O)
        # Coast cover wide enough to paint the black shore strip.
        self.assertIn('.put(10.0).put(16.0).put(12.0).put(12.0)',O)
    def test_both_layers_and_version(self):
        self.assertIn('layerType in setOf("satellite", "hybrid")',A)
        self.assertIn('MAP_LABEL_RULES_VERSION = 229',O)
        self.assertIn('versionName = "1.221.0"',G)
        self.assertIn('versionCode = 222',G)
        self.assertIn('Text("الإصدار 1.221.0")',A)
if __name__=='__main__': unittest.main()
