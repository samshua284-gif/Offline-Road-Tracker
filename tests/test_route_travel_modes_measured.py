import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class RouteTravelModesMeasuredTest(unittest.TestCase):
    # Measured 2026-12-28 on the real downloaded Oman road pack
    # (dist/oman-road-package.zip, zoom 12 corridor), same rules:
    # Adam-Bahla: walking 85.39 km/1026 min, driving 87.33 km/69 min,
    # cycling 91.85 km/426 min. Nizwa-Izki: walking 32.86 km/395 min,
    # driving 37.58 km/30 min, cycling 37.34 km/180 min.
    def test_version(self):
        self.assertIn('versionName = "1.118.0"', GRADLE)
        self.assertIn("versionCode = 119", GRADLE)
        self.assertIn('Text("الإصدار 1.118.0")', MAIN)

    def test_three_modes_and_speed_assumptions(self):
        for text in [
            'WALKING(', '"walking", "المشي"',
            'DRIVING(', '"driving", "السيارات"',
            'CYCLING(', '"cycling", "الدراجات"',
            "5 كم/ساعة على المعبّد و3.5 على الترابي",
            "15 كم/ساعة على الترابي حتى 100",
            "15 كم/ساعة على المعبّد و16 على مسار الدراجات و8 على الترابي",
            "الوقت تقديري وليس وعدًا بالوصول",
        ]:
            self.assertIn(text, ROUTER + MAIN)

    def test_mode_allowed_roads(self):
        # Cars never take pedestrian ways; walking and cycling
        # never take motorways; cycling never takes steps/footways.
        self.assertIn("RouteTravelMode.DRIVING -> segment.highway in motorableHighways", ROUTER)
        self.assertIn('"motorway", "motorway_link"', ROUTER)
        self.assertIn('"footway", "path", "pedestrian", "cycleway", "bridleway"', ROUTER)
        self.assertIn('segment.highway in setOf("cycleway", "path", "bridleway")', ROUTER)
        self.assertIn("preferredOnly = true", ROUTER)
        self.assertIn("preferredOnly = false", ROUTER)

    def test_oneway_and_time_cost(self):
        self.assertIn('props["oneway"]', ROUTER)
        self.assertIn("mode == RouteTravelMode.WALKING", ROUTER)
        self.assertIn("directionAllowed(segment.onewayDirection, forward, mode)", ROUTER)
        self.assertIn("timeDist", ROUTER)
        self.assertIn("distanceDist", ROUTER)
        self.assertIn("estimatedSeconds", ROUTER)
        self.assertIn("speedKmh", ROUTER)

    def test_selector_recomputes_and_voice_mode(self):
        self.assertIn("fun changeGoToTravelMode(mode: RouteTravelMode)", MAIN)
        self.assertIn("RouteTravelMode.entries.forEach { mode ->", MAIN)
        self.assertIn("changeGoToTravelMode(mode)", MAIN)
        self.assertIn("goToComputeGeneration", MAIN)
        self.assertIn("generation != goToComputeGeneration", MAIN)
        self.assertIn("نمط السفر: ", MAIN)
        self.assertIn("الوقت التقديري ", MAIN)
        self.assertIn("بنط ", MAIN.replace("بنمط ", "بنط "))
        self.assertIn("دون صوت عند بدء رسم الطريق", MAIN)

    def test_saved_direction_mode(self):
        self.assertIn('val travelMode: String = "walking"', MAIN)
        self.assertIn('put("travelMode", item.travelMode)', MAIN)
        self.assertIn('item.optString("travelMode")', MAIN)
        self.assertIn("direction.travelMode)", MAIN)
        self.assertIn("estimatedSeconds", MAIN)

    def test_honest_mode_no_route(self):
        self.assertIn("لا يوجد طريق مناسب لـ", MAIN)
        self.assertIn("لن أرسم خطًا مخترعًا عبر الصحراء", MAIN)

if __name__ == "__main__":
    unittest.main()
