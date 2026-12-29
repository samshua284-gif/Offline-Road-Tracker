import pathlib, re, unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SRC = ROOT / "app/src/main/java/com/samshua/offlineroadtracker"
MAIN = (SRC / "MainActivity.kt").read_text()
GRADLE = (ROOT / "app/build.gradle.kts").read_text()


def kotlin_regex_literals():
    """Every Regex("...") / Regex(\"\"\"...\"\"\") literal, decoded
    the way Kotlin decodes it, so an escaped closing bracket in a
    character class is seen exactly as Android ICU sees it."""
    out = []
    for path in sorted(SRC.glob("*.kt")):
        text = path.read_text()
        i = 0
        while True:
            j = text.find("Regex(", i)
            if j < 0:
                break
            k = j + len("Regex(")
            while k < len(text) and text[k] in " \t\n":
                k += 1
            if text.startswith('"""', k):
                end = text.find('"""', k + 3)
                assert end > 0, f"{path.name}: unterminated raw regex"
                out.append((path.name, text[k + 3:end]))
                i = end + 3
            elif k < len(text) and text[k] == '"':
                buf, k = [], k + 1
                while k < len(text) and text[k] != '"':
                    if text[k] == "\\" and k + 1 < len(text):
                        esc = text[k + 1]
                        if esc == "u":
                            buf.append(chr(int(text[k + 2:k + 6], 16)))
                            k += 6
                            continue
                        buf.append({"n": "\n", "t": "\t", "r": "\r"}.get(esc, esc))
                        k += 2
                    else:
                        buf.append(text[k])
                        k += 1
                out.append((path.name, "".join(buf)))
                i = k + 1
            else:
                i = k + 1
    return out


class RegexPatternsCompile(unittest.TestCase):
    def test_version(self):
        self.assertIn("versionCode = 146", GRADLE)
        self.assertIn('versionName = "1.145.0"', GRADLE)
        self.assertIn('Text("الإصدار 1.145.0")', MAIN)

    def test_every_regex_literal_compiles(self):
        literals = kotlin_regex_literals()
        self.assertGreater(len(literals), 50)
        for name, pattern in literals:
            # Character classes must close: a backslash escaping
            # the closing bracket is the field crash
            # (PatternSyntaxException: missing closing bracket).
            i = 0
            while i < len(pattern):
                if pattern[i] == "\\":
                    i += 2
                    continue
                if pattern[i] == "[":
                    j = i + 1
                    if j < len(pattern) and pattern[j] == "^":
                        j += 1
                    if j < len(pattern) and pattern[j] == "]":
                        j += 1
                    closed = False
                    while j < len(pattern):
                        if pattern[j] == "\\":
                            j += 2
                            continue
                        if pattern[j] == "]":
                            closed = True
                            break
                        j += 1
                    self.assertTrue(
                        closed,
                        f"{name}: unclosed character class in {pattern!r}")
                    i = j
                i += 1
            # Python re stands in for Android ICU here; Unicode
            # property classes are the one syntax it lacks.
            python_pattern = re.sub(r"\\[pP]\{[^}]+\}", ".", pattern)
            try:
                re.compile(python_pattern)
            except re.error as error:
                self.fail(f"{name}: {pattern!r} does not compile: {error}")

    def test_style_file_reference_pattern(self):
        self.assertIn('Regex("""file://([^"\\s]+)""")', MAIN)
        self.assertNotIn('file://([^', MAIN.replace(
            'file://([^"\\s]+)', ""))
        pattern = re.compile(r'file://([^"\s]+)')
        style = ('{"glyphs":"file:///data/pack/glyphs/{fontstack}/{range}.pbf",'
                 '"data":"file:///data/files/place-labels-a.geojson"}')
        self.assertEqual(
            pattern.findall(style),
            ["/data/pack/glyphs/{fontstack}/{range}.pbf",
             "/data/files/place-labels-a.geojson"])

    def test_style_check_and_build_degrade_not_exit(self):
        self.assertIn("fun styleFileReferencesExist", MAIN)
        self.assertIn("}.getOrDefault(false)", MAIN)
        self.assertIn("catch (failure: Throwable)", MAIN)
        self.assertIn("lastLiveNamesSignature = null", MAIN)
        self.assertIn("deferred.complete(null)", MAIN)
        self.assertIn("catch (cancelled: CancellationException)", MAIN)


if __name__ == "__main__":
    unittest.main()
