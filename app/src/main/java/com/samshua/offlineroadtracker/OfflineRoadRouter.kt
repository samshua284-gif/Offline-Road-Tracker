package com.samshua.offlineroadtracker

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.PriorityQueue
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Offline road routing over the road pack already downloaded on
 * the phone (HOT/OpenStreetMap PMTiles, source layer "roads").
 *
 * Hilal's correction: a straight direction line alone is not
 * useful. This reads the street geometry from the installed road
 * pack itself, builds a graph of the corridor between the blue
 * dot and the chosen place, and finds a real route along streets
 * with A*. No internet, no account, no invented roads: when the
 * pack has no connected street route, the result is null and the
 * caller says so plainly instead of drawing a fake line.
 */
internal data class RoutePoint(val latitude: Double, val longitude: Double)

internal data class RoadRouteTurn(
    val pointIndex: Int,
    val angleDegrees: Double,
    val roadName: String
)

internal enum class RouteTravelMode(
    val key: String,
    val arabicLabel: String,
    val speedAssumptionArabic: String
) {
    WALKING(
        "walking", "المشي",
        "افتراض السرعة: 5 كم/ساعة على المعبّد و3.5 على الترابي و2.5 على الدرج"
    ),
    DRIVING(
        "driving", "السيارات",
        "افتراض السرعة حسب صنف الطريق: 15 كم/ساعة على الترابي حتى 100 على الطريق السريع"
    ),
    CYCLING(
        "cycling", "الدراجات",
        "افتراض السرعة: 15 كم/ساعة على المعبّد و16 على مسار الدراجات و8 على الترابي"
    );

    companion object {
        fun fromKey(key: String?): RouteTravelMode =
            entries.firstOrNull { it.key == key } ?: WALKING
    }
}

internal data class RoadRoute(
    val points: List<RoutePoint>,
    val distanceMeters: Double,
    val turns: List<RoadRouteTurn>,
    val startRoadName: String,
    val travelMode: RouteTravelMode = RouteTravelMode.WALKING,
    val estimatedSeconds: Double = 0.0,
    // Hilal's preference: street first; only when no street route
    // exists may a mapped dirt/track/path shortcut be used, and
    // it is labelled plainly as نوع الطريق ترابي/مختصر.
    val dirtShortcut: Boolean = false,
    val dirtMeters: Double = 0.0,
    val startConnectorMeters: Double = 0.0,
    val goalConnectorMeters: Double = 0.0
)

internal object OfflineRoadRouter {

    /** Locate the installed road pack's roads PMTiles, if present. */
    fun findRoadsPmtiles(filesDir: File): File? {
        val root = File(filesDir, "offline-map-packages")
        val dirs = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?: return null
        // The road pack first, then any pack carrying a roads
        // source layer (the hybrid pack carries the same file).
        // The manifest asset list is the truth: file names alone
        // once hid which asset really holds street geometry.
        var fallback: File? = null
        for (dir in dirs) {
            val manifest = File(dir, "manifest.json")
            if (!manifest.isFile) continue
            val json = runCatching {
                org.json.JSONObject(manifest.readText(Charsets.UTF_8))
            }.getOrNull() ?: continue
            val assets = json.optJSONArray("assets") ?: continue
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                if (asset.optString("sourceLayer") != "roads") continue
                val file = File(dir, asset.optString("file"))
                if (!file.isFile) continue
                if (json.optString("layerType") == "road") return file
                if (fallback == null) fallback = file
            }
        }
        return fallback
    }

    // Roads that carry a long journey between towns. A distant
    // route decoded every residential street and service alley
    // in the whole corridor (measured on the real Oman pack:
    // about 690,000 segments for one long corridor), which took
    // minutes and exhausted memory so the app exited. The
    // middle of a long route now uses these through roads only,
    // with the full detailed network near both endpoints.
    private val neededRoadKeys = setOf(
        "highway", "surface", "tracktype", "smoothness", "bridge",
        "tunnel", "layer", "oneway", "name_ar", "name", "name_en"
    )

    internal val throughHighways = setOf(
        "motorway", "motorway_link", "trunk", "trunk_link",
        "primary", "primary_link", "secondary", "secondary_link",
        "tertiary", "tertiary_link"
    )

    internal fun highwayAllowedForMode(
        highway: String, mode: RouteTravelMode
    ): Boolean = when (mode) {
        RouteTravelMode.DRIVING -> highway in motorableHighways
        RouteTravelMode.WALKING ->
            (highway in motorableHighways &&
                highway !in setOf("motorway", "motorway_link")) ||
                highway in pedestrianHighways
        RouteTravelMode.CYCLING ->
            (highway in motorableHighways &&
                highway !in setOf("motorway", "motorway_link")) ||
                highway in setOf("cycleway", "path", "bridleway")
    }

    internal val motorableHighways = setOf(
        "motorway", "motorway_link", "trunk", "trunk_link",
        "primary", "primary_link", "secondary", "secondary_link",
        "tertiary", "tertiary_link", "unclassified", "residential",
        "living_street", "service", "road", "track",
        "passing_place", "turning_circle", "turning_loop",
        "mini_roundabout", "rest_area", "services"
    )
    internal val pedestrianHighways = setOf(
        "footway", "path", "pedestrian", "cycleway", "bridleway",
        "steps", "corridor", "crossing"
    )

    fun route(
        filesDir: File,
        from: RoutePoint,
        to: RoutePoint,
        travelMode: RouteTravelMode = RouteTravelMode.WALKING
    ): RoadRoute? {
        val file = findRoadsPmtiles(filesDir) ?: return null
        return try {
            routeFromPmtiles(file, from, to, travelMode)
        } catch (error: OutOfMemoryError) {
            // Never let routing kill the app (Hilal: it exited by
            // itself). The hierarchical graph should prevent this;
            // if memory still runs out, say no route plainly.
            null
        } catch (error: Exception) {
            null
        }
    }

    internal fun routeFromPmtiles(
        file: File,
        from: RoutePoint,
        to: RoutePoint,
        travelMode: RouteTravelMode = RouteTravelMode.WALKING
    ): RoadRoute? {
        val pmtiles = PmtilesReader(file)
        val straight = distanceMeters(from, to)
        // Corridor zoom: the road pack's deepest tiles carry the
        // least-dropped street geometry, so stay at its maximum
        // unless the corridor would decode too many tiles.
        // Never route on zoom-10 tiles: measured on the real
        // Oman pack, Adam-Haima (300 km straight) at zoom 10
        // broke the one-way trunk highway's continuity, so the
        // car route detoured 371 km via 43 km of secondary road
        // instead of staying straight on the highway (324 km,
        // 320 km of it trunk, at zoom 11). The hierarchical
        // graph at zoom 11 is no larger (through roads only),
        // so speed is preserved. Hilal's screenshot: the orange
        // line left the straight highway and looped back.
        val wantedZoom = if (straight <= 120_000.0) 12 else 11
        val zoom = wantedZoom.coerceIn(pmtiles.minZoom, pmtiles.maxZoom)
        // Distant route: hierarchical graph. Through roads in
        // the corridor plus full detail near both endpoints;
        // widen, then admit mapped tracks in the middle, only
        // if the narrower graph truly has no connected route.
        // The old attempts rebuilt the same huge corridor up to
        // four times: the tile cap silently lowered the deep
        // zoom back to the shallow one, so each retry decoded
        // the identical ~690,000-segment graph again.
        if (straight > 80_000.0) {
            val attempts = listOf(
                Triple(zoom, 0.35, 1),
                Triple(zoom, 0.9, 1),
                Triple(zoom, 0.9, 2)
            )
            for ((attemptZoom, padFactor, level) in attempts) {
                val route = routeInCorridor(
                    pmtiles, from, to, attemptZoom, padFactor, travelMode, level)
                if (route != null) return route
            }
            return null
        }
        val attempts = mutableListOf(zoom to 0.35, zoom to 0.9)
        if (zoom < pmtiles.maxZoom) {
            attempts.add(pmtiles.maxZoom to 0.35)
            attempts.add(pmtiles.maxZoom to 0.9)
        }
        val tried = HashSet<Pair<Int, Double>>()
        for ((attemptZoom, padFactor) in attempts.distinct()) {
            val effective = effectiveZoom(
                pmtiles, from, to, attemptZoom, padFactor)
            if (!tried.add(effective to padFactor)) continue
            val route = routeInCorridor(
                pmtiles, from, to, attemptZoom, padFactor, travelMode, 0)
            if (route != null) return route
        }
        return null
    }

    private fun effectiveZoom(
        pmtiles: PmtilesReader, from: RoutePoint, to: RoutePoint,
        startZoom: Int, padFactor: Double
    ): Int {
        val straight = distanceMeters(from, to)
        var zoom = startZoom
        val padDegrees = max(0.02, straight / 111_000.0 * padFactor)
        val zoomFloor = min(11, pmtiles.maxZoom)
            .coerceAtLeast(pmtiles.minZoom)
        while (zoom > zoomFloor) {
            val x0 = lonToTileX(min(from.longitude, to.longitude) - padDegrees, zoom)
            val x1 = lonToTileX(max(from.longitude, to.longitude) + padDegrees, zoom)
            val y0 = latToTileY(max(from.latitude, to.latitude) + padDegrees, zoom)
            val y1 = latToTileY(min(from.latitude, to.latitude) - padDegrees, zoom)
            if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong() <= 6_000L) break
            zoom--
        }
        return zoom
    }

    // level 0: full network. level 1: through roads in the
    // corridor, full detail near endpoints. level 2: level 1
    // plus mapped tracks/paths in the corridor middle.
    private fun routeInCorridor(
        pmtiles: PmtilesReader,
        from: RoutePoint,
        to: RoutePoint,
        startZoom: Int,
        padFactor: Double,
        travelMode: RouteTravelMode,
        level: Int
    ): RoadRoute? {
        val straight = distanceMeters(from, to)
        var zoom = startZoom
        var padDegrees = max(0.02, straight / 111_000.0 * padFactor)
        // Zoom floor 11 for routing (see routeFromPmtiles):
        // dropping to zoom 10 to fit the tile cap silently
        // breaks one-way highway continuity and detours the
        // route off the straight highway. Narrow the corridor
        // pad instead; the through roads stay connected.
        val zoomFloor = min(11, pmtiles.maxZoom)
            .coerceAtLeast(pmtiles.minZoom)
        fun tileBounds(): IntArray {
            val minLat = min(from.latitude, to.latitude) - padDegrees
            val maxLat = max(from.latitude, to.latitude) + padDegrees
            val minLon = min(from.longitude, to.longitude) - padDegrees
            val maxLon = max(from.longitude, to.longitude) + padDegrees
            return intArrayOf(
                lonToTileX(minLon, zoom), lonToTileX(maxLon, zoom),
                latToTileY(maxLat, zoom), latToTileY(minLat, zoom)
            )
        }
        var bounds = tileBounds()
        fun tileCount() = (bounds[1] - bounds[0] + 1).toLong() *
            (bounds[3] - bounds[2] + 1).toLong()
        while (tileCount() > 6_000L && zoom > zoomFloor) {
            zoom--
            bounds = tileBounds()
        }
        while (tileCount() > 6_000L && padDegrees > 0.02) {
            padDegrees = max(0.02, padDegrees * 0.8)
            bounds = tileBounds()
        }
        if (tileCount() > 6_000L) return null
        val x0 = bounds[0]; val x1 = bounds[1]
        val y0 = bounds[2]; val y1 = bounds[3]
        val graph = RoadGraph()
        var tilesRead = 0
        // Only roads this travel mode may use enter the graph;
        // footways in a car graph only cost memory and time.
        val corridorAccept: (String) -> Boolean = { highway ->
            highwayAllowedForMode(highway, travelMode) && when (level) {
                0 -> true
                1 -> highway in throughHighways
                else -> highway in throughHighways ||
                    highway in setOf(
                        "unclassified", "track", "path", "bridleway")
            }
        }
        for (x in x0..x1) {
            for (y in y0..y1) {
                val tile = pmtiles.tile(zoom, x, y) ?: continue
                tilesRead++
                decodeRoadsLayer(tile, zoom, x, y, graph, corridorAccept)
            }
        }
        if (level > 0) {
            // Full detailed network near both endpoints at the
            // pack's deepest zoom, so the first and last streets
            // connect to the through roads exactly as mapped.
            val detailZoom = pmtiles.maxZoom
            val radius = 0.18
            for (endpoint in listOf(from, to)) {
                val ex0 = lonToTileX(endpoint.longitude - radius, detailZoom)
                val ex1 = lonToTileX(endpoint.longitude + radius, detailZoom)
                val ey0 = latToTileY(endpoint.latitude + radius, detailZoom)
                val ey1 = latToTileY(endpoint.latitude - radius, detailZoom)
                for (x in ex0..ex1) {
                    for (y in ey0..ey1) {
                        val tile = pmtiles.tile(detailZoom, x, y) ?: continue
                        tilesRead++
                        decodeRoadsLayer(tile, detailZoom, x, y, graph) { highway ->
                            highwayAllowedForMode(highway, travelMode)
                        }
                    }
                }
            }
        }
        if (tilesRead == 0 || graph.nodeCount == 0) return null
        graph.buildEdges()
        // Each category first gets its preferred lawful network:
        // streets for cars, paved/cycleways for bicycles, and
        // streets plus pedestrian ways for walking. Only then may
        // the wider mode-allowed network use a mapped dirt track.
        val preferred = graph.shortestPath(
            from, to, travelMode, preferredOnly = true)
        // A clean preferred route with short connectors cannot
        // be beaten honestly by a dirt route, so the second
        // whole-graph search is skipped entirely.
        if (preferred != null &&
            max(preferred.startConnectorMeters,
                preferred.goalConnectorMeters) <= 150.0 &&
            preferred.dirtMeters <= 30.0
        ) return preferred
        val withDirt = graph.shortestPath(
            from, to, travelMode, preferredOnly = false)
        return chooseHonestRoute(preferred, withDirt)
    }

    // A long straight snap connector to a street is not a
    // street: when the place is off-street and a mapped dirt
    // track joins it much closer, choose and label that dirt
    // route instead of inventing a street connector (Hilal).
    internal fun chooseHonestRoute(
        street: RoadRoute?, withDirt: RoadRoute?
    ): RoadRoute? {
        if (street == null) return withDirt
        if (withDirt == null) return street
        val streetConnector = max(
            street.startConnectorMeters, street.goalConnectorMeters)
        val dirtConnector = max(
            withDirt.startConnectorMeters, withDirt.goalConnectorMeters)
        if (streetConnector > 150.0 &&
            dirtConnector + 75.0 < streetConnector) return withDirt
        if (street.goalConnectorMeters > 150.0 &&
            withDirt.goalConnectorMeters + 75.0 <
            street.goalConnectorMeters) return withDirt
        if (withDirt.dirtMeters + 30.0 < street.dirtMeters &&
            withDirt.distanceMeters < street.distanceMeters) return withDirt
        return street
    }

    // ---- geometry helpers (shared truth with the map) ----

    internal fun distanceMeters(a: RoutePoint, b: RoutePoint): Double {
        val earth = 6_371_000.0
        val dLat = Math.toRadians(b.latitude - a.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * earth * asin(sqrt(h).coerceIn(0.0, 1.0))
    }

    internal fun bearingDegrees(a: RoutePoint, b: RoutePoint): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    private fun lonToTileX(lon: Double, zoom: Int): Int {
        val n = 2.0.pow(zoom)
        return floor((lon + 180.0) / 360.0 * n).toInt()
            .coerceIn(0, n.toInt() - 1)
    }

    private fun latToTileY(lat: Double, zoom: Int): Int {
        val n = 2.0.pow(zoom)
        val rad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / Math.PI) / 2.0 * n)
            .toInt().coerceIn(0, n.toInt() - 1)
    }

    private fun tilePointToLatLng(
        zoom: Int, tileX: Int, tileY: Int,
        px: Double, py: Double, extent: Double
    ): RoutePoint {
        val n = 2.0.pow(zoom)
        val lon = (tileX + px / extent) / n * 360.0 - 180.0
        val mercY = Math.PI * (1.0 - 2.0 * (tileY + py / extent) / n)
        val lat = Math.toDegrees(atan2(sinh(mercY), 1.0))
        return RoutePoint(lat, lon)
    }

    private fun sinh(x: Double): Double = (Math.exp(x) - Math.exp(-x)) / 2.0

    // ---- MVT decoding (roads layer only) ----

    private fun decodeRoadsLayer(
        tile: ByteArray, zoom: Int, tileX: Int, tileY: Int, graph: RoadGraph,
        acceptHighway: (String) -> Boolean = { true }
    ) {
        val reader = ProtoReader(tile)
        while (reader.hasMore()) {
            val tag = reader.varint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (field == 3 && wire == 2) {
                decodeLayer(reader.bytes(), zoom, tileX, tileY, graph, acceptHighway)
            } else {
                reader.skip(wire)
            }
        }
    }

    private fun decodeLayer(
        bytes: ByteArray, zoom: Int, tileX: Int, tileY: Int, graph: RoadGraph,
        acceptHighway: (String) -> Boolean = { true }
    ) {
        var name = ""
        var extent = 4096.0
        val keys = mutableListOf<String>()
        val values = mutableListOf<String>()
        val features = mutableListOf<ByteArray>()
        val reader = ProtoReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.varint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 2 -> name = reader.string()
                field == 2 && wire == 2 -> features.add(reader.bytes())
                field == 3 && wire == 2 -> keys.add(reader.string())
                field == 4 && wire == 2 -> values.add(decodeValue(reader.bytes()))
                field == 5 && wire == 0 -> extent = reader.varint().toDouble()
                else -> reader.skip(wire)
            }
        }
        if (name != "roads" || extent <= 0.0) return
        features.forEach { feature ->
            decodeFeature(feature, keys, values, zoom, tileX, tileY, extent, graph, acceptHighway)
        }
    }

    private fun decodeValue(bytes: ByteArray): String {
        val reader = ProtoReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.varint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (field == 1 && wire == 2) return reader.string()
            reader.skip(wire)
        }
        return ""
    }

    private fun decodeFeature(
        bytes: ByteArray,
        keys: List<String>,
        values: List<String>,
        zoom: Int, tileX: Int, tileY: Int, extent: Double,
        graph: RoadGraph,
        acceptHighway: (String) -> Boolean = { true }
    ) {
        var tags: List<Long> = emptyList()
        var type = 0L
        var geometry: List<Long> = emptyList()
        val reader = ProtoReader(bytes)
        while (reader.hasMore()) {
            val tag = reader.varint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 2 && wire == 2 -> tags = reader.packedVarints()
                field == 3 && wire == 0 -> type = reader.varint()
                field == 4 && wire == 2 -> geometry = reader.packedVarints()
                else -> reader.skip(wire)
            }
        }
        if (type != 2L || geometry.isEmpty()) return // LineString only
        val props = HashMap<String, String>()
        var i = 0
        while (i + 1 < tags.size) {
            val key = keys.getOrNull(tags[i].toInt())
            val value = values.getOrNull(tags[i + 1].toInt())
            if (key != null && value != null && key in neededRoadKeys) {
                props[key] = value
            }
            i += 2
        }
        // Not routable on foot/by car: construction and proposed
        // ways are not real streets yet.
        val highway = props["highway"].orEmpty()
        if (highway == "construction" || highway == "proposed") return
        if (!acceptHighway(highway)) return
        // Dirt/track/path classification from the source itself:
        // track/path ways, unpaved surfaces and tracktype grades
        // are dirt shortcuts, never presented as streets.
        val surface = props["surface"].orEmpty().lowercase()
        val dirt = highway in setOf(
            "track", "path", "bridleway"
        ) || surface in setOf(
            "unpaved", "dirt", "gravel", "sand", "ground", "earth",
            "compacted", "fine_gravel", "pebblestone", "mud",
            "rock", "stone", "grass", "woodchips"
        ) || props.containsKey("tracktype") ||
            props["smoothness"] in setOf("bad", "very_bad", "horrible",
                "very_horrible", "impassable")
        // A bridge, tunnel or raised layer crosses other roads
        // without joining them; its crossings must not connect.
        val crossingBlocked = props["bridge"]?.let { it.isNotBlank() && it != "no" } == true ||
            props["tunnel"]?.let { it.isNotBlank() && it != "no" } == true ||
            props["layer"]?.let { it.isNotBlank() && it != "0" } == true
        val onewayDirection = when (
            props["oneway"]?.lowercase()
        ) {
            "yes", "true", "1" -> 1
            "-1", "reverse" -> -1
            else -> 0
        }
        val roadName = correctRoadNameTypo(
            props["name_ar"]?.takeIf { it.isNotBlank() }
                ?: props["name"]?.takeIf { it.isNotBlank() }
                ?: props["name_en"].orEmpty())

        var x = 0L
        var y = 0L
        var index = 0
        var current = mutableListOf<RoutePoint>()
        fun flush() {
            if (current.size >= 2) graph.addPath(
                current, roadName, dirt, crossingBlocked, highway, onewayDirection)
            current = mutableListOf()
        }
        while (index < geometry.size) {
            val command = geometry[index++]
            val id = (command and 7L).toInt()
            val count = (command ushr 3).toInt()
            when (id) {
                1 -> { // MoveTo
                    flush()
                    repeat(count) {
                        if (index + 1 >= geometry.size) return@repeat
                        x += zigzag(geometry[index++])
                        y += zigzag(geometry[index++])
                        current.add(
                            tilePointToLatLng(
                                zoom, tileX, tileY,
                                x.toDouble(), y.toDouble(), extent
                            )
                        )
                    }
                }
                2 -> { // LineTo
                    repeat(count) {
                        if (index + 1 >= geometry.size) return@repeat
                        x += zigzag(geometry[index++])
                        y += zigzag(geometry[index++])
                        current.add(
                            tilePointToLatLng(
                                zoom, tileX, tileY,
                                x.toDouble(), y.toDouble(), extent
                            )
                        )
                    }
                }
                7 -> flush() // ClosePath
                else -> return
            }
        }
        flush()
    }

    private fun zigzag(value: Long): Long = (value ushr 1) xor -(value and 1L)

    // ---- graph + A* ----

    internal class RoadGraph {
        private data class Edge(
            val to: Int, val meters: Double,
            val roadName: String, val dirt: Boolean,
            val highway: String, val onewayDirection: Int,
            val forward: Boolean
        )

        private data class Segment(
            val a: Int, val b: Int, val roadName: String,
            val dirt: Boolean, val crossingBlocked: Boolean,
            val highway: String = "road",
            val onewayDirection: Int = 0
        )

        private val nodes = mutableListOf<RoutePoint>()
        private val nodeGrid = HashMap<Long, MutableList<Int>>()
        private val segments = mutableListOf<Segment>()
        private var edges: List<MutableList<Edge>> = emptyList()
        val nodeCount: Int get() = nodes.size

        // Merge vertices within 30 m, searching neighbouring
        // cells too. The old single-cell rounding split junctions
        // whose two sides fell across a cell boundary, and the
        // graph fell into disconnected pieces (Hilal: every road
        // he tried failed to route).
        private fun nodeFor(point: RoutePoint): Int {
            val cell = 0.0003
            val cx = floor(point.latitude / cell).toLong()
            val cy = floor(point.longitude / cell).toLong()
            for (dx in -1L..1L) {
                for (dy in -1L..1L) {
                    val key = ((cx + dx) shl 32) or ((cy + dy) and 0xffffffffL)
                    nodeGrid[key]?.forEach { id ->
                        val dLat = (nodes[id].latitude - point.latitude) * 111_000.0
                        val dLon = (nodes[id].longitude - point.longitude) * 104_000.0
                        if (dLat * dLat + dLon * dLon <= 900.0) return id
                    }
                }
            }
            val id = nodes.size
            nodes.add(point)
            val key = (cx shl 32) or (cy and 0xffffffffL)
            nodeGrid.getOrPut(key) { mutableListOf() }.add(id)
            return id
        }

        fun addPath(
            points: List<RoutePoint>, roadName: String,
            dirt: Boolean = false, crossingBlocked: Boolean = false,
            highway: String = "road", onewayDirection: Int = 0
        ) {
            var previousId = -1
            for (point in points) {
                val id = nodeFor(point)
                if (previousId >= 0 && id != previousId) {
                    segments.add(
                        Segment(previousId, id, roadName, dirt, crossingBlocked,
                            highway, onewayDirection)
                    )
                }
                previousId = id
            }
        }

        /**
         * Build adjacency, splitting segments where they cross.
         * At the pack's deepest zoom the geometry is simplified,
         * so crossing streets often share no vertex; without
         * splitting, the junction does not exist in the graph.
         * Bridges, tunnels and raised layers never connect.
         */
        fun buildEdges() {
            val splits = HashMap<Int, MutableList<Int>>()
            val cell = 0.004
            val grid = HashMap<Long, MutableList<Int>>()
            segments.forEachIndexed { index, segment ->
                val a = nodes[segment.a]
                val b = nodes[segment.b]
                val x0 = floor(min(a.latitude, b.latitude) / cell).toLong()
                val x1 = floor(max(a.latitude, b.latitude) / cell).toLong()
                val y0 = floor(min(a.longitude, b.longitude) / cell).toLong()
                val y1 = floor(max(a.longitude, b.longitude) / cell).toLong()
                for (cx in x0..x1) {
                    for (cy in y0..y1) {
                        val key = (cx shl 32) or (cy and 0xffffffffL)
                        grid.getOrPut(key) { mutableListOf() }.add(index)
                    }
                }
            }
            val seenPairs = HashSet<Long>()
            for (list in grid.values) {
                for (i in list.indices) {
                    for (j in i + 1 until list.size) {
                        val first = list[i]
                        val second = list[j]
                        val pairKey = (min(first, second).toLong() shl 32) or
                            max(first, second).toLong()
                        if (!seenPairs.add(pairKey)) continue
                        val s1 = segments[first]
                        val s2 = segments[second]
                        if (s1.crossingBlocked || s2.crossingBlocked) continue
                        if (s1.a == s2.a || s1.a == s2.b ||
                            s1.b == s2.a || s1.b == s2.b
                        ) continue
                        val crossing = segmentCrossing(
                            nodes[s1.a], nodes[s1.b], nodes[s2.a], nodes[s2.b]
                        ) ?: continue
                        val nodeId = nodeFor(crossing)
                        splits.getOrPut(first) { mutableListOf() }.add(nodeId)
                        splits.getOrPut(second) { mutableListOf() }.add(nodeId)
                    }
                }
            }
            val adjacency = MutableList(nodes.size) { mutableListOf<Edge>() }
            segments.forEachIndexed { index, segment ->
                val chain = mutableListOf(segment.a)
                splits[index]?.distinct()
                    ?.sortedBy { distanceMeters(nodes[segment.a], nodes[it]) }
                    ?.forEach { if (it != segment.a && it != segment.b) chain.add(it) }
                chain.add(segment.b)
                for (k in 1 until chain.size) {
                    val from = chain[k - 1]
                    val to = chain[k]
                    if (from == to) continue
                    val meters = distanceMeters(nodes[from], nodes[to])
                    if (meters <= 0.5) continue
                    adjacency[from].add(
                        Edge(to, meters, segment.roadName, segment.dirt,
                            segment.highway, segment.onewayDirection, true)
                    )
                    adjacency[to].add(
                        Edge(from, meters, segment.roadName, segment.dirt,
                            segment.highway, segment.onewayDirection, false)
                    )
                }
            }
            edges = adjacency
        }

        private fun segmentCrossing(
            p1: RoutePoint, p2: RoutePoint,
            p3: RoutePoint, p4: RoutePoint
        ): RoutePoint? {
            val d = (p2.latitude - p1.latitude) * (p4.longitude - p3.longitude) -
                (p2.longitude - p1.longitude) * (p4.latitude - p3.latitude)
            if (abs(d) < 1e-12) return null
            val t = ((p3.latitude - p1.latitude) * (p4.longitude - p3.longitude) -
                (p3.longitude - p1.longitude) * (p4.latitude - p3.latitude)) / d
            val u = ((p3.latitude - p1.latitude) * (p2.longitude - p1.longitude) -
                (p3.longitude - p1.longitude) * (p2.latitude - p1.latitude)) / d
            if (t <= 0.001 || t >= 0.999 || u <= 0.001 || u >= 0.999) return null
            return RoutePoint(
                p1.latitude + t * (p2.latitude - p1.latitude),
                p1.longitude + t * (p2.longitude - p1.longitude)
            )
        }

        private data class SnapCandidate(
            val connectorMeters: Double,
            val segmentIndex: Int,
            val fraction: Double,
            val projection: RoutePoint
        )

        private fun segmentAllowed(
            segment: Segment, mode: RouteTravelMode
        ): Boolean = highwayAllowedForMode(segment.highway, mode)

        private fun edgePreferred(
            highway: String, dirt: Boolean, mode: RouteTravelMode
        ): Boolean {
            if (!highwayAllowedForMode(highway, mode)) return false
            return when (mode) {
                RouteTravelMode.DRIVING -> !dirt
                RouteTravelMode.WALKING -> !dirt ||
                    highway in pedestrianHighways
                RouteTravelMode.CYCLING -> !dirt ||
                    highway == "cycleway"
            }
        }

        private fun segmentPreferred(
            segment: Segment, mode: RouteTravelMode
        ): Boolean = edgePreferred(segment.highway, segment.dirt, mode)

        private fun speedKmh(
            highway: String, dirt: Boolean, mode: RouteTravelMode
        ): Double = when (mode) {
            RouteTravelMode.WALKING -> when {
                highway == "steps" -> 2.5
                dirt || highway in setOf("track", "path", "bridleway") -> 3.5
                else -> 5.0
            }
            RouteTravelMode.CYCLING -> when {
                highway == "cycleway" -> 16.0
                dirt || highway in setOf("track", "path") -> 8.0
                highway == "bridleway" -> 6.0
                highway == "trunk" -> 10.0
                highway in setOf("primary", "residential", "service",
                    "living_street") -> 12.0
                else -> 15.0
            }
            RouteTravelMode.DRIVING -> when {
                dirt || highway == "track" -> 15.0
                highway == "motorway" -> 100.0
                highway == "trunk" -> 90.0
                highway == "primary" -> 80.0
                highway == "secondary" -> 70.0
                highway == "motorway_link" -> 60.0
                highway == "tertiary" -> 60.0
                highway == "trunk_link" -> 50.0
                highway == "unclassified" -> 50.0
                highway in setOf("primary_link", "secondary_link",
                    "tertiary_link", "road") -> 40.0
                highway == "residential" -> 30.0
                else -> 20.0
            }
        }

        private fun travelSeconds(
            meters: Double, highway: String, dirt: Boolean,
            mode: RouteTravelMode
        ): Double = meters * 3.6 / speedKmh(highway, dirt, mode)

        private fun connectorSeconds(
            meters: Double, mode: RouteTravelMode
        ): Double {
            val kmh = when (mode) {
                RouteTravelMode.WALKING -> 3.5
                RouteTravelMode.CYCLING -> 8.0
                RouteTravelMode.DRIVING -> 15.0
            }
            return meters * 3.6 / kmh
        }

        private fun directionAllowed(
            onewayDirection: Int, forward: Boolean, mode: RouteTravelMode
        ): Boolean = mode == RouteTravelMode.WALKING ||
            onewayDirection == 0 ||
            (onewayDirection > 0 && forward) ||
            (onewayDirection < 0 && !forward)

        // Snap to the nearest mode-allowed road segments, not only
        // vertices. Many candidates are kept because the single
        // nearest segment is often an isolated stub.
        private fun snapCandidates(
            point: RoutePoint, mode: RouteTravelMode, preferredOnly: Boolean
        ): List<SnapCandidate> {
            val found = mutableListOf<SnapCandidate>()
            segments.forEachIndexed { index, segment ->
                if (!segmentAllowed(segment, mode)) return@forEachIndexed
                if (preferredOnly && !segmentPreferred(segment, mode)) {
                    return@forEachIndexed
                }
                val a = nodes[segment.a]
                val b = nodes[segment.b]
                if (point.latitude < min(a.latitude, b.latitude) - 0.11 ||
                    point.latitude > max(a.latitude, b.latitude) + 0.11 ||
                    point.longitude < min(a.longitude, b.longitude) - 0.11 ||
                    point.longitude > max(a.longitude, b.longitude) + 0.11
                ) return@forEachIndexed
                val vx = b.latitude - a.latitude
                val vy = b.longitude - a.longitude
                val length2 = vx * vx + vy * vy
                val fraction = if (length2 == 0.0) 0.0 else
                    (((point.latitude - a.latitude) * vx +
                        (point.longitude - a.longitude) * vy) / length2)
                        .coerceIn(0.0, 1.0)
                val projection = RoutePoint(
                    a.latitude + fraction * vx,
                    a.longitude + fraction * vy
                )
                val connector = distanceMeters(point, projection)
                if (connector <= 12_000.0) {
                    found.add(SnapCandidate(connector, index, fraction, projection))
                }
            }
            return found.sortedBy { it.connectorMeters }.take(40)
        }

        fun shortestPath(
            from: RoutePoint, to: RoutePoint,
            mode: RouteTravelMode = RouteTravelMode.WALKING,
            preferredOnly: Boolean = false
        ): RoadRoute? {
            if (edges.isEmpty()) buildEdges()
            val startCandidates = snapCandidates(from, mode, preferredOnly)
            val goalCandidates = snapCandidates(to, mode, preferredOnly)
            if (startCandidates.isEmpty() || goalCandidates.isEmpty()) return null

            // Both points on one segment: travel along it directly,
            // respecting one-way for cars and bicycles.
            for (start in startCandidates) {
                val goal = goalCandidates.firstOrNull {
                    it.segmentIndex == start.segmentIndex
                } ?: continue
                val segment = segments[start.segmentIndex]
                val forward = goal.fraction >= start.fraction
                if (!directionAllowed(segment.onewayDirection, forward, mode)) {
                    continue
                }
                val along = abs(start.fraction - goal.fraction) *
                    distanceMeters(nodes[segment.a], nodes[segment.b])
                val points = listOf(from, start.projection, goal.projection, to)
                val seconds = connectorSeconds(start.connectorMeters, mode) +
                    travelSeconds(along, segment.highway, segment.dirt, mode) +
                    connectorSeconds(goal.connectorMeters, mode)
                return roadRoute(
                    points,
                    listOf(segment.roadName, segment.roadName),
                    if (segment.dirt) along else 0.0,
                    start.connectorMeters, goal.connectorMeters,
                    mode, seconds
                )
            }

            // Multi-source A* by estimated travel time, guided
            // toward the goal by straight-line time at the mode's
            // fastest speed (admissible, so the route stays the
            // fastest). Plain Dijkstra explored the whole graph
            // in every direction, which made distant routes take
            // a very long time (Hilal).
            val timeDist = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
            val distanceDist = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
            val prevNode = IntArray(nodes.size) { -1 }
            val prevName = arrayOfNulls<String>(nodes.size)
            val prevDirt = BooleanArray(nodes.size)
            val startProjection = arrayOfNulls<RoutePoint>(nodes.size)
            val startDirtMeters = DoubleArray(nodes.size)
            val startConnector = DoubleArray(nodes.size)
            val open = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
            val maxSpeedKmh = when (mode) {
                RouteTravelMode.WALKING -> 5.0
                RouteTravelMode.CYCLING -> 16.0
                RouteTravelMode.DRIVING -> 100.0
            }
            val heuristicCache = DoubleArray(nodes.size) { Double.NaN }
            fun heuristicSeconds(nodeId: Int): Double {
                var value = heuristicCache[nodeId]
                if (value.isNaN()) {
                    value = distanceMeters(nodes[nodeId], to) * 3.6 / maxSpeedKmh
                    heuristicCache[nodeId] = value
                }
                return value
            }
            fun seed(
                nodeId: Int, seconds: Double, meters: Double,
                candidate: SnapCandidate
            ) {
                if (seconds < timeDist[nodeId]) {
                    timeDist[nodeId] = seconds
                    distanceDist[nodeId] = meters
                    prevNode[nodeId] = -1
                    val segment = segments[candidate.segmentIndex]
                    prevName[nodeId] = segment.roadName
                    prevDirt[nodeId] = segment.dirt
                    startProjection[nodeId] = candidate.projection
                    startConnector[nodeId] = candidate.connectorMeters
                    startDirtMeters[nodeId] = if (segment.dirt) {
                        meters - candidate.connectorMeters
                    } else 0.0
                    open.add(seconds + heuristicSeconds(nodeId) to nodeId)
                }
            }
            for (candidate in startCandidates) {
                val segment = segments[candidate.segmentIndex]
                val segmentMeters = distanceMeters(nodes[segment.a], nodes[segment.b])
                val connectorTime = connectorSeconds(candidate.connectorMeters, mode)
                // Leaving the projection toward b is forward travel;
                // toward a is reverse travel.
                if (directionAllowed(segment.onewayDirection, true, mode)) {
                    val along = segmentMeters * (1.0 - candidate.fraction)
                    seed(
                        segment.b,
                        connectorTime + travelSeconds(
                            along, segment.highway, segment.dirt, mode),
                        candidate.connectorMeters + along,
                        candidate
                    )
                }
                if (directionAllowed(segment.onewayDirection, false, mode)) {
                    val along = segmentMeters * candidate.fraction
                    seed(
                        segment.a,
                        connectorTime + travelSeconds(
                            along, segment.highway, segment.dirt, mode),
                        candidate.connectorMeters + along,
                        candidate
                    )
                }
            }
            data class GoalEntry(
                val seconds: Double, val meters: Double,
                val projection: RoutePoint, val roadName: String,
                val dirtMeters: Double, val connectorMeters: Double
            )
            val goalEntries = HashMap<Int, GoalEntry>()
            for (candidate in goalCandidates) {
                val segment = segments[candidate.segmentIndex]
                val segmentMeters = distanceMeters(nodes[segment.a], nodes[segment.b])
                val connectorTime = connectorSeconds(candidate.connectorMeters, mode)
                // Arriving from a travels forward to the projection;
                // arriving from b travels in reverse.
                val entries = mutableListOf<Triple<Int, Double, Boolean>>()
                if (directionAllowed(segment.onewayDirection, true, mode)) {
                    entries.add(Triple(segment.a, candidate.fraction, true))
                }
                if (directionAllowed(segment.onewayDirection, false, mode)) {
                    entries.add(Triple(segment.b, 1.0 - candidate.fraction, false))
                }
                for ((nodeId, alongFraction, _) in entries) {
                    val along = segmentMeters * alongFraction
                    val seconds = connectorTime + travelSeconds(
                        along, segment.highway, segment.dirt, mode)
                    val existing = goalEntries[nodeId]
                    if (existing == null || seconds < existing.seconds) {
                        goalEntries[nodeId] = GoalEntry(
                            seconds, candidate.connectorMeters + along,
                            candidate.projection, segment.roadName,
                            if (segment.dirt) along else 0.0,
                            candidate.connectorMeters
                        )
                    }
                }
            }
            val closed = BooleanArray(nodes.size)
            var bestGoal = -1
            var bestSeconds = Double.POSITIVE_INFINITY
            while (open.isNotEmpty()) {
                val (estimate, current) = open.poll() ?: break
                if (estimate >= bestSeconds) break
                if (closed[current]) continue
                if (estimate > timeDist[current] +
                    heuristicSeconds(current) + 0.001) continue
                closed[current] = true
                goalEntries[current]?.let { goal ->
                    val total = timeDist[current] + goal.seconds
                    if (total < bestSeconds) {
                        bestSeconds = total
                        bestGoal = current
                    }
                }
                for (edge in edges[current]) {
                    if (!highwayAllowedForMode(edge.highway, mode)) continue
                    if (preferredOnly &&
                        !edgePreferred(edge.highway, edge.dirt, mode)
                    ) continue
                    if (!directionAllowed(
                            edge.onewayDirection, edge.forward, mode)) continue
                    val candidateSeconds = timeDist[current] + travelSeconds(
                        edge.meters, edge.highway, edge.dirt, mode)
                    if (candidateSeconds < timeDist[edge.to]) {
                        timeDist[edge.to] = candidateSeconds
                        distanceDist[edge.to] = distanceDist[current] + edge.meters
                        prevNode[edge.to] = current
                        prevName[edge.to] = edge.roadName
                        prevDirt[edge.to] = edge.dirt
                        startProjection[edge.to] = null
                        open.add(candidateSeconds +
                            heuristicSeconds(edge.to) to edge.to)
                    }
                }
            }
            if (bestGoal < 0 || !bestSeconds.isFinite()) return null
            val ids = mutableListOf<Int>()
            var cursor = bestGoal
            while (cursor != -1) {
                ids.add(cursor)
                if (prevNode[cursor] == -1) break
                cursor = prevNode[cursor]
            }
            val startId = ids.last()
            val entryProjection = startProjection[startId] ?: return null
            ids.reverse()
            val goal = goalEntries.getValue(bestGoal)
            val points = mutableListOf<RoutePoint>()
            points.add(from)
            points.add(entryProjection)
            ids.forEach { points.add(nodes[it]) }
            points.add(goal.projection)
            points.add(to)
            val names = ids.map { prevName[it].orEmpty() } + goal.roadName
            var dirtMeters = startDirtMeters[startId] + goal.dirtMeters
            ids.drop(1).forEach { id ->
                if (prevDirt[id] && prevNode[id] >= 0) {
                    dirtMeters += distanceMeters(nodes[prevNode[id]], nodes[id])
                }
            }
            return roadRoute(points, names, dirtMeters,
                startConnector[startId], goal.connectorMeters,
                mode, bestSeconds)
        }

        private fun roadRoute(
            rawPoints: List<RoutePoint>,
            names: List<String>,
            dirtMeters: Double,
            startConnectorMeters: Double = 0.0,
            goalConnectorMeters: Double = 0.0,
            mode: RouteTravelMode = RouteTravelMode.WALKING,
            estimatedSeconds: Double = 0.0
        ): RoadRoute {
            val points = mutableListOf<RoutePoint>()
            rawPoints.forEach { point ->
                if (points.isEmpty() ||
                    distanceMeters(points.last(), point) > 0.5
                ) points.add(point)
            }
            var total = 0.0
            for (i in 1 until points.size) {
                total += distanceMeters(points[i - 1], points[i])
            }
            val turns = mutableListOf<RoadRouteTurn>()
            for (i in 2 until points.size - 1) {
                val before = bearingDegrees(points[i - 1], points[i])
                val after = bearingDegrees(points[i], points[i + 1])
                val angle = ((after - before + 540.0) % 360.0) - 180.0
                val nameHere = names.getOrNull(i - 1).orEmpty()
                val nameBefore = names.getOrNull(i - 2).orEmpty()
                if (abs(angle) >= 30.0 ||
                    (nameHere.isNotBlank() && nameHere != nameBefore)
                ) {
                    turns.add(RoadRouteTurn(i, angle, nameHere))
                }
            }
            val connectorDirt = max(0.0, startConnectorMeters - 30.0) +
                max(0.0, goalConnectorMeters - 30.0)
            val honestDirt = dirtMeters + connectorDirt
            return RoadRoute(
                points = points,
                distanceMeters = total,
                turns = turns,
                startRoadName = names.firstOrNull { it.isNotBlank() }.orEmpty(),
                travelMode = mode,
                estimatedSeconds = estimatedSeconds,
                dirtShortcut = honestDirt > 30.0,
                dirtMeters = honestDirt,
                startConnectorMeters = startConnectorMeters,
                goalConnectorMeters = goalConnectorMeters
            )
        }
    }

    // ---- PMTiles v3 reader ----

    internal class PmtilesReader(private val file: File) {
        val minZoom: Int
        val maxZoom: Int
        private val rootOffset: Long
        private val rootLength: Long
        private val leafOffset: Long
        private val tileOffset: Long
        private val internalCompression: Int
        private val tileCompression: Int
        private val rootEntries: List<Entry>

        private data class Entry(
            val tileId: Long, val offset: Long,
            val length: Long, val runLength: Long
        )

        init {
            val header = ByteArray(127)
            RandomAccessFile(file, "r").use { it.readFully(header) }
            require(String(header, 0, 7, Charsets.US_ASCII) == "PMTiles")
            require((header[7].toInt() and 0xff) == 3)
            fun u64(offset: Int): Long {
                var value = 0L
                for (i in 7 downTo 0) {
                    value = (value shl 8) or (header[offset + i].toInt() and 0xff).toLong()
                }
                return value
            }
            rootOffset = u64(8); rootLength = u64(16)
            leafOffset = u64(40)
            tileOffset = u64(56)
            internalCompression = header[97].toInt() and 0xff
            tileCompression = header[98].toInt() and 0xff
            minZoom = (header[100].toInt() and 0xff).coerceIn(0, 24)
            maxZoom = (header[101].toInt() and 0xff).coerceIn(minZoom, 24)
            rootEntries = readDirectory(rootOffset, rootLength, internalCompression)
        }

        // Leaf directories are cached and entries binary
        // searched; the old code rescanned the root list and
        // re-read and re-decompressed the leaf directory for
        // every single tile, and opened the file twice per tile.
        private val leafCache = HashMap<Long, List<Entry>>()
        private var raf: RandomAccessFile? = null

        @Synchronized
        fun tile(zoom: Int, x: Int, y: Int): ByteArray? {
            val id = tileId(zoom, x, y)
            var entries = rootEntries
            while (true) {
                var lo = 0
                var hi = entries.size - 1
                var found: Entry? = null
                while (lo <= hi) {
                    val mid = (lo + hi) / 2
                    if (entries[mid].tileId <= id) {
                        found = entries[mid]
                        lo = mid + 1
                    } else hi = mid - 1
                }
                val entry = found ?: return null
                if (entry.runLength == 0L) {
                    entries = leafCache.getOrPut(entry.tileId) {
                        readDirectory(
                            leafOffset + entry.offset, entry.length,
                            internalCompression
                        )
                    }
                    continue
                }
                if (id >= entry.tileId + entry.runLength) return null
                val raw = readBytes(tileOffset + entry.offset, entry.length)
                return decompress(raw, tileCompression)
            }
        }

        private fun readDirectory(
            offset: Long, length: Long, compression: Int
        ): List<Entry> {
            val data = decompress(readBytes(offset, length), compression)
            val reader = ProtoReader(data)
            val count = reader.varint().toInt()
            val ids = LongArray(count)
            var last = 0L
            for (i in 0 until count) { last += reader.varint(); ids[i] = last }
            val runs = LongArray(count) { reader.varint() }
            val lengths = LongArray(count) { reader.varint() }
            val offsets = LongArray(count)
            for (i in 0 until count) {
                val value = reader.varint()
                offsets[i] = if (value == 0L && i > 0) {
                    offsets[i - 1] + lengths[i - 1]
                } else value - 1
            }
            return (0 until count).map { Entry(ids[it], offsets[it], lengths[it], runs[it]) }
        }

        private fun readBytes(offset: Long, length: Long): ByteArray {
            val bytes = ByteArray(length.toInt())
            val handle = raf ?: RandomAccessFile(file, "r").also { raf = it }
            handle.seek(offset)
            handle.readFully(bytes)
            return bytes
        }

        private fun decompress(data: ByteArray, compression: Int): ByteArray =
            when (compression) {
                1 -> data // none
                2 -> GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
                else -> data
            }

        /** PMTiles tile id: cumulative tiles before zoom + Hilbert curve. */
        internal fun tileId(zoom: Int, x: Int, y: Int): Long {
            var acc = 0L
            for (z in 0 until zoom) acc += (1L shl (2 * z))
            val n = 1 shl zoom
            var rx: Int
            var ry: Int
            var d = 0L
            var s = n / 2
            var xx = x
            var yy = y
            while (s > 0) {
                rx = if (xx and s != 0) 1 else 0
                ry = if (yy and s != 0) 1 else 0
                d += s.toLong() * s * ((3 * rx) xor ry)
                if (ry == 0) {
                    if (rx == 1) {
                        xx = s - 1 - (xx and (s - 1))
                        yy = s - 1 - (yy and (s - 1))
                    }
                    val tmp = xx; xx = yy; yy = tmp
                }
                s /= 2
            }
            return acc + d
        }
    }

    internal class ProtoReader(private val data: ByteArray) {
        private var pos = 0
        fun hasMore(): Boolean = pos < data.size
        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (pos < data.size) {
                val byte = data[pos++].toInt() and 0xff
                result = result or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
                if (shift > 63) break
            }
            return result
        }
        fun bytes(): ByteArray {
            val length = varint().toInt().coerceIn(0, data.size - pos)
            val out = data.copyOfRange(pos, pos + length)
            pos += length
            return out
        }
        fun string(): String = String(bytes(), Charsets.UTF_8)
        fun packedVarints(): List<Long> {
            val inner = ProtoReader(bytes())
            val out = mutableListOf<Long>()
            while (inner.hasMore()) out.add(inner.varint())
            return out
        }
        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos = min(data.size, pos + 8)
                2 -> { val length = varint().toInt(); pos = min(data.size, pos + length) }
                5 -> pos = min(data.size, pos + 4)
                else -> pos = data.size
            }
        }
    }
}
