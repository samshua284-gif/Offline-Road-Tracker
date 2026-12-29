import pathlib, re, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/"app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt").read_text()
GRADLE=(ROOT/"app/build.gradle.kts").read_text()
class LayerStyleForwardRefTest(unittest.TestCase):
    def test_version(self):
        self.assertIn('versionName = "1.146.0"',GRADLE)
        self.assertIn("versionCode = 147",GRADLE)
        self.assertIn("الإصدار 1.146.0",MAIN)
    def test_build_once_defined_before_caller(self):
        self.assertLess(MAIN.index("suspend fun buildLayerStyleOnce("),
                        MAIN.index("suspend fun buildLayerStyle("))
        caller=MAIN[MAIN.index("suspend fun buildLayerStyle("):]
        self.assertIn("buildLayerStyleOnce(selectedPackageId, areasSignature)",caller)
    def test_no_local_function_called_before_definition(self):
        # Whole-file scan: local functions (4-space indent inside the
        # composable) must be defined before any bare call to them,
        # because Kotlin does not hoist local declarations. This is
        # the exact 1.117.0 compile failure (unresolved
        # buildLayerStyleOnce at its call site).
        defs={}
        for m in re.finditer(r'(?m)^    (?:suspend )?fun (\w+)\(',MAIN):
            defs.setdefault(m.group(1),m.start())
        offenders=[]
        for name,pos in defs.items():
            for call in re.finditer(r'(?<![\w.])'+re.escape(name)+r'\(',MAIN):
                if call.start()<pos:
                    # ignore the definition line itself / comments above
                    line_start=MAIN.rfind('\n',0,call.start())+1
                    if MAIN[line_start:call.start()].strip().startswith('//'):
                        continue
                    offenders.append((name,MAIN.count('\n',0,call.start())+1))
                    break
        self.assertEqual(offenders,[])
if __name__=="__main__": unittest.main()
