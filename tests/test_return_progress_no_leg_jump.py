"""1.172.0: return route changed by itself (Hilal, 2026-12-30).

First screenshot correct: remaining 233 m east. Second: remaining
132 m south. routeProgressOnLine searched every segment and took
the globally nearest one, so where another leg of his own recorded
route passes close by, progress jumped to that leg and remaining /
direction changed without him turning. Progress is now continuous:
from the previous accepted arc position it moves only as far as he
travelled since the last fix (plus 50 m slack), forward on a correct
return and backward when opposing. Escape only when really far from
the tracked leg while another leg is much closer (true rejoin).

Also Hilal asked to shrink the blue circle: dot 6.5 -> 4.5, glow
12 -> 8.5, white ring 2.5 -> 2, on both style paths.
"""
import math
import pathlib
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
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
    dla = math.radians(b[0] - a[0]); dlo = math.radians(b[1] - a[1])
    h = (math.sin(dla / 2) ** 2 +
         math.cos(la1) * math.cos(la2) * math.sin(dlo / 2) ** 2)
    return 2 * 6371000.0 * math.asin(min(1.0, math.sqrt(h)))


def progress(route, point, hint=0, prev_arc=None, max_jump=float("inf")):
    """Replica of routeProgressOnLine in MainActivity.kt."""
    cum = [0.0]
    for i in range(1, len(route)):
        cum.append(cum[-1] + dist(route[i - 1], route[i]))
    earth = 6371000.0
    best = None
    best_window = None
    for i in range(len(route) - 1):
        a, b = route[i], route[i + 1]
        cos_lat = math.cos(math.radians(a[0]))
        bx = math.radians(b[1] - a[1]) * earth * cos_lat
        by = math.radians(b[0] - a[0]) * earth
        px = math.radians(point[1] - a[1]) * earth * cos_lat
        py = math.radians(point[0] - a[0]) * earth
        denom = bx * bx + by * by
        t = 0.0 if denom <= 0 else max(0.0, min(1.0, (px * bx + py * by) / denom))
        d = math.hypot(px - t * bx, py - t * by)
        arc = cum[i] + t * (cum[i + 1] - cum[i])
        cand = (d, i, max(0.0, d + (cum[-1] - arc)), arc)
        def nearer(cur):
            return (cur is None or d < cur[0] - 0.5 or
                    (d <= cur[0] + 0.5 and abs(i - hint) < abs(cur[1] - hint)))
        if nearer(best):
            best = cand
        if prev_arc is not None and abs(arc - prev_arc) <= max_jump and nearer(best_window):
            best_window = cand
    if (best_window is not None and best is not None
            and best_window[0] > 60.0 and best[0] < best_window[0] - 40.0):
        return best
    return best_window or best


class ReturnProgressNoLegJumpTest(unittest.TestCase):
    def setUp(self):
        # Return route with a close parallel leg: east 150 m, north
        # 10 m, west 150 m. Legs are 10 m apart, like an out-and-back
        # recorded walk. Total about 310 m.
        start = (23.0, 57.0)
        pts = [start]
        for m in range(25, 151, 25):
            pts.append(offset(*start, 90.0, float(m)))
        corner = pts[-1]
        pts.append(offset(*corner, 0.0, 10.0))
        top = pts[-1]
        for m in range(25, 151, 25):
            pts.append(offset(*top, 270.0, float(m)))
        self.route = pts
        self.start = start

    def test_version(self):
        self.assertIn('versionName = "1.172.0"', GRADLE)
        self.assertIn("versionCode = 173", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.172.0", MAIN)

    def test_global_nearest_jumps_but_continuous_does_not(self):
        # Walking the first leg at arc 100 m, GPS 6 m north of it:
        # nearer the second leg (4 m) than his own (6 m).
        on_leg = offset(*self.start, 90.0, 100.0)
        point = offset(*on_leg, 0.0, 6.0)
        jumped = progress(self.route, point)
        # Old behaviour: progress on the far leg (arc ~210 m),
        # remaining ~104 m instead of the true ~216 m.
        self.assertLess(jumped[2], 130.0)
        self.assertGreater(jumped[3], 200.0)
        # Continuous from arc 95 m, travelled 5 m + 50 m slack.
        tracked = progress(self.route, point, prev_arc=95.0, max_jump=55.0)
        self.assertAlmostEqual(tracked[3], 100.0, delta=2.0)
        self.assertGreater(tracked[2], 200.0)

    def test_correct_return_and_opposing_stay_continuous(self):
        # Walk the first leg east in 10 m fixes, then oppose west.
        arc = 0.0
        prev_point = self.start
        for m in range(0, 141, 10):
            point = offset(*self.start, 90.0, float(m))
            travelled = dist(prev_point, point)
            got = progress(self.route, point, prev_arc=arc,
                           max_jump=travelled + 50.0)
            self.assertAlmostEqual(got[3], float(m), delta=2.0)
            arc, prev_point = got[3], point
        for m in range(130, 49, -10):
            point = offset(*self.start, 90.0, float(m))
            travelled = dist(prev_point, point)
            got = progress(self.route, point, prev_arc=arc,
                           max_jump=travelled + 50.0)
            self.assertAlmostEqual(got[3], float(m), delta=2.0)
            arc, prev_point = got[3], point

    def test_true_rejoin_far_from_tracked_leg_escapes(self):
        # Really standing on the second leg near its end while the
        # tracked arc is at the far east corner: every segment in
        # the window is >60 m away, the other leg is on him.
        top = offset(*offset(*self.start, 90.0, 150.0), 0.0, 10.0)
        point = offset(*top, 270.0, 140.0)
        got = progress(self.route, point, prev_arc=150.0, max_jump=55.0)
        self.assertGreater(got[3], 250.0)
        self.assertLess(got[0], 2.0)

    def test_wiring_both_guidances_and_waypoint_from_arc(self):
        self.assertIn("previousArcMeters: Double? = null", MAIN)
        self.assertIn("returnProgressArcMeters, travelledSinceFix + 50.0", MAIN)
        self.assertIn("goToProgressArcMeters, travelledSinceFix + 50.0", MAIN)
        self.assertIn("returnProgressArcMeters = progress.arcMeters", MAIN)
        self.assertIn("goToProgressArcMeters = progress.arcMeters", MAIN)
        # Waypoint target follows the continuous arc, not distance
        # to waypoints, so direction cannot jump legs either.
        self.assertIn("waypointCumulative[index] > progress.arcMeters + 3.0", MAIN)
        # Resets on start/stop/recompute.
        self.assertGreaterEqual(MAIN.count("returnProgressArcMeters = null"), 2)
        self.assertGreaterEqual(MAIN.count("goToProgressArcMeters = null"), 4)

    def test_smaller_blue_circle_both_paths(self):
        self.assertIn("circleRadius(4.5f)", MAIN)
        self.assertIn("circleRadius(8.5f)", MAIN)
        self.assertIn("circleStrokeWidth(2f)", MAIN)
        self.assertIn('.put("circle-radius", 4.5)', MAIN)
        self.assertIn('.put("circle-radius", 8.5)', MAIN)
        self.assertIn('.put("circle-stroke-width", 2)', MAIN)
        self.assertNotIn("circleRadius(6.5f)", MAIN)
        self.assertNotIn('.put("circle-radius", 6.5)', MAIN)
        # Still luminous blue with white ring, above all layers.
        self.assertIn('circleColor("#00A6FF")', MAIN)
        self.assertIn('circleStrokeColor("#FFFFFF")', MAIN)


if __name__ == "__main__":
    unittest.main()
