package com.samshua.offlineroadtracker

// Hilal's order (2026-12-31): English map names with no Arabic
// name are dubbed into Arabic letters by pronunciation, offline,
// with no translation needed: the English is pronounced and
// written the same in Arabic. Arabic names always win before
// this runs, known landmark terms keep their real translation,
// and Hilal's own written names never pass through here.
// Numbers and Arabic text pass through untouched.

// Whole words whose real Arabic form is known, generic terms
// included, so "Al Noor School" reads النور مدرسة, not a
// letter-by-letter dubbing of "school".
internal val TRANSLITERATION_WORDS: Map<String, String> = linkedMapOf(
    "al" to "ال", "bin" to "بن", "ibn" to "ابن", "abu" to "أبو",
    "umm" to "أم", "wadi" to "وادي", "wady" to "وادي",
    "jabal" to "جبل", "jebel" to "جبل", "mount" to "جبل",
    "ain" to "عين", "falaj" to "فلج", "khawr" to "خور",
    "bandar" to "بندر", "ras" to "رأس", "sayh" to "سيح",
    "tawi" to "طوي", "sadd" to "سد", "dam" to "سد",
    "school" to "مدرسة", "mosque" to "مسجد",
    "hospital" to "مستشفى", "fort" to "قلعة",
    "fortress" to "حصن", "castle" to "قلعة", "tower" to "برج",
    "market" to "سوق", "bridge" to "جسر", "airport" to "مطار",
    "hotel" to "فندق", "bank" to "بنك", "park" to "حديقة",
    "museum" to "متحف", "library" to "مكتبة",
    "university" to "جامعة", "college" to "كلية",
    "clinic" to "عيادة", "pharmacy" to "صيدلية",
    "restaurant" to "مطعم", "palace" to "قصر", "gate" to "بوابة",
    "cave" to "كهف", "port" to "ميناء", "harbor" to "ميناء",
    "harbour" to "ميناء", "station" to "محطة",
    "centre" to "مركز", "center" to "مركز", "island" to "جزيرة",
    "beach" to "شاطئ", "road" to "طريق", "street" to "شارع",
    "village" to "قرية", "town" to "بلدة", "city" to "مدينة",
    "old" to "قديم", "new" to "جديد", "north" to "شمال",
    "south" to "جنوب", "east" to "شرق", "west" to "غرب",
    "oman" to "عُمان", "learning" to "ليرنينغ"
)

// Pronunciation pairs, longest first: sh/ch/th/ph and the
// vowel teams are dubbed as one sound.
internal val TRANSLITERATION_PAIRS: List<Pair<String, String>> = listOf(
    "sch" to "ش", "tch" to "تش", "sh" to "ش", "ch" to "تش",
    "th" to "ث", "ph" to "ف", "kh" to "خ", "gh" to "غ",
    "dh" to "ذ", "zh" to "ج", "ck" to "ك", "qu" to "كو",
    "oo" to "و", "ee" to "ي", "ea" to "ي", "ou" to "و",
    "ow" to "و", "ai" to "اي", "ay" to "اي", "ei" to "اي",
    "ey" to "ي", "ie" to "ي", "oa" to "و", "au" to "و",
    "aw" to "و", "eu" to "يو", "ue" to "و", "ia" to "يا",
    "io" to "يو"
)

internal val TRANSLITERATION_LETTERS: Map<Char, String> = linkedMapOf(
    'a' to "ا", 'b' to "ب", 'd' to "د", 'e' to "ي", 'f' to "ف",
    'h' to "ه", 'i' to "ي", 'j' to "ج", 'k' to "ك", 'l' to "ل",
    'm' to "م", 'n' to "ن", 'o' to "و", 'p' to "ب", 'q' to "ق",
    'r' to "ر", 's' to "س", 't' to "ت", 'u' to "و", 'v' to "ف",
    'w' to "و", 'x' to "كس", 'y' to "ي", 'z' to "ز"
)

private fun transliterateWord(word: String): String {
    val lower = word.lowercase(java.util.Locale.ROOT)
    TRANSLITERATION_WORDS[lower]?.let { return it }
    // A silent final e is not pronounced: "stone" is ستون.
    val body = if (lower.length > 2 && lower.endsWith("e") &&
        lower[lower.length - 2] !in "aeiou") lower.dropLast(1) else lower
    val out = StringBuilder()
    var i = 0
    while (i < body.length) {
        val ch = body[i]
        if (!ch.isLetter()) {
            // Numbers and punctuation stay exactly as written.
            out.append(ch); i++; continue
        }
        val pair = TRANSLITERATION_PAIRS.firstOrNull {
            body.startsWith(it.first, i)
        }
        if (pair != null) {
            out.append(pair.second); i += pair.first.length; continue
        }
        // A doubled consonant is one sound: "ll" is ل.
        if (i > 0 && ch == body[i - 1] && ch !in "aeiou") { i++; continue }
        when (ch) {
            'c' -> out.append(
                if (body.getOrNull(i + 1) in listOf('e', 'i', 'y')) "س" else "ك")
            'g' -> out.append(
                if (body.getOrNull(i + 1) in listOf('e', 'i')) "ج" else "غ")
            'a' -> out.append(if (i == 0) "أ" else "ا")
            'e' -> out.append(if (i == 0) "إ" else "ي")
            'i' -> out.append(if (i == 0) "إ" else "ي")
            'o' -> out.append(if (i == 0) "أو" else "و")
            'u' -> out.append(if (i == 0) "أو" else "و")
            else -> out.append(TRANSLITERATION_LETTERS[ch] ?: ch.toString())
        }
        i++
    }
    return out.toString()
}

internal fun transliterateEnglishNameToArabic(name: String): String {
    if (name.none { it in 'A'..'Z' || it in 'a'..'z' }) return name
    if (name.any { it in '\u0600'..'\u06FF' }) return name
    var words = name.split(' ', '-').filter { it.isNotBlank() }
    // A generic term last in English comes first in Arabic:
    // "Al Noor School" is مدرسة النور.
    val generics = setOf(
        "school", "mosque", "hospital", "fort", "fortress",
        "castle", "tower", "market", "bridge", "airport",
        "hotel", "bank", "park", "museum", "library",
        "university", "college", "clinic", "pharmacy",
        "restaurant", "palace", "gate", "cave", "port",
        "harbor", "harbour", "station", "centre", "center",
        "island", "beach", "road", "street", "dam")
    if (words.size > 1 &&
        words.last().lowercase(java.util.Locale.ROOT) in generics) {
        words = listOf(words.last()) + words.dropLast(1)
    }
    val out = mutableListOf<String>()
    for (word in words) {
        val dubbed = transliterateWord(word.trim('\'', '.', ','))
        // "Al Noor" joins as النور, the way it is written.
        if (out.lastOrNull() == "ال" && dubbed.isNotBlank()) {
            out[out.lastIndex] = "ال" + dubbed
        } else if (dubbed.isNotBlank()) {
            out.add(dubbed)
        }
    }
    return out.joinToString(" ").ifBlank { name }
}
