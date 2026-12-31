import pathlib, re, unittest
ROOT = pathlib.Path(__file__).resolve().parents[1]
SRC = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/NameTransliteration.kt').read_text()
MANAGER = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
PLACES = (ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflinePlaceSearchDatabase.kt').read_text()
GRADLE = (ROOT/'app/build.gradle.kts').read_text()

def table(name):
    body = SRC.split(name,1)[1].split(')\n',1)[0]
    return re.findall(r'"([^"]+)" to "([^"]+)"', body)

WORDS = dict(table('TRANSLITERATION_WORDS'))
PAIRS = table('TRANSLITERATION_PAIRS')
LETTERS = dict(re.findall(r"'(.)' to \"([^\"]+)\"",
    SRC.split('TRANSLITERATION_LETTERS',1)[1].split(')\n',1)[0]))
GENERICS = {"school","mosque","hospital","fort","fortress","castle",
    "tower","market","bridge","airport","hotel","bank","park",
    "museum","library","university","college","clinic","pharmacy",
    "restaurant","palace","gate","cave","port","harbor","harbour",
    "station","centre","center","island","beach","road","street","dam"}

def word(w):
    lower = w.lower()
    if lower in WORDS: return WORDS[lower]
    body = lower[:-1] if len(lower) > 2 and lower.endswith('e') \
        and lower[-2] not in 'aeiou' else lower
    out, i = '', 0
    while i < len(body):
        ch = body[i]
        if not ch.isalpha():
            out += ch; i += 1; continue
        pair = next((p for p in PAIRS if body.startswith(p[0], i)), None)
        if pair:
            out += pair[1]; i += len(pair[0]); continue
        if i > 0 and ch == body[i-1] and ch not in 'aeiou':
            i += 1; continue
        nxt = body[i+1] if i+1 < len(body) else ''
        if ch == 'c': out += 'س' if nxt in 'eiy' else 'ك'
        elif ch == 'g': out += 'ج' if nxt in 'ei' else 'غ'
        elif ch == 'a': out += 'أ' if i == 0 else 'ا'
        elif ch in 'ei': out += 'إ' if i == 0 else 'ي'
        elif ch in 'ou': out += 'أو' if i == 0 else 'و'
        else: out += LETTERS.get(ch, ch)
        i += 1
    return out

def dub(name):
    if not re.search(r'[A-Za-z]', name): return name
    if re.search(r'[\u0600-\u06FF]', name): return name
    words = [w for w in re.split(r'[ -]', name) if w]
    if len(words) > 1 and words[-1].lower() in GENERICS:
        words = [words[-1]] + words[:-1]
    out = []
    for w in words:
        d = word(w.strip("'.,"))
        if out and out[-1] == 'ال' and d: out[-1] = 'ال' + d
        elif d: out.append(d)
    return ' '.join(out) or name

class EnglishNameTransliteration(unittest.TestCase):
    def test_examples(self):
        # Hilal 2026-12-31: pronounce the English, write it in
        # Arabic letters; no translation needed.
        self.assertEqual(dub('Learning'), 'ليرنينغ')
        self.assertEqual(dub('Al Noor School'), 'مدرسة النور')
        self.assertEqual(dub('Stone Bridge'), 'جسر ستون')
        self.assertEqual(dub('Wadi Shab'), 'وادي شاب')
        self.assertEqual(dub('Route 23'), 'روت 23')
        self.assertEqual(dub('عُمان'), 'عُمان')
    def test_documented_arabic_first(self):
        # OSM/GeoNames Arabic wins; dubbing only when none exists.
        self.assertIn('cursor.getString(1)?.takeIf { it.isNotBlank() }', PLACES)
        self.assertIn('?: arabicAlternate', PLACES)
        self.assertIn('transliterateEnglishNameToArabic(it)', PLACES)
        self.assertIn('transliterateLabelExpression', MANAGER)
        self.assertIn('name_ar', MANAGER)
    def test_written_names_untouched_and_version(self):
        self.assertIn('userNames.filter { it.name.isNotBlank() }', PLACES)
        self.assertIn('MAP_LABEL_RULES_VERSION = 211', MANAGER)
        self.assertIn('versionName = "1.185.0"', GRADLE)
        self.assertIn('versionCode = 186', GRADLE)

if __name__ == '__main__':
    unittest.main()
