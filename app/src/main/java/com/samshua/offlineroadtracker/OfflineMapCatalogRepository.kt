package com.samshua.offlineroadtracker

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class OfflineMapCatalogPackage(
    val layerType: String, val packageId: String, val version: String,
    val region: String, val url: String, val sha256: String,
    val dataUpdatedAt: String = version, val sourceReleases: List<String> = emptyList()
)

data class OfflineMapCountryBundle(
    val region: String, val bundleId: String, val version: String,
    val url: String, val sha256: String, val sizeBytes: Long
)

data class OfflineMapCatalog(
    val region: String, val packages: List<OfflineMapCatalogPackage>,
    val publishedAt: String = "",
    val countryBundle: OfflineMapCountryBundle? = null
)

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
                val sources = item.optJSONArray("sourceReleases")
                val sourceReleases = sources?.let { array ->
                    (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
                } ?: emptyList()
                val pack = OfflineMapCatalogPackage(
                    layer, item.getString("packageId"), item.getString("version"),
                    item.getString("region"), url, hash,
                    item.optString("dataUpdatedAt", item.getString("version")), sourceReleases
                )
                require(pack.region == region) { "منطقة الحزمة لا تطابق الفهرس" }
                require(pack.packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) {
                    "معرّف حزمة غير صالح"
                }
                require(pack.version.isNotBlank()) { "إصدار الحزمة مفقود" }
                require(pack.dataUpdatedAt.isNotBlank()) { "تاريخ بيانات الحزمة مفقود" }
                pack
            }
            require(packages.map { it.layerType }.distinct().size == packages.size) {
                "الفهرس يحتوي أكثر من حزمة للطبقة نفسها"
            }
            val bundleJson = root.optJSONObject("countryBundle")
            val countryBundle = bundleJson?.let { bundle ->
                val bundleUrl = bundle.getString("url")
                val bundleHash = bundle.getString("sha256").lowercase()
                val bundleRegion = bundle.getString("region")
                val sizeBytes = bundle.optLong("sizeBytes", -1L)
                require(bundleRegion == region && bundle.getString("bundleId").isNotBlank() &&
                    bundle.getString("version").isNotBlank() &&
                    bundleUrl.startsWith("https://", ignoreCase = true) &&
                    URL(bundleUrl).userInfo == null &&
                    bundleHash.matches(Regex("[a-f0-9]{64}")) &&
                    sizeBytes in 1..(8L * 1024 * 1024 * 1024)) {
                    "بيانات حزمة الدولة المنشورة غير صالحة"
                }
                OfflineMapCountryBundle(bundleRegion, bundle.getString("bundleId"),
                    bundle.getString("version"), bundleUrl, bundleHash, sizeBytes)
            }
            return OfflineMapCatalog(region, packages, root.optString("generatedAt"), countryBundle)
        } finally {
            connection.disconnect()
        }
    }
}

/** Order only numeric dotted releases; never guess that an unknown format is newer. */
internal fun isPublishedMapPackageNewer(
    published: OfflineMapCatalogPackage,
    installed: InstalledOfflineMapPackage
): Boolean {
    if (published.layerType != installed.layerType || published.region != installed.region ||
        published.packageId != installed.packageId || published.version == installed.version) return false
    val candidate = Regex("^\\d+(?:\\.\\d+){1,3}$")
    if (!candidate.matches(published.version) || !candidate.matches(installed.version)) return false
    val newer = published.version.split('.').mapNotNull { it.toLongOrNull() }
    val current = installed.version.split('.').mapNotNull { it.toLongOrNull() }
    for (index in 0 until maxOf(newer.size, current.size)) {
        val a = newer.getOrElse(index) { 0L }
        val b = current.getOrElse(index) { 0L }
        if (a != b) return a > b
    }
    return false
}
