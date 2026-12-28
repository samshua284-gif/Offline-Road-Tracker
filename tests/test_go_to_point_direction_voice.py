import pathlib, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
MAIN = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
ROUTER = (ROOT / "app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()

class GoToRoadRouteVoiceTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.109.0"', GRADLE)
        self.assertIn("versionCode = 110", GRADLE)
        self.assertIn('Text("الإصدار 1.109.0")', MAIN)
    def test_entry_points(self):
        self.assertGreaterEqual(MAIN.count("الاتجاه إلى هنا"), 4)
        self.assertIn("startGoTo(place.displayName", MAIN)
        self.assertIn("startGoTo(targetName, coordinate)", MAIN)
        self.assertIn("startGoTo(place.name", MAIN)
    def test_street_route_not_straight_line(self):
        # Hilal's correction: straight line alone is not useful.
        self.assertNotIn("الخط المستقيم", MAIN)
        self.assertIn("goToRoutePoints.size >= 2", MAIN)
        self.assertIn("OfflineRoadRouter.route(", MAIN)
        self.assertIn('GeoJsonSource("go-to-direction"', MAIN)
        self.assertIn('CircleLayer("go-to-target-ring", "go-to-target")', MAIN)
    def test_router_reads_downloaded_road_pack(self):
        self.assertIn('asset.optString("sourceLayer") != "roads"', ROUTER)
        self.assertIn('name != "roads"', ROUTER)
        self.assertIn("class PmtilesReader", ROUTER)
        self.assertIn("shortestPath", ROUTER)
        self.assertIn("PriorityQueue", ROUTER)
    def test_street_first_then_labelled_dirt(self):
        self.assertIn("allowDirt = false", ROUTER)
        self.assertIn("allowDirt = true", ROUTER)
        self.assertIn('"track", "path", "footway"', ROUTER)
        self.assertIn("نوع الطريق: ترابي/مختصر", MAIN)
        self.assertIn("نوع الطريق: شارع", MAIN)
    def test_honest_no_route(self):
        self.assertIn("لا يوجد طريق شارع ولا طريق ترابي/مختصر مرسوم إلى ", MAIN)
        self.assertIn("لن أرسم خطًا مخترعًا عبر الصحراء", MAIN)
    def test_voice_stopped_only_at_drawing_start(self):
        # Hilal clarification: no voice at beginning of route
        # drawing only; travel guidance speaks and stays written.
        self.assertIn("fun speakGoTo(", MAIN)
        self.assertIn("دون صوت عند بدء رسم الطريق", MAIN)
        self.assertIn("initialDraw: Boolean = false", MAIN)
        self.assertIn('speakGoTo("turn-"', MAIN)
        self.assertIn('speakGoTo("off-route"', MAIN)
        self.assertIn("جارٍ حساب الطريق إلى ", MAIN)
        self.assertIn("انعطف ", MAIN)
        self.assertIn("أنت بعيد عن الطريق", MAIN)
        self.assertIn("وصلت إلى ", MAIN)
        self.assertIn("إيقاف الاتجاه", MAIN)
        self.assertIn("fun pauseGoTo()", MAIN)
        self.assertIn("fun resumeGoTo()", MAIN)
        self.assertIn("إرشاد الطريق موقوف مؤقتًا إلى ", MAIN)
        self.assertIn("if (goToPaused) return", MAIN)
    def test_saved_directions_section(self):
        self.assertIn("اتجاهات محفوظة (", MAIN)
        self.assertIn("حفظ هذا الاتجاه", MAIN)
        self.assertIn("بدء الاتجاه", MAIN)
        self.assertIn("إعادة تسمية الاتجاه", MAIN)
        self.assertIn("حذف الاتجاه المحفوظ؟", MAIN)
        self.assertIn('"saved_directions"', MAIN)
        self.assertIn("val savedDirectionsSummary", MAIN)
        self.assertIn("Text(savedDirectionsSummary", MAIN)
    def test_no_forward_mapview_reference(self):
        # mapView is declared later in the composable; startGoTo
        # must use the already-created mapInstance or Kotlin
        # fails with an unresolved reference (build 1.91.0).
        start = MAIN.index("fun startGoTo(")
        end = MAIN.index("fun pauseGoTo()", start)
        self.assertNotIn("mapView.", MAIN[start:end])
        self.assertIn("mapInstance?.let { map ->", MAIN[start:end])
    def test_preserves_return_and_recording(self):
        self.assertIn("الرجوع بالمسار مع الإرشاد الصوتي", MAIN)
        self.assertNotIn("أوقف التسجيل أولًا لبدء الاتجاه", MAIN)
        self.assertIn("إرشاد الطريق مستقل عن تسجيل الرحلة", MAIN)
        self.assertIn("starting\n                                            // it does not stop route guidance", MAIN)
if __name__ == "__main__":
    unittest.main()
