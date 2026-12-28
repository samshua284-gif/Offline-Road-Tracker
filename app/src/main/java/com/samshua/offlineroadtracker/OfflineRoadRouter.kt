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

internal data class RoadRoute(
    val points: List<RoutePoint>,
    val distanceMeters: Double,
    val turns: List<RoadRouteTurn>,
    val startRoadName: String,
    // Hilal's preference: street first; only when no street route
    // exists may a mapped dirt/track/path shortcut be used, and
    // it is labelled plainly as نوع الطريق ترابي/مختصر.
    val dirtShortcut: Boolean = false,
    val dirtMeters: Double = 0.0
)

internal object OfflineRoadRouter {

    /** Locate the installed road pack's roads PMTiles, if present. */
    fun findRoadsPmtiles(filesDir: File): File? {
        val root = File(filesDir, "offline-map-packages")
        val dirs = root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?: return null
        for (dir in dirs) {
            val manifest = File(dir, "manifest.json")
            if (!manifest.isFile) continue
            val text = runCatching { manifest.readText(Charsets.UTF_8) }.getOrNull()
                ?: continue
            if (!text.contains("\"layerType\"") || !text.contains("road")) continue
            // The roads asset is the one whose source layer is roads.
            val direct = File(dir, "oman-roads.pmtiles")
            if (direct.isFile && text.contains("\"roads\"")) return direct
            dir.listFiles()?.filter { it.isFile && it.name.endsWith(".pmtiles") }
                ?.forEach { file ->
                    if (file.name.contains("road", ignoreCase = true)) return file
                }
        }
        return null
    }

    fun route(
        filesDir: File,
        from: RoutePoint,
        to: RoutePoint
    ): RoadRoute? {
        val file = findRoadsPmtiles(filesDir) ?: return null
        return runCatching { routeFromPmtiles(file, from, to) }.getOrNull()
    }

    internal fun routeFromPmtiles(
        file: File,
        from: RoutePoint,
        to: RoutePoint
    ): RoadRoute? {
        val pmtiles = PmtilesReader(file)
        val straight = distanceMeters(from, to)
        // Corridor zoom: deep enough for street geometry, shallow
        // enough that a long route does not decode half of Oman.
        val wantedZoom = when {
            straight <= 4_000.0 -> 15
            straight <= 15_000.0 -> 14
            straight <= 40_000.0 -> 13
            straight <= 120_000.0 -> 12
            straight <= 300_000.0 -> 11
            else -> 10
        }
        val zoom = wantedZoom.coerceIn(pmtiles.minZoom, pmtiles.maxZoom)
        val padDegrees = max(0.02, straight / 111_000.0 * 0.35)
        val minLat = min(from.latitude, to.latitude) - padDegrees
        val maxLat = max(from.latitude, to.latitude) + padDegrees
        val minLon = min(from.longitude, to.longitude) - padDegrees
        val maxLon = max(from.longitude, to.longitude) + padDegrees
        val x0 = lonToTileX(minLon, zoom)
        val x1 = lonToTileX(maxLon, zoom)
        val y0 = latToTileY(maxLat, zoom)
        val y1 = latToTileY(minLat, zoom)
        if ((x1 - x0 + 1).toLong() * (y1 - y0 + 1).toLong() > 6_000L) return null

        val graph = RoadGraph()
        var tilesRead = 0
        for (x in x0..x1) {
            for (y in y0..y1) {
                val tile = pmtiles.tile(zoom, x, y) ?: continue
                tilesRead++
                decodeRoadsLayer(tile, zoom, x, y, graph)
            }
        }
        if (tilesRead == 0 || graph.nodeCount == 0) return null
        return graph.shortestPath(from, to, allowDirt = false)
            ?: graph.shortestPath(from, to, allowDirt = true)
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
        tile: ByteArray, zoom: Int, tileX: Int, tileY: Int, graph: RoadGraph
    ) {
        val reader = ProtoReader(tile)
        while (reader.hasMore()) {
            val tag = reader.varint()
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (field == 3 && wire == 2) {
                decodeLayer(reader.bytes(), zoom, tileX, tileY, graph)
            } else {
                reader.skip(wire)
            }
        }
    }

    private fun decodeLayer(
        bytes: ByteArray, zoom: Int, tileX: Int, tileY: Int, graph: RoadGraph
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
            decodeFeature(feature, keys, values, zoom, tileX, tileY, extent, graph)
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
        graph: RoadGraph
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
            if (key != null && value != null) props[key] = value
            i += 2
        }
        // Not routable on foot/by car: construction and proposed
        // ways are not real streets yet.
        val highway = props["highway"].orEmpty()
        if (highway == "construction" || highway == "proposed") return
        // Dirt/track/path classification from the source itself:
        // track/path ways, unpaved surfaces and tracktype grades
        // are dirt shortcuts, never presented as streets.
        val surface = props["surface"].orEmpty().lowercase()
        val dirt = highway in setOf(
            "track", "path", "footway", "cycleway", "bridleway", "steps"
        ) || surface in setOf(
            "unpaved", "dirt", "gravel", "sand", "ground", "earth",
            "compacted", "fine_gravel", "pebblestone"
        ) || props.containsKey("tracktype")
        val roadName = props["name_ar"]?.takeIf { it.isNotBlank() }
            ?: props["name"]?.takeIf { it.isNotBlank() }
            ?: props["name_en"].orEmpty()

        var x = 0L
        var y = 0L
        var index = 0
        var current = mutableListOf<RoutePoint>()
        fun flush() {
            if (current.size >= 2) graph.addPath(current, roadName, dirt)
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
        private data class Edge(val to: Int, val meters: Double, val roadName: String, val dirt: Boolean)

        private val nodes = mutableListOf<RoutePoint>()
        private val nodeIds = HashMap<Long, Int>()
        private val edges = mutableListOf<MutableList<Edge>>()
        val nodeCount: Int get() = nodes.size

        // Snap to about 20 m so clipped tile-edge endpoints and
        // near-identical junctions join into one node.
        private fun nodeFor(point: RoutePoint): Int {
            val latCell = Math.round(point.latitude / 0.00018)
            val lonCell = Math.round(point.longitude / 0.00018)
            val key = (latCell shl 32) or (lonCell and 0xffffffffL)
            return nodeIds.getOrPut(key) {
                nodes.add(point)
                edges.add(mutableListOf())
                nodes.lastIndex
            }
        }

        fun addPath(points: List<RoutePoint>, roadName: String, dirt: Boolean = false) {
            var previousId = -1
            var previousPoint: RoutePoint? = null
            for (point in points) {
                val id = nodeFor(point)
                if (previousId >= 0 && previousPoint != null && id != previousId) {
                    val meters = distanceMeters(previousPoint, point)
                    if (meters > 0.5) {
                        edges[previousId].add(Edge(id, meters, roadName, dirt))
                        edges[id].add(Edge(previousId, meters, roadName, dirt))
                    }
                }
                previousId = id
                previousPoint = point
            }
        }

        fun shortestPath(from: RoutePoint, to: RoutePoint, allowDirt: Boolean = true): RoadRoute? {
            val start = nearestNode(from, 2_500.0) ?: return null
            val goal = nearestNode(to, 2_500.0) ?: return null
            if (start == goal) return null
            val dist = DoubleArray(nodes.size) { Double.POSITIVE_INFINITY }
            val prevNode = IntArray(nodes.size) { -1 }
            val prevName = arrayOfNulls<String>(nodes.size)
            val prevDirt = BooleanArray(nodes.size)
            val closed = BooleanArray(nodes.size)
            val open = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
            dist[start] = 0.0
            open.add(distanceMeters(nodes[start], nodes[goal]) to start)
            while (open.isNotEmpty()) {
                val (_, current) = open.poll() ?: break
                if (closed[current]) continue
                closed[current] = true
                if (current == goal) break
                for (edge in edges[current]) {
                    if (edge.dirt && !allowDirt) continue
                    val candidate = dist[current] + edge.meters
                    if (candidate < dist[edge.to]) {
                        dist[edge.to] = candidate
                        prevNode[edge.to] = current
                        prevName[edge.to] = edge.roadName
                        prevDirt[edge.to] = edge.dirt
                        open.add(
                            candidate + distanceMeters(nodes[edge.to], nodes[goal])
                                to edge.to
                        )
                    }
                }
            }
            if (!dist[goal].isFinite()) return null
            val ids = mutableListOf<Int>()
            var cursor = goal
            while (cursor != -1) {
                ids.add(cursor)
                if (cursor == start) break
                cursor = prevNode[cursor]
            }
            if (ids.last() != start) return null
            ids.reverse()
            val points = mutableListOf<RoutePoint>()
            points.add(from)
            ids.forEach { points.add(nodes[it]) }
            points.add(to)
            val names = ids.drop(1).map { prevName[it].orEmpty() }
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
                if (abs(angle) >= 30.0 || (nameHere.isNotBlank() && nameHere != nameBefore)) {
                    turns.add(RoadRouteTurn(i, angle, nameHere))
                }
            }
            var dirtMeters = 0.0
            ids.drop(1).forEach { id ->
                if (prevDirt[id]) {
                    val before = prevNode[id]
                    if (before >= 0) {
                        dirtMeters += distanceMeters(nodes[before], nodes[id])
                    }
                }
            }
            return RoadRoute(
                points = points,
                distanceMeters = total,
                turns = turns,
                startRoadName = names.firstOrNull { it.isNotBlank() }.orEmpty(),
                dirtShortcut = dirtMeters > 0.0,
                dirtMeters = dirtMeters
            )
        }

        private fun nearestNode(point: RoutePoint, maxMeters: Double): Int? {
            var best: Int? = null
            var bestDistance = maxMeters
            nodes.forEachIndexed { index, node ->
                if (abs(node.latitude - point.latitude) > 0.03) return@forEachIndexed
                if (abs(node.longitude - point.longitude) > 0.03) return@forEachIndexed
                val d = distanceMeters(point, node)
                if (d < bestDistance) {
                    bestDistance = d
                    best = index
                }
            }
            return best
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

        fun tile(zoom: Int, x: Int, y: Int): ByteArray? {
            val id = tileId(zoom, x, y)
            var entries = rootEntries
            var base = tileOffset
            while (true) {
                val entry = entries.lastOrNull { it.tileId <= id } ?: return null
                if (entry.runLength == 0L) {
                    // Leaf directory.
                    entries = readDirectory(
                        leafOffset + entry.offset, entry.length, internalCompression
                    )
                    base = tileOffset
                    continue
                }
                if (id >= entry.tileId + entry.runLength) return null
                val raw = readBytes(base + entry.offset, entry.length)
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
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                raf.readFully(bytes)
            }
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
