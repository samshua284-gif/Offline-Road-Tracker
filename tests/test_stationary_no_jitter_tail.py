import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
FILT = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/StableLocationFilter.kt").read_text()
SERVICE = (ROOT/"app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
GRADLE = (ROOT/"app/build.gradle.kts").read_text()

class Gate:
    """Mirror of StationaryMovementGate for behaviour checks."""
    def __init__(self):
        self.anchor = None; self.last = None; self.moving = False
        self.cand = 0; self.cand_disp = 0.0; self.still = 0
    def update(self, x, speed, acc=4.0):
        if self.anchor is None:
            self.anchor = x; self.last = x; return (False, 0.0, None)
        if not self.moving:
            disp = abs(x - self.anchor)
            thr = min(8.0, max(4.0, acc * 0.8))
            sev = speed is not None and speed >= 0.45
            if disp < thr:
                if disp < thr * 0.6:
                    self.cand = 0; self.cand_disp = 0.0
                return (False, 0.0, None)
            self.cand += 1
            growing = self.cand >= 2 and disp >= self.cand_disp + 0.8
            if self.cand == 1:
                self.cand_disp = disp
            if not ((sev and self.cand >= 2) or
                    (sev and disp >= thr + 2.0) or growing or
                    disp >= thr + 6.0):
                return (False, 0.0, None)
            self.moving = True; self.still = 0; self.cand = 0
            seg = abs(x - self.last); self.last = x
            return (True, seg, x)
        seg = abs(x - self.last)
        if (speed is not None and speed < 0.2 and seg < 2.0) or seg < 0.35:
            self.still += 1
            if self.still >= 3:
                self.moving = False; self.anchor = x
                self.cand = 0; self.still = 0
                return (False, 0.0, None)
            return (True, 0.0, None)
        self.still = 0; self.last = x
        return (True, seg, x)

class StationaryNoJitterTail(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.211.0"', GRADLE)
        self.assertIn("versionCode = 212", GRADLE)
        self.assertIn("الإصدار 1.211.0", MAIN)
    def test_gate_in_both_writers(self):
        self.assertIn("class StationaryMovementGate", FILT)
        self.assertIn("val movementGate = StationaryMovementGate()", MAIN)
        self.assertIn("private val movementGate = StationaryMovementGate()", SERVICE)
        self.assertIn("gate.confirmedPoint != null", SERVICE)
        self.assertIn("recordingConfirmedHeadPoint = gate.confirmedPoint", MAIN)
    def test_dot_alone_while_still(self):
        # Displayed line extends only to the confirmed head.
        self.assertIn("val head = recordingConfirmedHeadPoint", MAIN)
        self.assertIn("recordingConfirmedHeadPoint = null", MAIN)
    def test_standing_jitter_no_line_no_distance(self):
        g = Gate(); total = 0.0; confirmed = []
        for x in [0, 1.5, -2.0, 2.5, -1.0, 3.0, 0.5, -2.5, 1.0, 0.0]:
            moving, seg, point = g.update(x, 0.0)
            total += seg
            if point is not None:
                confirmed.append(point)
        self.assertEqual(total, 0.0)
        self.assertEqual(confirmed, [])
    def test_jitter_offset_plateau_never_confirms(self):
        g = Gate(); total = 0.0
        for x in [0, 5.0, 5.2, 4.8, 5.1, 5.0]:
            total += g.update(x, 0.0)[1]
        self.assertEqual(total, 0.0)
    def test_walking_starts_line_and_counts_from_anchor(self):
        g = Gate(); total = 0.0; first = None
        x = 0.0
        for _ in range(20):  # 1.4 m/s, fix every 0.5 s
            moving, seg, point = g.update(x, 1.4)
            if point is not None and first is None:
                first = x
            total += seg; x += 0.7
        self.assertIsNotNone(first)
        self.assertLessEqual(first, 7.0)
        # Catch-up counts from the true start, then metre by metre.
        self.assertGreaterEqual(total, 12.0)
    def test_stop_then_jitter_adds_nothing(self):
        g = Gate(); x = 0.0; total = 0.0
        for _ in range(20):
            total += g.update(x, 1.4)[1]; x += 0.7
        stopped_at = total
        for jitter in [x, x + 1.0, x - 1.5, x + 0.5, x - 1.0, x]:
            total += g.update(jitter, 0.0)[1]
        self.assertEqual(total, stopped_at)
    def test_preserved_features(self):
        self.assertIn("route-endpoint-flag-", MAIN)
        self.assertIn("recordingHeadingBearing(", MAIN)
        self.assertIn("savedRouteKeptOnMap", MAIN)
        self.assertIn("tripDistanceMeters = 0f; tripDistanceTargetMeters = 0f", MAIN)

if __name__ == "__main__":
    unittest.main()
