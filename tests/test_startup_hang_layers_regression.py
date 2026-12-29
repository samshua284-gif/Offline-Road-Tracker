import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


class StartupHangLayersRegressionTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.136.0"', GRADLE)
        self.assertIn("versionCode = 137", GRADLE)
        self.assertIn("الإصدار 1.136.0", MAIN)

    def test_lightweight_shell_before_engine_init(self):
        shell = MAIN.index("جارٍ فتح آخر طبقة ومكان")
        init = MAIN.index("initializeAfterFirstFrame(startupAttempt)", shell)
        engine = MAIN.index("MapLibre.getInstance(this)")
        self.assertLess(shell, init)
        self.assertIn("window.decorView.post", MAIN)
        self.assertIn("startupWatchdogExpired", MAIN)
        self.assertIn("postDelayed(watchdog, 8000L)", MAIN)
        # Engine init lives in the after-first-frame helper, and
        # speech failure cannot gate the layers.
        self.assertLess(engine, MAIN.index("Speech is useful, never a startup gate"))

    def test_heavy_startup_work_deferred(self):
        self.assertNotIn(
            "mutableStateOf(offlineMapPackageManager.listInstalled())", MAIN
        )
        self.assertIn("installedMapPackagesLoaded", MAIN)
        self.assertIn("fun loadSavedDirections()", MAIN)
        self.assertIn("fun loadSavedPlaces()", MAIN)
        self.assertIn("fun loadNameOverrides()", MAIN)
        self.assertIn("withContext(Dispatchers.Default) { loadTripHistory() }", MAIN)
        self.assertNotIn("ClearAreaDownloadService.hasPending(context)\n        )\n    }", MAIN)
        # Early edits merge with disk instead of erasing old data.
        self.assertIn("loaded.filterNot { old -> items.any { it.id == old.id } }", MAIN)
        self.assertIn("loaded.filterNot { old -> items.any { it.key == old.key } }", MAIN)

    def test_map_handed_to_ui_before_style_success(self):
        get_map = MAIN.index("getMapAsync { map ->")
        immediate = MAIN.index("mapInstance = map", get_map)
        set_style = MAIN.index("map.setStyle(", get_map)
        self.assertLess(immediate, set_style)
        self.assertIn("addOnDidFailLoadingMapListener", MAIN)
        self.assertIn("lastLayerStyleFile().delete()", MAIN)
        self.assertIn("mapStartupTimedOut", MAIN)
        self.assertIn("إعادة بناء الطبقة", MAIN)
        self.assertIn("اختيار طبقة أخرى", MAIN)

    def test_four_layers_survive_deferred_scan_and_bad_pack(self):
        for layer in ('"road"', '"satellite"', '"hybrid"', '"terrain"'):
            self.assertIn(layer, MAIN)
        self.assertIn("if (!installedMapPackagesLoaded) return@LaunchedEffect", MAIN)
        self.assertIn("active_offline_map_layer_type", MAIN)
        # A bad pack no longer erases Hilal's chosen layer.
        self.assertNotIn(
            'activeOfflineMapPackageId = null\n                appPreferences.edit().remove("active_offline_map_package").commit()',
            MAIN,
        )
        self.assertIn("تعذر قراءة هذه الطبقة؛ اختر طبقة أخرى من الطبقات الأربع", MAIN)
        # Layer taps do not block the main thread with commit().
        self.assertNotIn(
            '.putString("active_offline_map_package", pack.packageId).commit()', MAIN
        )

    def test_recent_heavy_repeats_guarded(self):
        self.assertIn("lastLiveNamesSignature", MAIN)
        self.assertIn("while (!appResumed || !mapStyleReady) delay(200L)", MAIN)
        self.assertIn("if (catalogRefreshToken == 0) delay(5000L)", MAIN)


if __name__ == "__main__":
    unittest.main()
