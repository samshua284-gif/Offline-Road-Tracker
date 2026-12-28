package com.samshua.offlineroadtracker

import kotlin.math.abs

/**
 * Offline coordinate-query parser for the map search box.
 *
 * Field fault: a coordinate typed with Arabic-Indic digits and the
 * Arabic decimal separator was treated as a place name, so search
 * reported no local result and never moved. This parser is the one
 * truth for coordinate search: Arabic-Indic and Eastern Arabic
 * digits, Western digits, Arabic/Latin separators, either axis
 * order, explicit latitude/longitude labels, hemisphere letters or
 * Arabic hemisphere words, decimal degrees, degrees + decimal
 * minutes, and degrees/minutes/seconds.
 */
internal sealed class CoordinateSearchResult {
    data class Parsed(val latitude: Double, val longitude: Double) :
        CoordinateSearchResult()

    /** Looks like coordinates, but cannot be used as written. */
    data class Invalid(val incomplete: Boolean = false) :
        CoordinateSearchResult()

    object NotCoordinate : CoordinateSearchResult()
}

internal object CoordinateSearch {
    private enum class Axis { LATITUDE, LONGITUDE }

    private data class Component(
        val value: Double,
        val axis: Axis?
    )

    private val numberRegex = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)""")

    private fun normalizeDigits(raw: String): String {
        val out = StringBuilder(raw.length)
        for (ch in raw) {
            out.append(
                when (ch) {
                    in '٠'..'٩' -> ('0' + (ch - '٠'))
                    in '۰'..'۹' -> ('0' + (ch - '۰'))
                    in '０'..'９' -> ('0' + (ch - '０'))
                    '٫' -> '.'          // Arabic decimal separator
                    '٬' -> '\u0000'     // Arabic thousands separator: dropped below
                    '،' -> ','          // Arabic comma
                    '؛' -> ';'
                    '−', '–', '—' -> '-'
                    '′', '´', '`' -> '\''
                    '″', '“', '”' -> '"'
                    'º' -> '°'
                    else -> ch
                }
            )
        }
        return out.toString().replace("\u0000", "")
    }

    /**
     * Replace labels/hemisphere words with compact markers. Arabic
     * hemisphere words are only replaced in a query that already
     * contains digits, so an ordinary place name is never hijacked.
     */
    private fun markLabels(raw: String): String {
        var text = " " + raw.trim() + " "
        val replacements = listOf(
            Regex("""(?i)\b(latitude|lat)\b\s*[:=]?""") to " LAT ",
            Regex("""(?i)\b(longitude|long|lng|lon)\b\s*[:=]?""") to " LON ",
            Regex("""خط\s*العرض\s*[:=]?""") to " LAT ",
            Regex("""خط\s*الطول\s*[:=]?""") to " LON ",
            Regex("""(?i)(?<![A-Za-z])(north|n)(?![A-Za-z])""") to " N ",
            Regex("""(?i)(?<![A-Za-z])(south|s)(?![A-Za-z])""") to " S ",
            Regex("""(?i)(?<![A-Za-z])(east|e)(?![A-Za-z])""") to " E ",
            Regex("""(?i)(?<![A-Za-z])(west|w)(?![A-Za-z])""") to " W ",
            Regex("""شمالاً|شمالا|شمال""") to " N ",
            Regex("""جنوباً|جنوبا|جنوب""") to " S ",
            Regex("""شرقاً|شرقا|شرق""") to " E ",
            Regex("""غرباً|غربا|غرب""") to " W ",
            Regex("""درجات|درجة""") to "°",
            Regex("""دقائق|دقيقة""") to "'",
            Regex("""ثوانٍ|ثواني|ثانية""") to "\""
        )
        for ((regex, replacement) in replacements) {
            text = regex.replace(text, replacement)
        }
        return text.trim()
    }

    private fun looksLikeCoordinate(marked: String): Boolean {
        if (!marked.any { it.isDigit() }) return false
        if (marked.contains("LAT") || marked.contains("LON")) return true
        if (Regex("""(?:geo:|@|[?&]q=)""").containsMatchIn(marked)) return true
        // After removing coordinate vocabulary, a coordinate query is
        // only numbers, signs, decimal points, DMS symbols and axis
        // separators. A name containing digits keeps its letters and
        // therefore stays a name search.
        val residue = marked
            .replace(Regex("""\b(LAT|LON|N|S|E|W)\b"""), " ")
            .replace(Regex("""[\d\s.,;:/|()\[\]+°'"-]"""), "")
        return residue.isEmpty()
    }

    private fun parseComponent(raw: String): Component? {
        var text = raw.trim()
        if (text.isEmpty()) return null
        var axis: Axis? = null
        var hemisphereSign = 0
        when {
            text.contains("LAT") -> axis = Axis.LATITUDE
            text.contains("LON") -> axis = Axis.LONGITUDE
        }
        text = text.replace("LAT", " ").replace("LON", " ")
        val hemisphere = Regex("""\b([NSEW])\b""").find(text)?.groupValues?.get(1)
        if (hemisphere != null) {
            val hemisphereAxis =
                if (hemisphere == "N" || hemisphere == "S") Axis.LATITUDE
                else Axis.LONGITUDE
            if (axis != null && axis != hemisphereAxis) return null
            axis = hemisphereAxis
            hemisphereSign = if (hemisphere == "S" || hemisphere == "W") -1 else 1
            text = text.replace(Regex("""\b[NSEW]\b"""), " ")
        }
        val numbers = numberRegex.findAll(text)
            .mapNotNull { it.value.toDoubleOrNull() }.toList()
        if (numbers.isEmpty() || numbers.size > 3) return null
        // Nothing but DMS symbols/separators may remain around numbers.
        val residue = numberRegex.replace(text, " ")
            .replace(Regex("""[\s°'":/+-]"""), "")
        if (residue.isNotEmpty()) return null

        val explicitSign = when {
            numbers.first() < 0.0 || text.trimStart().startsWith("-") -> -1
            text.trimStart().startsWith("+") -> 1
            else -> 0
        }
        if (explicitSign < 0 && hemisphereSign > 0) return null
        val sign = when {
            hemisphereSign != 0 -> hemisphereSign
            explicitSign != 0 -> explicitSign
            else -> 1
        }
        val magnitude = when (numbers.size) {
            1 -> abs(numbers[0])
            2 -> {
                // Degrees + decimal minutes. A second plain decimal
                // without a degree/minute marker is ambiguous unless
                // the component is explicitly DMS-shaped.
                if (!text.contains('°') && !text.contains('\'')) return null
                val degrees = abs(numbers[0])
                val minutes = abs(numbers[1])
                if (degrees % 1.0 != 0.0 || minutes >= 60.0) return null
                degrees + minutes / 60.0
            }
            else -> {
                val degrees = abs(numbers[0])
                val minutes = abs(numbers[1])
                val seconds = abs(numbers[2])
                if (degrees % 1.0 != 0.0 || minutes % 1.0 != 0.0 ||
                    minutes >= 60.0 || seconds >= 60.0
                ) return null
                degrees + minutes / 60.0 + seconds / 3600.0
            }
        }
        if (!magnitude.isFinite()) return null
        return Component(sign * magnitude, axis)
    }

    private fun splitComponents(marked: String): List<String> {
        var text = marked
        // geo:lat,lon and map links carrying @lat,lon or q=lat,lon.
        val link = Regex("""(?:geo:|@|[?&]q=)\s*([+-]?\d+(?:\.\d*)?\s*,\s*[+-]?\d+(?:\.\d*)?)""")
            .find(text)
        if (link != null) text = link.groupValues[1]
        text = text.removePrefix("geo:").trim()
        // Decimal-comma locales separate the axes with a semicolon:
        // the commas inside each axis are decimal points there.
        if (text.contains(';')) text = text.replace(',', '.')
        // A label starts a new component even without a comma.
        text = text.replace(Regex("""\s+(LAT|LON)\b"""), ", $1")
        // Hemisphere-final DMS pairs without a comma: ...N ...E
        text = text.replace(Regex("""\b([NSEW])\s+(?=[+-]?\d)"""), "$1, ")
        val parts = text.split(Regex("""[,;/|\n]+"""))
            .map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size == 2) return parts
        if (parts.size == 1) {
            // Two signed/decimal values separated only by spaces, or
            // one DMS axis followed by the other. Plain space split is
            // only safe for exactly two decimal numbers; DMS without a
            // separator/hemisphere is ambiguous and stays invalid.
            val numbers = numberRegex.findAll(parts[0]).toList()
            if (numbers.size == 2 &&
                !parts[0].contains('°') && !parts[0].contains('\'')
            ) {
                return numbers.map { it.value }
            }
        }
        return parts
    }

    private fun inOman(latitude: Double, longitude: Double): Boolean =
        latitude in 16.0..27.0 && longitude in 51.0..60.5

    fun parse(rawQuery: String): CoordinateSearchResult {
        val query = rawQuery.trim()
        if (query.isEmpty()) return CoordinateSearchResult.NotCoordinate
        val marked = markLabels(normalizeDigits(query))
        if (!looksLikeCoordinate(marked)) {
            return CoordinateSearchResult.NotCoordinate
        }
        val parts = splitComponents(marked)
        if (parts.size != 2) {
            return CoordinateSearchResult.Invalid(
                incomplete = parts.size < 2
            )
        }
        val first = parseComponent(parts[0])
            ?: return CoordinateSearchResult.Invalid()
        val second = parseComponent(parts[1])
            ?: return CoordinateSearchResult.Invalid()

        var latitude: Double
        var longitude: Double
        when {
            first.axis != null && second.axis != null -> {
                if (first.axis == second.axis) {
                    return CoordinateSearchResult.Invalid()
                }
                latitude = if (first.axis == Axis.LATITUDE) first.value else second.value
                longitude = if (first.axis == Axis.LONGITUDE) first.value else second.value
            }
            first.axis == Axis.LATITUDE || second.axis == Axis.LONGITUDE -> {
                latitude = first.value
                longitude = second.value
            }
            first.axis == Axis.LONGITUDE || second.axis == Axis.LATITUDE -> {
                latitude = second.value
                longitude = first.value
            }
            else -> {
                latitude = first.value
                longitude = second.value
                // Longitude-first order is common in copied map text.
                // Swap when latitude-first is impossible, or when only
                // the swapped pair lands in Oman (this app's ground).
                if (abs(latitude) > 90.0 ||
                    (!inOman(latitude, longitude) && inOman(longitude, latitude))
                ) {
                    val swap = latitude
                    latitude = longitude
                    longitude = swap
                }
            }
        }
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
            (latitude == 0.0 && longitude == 0.0)
        ) {
            return CoordinateSearchResult.Invalid()
        }
        return CoordinateSearchResult.Parsed(latitude, longitude)
    }
}
