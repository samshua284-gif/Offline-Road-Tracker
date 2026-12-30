"""1.172.0: Hilal screenshot on return (853 m from route) — same
Guardian fault: the dot jumps to a far place and direction changes
with map rotation. Providers raced and every last-known fix was
seeded in turn. Now one stable gate accepts only recent, accurate,
non-jumping fixes; guidance bearing stays geographic."""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
FILTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/StableLocationFilter.kt").read_text()
SERVICE = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/TripTrackingService.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def offset(lat, lon, bearing, meters):
    ang = meters / 6371000.0
    th = math.radians(bearing)
    la1, lo1 = math.radians(lat), math.radians(lon)
    la2 = math.asin(math.sin(la1) * math.cos(ang) +
                    math.cos(la1) * math.sin(ang) * math.cos(th))
    lo2 = lo1 + math.atan2(math.sin(th) * math.sin(ang) * math.cos(la1),
                           math.cos(ang) - math.sin(la1) * math.sin(la2))
    return math.degrees(la2), math.degrees(lo2)


def dist(a, b):
    la1, la2 = math.radians(a[0]), math.radians(b[0])
    dla = la2 - la1
    dlo = math.radians(b[1] - a[1])
    h = math.sin(dla / 2) ** 2 + math.cos(la1) * math.cos(la2) * math.sin(dlo / 2) ** 2
    return 2 * 6371000.0 * math.asin(math.sqrt(h))


class Gate:
    """Mirror of StableLocationFilter."""
    def __init__(self, max_acc=100.0, max_age=30_000):
        self.max_acc, self.max_age = max_acc, max_age
        self.accepted = None
        self.pending = None
        self.pending_count = 0

    def usable(self, fix, now):
        point, t, acc = fix
        return acc <= self.max_acc and t <= now + 5000 and now - t <= self.max_age

    def seed(self, fixes, now):
        usable = [f for f in fixes if self.usable(f, now)]
        if not usable:
            return None
        self.accepted = sorted(usable, key=lambda f: (-f[1], f[2]))[0]
        return self.accepted

    def accept(self, fix, now):
        if not self.usable(fix, now):
            return False
        if self.accepted is None:
            self.accepted = fix
            return True
        prev = self.accepted
        if fix[1] < prev[1]:
            return False
        d = dist(prev[0], fix[0])
        if fix[1] - prev[1] <= 2000 and fix[2] > prev[2] + 50 and d > prev[2] + 25:
            return False
        reachable = 75 + prev[2] + fix[2] + max(0, fix[1] - prev[1]) / 1000 * 55
        if d <= reachable:
            self.accepted = fix
            self.pending, self.pending_count = None, 0
            return True
        if (self.pending and fix[1] > self.pending[1] and
                dist(self.pending[0], fix[0]) <= 50 + self.pending[2] + fix[2]):
            self.pending, self.pending_count = fix, self.pending_count + 1
        else:
            self.pending, self.pending_count = fix, 1
        if self.pending_count >= 3:
            self.accepted = fix
            self.pending, self.pending_count = None, 0
            return True
        return False


class StableLocationTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.174.0"', GRADLE)
        self.assertIn("versionCode = 175", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.174.0", MAIN)

    def test_far_jump_rejected_dot_stays(self):
        now = 1_000_000
        home = (23.0, 57.0)
        far = offset(*home, 45.0, 853.0)  # Hilal's screenshot distance
        gate = Gate()
        self.assertTrue(gate.accept((home, now, 10.0), now))
        self.assertFalse(gate.accept((far, now + 1000, 10.0), now + 1000))
        self.assertEqual(gate.accepted[0], home)
        # A following true fix near home is accepted at once.
        near = offset(*home, 0.0, 5.0)
        self.assertTrue(gate.accept((near, now + 2000, 8.0), now + 2000))

    def test_stale_inaccurate_older_rejected(self):
        now = 1_000_000
        home = (23.0, 57.0)
        gate = Gate()
        self.assertTrue(gate.accept((home, now, 10.0), now))
        self.assertFalse(gate.accept((offset(*home, 0, 300), now - 60_000, 10.0), now))
        self.assertFalse(gate.accept((offset(*home, 0, 300), now + 1000, 500.0), now + 1000))
        self.assertFalse(gate.accept((offset(*home, 0, 20), now - 1000, 5.0), now))
        # Much less accurate at nearly same time cannot pull the dot.
        self.assertFalse(gate.accept((offset(*home, 90, 100), now + 500, 90.0), now + 500))

    def test_seed_one_recent_accurate_only(self):
        now = 1_000_000
        home = (23.0, 57.0)
        far = offset(*home, 45.0, 853.0)
        gate = Gate()
        seeded = gate.seed([
            (far, now - 600_000, 10.0),      # old far provider fix
            (far, now - 1000, 800.0),        # coarse far fix
            (home, now - 2000, 12.0),        # recent accurate fix
        ], now)
        self.assertEqual(seeded[0], home)
        self.assertIsNone(Gate().seed([(far, now - 600_000, 10.0)], now))

    def test_repeated_stable_new_place_recovers(self):
        now = 1_000_000
        home = (23.0, 57.0)
        far = offset(*home, 45.0, 853.0)
        gate = Gate()
        self.assertTrue(gate.accept((home, now, 10.0), now))
        self.assertFalse(gate.accept((far, now + 1000, 10.0), now + 1000))
        self.assertFalse(gate.accept((offset(*far, 0, 4), now + 2000, 10.0), now + 2000))
        self.assertTrue(gate.accept((offset(*far, 0, 8), now + 3000, 10.0), now + 3000))

    def test_wiring_all_surfaces(self):
        # Return + direction gated, seeded once, reset on dispose.
        self.assertIn("returnLocationFilter.accept(", MAIN)
        self.assertIn("goToLocationFilter.accept(", MAIN)
        self.assertIn("returnLocationFilter.seed(", MAIN)
        self.assertIn("goToLocationFilter.seed(", MAIN)
        self.assertIn("returnLocationFilter.reset()", MAIN)
        self.assertIn("goToLocationFilter.reset()", MAIN)
        self.assertNotIn("returnLocationPoint = LatLng(it.latitude", MAIN)
        self.assertNotIn("goToLocationPoint = LatLng(it.latitude", MAIN)
        # No stale start seed into travel history.
        self.assertIn("returnTravelPoints = emptyList(); returnLocationPoint = null", MAIN)
        # Recording service gated; dot published only after accept.
        self.assertIn("locationFilter.accept(fix", SERVICE)
        self.assertLess(SERVICE.index("locationFilter.accept(fix"),
                        SERVICE.index('.putFloat("current_lat"'))
        # Location button gated too.
        self.assertIn("searchFilter.seed(", MAIN)
        self.assertIn("searchFilter.accept(fix", MAIN)
        # Guidance bearing geographic, never from camera rotation.
        self.assertIn("True geographic bearing from the accepted point", MAIN)
        self.assertIn("arabicCardinalDirection(routeBearingDegrees(point, target))", MAIN)
        guidance = MAIN[MAIN.index("fun updateReturnGuidance"):MAIN.index("fun goToDistanceText")]
        self.assertNotIn("cameraPosition.bearing", guidance)
        # Heading-up/dot-above-panel preserved.
        self.assertIn("headingUpCameraTarget(point, bearing, aheadMeters)", MAIN)
        self.assertIn("returnHeadingBearing(", MAIN)
        for token in ("pendingJumpCount >= 3", "maxAgeMs: Long = 30_000L",
                      "elapsedSeconds * 55.0"):
            self.assertIn(token, FILTER)


if __name__ == "__main__":
    unittest.main()
