package com.samshua.offlineroadtracker

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class OfflineMapCatalogPackage(
    val layerType: String, val packageId: String, val version: String,
    val region: String, val url: String, val sha256: String
)

data class OfflineMapCatalog(val region: String, val packages: List<OfflineMapCatalogPackage>)

/** Fetches only the repository published, checksum-pinned offline map catalog. */
object OfflineMapCatalogRepository {
    private const val CATALOG_URL =
        "https://github.com/samshua284-gif/Offline-Road-Tracker/releases/download/oman-offline-data/oman-offline-map-catalog.json"
    private const val MAX_CATALOG_BYTES = 1024 * 1024
    private val supportedLayers = setOf("road", "satellite", "hybrid", "terrain")

    fun fetchPublished(): OfflineMapCatalog {
        val connection = (URL(CATALOG_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "OfflineRoadTracker/1.0")
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "HTTP " + connection.responseCode + " عند قراءة فهرس الخرائط"
            }
            check(connection.url.protocol.equals("https", ignoreCase = true)) {
                "عنوان فهرس الخرائط النهائي ليس HTTPS"
            }
            require(connection.contentLengthLong in -1..MAX_CATALOG_BYTES.toLong()) {
                "حجم فهرس الخرائط يتجاوز الحد المسموح"
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_CATALOG_BYTES) { "فهرس الخرائط أكبر من 1 MiB" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val root = JSONObject(String(bytes, Charsets.UTF_8))
            require(root.optInt("schemaVersion", -1) == 1) { "مخطط فهرس الخرائط غير مدعوم" }
            val region = root.getString("region")
            require(region == "OM") { "الفهرس المنشور ليس فهرس عُمان" }
            val items = root.getJSONArray("packages")
            val packages = (0 until items.length()).map { index ->
                val item = items.getJSONObject(index)
                val layer = item.getString("layerType")
                val url = item.getString("url")
                val hash = item.getString("sha256").lowercase()
                require(layer in supportedLayers) { "نوع طبقة غير مدعوم: " + layer }
                require(url.startsWith("https://", ignoreCase = true) && URL(url).userInfo == null) {
                    "رابط تنزيل غير آمن للطبقة " + layer
                }
                require(hash.matches(Regex("[a-f0-9]{64}"))) { "بصمة SHA-256 غير صالحة للطبقة " + layer }
                val pack = OfflineMapCatalogPackage(
                    layer, item.getString("packageId"), item.getString("version"),
                    item.getString("region"), url, hash
                )
                require(pack.region == region) { "منطقة الحزمة لا تطابق الفهرس" }
                require(pack.packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) {
                    "معرّف حزمة غير صالح"
                }
                require(pack.version.isNotBlank()) { "إصدار الحزمة مفقود" }
                pack
            }
            require(packages.map { it.layerType }.distinct().size == packages.size) {
                "الفهرس يحتوي أكثر من حزمة للطبقة نفسها"
            }
            return OfflineMapCatalog(region, packages)
        } finally {
            connection.disconnect()
        }
    }
}
