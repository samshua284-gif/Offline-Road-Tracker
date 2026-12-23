package com.samshua.offlineroadtracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

internal data class InstalledOfflineMapPackage(
    val packageId: String, val version: String, val region: String,
    val layerType: String, val assetCount: Int, val attribution: List<String>
)

internal class OfflineMapPackageManager(context: Context) {
    private val root = File(context.applicationContext.filesDir, "offline-map-packages")

    @Synchronized
    fun listInstalled(): List<InstalledOfflineMapPackage> {
        recoverInterruptedInstall()
        return root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { dir -> runCatching {
                summary(JSONObject(File(dir, "manifest.json").readText(Charsets.UTF_8)))
            }.getOrNull() }?.sortedBy { it.packageId } ?: emptyList()
    }

    @Synchronized
    fun importPackage(input: InputStream): InstalledOfflineMapPackage {
        if (!root.exists()) require(root.mkdirs()) { "تعذر إنشاء مجلد الحزم" }
        require(root.isDirectory) { "مسار الحزم غير صالح" }
        val staging = File(root, ".staging-" + UUID.randomUUID())
        require(staging.mkdir()) { "تعذر تجهيز مساحة مؤقتة" }
        var backup: File? = null
        var target: File? = null
        try {
            val names = mutableSetOf<String>()
            var manifestBytes: ByteArray? = null
            var total = 0L
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && names.add(entry.name)) { "مجلد أو ملف مكرر داخل الحزمة" }
                    if (entry.name == "manifest.json") {
                        val bytes = readBounded(zip, MAX_MANIFEST)
                        manifestBytes = bytes
                        File(staging, "manifest.json").writeBytes(bytes)
                    } else {
                        require(entry.name.matches(Regex("assets/[A-Za-z0-9._-]+\\.pmtiles"))) {
                            "اسم ملف غير مسموح داخل الحزمة"
                        }
                        total += copyBounded(zip, File(staging, entry.name.substringAfter('/')), MAX_ASSET)
                        require(total <= MAX_PACKAGE) { "الحزمة تتجاوز الحجم الإجمالي المسموح" }
                    }
                    zip.closeEntry()
                }
            }
            val manifest = JSONObject(String(manifestBytes ?: throw IllegalArgumentException("manifest.json مفقود"), Charsets.UTF_8))
            val installed = validate(manifest, staging)
            val listedFiles = (0 until manifest.getJSONArray("assets").length()).map {
                manifest.getJSONArray("assets").getJSONObject(it).getString("file")
            }.toSet()
            val extractedFiles = staging.listFiles()?.filter { it.name.endsWith(".pmtiles") }?.map { it.name }?.toSet() ?: emptySet()
            require(listedFiles == extractedFiles) { "ملفات الحزمة لا تطابق قائمة manifest" }

            target = File(root, installed.packageId)
            if (target.exists()) {
                backup = File(root, ".backup-" + UUID.randomUUID())
                require(target.renameTo(backup)) { "تعذر حفظ النسخة السابقة" }
            }
            if (!staging.renameTo(target)) throw IllegalStateException("تعذر تفعيل الحزمة الجديدة")
            backup?.deleteRecursively()
            return installed
        } catch (error: Exception) {
            staging.deleteRecursively()
            val previous = backup
            val destination = target
            if (previous != null && previous.exists() && destination != null && !destination.exists()) {
                previous.renameTo(destination)
            }
            throw error
        }
    }

    private fun recoverInterruptedInstall() {
        if (!root.isDirectory) return
        root.listFiles()?.filter { it.isDirectory }?.forEach { directory ->
            when {
                directory.name.startsWith(".staging-") -> directory.deleteRecursively()
                directory.name.startsWith(".backup-") -> {
                    val packageId = runCatching {
                        JSONObject(File(directory, "manifest.json").readText(Charsets.UTF_8))
                            .getString("packageId")
                    }.getOrNull()
                    if (packageId != null && packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) {
                        val target = File(root, packageId)
                        if (!target.exists()) directory.renameTo(target) else directory.deleteRecursively()
                    } else directory.deleteRecursively()
                }
            }
        }
    }

    fun findAssets(packageId: String): Map<String, File> {
        if (!packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) return emptyMap()
        val directory = File(root, packageId).canonicalFile
        if (!directory.isDirectory || !directory.path.startsWith(root.canonicalPath + File.separator)) return emptyMap()
        return runCatching {
            val manifest = JSONObject(File(directory, "manifest.json").readText(Charsets.UTF_8))
            val assets = manifest.getJSONArray("assets")
            (0 until assets.length()).mapNotNull { index ->
                val item = assets.getJSONObject(index)
                val name = item.getString("file")
                if (!name.matches(Regex("[A-Za-z0-9._-]+\\.pmtiles"))) return@mapNotNull null
                val file = File(directory, name).canonicalFile
                if (file.isFile && file.path.startsWith(directory.path + File.separator)) {
                    item.getString("role") to file
                } else null
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    @Synchronized
    fun buildOfflineStyleJson(packageId: String): String? {
        if (!packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) return null
        val directory = File(root, packageId).canonicalFile
        if (!directory.isDirectory || !directory.path.startsWith(root.canonicalPath + File.separator)) return null
        return runCatching {
            val manifest = JSONObject(File(directory, "manifest.json").readText(Charsets.UTF_8))
            val installed = validate(manifest, directory)
            require(installed.packageId == packageId) { "معرّف الحزمة لا يطابق مجلدها" }
            val assets = manifest.getJSONArray("assets")
            val orderedAssets = (0 until assets.length()).map { assets.getJSONObject(it) }
                .sortedBy { if (it.optString("role") == "raster") 0 else 1 }
            val sources = JSONObject()
            val layers = JSONArray()
            for (asset in orderedAssets) {
                val role = asset.getString("role")
                val fileName = asset.getString("file")
                val file = File(directory, fileName).canonicalFile
                require(file.isFile && file.path.startsWith(directory.path + File.separator)) {
                    "ملف الخريطة غير موجود داخل الحزمة"
                }
                val sourceId = "offline-" + role
                val source = JSONObject()
                    .put("type", role)
                    .put("url", "pmtiles://file://" + file.absolutePath)
                    .put("attribution", manifest.optJSONArray("sources")?.let { sourceArray ->
                        (0 until sourceArray.length()).mapNotNull { sourceIndex ->
                            sourceArray.optJSONObject(sourceIndex)?.optString("attribution")
                        }.filter { it.isNotBlank() }.distinct().joinToString(" • ")
                    } ?: "")
                if (role == "raster" || role == "raster-dem") source.put("tileSize", 256)
                if (role == "raster-dem") source.put("encoding", asset.getString("encoding"))
                sources.put(sourceId, source)

                when (role) {
                    "raster" -> layers.put(
                        JSONObject().put("id", "offline-raster-layer").put("type", "raster")
                            .put("source", sourceId)
                            .put("paint", JSONObject().put("raster-opacity", 1.0))
                    )
                    "vector" -> layers.put(
                        JSONObject().put("id", "offline-vector-lines").put("type", "line")
                            .put("source", sourceId).put("source-layer", asset.getString("sourceLayer"))
                            .put("paint", JSONObject()
                                .put("line-color", "#D18B36")
                                .put("line-width", 2.0)
                                .put("line-opacity", 0.95))
                    )
                    "raster-dem" -> layers.put(
                        JSONObject().put("id", "offline-terrain-hillshade").put("type", "hillshade")
                            .put("source", sourceId)
                            .put("paint", JSONObject().put("hillshade-exaggeration", 0.45))
                    )
                }
            }
            JSONObject().put("version", 8)
                .put("name", "Offline ${installed.layerType} • ${installed.region}")
                .put("sources", sources)
                .put("layers", layers)
                .toString()
        }.getOrNull()
    }

    private fun validate(manifest: JSONObject, dir: File): InstalledOfflineMapPackage {
        require(manifest.optInt("packageSchemaVersion", -1) == 1) { "إصدار الحزمة غير مدعوم" }
        val id = manifest.optString("packageId").trim()
        require(id.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) { "معرّف الحزمة غير صالح" }
        val version = manifest.optString("version").trim()
        val region = manifest.optString("region").trim()
        require(version.isNotBlank() && region.isNotBlank()) { "الإصدار أو المنطقة غير محدد" }
        val type = manifest.optString("layerType")
        require(type in setOf("road", "satellite", "hybrid", "terrain")) { "نوع الخريطة غير معتمد" }

        val sources = manifest.optJSONArray("sources") ?: throw IllegalArgumentException("مصادر البيانات مفقودة")
        require(sources.length() in 1..50) { "عدد المصادر غير صالح" }
        val sourceIds = mutableSetOf<String>()
        val attributions = mutableListOf<String>()
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            val sourceId = source.optString("id").trim()
            require(sourceId.isNotBlank() && sourceIds.add(sourceId)) { "معرّف مصدر مفقود أو مكرر" }
            listOf("name", "url", "release", "license", "attribution").forEach { key ->
                require(source.optString(key).isNotBlank()) { "بيانات المصدر $sourceId ناقصة: $key" }
            }
            require(source.optString("url").startsWith("https://", true)) { "رابط المصدر يجب أن يستخدم HTTPS" }
            attributions += source.optString("attribution")
        }

        val assets = manifest.optJSONArray("assets") ?: throw IllegalArgumentException("قائمة الملفات مفقودة")
        require(assets.length() in 1..4) { "عدد ملفات الخرائط غير صالح" }
        val roles = mutableSetOf<String>()
        val files = mutableSetOf<String>()
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val fileName = asset.optString("file").trim()
            val role = asset.optString("role").trim()
            require(fileName.matches(Regex("[A-Za-z0-9._-]+\\.pmtiles")) && files.add(fileName)) {
                "اسم ملف PMTiles غير صالح أو مكرر"
            }
            require(role in setOf("vector", "raster", "raster-dem") && roles.add(role)) {
                "دور ملف الخريطة غير صالح أو مكرر"
            }
            if (role == "vector") {
                require(asset.optString("sourceLayer").isNotBlank()) {
                    "ملف المتجهات يحتاج اسم sourceLayer الفعلي الموجود داخل PMTiles"
                }
            }
            if (role == "raster-dem") {
                require(asset.optString("encoding") in setOf("mapbox", "terrarium")) {
                    "ملف الارتفاع يحتاج encoding من نوع mapbox أو terrarium"
                }
            }
            require(asset.optString("sourceId") in sourceIds) { "مصدر ملف الخريطة غير معروف" }
            val hash = asset.optString("sha256").lowercase(java.util.Locale.ROOT)
            require(hash.matches(Regex("[a-f0-9]{64}"))) { "بصمة SHA-256 غير صالحة" }
            val file = File(dir, fileName)
            require(file.isFile && file.length() >= HEADER_SIZE) { "ملف الخريطة مفقود أو تالف: $fileName" }
            require(sha256(file) == hash) { "فشل التحقق من بصمة الملف: $fileName" }
            validateHeader(file, role)
        }
        when (type) {
            "road" -> require(roles == setOf("vector")) { "حزمة الطرق تتطلب ملف MVT متجهاً" }
            "satellite" -> require(roles == setOf("raster")) { "حزمة الأقمار الصناعية تتطلب ملفاً نقطياً" }
            "hybrid" -> require(roles.containsAll(setOf("vector", "raster"))) { "حزمة Hybrid تتطلب صوراً وبيانات طرق متجهة" }
            "terrain" -> require(roles == setOf("raster-dem")) { "حزمة Terrain تتطلب بيانات ارتفاع raster-dem" }
        }
        return InstalledOfflineMapPackage(id, version, region, type, assets.length(), attributions.distinct())
    }

    private fun validateHeader(file: File, role: String) {
        val header = ByteArray(HEADER_SIZE)
        DataInputStream(FileInputStream(file)).use { it.readFully(header) }
        require(String(header, 0, 7, Charsets.US_ASCII) == "PMTiles" && (header[7].toInt() and 0xff) == 3) {
            "الملف ليس PMTiles v3 صالحاً"
        }
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val rootOffset = b.getLong(8); val rootLength = b.getLong(16)
        val metaOffset = b.getLong(24); val metaLength = b.getLong(32)
        val leafOffset = b.getLong(40); val leafLength = b.getLong(48)
        val tileOffset = b.getLong(56); val tileLength = b.getLong(64)
        val fileLength = file.length()
        require(rootOffset >= HEADER_SIZE && rootOffset <= fileLength &&
            rootLength > 0 && rootLength <= fileLength - rootOffset &&
            metaOffset >= rootOffset + rootLength && metaOffset <= fileLength &&
            metaLength > 0 && metaLength <= fileLength - metaOffset &&
            leafOffset >= metaOffset + metaLength && leafOffset <= fileLength &&
            leafLength >= 0 && leafLength <= fileLength - leafOffset &&
            tileOffset >= leafOffset + leafLength && tileOffset <= fileLength &&
            tileLength >= 0 && tileLength <= fileLength - tileOffset && b.getLong(72) > 0) {
            "ترويسة PMTiles تحتوي نطاقات غير صالحة"
        }
        val tileType = header[99].toInt() and 0xff
        if (role == "vector") require(tileType == 1) { "ملف الطرق ليس MVT" }
        else require(tileType in 2..5) { "نوع بلاطات الصور غير مدعوم" }
    }

    private fun summary(json: JSONObject): InstalledOfflineMapPackage {
        val sources = json.optJSONArray("sources") ?: JSONArray()
        val attribution = (0 until sources.length()).mapNotNull {
            sources.optJSONObject(it)?.optString("attribution")?.takeIf(String::isNotBlank)
        }
        return InstalledOfflineMapPackage(
            json.getString("packageId"), json.getString("version"), json.getString("region"),
            json.getString("layerType"), json.optJSONArray("assets")?.length() ?: 0, attribution
        )
    }

    private fun readBounded(input: InputStream, max: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer); if (n < 0) break
            require(out.size().toLong() + n <= max) { "manifest أكبر من الحد المسموح" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun copyBounded(input: InputStream, file: File, max: Long): Long {
        var count = 0L
        FileOutputStream(file).use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                count += n; require(count <= max) { "ملف الخريطة أكبر من الحد المسموح" }
                out.write(buffer, 0, n)
            }
            out.fd.sync()
        }
        return count
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer); if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val HEADER_SIZE = 127
        private const val MAX_MANIFEST = 1024L * 1024
        private const val MAX_ASSET = 1024L * 1024 * 1024
        private const val MAX_PACKAGE = 2L * 1024 * 1024 * 1024
    }
}
