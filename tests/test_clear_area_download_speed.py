"""1.38.0: clear-area download speed on fast Wi-Fi.

Field fault: 420 of 14334 tiles, 5 MB, crawling despite fast Wi-Fi.
Cause: 6 threads and disconnect() after every tile, forcing a fresh
TLS handshake per tile. Fix: 16 parallel connections, keep-alive reuse,
shared 429/503 backoff, throttled progress, measured speed shown.
"""
import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
MGR = (SRC / "ClearAreaImageryManager.kt").read_text(encoding="utf-8")
MAIN = (SRC / "MainActivity.kt").read_text(encoding="utf-8")
ATOMIC = (SRC / "AtomicFileDownloader.kt").read_text(encoding="utf-8")
GRADLE = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")

class DownloadSpeedTest(unittest.TestCase):
    def test_parallel_keepalive(self):
        self.assertIn("PARALLEL_TILES = 16", MGR)
        self.assertIn("Executors.newFixedThreadPool(PARALLEL_TILES)", MGR)
        self.assertIn('"http.maxConnections"', MGR)
        self.assertIn('"Connection", "keep-alive"', MGR)
        # No disconnect on the success path of fetchTile.
        fetch = MGR[MGR.index("private fun fetchTile"):]
        success = fetch[:fetch.index("if (result != TileResult.FAILED)")]
        self.assertIn("keep-alive pool", success)
        self.assertNotIn("finally {\n                    connection.disconnect()", MGR)

    def test_backoff_retry_cancel(self):
        self.assertIn("status == 429 || status == 503", MGR)
        self.assertIn("Retry-After", MGR)
        self.assertIn("serverBackoffUntil", MGR)
        self.assertIn("repeat(2)", MGR)
        self.assertIn("if (cancelled) return TileResult.FAILED", MGR)
        self.assertIn("fun cancelDownload()", MGR)

    def test_progress_throttled_and_speed_honest(self):
        self.assertIn("now - last >= 250", MGR)
        self.assertIn("bytesPerSecond", MGR)
        self.assertIn("السرعة المقاسة", MAIN)
        self.assertIn("MB/s", MAIN)

    def test_complete_pack_parallel(self):
        self.assertIn("PARALLEL_CONNECTIONS = 8", ATOMIC)
        self.assertIn("keep-alive pool", ATOMIC)

    def test_retry_resume_missing_adaptive(self):
        # Failed tiles retried in gentler passes; partial area resumed.
        self.assertIn("for (pass in 0..3)", MGR)
        self.assertIn("gate.capLimit", MGR)
        self.assertIn("resumable", MGR)
        self.assertIn("استئناف الناقص فقط", MGR)
        # Missing tile distinguished from network/server error.
        self.assertIn("status == 404", MGR)
        self.assertIn("TileResult.MISSING", MGR)
        self.assertIn("missingTiles", MGR)
        self.assertIn("غير موجودة عند المصدر", MAIN)
        # Adaptive concurrency halves on error, grows on success.
        self.assertIn("class AdaptiveGate", MGR)
        self.assertIn("limit = maxOf(2, limit / 2)", MGR)

    def test_version_and_preserved(self):
        self.assertIn('versionName = "1.38.0"', GRADLE)
        self.assertIn("versionCode = 39", GRADLE)
        self.assertIn("MAX_SIDE_KM = 500.0", MGR)
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)

if __name__ == "__main__":
    unittest.main()
