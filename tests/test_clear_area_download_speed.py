"""1.38.0: clear-area download speed on fast Wi-Fi.

Field fault: 420 of 14334 tiles, 5 MB, crawling despite fast Wi-Fi.
Cause: 6 threads and disconnect() after every tile, forcing a fresh
TLS handshake per tile. Fix: parallel connections, keep-alive reuse,
shared 429/503 backoff, throttled progress, measured speed shown.
1.42.0: still about 0.4 MB/s. Gate collapsed on single errors, inner
retry doubled attempts, backoff sleep held concurrency slots, shown
speed was a cumulative average. Fix: shared OkHttp client with pooled
HTTP/2 connections, 32 parallel, gate shrinks only on repeated errors,
one attempt per pass, backoff waited before taking a slot, rolling
measured speed of this session only.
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
        self.assertIn("PARALLEL_TILES = 32", MGR)
        self.assertIn("Executors.newFixedThreadPool(PARALLEL_TILES)", MGR)
        # One shared OkHttp client: pooled connections, HTTP/2 reuse.
        self.assertIn("private val tileClient: OkHttpClient by lazy", MGR)
        self.assertIn("ConnectionPool(PARALLEL_TILES", MGR)
        self.assertIn("maxRequestsPerHost = PARALLEL_TILES", MGR)
        self.assertIn("tileClient.newCall(request).execute()", MGR)

    def test_backoff_retry_cancel(self):
        self.assertIn("response.code == 429 || response.code == 503", MGR)
        self.assertIn("Retry-After", MGR)
        self.assertIn("serverBackoffUntil", MGR)
        # One attempt per pass; outer passes retry. Backoff is waited
        # before taking a concurrency slot, never while holding one.
        self.assertNotIn("repeat(2)", MGR)
        self.assertLess(MGR.index("serverBackoffUntil.get()"),
                        MGR.index("gate.acquire"))
        self.assertIn("if (cancelled) return -1L", MGR)
        self.assertIn("fun cancelDownload()", MGR)

    def test_progress_throttled_and_speed_honest(self):
        self.assertIn("now - last >= 250", MGR)
        self.assertIn("bytesPerSecond", MGR)
        # Rolling session speed, resumed bytes excluded.
        self.assertIn("sessionStartBytes", MGR)
        self.assertIn("speedSamples", MGR)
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
        self.assertIn("response.code == 404", MGR)
        self.assertIn("missingTiles", MGR)
        self.assertIn("غير موجودة عند المصدر", MAIN)
        # Adaptive concurrency: single errors do not collapse it.
        self.assertIn("class AdaptiveGate", MGR)
        self.assertIn("errorStreak.incrementAndGet() >= 4", MGR)
        self.assertIn("limit = maxOf(8, limit * 3 / 4)", MGR)
        self.assertIn("fun onRateLimited()", MGR)

    def test_version_and_preserved(self):
        self.assertIn('versionName = "1.42.0"', GRADLE)
        self.assertIn("versionCode = 43", GRADLE)
        self.assertIn("MAX_SIDE_KM = 500.0", MGR)
        self.assertIn("نزّل الحزمة كاملة أولًا", MAIN)

if __name__ == "__main__":
    unittest.main()
