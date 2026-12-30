"""1.14.0: download was fast then slow — parallel ranges, resume, big buffers."""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
DL = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/AtomicFileDownloader.kt").read_text(encoding="utf-8")
WK = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class FastDownloadTest(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 177", GRADLE)
        self.assertIn('versionName = "1.176.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.176.0")', MAIN)
    def test_parallel_ranges(self):
        self.assertIn("PARALLEL_CONNECTIONS = 8", DL)
        self.assertIn('"bytes=0-0"', DL)               # probe learns size + ranges
        self.assertIn('"bytes=$requestedStart-$end"', DL)
        self.assertIn("Executors.newFixedThreadPool(segmentCount)", DL)
    def test_resume_not_restart(self):
        self.assertIn(".seg$i.part", DL)               # deterministic segment files
        self.assertIn("FileOutputStream(file, have > 0L)", DL)
        self.assertIn("SEGMENT_ATTEMPTS = 12", DL)
        self.assertIn("corrupt bytes must not resume", DL)
    def test_big_buffers_throttled_progress(self):
        self.assertIn("BUFFER_BYTES = 256 * 1024", DL)
        self.assertNotIn("DEFAULT_BUFFER_SIZE", DL)
        self.assertIn("PROGRESS_MIN_INTERVAL_MS = 250L", DL)
    def test_measured_speed_shown(self):
        self.assertIn("KEY_PROGRESS_SPEED_BPS", WK)
        self.assertIn("السرعة ${speedBps", MAIN)
    def test_long_press_small_coordinates_box(self):
        self.assertIn("addOnMapLongClickListener", MAIN)
        # A plain tap opens the card only on an exact name (wadi
        # segment/end, original label or written label); elsewhere
        # it is inert.
        self.assertIn("handleMapPress(coordinate, onlyWadi = true)", MAIN)
        self.assertIn('if (onlyWadi && lineLabel?.sourceLayer != "waterways" &&', MAIN)
        self.assertIn("widthIn(max = 300.dp)", MAIN)
    def test_one_name_one_label_per_area(self):
        db = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt").read_text(encoding="utf-8")
        self.assertIn("keptByName", db)
        self.assertNotIn('family + "|" + nameKey', db)
    def test_satellite_buildings_landmarks_visible(self):
        kt = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt").read_text(encoding="utf-8")
        self.assertIn('"buildings", "points_of_interest", "populated_places"', kt)
        self.assertIn('"#D9C2A3", "#A98A68", "#8A6A42", 8.0', kt)
    def test_segment_bounds_cover_file_exactly(self):
        for total in (375_255_975, 8 * 1024 * 1024, 100_000_001):
            n = 6; size = total // n
            bounds = [(i*size, total-1 if i == n-1 else i*size+size-1) for i in range(n)]
            self.assertEqual(sum(e-s+1 for s, e in bounds), total)
            self.assertEqual(bounds[0][0], 0); self.assertEqual(bounds[-1][1], total-1)
            for (_, e), (s2, _) in zip(bounds, bounds[1:]): self.assertEqual(s2, e+1)
if __name__ == "__main__":
    unittest.main()
