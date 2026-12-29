"""1.97.0: no local-function forward references in MainActivity."""
import pathlib, re, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
GRADLE=(ROOT/'app/build.gradle.kts').read_text()
class ForwardReferenceCompileRegression(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionCode = 131',GRADLE)
        self.assertIn('versionName = "1.130.0"',GRADLE)
        self.assertIn('Text("الإصدار 1.130.0")',MAIN)
    def test_pin_and_goto_declared_before_users(self):
        self.assertLess(MAIN.index('fun clearSearchPin()'),MAIN.index('fun startGoTo('))
        self.assertLess(MAIN.index('fun showSearchMarker('),MAIN.index('fun startGoTo('))
        self.assertLess(MAIN.index('fun updateGoTo('),MAIN.index('fun resumeGoTo()'))
        self.assertIn('var computeGoToRoute: (LatLng) -> Unit = {}',MAIN)
        self.assertIn('computeGoToRoute = compute@{ from ->',MAIN)
        self.assertNotIn('fun computeGoToRoute(',MAIN)
    def test_no_local_forward_reference_anywhere(self):
        lines=MAIN.splitlines(); decls={}
        for i,l in enumerate(lines):
            m=re.match(r'^    fun (\w+)\s*\(',l)
            if m: decls.setdefault(m.group(1),i)
        bad=[]
        for name,d in decls.items():
            for i,l in enumerate(lines[:d]):
                if re.search(r'(?<![\w.])'+name+r'\s*\(',l) and 'fun '+name not in l:
                    bad.append((i+1,name))
        self.assertEqual(bad,[])
if __name__=='__main__': unittest.main()
