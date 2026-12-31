import pathlib, unittest
MAIN = pathlib.Path('app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
class AnrFix(unittest.TestCase):
    def test_migration_off_main_thread(self):
        thread = MAIN.index('Thread {\n                runCatching { migrateDerivedCachesOnUpgrade() }')
        engine = MAIN.index('fun startEngine()')
        self.assertLess(engine, thread)
        self.assertNotIn('return@post\n            migrateDerivedCachesOnUpgrade()', MAIN)
        self.assertIn('startupHandler.post { startEngine() }', MAIN)
        self.assertIn('postDelayed({ startEngine() }, 20000L)', MAIN)
    def test_saved_style_stamp_gate_before_read(self):
        gate = MAIN.index('last_layer_style_launch')
        read = MAIN.index('val json = file.readText', gate)
        self.assertLess(gate, read)
    def test_watchdog_deduped_and_centre_query(self):
        self.assertIn('if (!labelWatchdogActive.add(selectedPackageId)) return', MAIN)
        self.assertIn('metrics.widthPixels * 0.25f', MAIN)
        self.assertIn('attempt < 12', MAIN)
    def test_live_names_unchanged_skip_and_zoom11(self):
        self.assertIn('if (liveNamesStyle === style &&', MAIN)
        self.assertIn('writtenOverlay.minZoom = 11f', MAIN)
    def test_no_transliteration(self):
        self.assertNotIn('NameTransliteration', MAIN)
if __name__ == '__main__': unittest.main()
