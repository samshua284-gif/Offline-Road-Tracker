"""1.172.0: on return to a saved route, remaining metres/km must
decrease while returning correctly and increase while opposing
the route (Hilal). The old nearest-recorded-point measure rose in
the first half of every segment and fell in the second, so the
number did not follow his walking. Remaining is now measured by
projecting his position onto the route line itself."""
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


def remaining_on_line(route, point, hint=0):
    """Replica of routeProgressOnLine in MainActivity.kt."""
    cum = [0.0]
    for i in range(1, len(route)):
        cum.append(cum[-1] + dist(route[i - 1], route[i]))
    earth = 6371000.0
    best = None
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
        remaining = d + (cum[-1] - (cum[i] + t * (cum[i + 1] - cum[i])))
        if (best is None or d < best[0] - 0.5 or
                (d <= best[0] + 0.5 and abs(i - hint) < abs(best[1] - hint))):
            best = (d, i, max(0.0, remaining))
    return best[2]


class ReturnRemainingOpposingTest(unittest.TestCase):
    def setUp(self):
        # Return route: 1200 m north in 100 m recorded segments.
        start = (23.0, 57.0)
        self.route = [offset(*start, 0.0, 100.0 * i) for i in range(13)]
        self.start = start

    def test_version(self):
        self.assertIn('versionName = "1.173.0"', GRADLE)
        self.assertIn("versionCode = 174", GRADLE)
        self.assertIn("minSdk = 23", GRADLE)
        self.assertIn("الإصدار 1.173.0", MAIN)

    def test_correct_return_decreases_metre_by_metre(self):
        values = [remaining_on_line(self.route, offset(*self.start, 0.0, m))
                  for m in range(0, 1201, 25)]
        for before, after in zip(values, values[1:]):
            self.assertAlmostEqual(before - after, 25.0, delta=0.5)
        # Crossing one kilometre reads in kilometres, below in metres.
        self.assertGreater(values[0], 1000.0)
        self.assertLess(values[-1], 1.0)

    def test_opposing_return_increases_metre_by_metre(self):
        # Walking back against the return from 600 m along it.
        values = [remaining_on_line(self.route, offset(*self.start, 0.0, m))
                  for m in range(600, -201, -25)]
        for before, after in zip(values, values[1:]):
            self.assertAlmostEqual(after - before, 25.0, delta=0.5)

    def test_walking_away_from_line_increases(self):
        on_line = offset(*self.start, 0.0, 600.0)
        away = [remaining_on_line(self.route, offset(*on_line, 90.0, m))
                for m in (0.0, 30.0, 60.0, 120.0)]
        for before, after in zip(away, away[1:]):
            self.assertGreater(after, before)

    def test_wiring_and_display(self):
        self.assertIn("fun routeProgressOnLine(", MAIN)
        self.assertEqual(MAIN.count("routeProgressOnLine("), 3)  # def + return + direction
        self.assertNotIn("remainingRouteMeters", MAIN)
        # Written and spoken remaining share the same text: metres
        # below a kilometre, kilometres with two decimals above.
        self.assertIn('"بقي %.2f كيلومتر"', MAIN)
        self.assertIn('"بقي %.0f متر"', MAIN)
        self.assertIn("تابع على المسار $direction. $remainingText", MAIN)
        self.assertIn('speakReturnGuidance("remaining-', MAIN)
        # Return panel/voice/heading features preserved.
        self.assertIn("إيقاف الرجوع", MAIN)
        self.assertIn("fun returnHeadingBearing(", MAIN)


if __name__ == "__main__":
    unittest.main()
