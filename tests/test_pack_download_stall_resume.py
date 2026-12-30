"""1.146.0: complete pack stalled at 87% with speed 0.

Seven of eight segments were done; the last connection was dead or
trickling, so the read timeout never fired, and integer MB/s division
showed speed 0 for any rate under 1 MB/s.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
DL = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/AtomicFileDownloader.kt").read_text(encoding="utf-8")
WK = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineAssetDownloadWorker.kt").read_text(encoding="utf-8")
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text(encoding="utf-8")
GRADLE = (ROOT/"app/build.gradle.kts").read_text(encoding="utf-8")

class PackDownloadStallResume(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 164", GRADLE)
        self.assertIn('versionName = "1.163.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.163.0")', MAIN)
        # Blur fix from 1.137.0 stays merged underneath.
        self.assertTrue((ROOT/"tests/test_zoomout_blur_clear_bands.py").exists())

    def test_stall_watchdog_disconnects_and_resumes_missing_only(self):
        self.assertIn("STALL_WINDOW_MS = 20_000L", DL)
        self.assertIn("STALL_MEANINGFUL_BYTES = 256L * 1024L", DL)
        self.assertIn("pack-download-watchdog", DL)
        self.assertIn("state.stalled(System.currentTimeMillis())", DL)
        self.assertIn("connection?.disconnect()", DL)
        # Same deterministic segment files/bounds: the 87% already on
        # the phone resumes, completed segments are never refetched.
        self.assertIn('.seg$i.part', DL)
        self.assertIn("PARALLEL_CONNECTIONS = 8", DL)
        self.assertIn('"bytes=$requestedStart-$end"', DL)

    def test_progress_resets_failure_count(self):
        self.assertIn("SEGMENT_ATTEMPTS = 12", DL)
        self.assertIn("PROGRESS_RESET_BYTES = 1024L * 1024L", DL)
        self.assertIn("failuresWithoutProgress", DL)
        self.assertIn("MAX_RETRIES = 8", WK)

    def test_range_ignored_skips_downloaded_bytes(self):
        self.assertIn("skipFully(input, requestedStart", DL)
        self.assertNotIn("restart this segment from zero", DL)
        self.assertIn("Download range mismatch", DL)
        self.assertIn("Retry-After", DL)

    def test_honest_speed_and_heartbeat(self):
        self.assertIn("progress.heartbeat()", DL)
        self.assertIn("fun heartbeat()", DL)
        self.assertIn("KB/s", MAIN)
        self.assertNotIn("speedBps / (1024 * 1024)} MB/s", MAIN)
        # Retry must not erase resumed progress with a zero report.
        self.assertNotIn("KEY_PROGRESS_BYTES, 0L", WK)

    def test_cancel_preserved(self):
        self.assertIn("Download cancelled", DL)
        self.assertIn("shouldContinue = { !isStopped }", WK)
        self.assertIn("إلغاء التنزيل", WK)
        self.assertIn("cancelWorkById", MAIN)

if __name__ == "__main__":
    unittest.main()
