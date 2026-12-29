import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
ROUTER=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/OfflineRoadRouter.kt").read_text()
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class HonestRouteTypeTest(unittest.TestCase):
 def test_version(self):
  self.assertIn('versionCode = 139',GRADLE);self.assertIn('versionName = "1.138.0"',GRADLE)
  self.assertIn('Text("الإصدار 1.138.0")',MAIN)
 def test_connector_is_dirt_not_street(self):
  self.assertIn('connectorDirt',ROUTER)
  self.assertIn('startConnectorMeters - 30.0',ROUTER)
  self.assertIn('goalConnectorMeters - 30.0',ROUTER)
  self.assertIn('dirtShortcut = honestDirt > 30.0',ROUTER)
 def test_nearest_dirt_chosen_off_street(self):
  self.assertIn('chooseHonestRoute(preferred, withDirt)',ROUTER)
  self.assertIn('streetConnector > 150.0',ROUTER)
  self.assertIn('dirtConnector + 75.0 < streetConnector',ROUTER)
  self.assertIn('withDirt.goalConnectorMeters + 75.0',ROUTER)
 def test_actual_classification_and_mixed_label(self):
  for x in ['"track"','"unpaved"','"sand"','tracktype','smoothness']:
   self.assertIn(x,ROUTER)
  self.assertIn('نوع الطريق: شارع وترابي/مختصر',MAIN)
  self.assertIn('نوع الطريق: ترابي/مختصر',MAIN)
 def test_voice_preserved(self):
  self.assertIn('دون صوت عند بدء رسم الطريق',MAIN)
  self.assertIn('الإرشاد الصوتي أثناء السير',MAIN)
if __name__=='__main__':unittest.main()
