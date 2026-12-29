import pathlib, unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
MAIN=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/MainActivity.kt').read_text()
MGR=(ROOT/'app/src/main/java/com/samshua/offlineroadtracker/OfflineMapPackageManager.kt').read_text()
import base64,io,zipfile
_zip=zipfile.ZipFile(io.BytesIO(base64.b64decode((ROOT/'app/src/main/assets/glyphs.b64').read_text())))
GLYPH_DATA={n:_zip.read(n) for n in _zip.namelist()}
def varint(d,i):
 r=0;s=0
 while True:
  b=d[i];i+=1;r|=(b&127)<<s
  if not b&128:return r,i
  s+=7
def fields(d):
 i=0
 while i<len(d):
  tag,i=varint(d,i); f,w=tag>>3,tag&7
  if w==0:v,i=varint(d,i);yield f,v
  elif w==2:n,i=varint(d,i);yield f,d[i:i+n];i+=n
  elif w==5:yield f,d[i:i+4];i+=4
  elif w==1:yield f,d[i:i+8];i+=8
  else:raise ValueError(w)
def glyph_ids(name):
 d=GLYPH_DATA[name]; ids=set()
 for f,stack in fields(d):
  if f==1:
   for sf,g in fields(stack):
    if sf==3:
     for gf,v in fields(g):
      if gf==1:ids.add(v)
 return ids
class T(unittest.TestCase):
 def test_glyph_assets_real_arabic_latin(self):
  for r in ['0-255','256-511','1536-1791','1792-2047','2048-2303','64256-64511','64512-64767','64768-65023','65024-65279']:
   self.assertGreater(len(GLYPH_DATA[f'{r}.pbf']),10000)
  arabic=glyph_ids('1536-1791.pbf')
  for ch in 'أدمبهلاءواديجبل': self.assertIn(ord(ch),arabic)
  self.assertIn(ord('A'),glyph_ids('0-255.pbf'))
 def test_bundled_glyphs_first(self):
  self.assertIn('fun bundledGlyphsDirectory()',MGR)
  self.assertIn('bundledGlyphsDirectory()?.let { return it }',MGR)
  self.assertIn('val bundledGlyphs = bundledGlyphsDirectory()',MGR)
 def test_only_referenced_overlay_sources(self):
  self.assertNotIn('while (roadSourceKeys.hasNext())',MGR)
  self.assertIn('if (!sources.has("overlay-$sourceKey")',MGR)
 def test_invalid_style_never_cached(self):
  self.assertIn('NEVER cached',MAIN)
  self.assertIn('?.takeIf { styleHasAllLabels(it) }',MAIN)
  self.assertNotIn('rememberLayerStyle(buildKey, built)',MAIN)
 def test_seed_no_delay(self):
  self.assertNotIn('delay(3000L)\n        val assetNames',MAIN)
if __name__=='__main__':unittest.main()
