package com.samshua.offlineroadtracker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.net.URL
import java.util.zip.ZipInputStream
import java.util.zip.ZipFile

internal data class InstalledOfflineMapPackage(
    val packageId: String, val version: String, val region: String,
    val layerType: String, val assetCount: Int, val attribution: List<String>,
    val dataUpdatedAt: String = version, val sourceReleases: List<String> = emptyList()
)

// Bump when built-in label rules change, so a style saved by an
// older app version (which may still draw قنات) is never restored.
internal const val MAP_LABEL_RULES_VERSION = 233

// Per-launch stamp for label resource URLs. Field report
// 2026-12-31: labels draw on the first open after an update,
// then vanish after closing and reopening the same version.
// An update changes every versioned glyph/font/labels URL, so
// MapLibre fetches them fresh; a reopen repeats the exact
// URLs, and its ambient resource cache can then serve the
// previous session's failed/empty glyph and labels responses
// for the whole session (the watchdog heal rebuilt the same
// URLs, so it never recovered). A cheap symlink per launch
// gives fresh URLs every open without copying any bytes.
internal object LabelLaunchStamp {
    val value: String =
        System.currentTimeMillis().toString(36) + "-" +
            (System.nanoTime() and 0xffff).toString(36)
}

internal fun labelLaunchSymlink(link: File, target: File): File {
    return runCatching {
        if (link.exists() || java.nio.file.Files.isSymbolicLink(link.toPath())) {
            link.delete()
        }
        android.system.Os.symlink(target.absolutePath, link.absolutePath)
        link
    }.getOrDefault(target)
}

internal class OfflineMapPackageManager(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "offline-map-packages")
    // Built layer styles are cached so switching layers does not
    // re-read manifests, rebuild the road overlay and re-parse the
    // whole style on every tap (field report: switching delayed a
    // little). The key carries every installed pack id and version,
    // so a pack update can never serve a stale style.
    private val styleCache = ConcurrentHashMap<String, String>()
    // One lock per style key, never one lock for every layer:
    // background prewarming of one layer used to hold the package
    // lock for its whole build, so Hilal's tap on another layer
    // queued behind it and the map hung, then opened (field
    // report). Different layers now build in parallel; the same
    // layer still builds once.
    private val styleBuildLocks = ConcurrentHashMap<String, Any>()
    private fun rememberBaseStyle(key: String, json: String) {
        styleCache[key] = json
        // One base style in heap only: MainActivity already keeps
        // transformed styles and a disk cache, so retaining all
        // four base styles duplicated every layer (startup OOM).
        styleCache.keys.filter { it != key }.forEach { styleCache.remove(it) }
    }
    @Volatile private var glyphsDirectoryCache: File? = null
    @Volatile private var bundledGlyphsVerifiedDir: File? = null
    // One extraction at a time, process-wide: parallel layer
    // builds used to decode the bundled glyphs into the same
    // tmp files at once, interleaving writes into a corrupt
    // .pbf that still passed the size check, so every label
    // silently vanished (field report after routing).
    private val glyphsExtractionLock: Any
        get() = GLYPHS_LOCKS.computeIfAbsent(root.canonicalPath) { Any() }
    @Volatile private var worldBaseFile: File? = null
    @Volatile private var missingRoadsFile: File? = null

    // The world base is referenced as a local file, never inlined
    // into every layer style: inlining put ~223 KB of GeoJSON into
    // each style (twice in satellite/hybrid/terrain through the
    // road overlay copy), and MapLibre re-parsed all of it on
    // every layer switch (Hilal: switching is delayed). The file
    // is copied once from the bundled asset; the style then only
    // carries its path.
    private fun worldBaseData(): Any? = runCatching {
        val file = worldBaseFile ?: run {
            val target = File(appContext.filesDir, "world-base.geojson")
            val assetLength = runCatching {
                appContext.assets.openFd("world-base.geojson").use { it.length }
            }.getOrDefault(-1L)
            if (!target.isFile || target.length() != assetLength) {
                val tmp = File(appContext.filesDir, "world-base.geojson.tmp")
                // Streamed copy, never the whole asset in heap.
                appContext.assets.open("world-base.geojson").use { input ->
                    tmp.outputStream().buffered().use { input.copyTo(it) }
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true); tmp.delete()
                }
            }
            target.also { worldBaseFile = it }
        }
        "file://" + file.absolutePath
    }.getOrNull()

    // Missing main/secondary Oman roads supplement: real OpenStreetMap
    // geometry/names from the Geofabrik GCC extract retrieved
    // 2027-01-01, clipped to the geoBoundaries Oman ADM0 polygon and
    // deduplicated by OSM way ID against the installed HOT Oman roads
    // source (2026-11-04). 734 segments absent from that source:
    // motorway/trunk/primary/secondary/tertiary and their links.
    // Bundled in the app so they appear offline in all four layers
    // with no pack re-download; no road is invented.
    private fun missingRoadsData(): Any? = runCatching {
        val file = missingRoadsFile ?: run {
            val target = File(appContext.filesDir, "oman-missing-roads.geojson")
            val assetLength = runCatching {
                appContext.assets.openFd("oman-missing-roads.geojson").use { it.length }
            }.getOrDefault(-1L)
            if (!target.isFile || target.length() != assetLength) {
                val tmp = File(appContext.filesDir, "oman-missing-roads.geojson.tmp")
                appContext.assets.open("oman-missing-roads.geojson").use { input ->
                    tmp.outputStream().buffered().use { input.copyTo(it) }
                }
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true); tmp.delete()
                }
            }
            target.also { missingRoadsFile = it }
        }
        "file://" + file.absolutePath
    }.getOrNull()

    private fun missingRoadLayers(): List<JSONObject> {
        fun expr(vararg values: Any): JSONArray {
            val out = JSONArray(); values.forEach { out.put(it) }; return out
        }
        val width = expr("match", expr("get", "highway"),
            "motorway", 4.6, "motorway_link", 3.5,
            "trunk", 4.0, "trunk_link", 3.2,
            "primary", 3.5, "primary_link", 2.8,
            "secondary", 2.8, "secondary_link", 2.4,
            "tertiary", 2.2, "tertiary_link", 1.9, 2.2)
        val color = expr("match", expr("get", "highway"),
            "motorway", "#D66A45", "motorway_link", "#D98A68",
            "trunk", "#E39A52", "trunk_link", "#E5B078",
            "primary", "#E7B85C", "primary_link", "#EBCB82",
            "secondary", "#F0D99A", "secondary_link", "#F2E2B8",
            "tertiary", "#F5E8C8", "tertiary_link", "#F5E8C8", "#F5E8C8")
        val name = expr("coalesce",
            expr("get", "name_ar"), expr("get", "name"),
            expr("get", "name_en"), expr("get", "ref"), "")
        return listOf(
            JSONObject().put("id", "oman-missing-road-casing")
                .put("type", "line").put("source", "oman-missing-roads")
                .put("minzoom", 6.0)
                .put("layout", JSONObject().put("line-cap", "round")
                    .put("line-join", "round"))
                .put("paint", JSONObject().put("line-color", "#B8B2A6")
                    .put("line-width", expr("+", width, 1.65))
                    .put("line-opacity", 0.82)),
            JSONObject().put("id", "oman-missing-road-lines")
                .put("type", "line").put("source", "oman-missing-roads")
                .put("minzoom", 6.0)
                .put("layout", JSONObject().put("line-cap", "round")
                    .put("line-join", "round"))
                .put("paint", JSONObject().put("line-color", color)
                    .put("line-width", width).put("line-opacity", 1.0)),
            JSONObject().put("id", "oman-missing-road-names")
                .put("type", "symbol").put("source", "oman-missing-roads")
                .put("minzoom", 7.0)
                .put("filter", expr("!=", name, ""))
                .put("layout", JSONObject()
                    .put("symbol-placement", "line")
                    .put("text-field", name)
                    .put("text-font", JSONArray().put("NotoSansRegular"))
                    .put("text-size", expr("interpolate",
                        expr("linear"), expr("zoom"),
                        7.0, 13.5, 11.0, 15.0, 14.0, 17.0))
                    .put("text-keep-upright", true)
                    .put("text-max-angle", 35)
                    .put("symbol-spacing", 300)
                    .put("text-padding", 4))
                .put("paint", JSONObject()
                    .put("text-color", "#1F1A14")
                    .put("text-halo-color", "#FFFFFF")
                    .put("text-halo-width", 2.6)))
    }
    private val packageLock: Any
        get() = INSTALL_LOCKS.computeIfAbsent(root.canonicalPath) { Any() }

    fun listInstalled(): List<InstalledOfflineMapPackage> = synchronized(packageLock) {
        listInstalledLocked()
    }

    private fun listInstalledLocked(): List<InstalledOfflineMapPackage> {
        recoverInterruptedInstall()
        return root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { dir -> runCatching {
                val installed = summary(JSONObject(File(dir, "manifest.json").readText(Charsets.UTF_8)))
                // A package is listed only when its manifest identity matches its
                // installation directory and its basic metadata is structurally usable.
                installed.takeIf {
                    it.packageId == dir.name &&
                        it.layerType in SUPPORTED_LAYER_TYPES &&
                        it.version.isNotBlank() &&
                        it.region.isNotBlank() &&
                        it.assetCount > 0
                }
            }.getOrNull() }?.sortedWith(compareBy<InstalledOfflineMapPackage> { it.layerType }.thenBy { it.region }.thenBy { it.packageId })
            ?: emptyList()
    }

    fun importPackage(input: InputStream, expectedLayerType: String? = null): InstalledOfflineMapPackage =
        synchronized(packageLock) { importPackageLocked(input, expectedLayerType) }

    private fun importPackageLocked(input: InputStream, expectedLayerType: String? = null): InstalledOfflineMapPackage {
        if (!root.exists()) require(root.mkdirs()) { "تعذر إنشاء مجلد الحزم" }
        require(root.isDirectory) { "مسار الحزم غير صالح" }
        // GitHub Actions downloads artifacts as a ZIP containing the actual
        // importable package ZIP. Accept that single-file wrapper as well as
        // the package ZIP itself, without loading large map files into memory.
        val uploaded = File(root, ".upload-" + UUID.randomUUID() + ".zip")
        var nested: File? = null
        try {
            copyBounded(input, uploaded, MAX_PACKAGE + MAX_WRAPPER_OVERHEAD)
            ZipFile(uploaded).use { archive ->
                val entries = archive.entries()
                if (entries.hasMoreElements()) {
                    val first = entries.nextElement()
                    if (!first.isDirectory &&
                        first.name.substringAfterLast('/').endsWith(".zip", ignoreCase = true) &&
                        !entries.hasMoreElements()) {
                        val extracted = File(root, ".nested-" + UUID.randomUUID() + ".zip")
                        archive.getInputStream(first).use { copyBounded(it, extracted, MAX_PACKAGE) }
                        nested = extracted
                    }
                }
            }
            val packageFile = nested ?: uploaded
            return FileInputStream(packageFile).use { importPackageArchive(it, expectedLayerType) }
        } finally {
            nested?.delete()
            uploaded.delete()
        }
    }

    /** Install all four layers as one transaction; readers cannot see a partial switch. */
    fun importCountryBundle(input: InputStream, expectedRegion: String): List<InstalledOfflineMapPackage> =
        synchronized(packageLock) {
            require(expectedRegion.matches(Regex("[A-Z]{2}"))) { "رمز الدولة غير صالح" }
            if (!root.exists()) require(root.mkdirs()) { "تعذر إنشاء مجلد الحزم" }
            val outer = File(root, ".country-upload-" + UUID.randomUUID() + ".zip")
            val extracted = mutableMapOf<String, File>()
            val newPackageIds = mutableSetOf<String>()
            val transaction = File(root, ".country-transaction-" + UUID.randomUUID())
            try {
                copyBounded(input, outer, MAX_COUNTRY_BUNDLE)
                ZipFile(outer).use { archive ->
                    val entries = archive.entries().asSequence().toList()
                    require(entries.size == 5 && entries.map { it.name }.distinct().size == 5 &&
                        entries.none { it.isDirectory }) { "محتويات حزمة الدولة غير مطابقة" }
                    val manifestEntry = archive.getEntry("manifest.json")
                        ?: throw IllegalArgumentException("ملف تعريف حزمة الدولة مفقود")
                    val bundleManifest = JSONObject(String(
                        archive.getInputStream(manifestEntry).use { readBounded(it, MAX_MANIFEST) },
                        Charsets.UTF_8
                    ))
                    require(bundleManifest.optInt("schemaVersion", -1) == 1 &&
                        bundleManifest.optString("bundleId").matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}")) &&
                        bundleManifest.optString("region") == expectedRegion &&
                        bundleManifest.optString("version").isNotBlank()) {
                        "إصدار أو منطقة حزمة الدولة غير متطابقين"
                    }
                    val packages = bundleManifest.optJSONArray("packages")
                        ?: throw IllegalArgumentException("قائمة طبقات الدولة مفقودة")
                    require(packages.length() == SUPPORTED_LAYER_TYPES.size) {
                        "يجب أن تحتوي حزمة الدولة على الطبقات الأربع"
                    }
                    val seenLayers = mutableSetOf<String>()
                    val expectedEntries = mutableSetOf("manifest.json")
                    for (index in 0 until packages.length()) {
                        val item = packages.getJSONObject(index)
                        val layer = item.optString("layerType")
                        require(layer in SUPPORTED_LAYER_TYPES && seenLayers.add(layer)) {
                            "طبقة مفقودة أو مكررة في حزمة الدولة"
                        }
                        val entryName = item.optString("file")
                        require(entryName == "packages/$layer.zip") { "مسار حزمة الطبقة غير صالح" }
                        expectedEntries.add(entryName)
                        val entry = archive.getEntry(entryName)
                            ?: throw IllegalArgumentException("ملف الطبقة مفقود: $layer")
                        val target = File(root, ".country-layer-" + UUID.randomUUID() + ".zip")
                        extracted[layer] = target
                        archive.getInputStream(entry).use {
                            copyBounded(it, target, MAX_PACKAGE + MAX_WRAPPER_OVERHEAD)
                        }
                        require(target.length() == item.optLong("sizeBytes", -1L)) {
                            "حجم حزمة الطبقة لا يطابق الفهرس: $layer"
                        }
                        require(sha256(target) == item.optString("sha256").lowercase(java.util.Locale.ROOT)) {
                            "فشل التحقق من بصمة حزمة الطبقة: $layer"
                        }
                        val innerManifest = ZipFile(target).use { packageZip ->
                            val innerEntry = packageZip.getEntry("manifest.json")
                                ?: throw IllegalArgumentException("manifest.json مفقود في $layer")
                            JSONObject(String(packageZip.getInputStream(innerEntry).use {
                                readBounded(it, MAX_MANIFEST)
                            }, Charsets.UTF_8))
                        }
                        require(innerManifest.optString("region") == expectedRegion &&
                            innerManifest.optString("layerType") == layer &&
                            innerManifest.optString("packageId") == item.optString("packageId") &&
                            innerManifest.optString("version") == item.optString("version")) {
                            "بيانات حزمة $layer لا تطابق تعريف حزمة الدولة"
                        }
                        require(newPackageIds.add(innerManifest.getString("packageId"))) {
                            "معرّف حزمة مكرر داخل حزمة الدولة"
                        }
                    }
                    require(seenLayers == SUPPORTED_LAYER_TYPES &&
                        archive.entries().asSequence().map { it.name }.toSet() == expectedEntries) {
                        "حزمة الدولة لا تحتوي الطبقات الأربع فقط"
                    }
                }

                val existing = listInstalledLocked().filter { it.region == expectedRegion }
                val backupRoot = File(transaction, "backups")
                require(backupRoot.mkdirs()) { "تعذر تجهيز النسخ الاحتياطية" }
                val oldIds = existing.map { it.packageId }.toSet()
                val journal = JSONObject()
                    .put("region", expectedRegion)
                    .put("oldPackageIds", JSONArray(oldIds.toList()))
                    .put("newPackageIds", JSONArray(newPackageIds.toList()))
                File(transaction, "journal.json").writeText(journal.toString(), Charsets.UTF_8)
                for (id in oldIds) {
                    val current = File(root, id)
                    if (current.exists()) require(current.renameTo(File(backupRoot, id))) {
                        "تعذر حفظ نسخة الطبقة السابقة: $id"
                    }
                }
                try {
                    val installed = SUPPORTED_LAYER_TYPES.sorted().map { layer ->
                        FileInputStream(extracted.getValue(layer)).use { importPackage(it, layer) }
                    }
                    require(installed.size == 4 &&
                        installed.map { it.layerType }.toSet() == SUPPORTED_LAYER_TYPES &&
                        installed.all { it.region == expectedRegion }) {
                        "لم يكتمل تثبيت جميع طبقات الدولة"
                    }
                    // Persist a commit point before discarding backups. If cleanup is
                    // interrupted, recovery must finish forward rather than roll back
                    // a fully verified four-layer installation.
                    val committed = File(transaction, "committed")
                    FileOutputStream(committed).use { stream ->
                        stream.write("verified-country-install-v1".toByteArray(Charsets.UTF_8))
                        stream.fd.sync()
                    }
                    finishCommittedCountryTransaction(transaction)
                    installed
                } catch (error: Exception) {
                    newPackageIds.forEach { File(root, it).deleteRecursively() }
                    backupRoot.listFiles()?.forEach { backup ->
                        val destination = File(root, backup.name)
                        if (destination.exists()) destination.deleteRecursively()
                        backup.renameTo(destination)
                    }
                    // Keep the transaction journal until recovery confirms every old
                    // package has been restored. Deleting it here could destroy the only
                    // backup if a filesystem rename fails during rollback.
                    throw error
                }
            } finally {
                outer.delete()
                extracted.values.forEach { it.delete() }
                if (transaction.exists()) recoverCountryTransaction(transaction)
            }
        }

    private fun finishCommittedCountryTransaction(transaction: File) {
        // The commit marker is written only after all four installed manifests have
        // been checked. Delete backups first; keep the marker until they are gone so
        // startup recovery can safely repeat this cleanup after a process death.
        val backupRoot = File(transaction, "backups")
        if (backupRoot.exists()) {
            require(backupRoot.deleteRecursively()) {
                "تعذر تنظيف النسخ الاحتياطية بعد اكتمال تثبيت الدولة"
            }
        }
        val journal = File(transaction, "journal.json")
        if (journal.exists()) require(journal.delete()) {
            "تعذر تنظيف سجل تثبيت الدولة المكتمل"
        }
        val committed = File(transaction, "committed")
        if (committed.exists()) require(committed.delete()) {
            "تعذر إنهاء علامة اكتمال تثبيت الدولة"
        }
        require(transaction.deleteRecursively()) {
            "تعذر إنهاء معاملة تثبيت الدولة المكتملة"
        }
    }

    private fun recoverCountryTransaction(transaction: File) {
        val committed = File(transaction, "committed")
        if (committed.isFile) {
            // Backups are already disposable after the durable commit point. This
            // path is idempotent even if cleanup removed the journal before a crash.
            finishCommittedCountryTransaction(transaction)
            return
        }

        // A truly empty transaction directory can remain if the process dies after
        // committed cleanup removes the marker but before removing the directory itself.
        // Remove only when there are no entries at all; any backup or unknown content
        // keeps the transaction intact for manual/retry recovery.
        val remainingEntries = transaction.listFiles()
            ?: throw IllegalStateException("تعذر قراءة محتويات سجل تثبيت الدولة؛ تم الاحتفاظ به")
        if (remainingEntries.isEmpty()) {
            require(transaction.delete()) {
                "تعذر تنظيف سجل تثبيت دولة فارغ"
            }
            return
        }

        // A missing or corrupt journal is not permission to delete the transaction:
        // its backup directory may contain the only surviving copy of installed maps.
        val journalFile = File(transaction, "journal.json")
        val journal = runCatching {
            JSONObject(journalFile.readText(Charsets.UTF_8))
        }.getOrElse {
            throw IllegalStateException("سجل استعادة حزمة الدولة مفقود أو تالف؛ تم الاحتفاظ بالنسخ الاحتياطية", it)
        }

        val newIdsJson = journal.optJSONArray("newPackageIds")
            ?: throw IllegalStateException("قائمة الحزم الجديدة مفقودة من سجل الاستعادة")
        val oldIdsJson = journal.optJSONArray("oldPackageIds")
            ?: throw IllegalStateException("قائمة الحزم السابقة مفقودة من سجل الاستعادة")
        fun readSafeIds(array: JSONArray): Set<String> {
            val ids = (0 until array.length()).map { array.optString(it) }
            require(ids.size == ids.distinct().size && ids.all {
                it.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))
            }) { "معرّفات الحزم غير صالحة في سجل الاستعادة" }
            return ids.toSet()
        }

        val newIds = readSafeIds(newIdsJson)
        val oldIds = readSafeIds(oldIdsJson)
        val backupRoot = File(transaction, "backups")
        if (oldIds.isNotEmpty()) {
            require(backupRoot.isDirectory) {
                "مجلد النسخ الاحتياطية مفقود؛ تم الاحتفاظ بسجل المعاملة"
            }
        }
        val backups = backupRoot.listFiles()?.toList().orEmpty()
        require(backups.all { it.name in oldIds && it.isDirectory }) {
            "محتويات النسخ الاحتياطية لا تطابق سجل المعاملة"
        }

        // Remove new installations only when the old package was actually backed up.
        // If the crash happened before a rename, the original destination is preserved.
        for (id in newIds) {
            val backupExists = File(backupRoot, id).exists()
            if (id !in oldIds || backupExists) {
                val destination = File(root, id)
                if (destination.exists()) {
                    require(destination.deleteRecursively()) {
                        "تعذر إزالة الحزمة الجديدة أثناء الاستعادة: $id"
                    }
                }
            }
        }

        // Restore every backup and verify every previous package is present before
        // deleting the journal. A failed rename must leave the transaction recoverable.
        for (backup in backups) {
            val destination = File(root, backup.name)
            if (destination.exists()) {
                require(destination.deleteRecursively()) {
                    "تعذر تجهيز موضع استعادة الحزمة السابقة: ${backup.name}"
                }
            }
            require(backup.renameTo(destination)) {
                "تعذرت استعادة النسخة الاحتياطية: ${backup.name}"
            }
        }
        require(oldIds.all { File(root, it).isDirectory }) {
            "لم تتم استعادة جميع الحزم السابقة؛ تم الاحتفاظ بسجل المعاملة"
        }
        require(transaction.deleteRecursively()) {
            "تعذر إنهاء سجل الاستعادة بعد التحقق من سلامة الحزم"
        }
    }

    private fun importPackageArchive(input: InputStream, expectedLayerType: String? = null): InstalledOfflineMapPackage {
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
            var entryCount = 0
            ZipInputStream(BufferedInputStream(input)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    require(entryCount <= MAX_ARCHIVE_ENTRIES) { "عدد ملفات الحزمة يتجاوز الحد المسموح" }
                    require(!entry.isDirectory && names.add(entry.name)) { "مجلد أو ملف مكرر داخل الحزمة" }
                    if (entry.name == "manifest.json") {
                        val bytes = readBounded(zip, MAX_MANIFEST)
                        manifestBytes = bytes
                        File(staging, "manifest.json").writeBytes(bytes)
                    } else if (entry.name.matches(Regex("assets/[A-Za-z0-9._-]+\\.pmtiles"))) {
                        total += copyBounded(zip, File(staging, entry.name.substringAfter('/')), MAX_ASSET)
                        require(total <= MAX_PACKAGE) { "الحزمة تتجاوز الحجم الإجمالي المسموح" }
                    } else if (entry.name.matches(Regex("glyphs/[A-Za-z0-9._ -]{1,100}/[0-9]{1,6}-[0-9]{1,6}\\.pbf"))) {
                        val glyphRoot = File(staging, "glyphs").canonicalFile
                        val glyphFile = File(staging, entry.name).canonicalFile
                        require(glyphFile.path.startsWith(glyphRoot.path + File.separator)) {
                            "مسار ملف الخطوط خارج مجلد Glyphs"
                        }
                        require(glyphFile.parentFile?.mkdirs() == true || glyphFile.parentFile?.isDirectory == true) {
                            "تعذر إنشاء مجلد ملفات الخطوط"
                        }
                        total += copyBounded(zip, glyphFile, MAX_GLYPH_FILE)
                        require(total <= MAX_PACKAGE) { "الحزمة تتجاوز الحجم الإجمالي المسموح" }
                    } else {
                        throw IllegalArgumentException("اسم ملف غير مسموح داخل الحزمة")
                    }
                    zip.closeEntry()
                }
            }
            val manifest = JSONObject(String(manifestBytes ?: throw IllegalArgumentException("manifest.json مفقود"), Charsets.UTF_8))
            val installed = validate(manifest, staging)
            require(expectedLayerType == null || installed.layerType == expectedLayerType) {
                "نوع الطبقة داخل الحزمة لا يطابق نوع التنزيل المطلوب"
            }
            val listedFiles = (0 until manifest.getJSONArray("assets").length()).map {
                manifest.getJSONArray("assets").getJSONObject(it).getString("file")
            }.toSet()
            val extractedFiles = staging.listFiles()?.filter { it.isFile && it.name.endsWith(".pmtiles") }?.map { it.name }?.toSet() ?: emptySet()
            require(listedFiles == extractedFiles) { "ملفات الحزمة لا تطابق قائمة manifest" }
            val glyphManifest = manifest.optJSONObject("glyphs")
            val listedGlyphs = glyphManifest?.optJSONArray("files")?.let { array ->
                (0 until array.length()).map { array.getJSONObject(it).getString("file") }.toSet()
            } ?: emptySet()
            val extractedGlyphs = File(staging, "glyphs").takeIf { it.isDirectory }
                ?.walkTopDown()?.filter { it.isFile }?.map { it.relativeTo(staging).invariantSeparatorsPath }?.toSet()
                ?: emptySet()
            require(listedGlyphs == extractedGlyphs) { "ملفات Glyphs لا تطابق قائمة manifest" }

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
        root.listFiles()?.filter { it.isDirectory && it.name.startsWith(".country-transaction-") }
            ?.forEach(::recoverCountryTransaction)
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

        // A process may be killed before importPackage reaches its finally block.
        // Remove only old importer-owned temporary archives; the age guard avoids
        // touching an upload currently being processed by another manager instance.
        val orphanCutoff = System.currentTimeMillis() - ORPHAN_TEMP_MAX_AGE_MS
        root.listFiles()?.filter { file ->
            file.isFile &&
                (file.name.matches(Regex("\\.upload-[A-Za-z0-9-]+\\.zip")) ||
                    file.name.matches(Regex("\\.nested-[A-Za-z0-9-]+\\.zip"))) &&
                file.lastModified() in 1..orphanCutoff
        }?.forEach { it.delete() }
    }

    fun findAssets(packageId: String): Map<String, File> = synchronized(packageLock) {
        findAssetsLocked(packageId)
    }

    private fun findAssetsLocked(packageId: String): Map<String, File> {
        if (!packageId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,119}"))) return emptyMap()
        val directory = File(root, packageId).canonicalFile
        if (!directory.isDirectory || !directory.path.startsWith(root.canonicalPath + File.separator)) return emptyMap()
        return runCatching {
            val manifest = JSONObject(File(directory, "manifest.json").readText(Charsets.UTF_8))
            val assets = manifest.getJSONArray("assets")
            val entries = (0 until assets.length()).mapNotNull { index ->
                val item = assets.getJSONObject(index)
                val name = item.getString("file")
                if (!name.matches(Regex("[A-Za-z0-9._-]+\\.pmtiles"))) return@mapNotNull null
                val file = File(directory, name).canonicalFile
                if (file.isFile && file.path.startsWith(directory.path + File.separator)) {
                    item.getString("role") to file
                } else null
            }
            entries.groupBy { it.first }.flatMap { (role, group) ->
                if (group.size == 1) listOf(role to group.first().second)
                else group.map { entry -> "$role:" + entry.second.name to entry.second }
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    /** Glyphs bundled in the APK itself: labels must never depend
     * on a downloaded pack carrying its font folder (field
     * screenshot: terrain geometry with every name missing).
     * Extracted once to filesDir; MapLibre reads them as files. */
    fun bundledGlyphsDirectory(): File? =
        synchronized(glyphsExtractionLock) {
            runCatching {
                val ranges = listOf("0-255", "256-511", "1536-1791",
                    "1792-2047", "2048-2303", "64256-64511", "64512-64767",
                    "64768-65023", "65024-65279")
                // Versioned path: an upgraded app must never be
                // served glyph bytes cached under the old path.
                // Exact byte comparison below also repairs a
                // corrupt range left by an older version; size
                // alone accepted it, so labels appeared only
                // after uninstalling (field report).
                // Unique per app version too: a derived glyph URL
                // must never repeat across versions, or any cache
                // keyed by that URL can serve stale bytes after an
                // install-over upgrade (field report: labels only
                // after deleting the installed version).
                val appVersion = runCatching {
                    val info = appContext.packageManager
                        .getPackageInfo(appContext.packageName, 0)
                    if (android.os.Build.VERSION.SDK_INT >= 28)
                        info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                }.getOrDefault(0L)
                val rootDir = File(appContext.filesDir,
                    "bundled-glyphs-v" + MAP_LABEL_RULES_VERSION +
                        "-" + appVersion)
                val fontDir = File(rootDir, "NotoSansRegular")
                fun rangeComplete(range: String) =
                    File(fontDir, "$range.pbf").length() > 10_000
                // Exact verification once per process, never on
                // every layer switch.
                bundledGlyphsVerifiedDir?.takeIf {
                    it == rootDir && ranges.all { range -> rangeComplete(range) }
                }?.let {
                    return@runCatching labelLaunchSymlink(
                        File(appContext.filesDir,
                            it.name + "-" + LabelLaunchStamp.value), it)
                }
                run {
                    if (!fontDir.isDirectory) fontDir.mkdirs()
                    // One bundled archive in the APK, decoded once,
                    // under the extraction lock. Only missing ranges
                    // are written, each to a unique tmp then renamed
                    // into place: never copyTo over a file MapLibre
                    // may be reading, and never two writers at once.
                    val encoded = appContext.assets.open("glyphs.b64")
                        .bufferedReader().use { it.readText() }
                    val zipBytes = android.util.Base64.decode(
                        encoded, android.util.Base64.DEFAULT)
                    // Proven root cause (2026-12-31 audit): every
                    // bundled glyph PBF carries the internal stack
                    // name "Sans Regular", while every label layer
                    // requests text-font "NotoSansRegular".
                    // MapLibre keys parsed glyphs by that internal
                    // name, so the requested stack never matches
                    // and geometry draws with zero names. Rewrite
                    // the stack name inside each PBF to the exact
                    // requested fontstack on extraction.
                    fun patchGlyphStackName(raw: ByteArray): ByteArray {
                        fun readVarint(bytes: ByteArray, start: Int): Pair<Int, Int> {
                            var shift = 0; var value = 0; var i = start
                            while (i < bytes.size) {
                                value = value or ((bytes[i].toInt() and 0x7f) shl shift)
                                i++
                                if (bytes[i - 1].toInt() and 0x80 == 0) break
                                shift += 7
                            }
                            return value to i
                        }
                        fun varint(value: Int): ByteArray {
                            val out = mutableListOf<Byte>(); var v = value
                            while (true) {
                                val b = v and 0x7f; v = v ushr 7
                                if (v == 0) { out.add(b.toByte()); break }
                                out.add((b or 0x80).toByte())
                            }
                            return out.toByteArray()
                        }
                        if (raw.isEmpty() || raw[0].toInt() != 0x0a) return raw
                        val (total, afterTotal) = readVarint(raw, 1)
                        if (afterTotal >= raw.size ||
                            raw[afterTotal].toInt() != 0x0a) return raw
                        val (nameLength, nameStart) =
                            readVarint(raw, afterTotal + 1)
                        val oldName = String(raw, nameStart, nameLength,
                            Charsets.UTF_8)
                        val newName = "NotoSansRegular"
                        if (oldName == newName) return raw
                        val delta = newName.length - nameLength
                        val out = ByteArrayOutputStream()
                        out.write(0x0a); out.write(varint(total + delta))
                        out.write(0x0a); out.write(varint(newName.length))
                        out.write(newName.toByteArray(Charsets.UTF_8))
                        out.write(raw, nameStart + nameLength,
                            raw.size - nameStart - nameLength)
                        return out.toByteArray()
                    }
                    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
                        var entry = zip.nextEntry
                        while (entry != null) {
                            val name = entry.name.substringAfterLast('/')
                            val range = name.removeSuffix(".pbf")
                            if (range in ranges) {
                                val target = File(fontDir, name)
                                val tmp = File.createTempFile(
                                    "glyph-", ".tmp", fontDir)
                                tmp.outputStream().buffered().use {
                                    it.write(patchGlyphStackName(zip.readBytes()))
                                }
                                val exact = tmp.length() > 10_000 &&
                                    target.isFile &&
                                    target.length() == tmp.length() &&
                                    MessageDigest.isEqual(
                                        MessageDigest.getInstance("SHA-256")
                                            .digest(target.readBytes()),
                                        MessageDigest.getInstance("SHA-256")
                                            .digest(tmp.readBytes()))
                                if (exact) {
                                    tmp.delete()
                                } else if (tmp.length() > 10_000) {
                                    if (!tmp.renameTo(target)) {
                                        target.delete()
                                        if (!tmp.renameTo(target)) tmp.delete()
                                    }
                                } else tmp.delete()
                            }
                            entry = zip.nextEntry
                        }
                    }
                }
                // Every range present and non-trivial, or no
                // glyphs claim at all: a partial directory handed
                // to MapLibre draws geometry with no names.
                rootDir.takeIf { ranges.all { rangeComplete(it) } }
                    .also { bundledGlyphsVerifiedDir = it }
                    ?.let { verified ->
                        labelLaunchSymlink(
                            File(appContext.filesDir,
                                verified.name + "-" + LabelLaunchStamp.value),
                            verified)
                    }
            }.getOrNull()
        }
    /** Real Arabic+Latin font bundled in the APK, declared in
     * the style font-faces map (MapLibre Native Android 11.13+,
     * HarfBuzz shaping). Field evidence 2026-12-31: search and
     * geometry drew with zero labels through every glyph-PBF
     * repair, so labels must not depend on glyph PBF fetching
     * alone; characters this font covers draw from the font
     * file itself and only the rest fall back to glyphs.
     * Extracted to a versioned no-space path, byte-verified. */
    fun bundledLabelFontFile(): File? =
        synchronized(glyphsExtractionLock) {
            runCatching {
                val appVersion = runCatching {
                    val info = appContext.packageManager
                        .getPackageInfo(appContext.packageName, 0)
                    if (android.os.Build.VERSION.SDK_INT >= 28)
                        info.longVersionCode
                    else @Suppress("DEPRECATION") info.versionCode.toLong()
                }.getOrDefault(0L)
                val dir = File(appContext.filesDir,
                    "bundled-label-font-v" + MAP_LABEL_RULES_VERSION +
                        "-" + appVersion)
                if (!dir.isDirectory) dir.mkdirs()
                val target = File(dir, "label-font.ttf")
                val encoded = appContext.assets.open("label-font.b64")
                    .bufferedReader().use { it.readText() }
                val bytes = android.util.Base64.decode(
                    encoded, android.util.Base64.DEFAULT)
                val exact = target.isFile &&
                    target.length() == bytes.size.toLong() &&
                    MessageDigest.isEqual(
                        MessageDigest.getInstance("SHA-256")
                            .digest(target.readBytes()),
                        MessageDigest.getInstance("SHA-256")
                            .digest(bytes))
                if (!exact) {
                    val tmp = File.createTempFile("font-", ".tmp", dir)
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) {
                        target.delete()
                        if (!tmp.renameTo(target)) tmp.delete()
                    }
                }
                target.takeIf { it.isFile && it.length() > 50_000 }
                    ?.let { verified ->
                        val launchDir = File(appContext.filesDir,
                            dir.name + "-" + LabelLaunchStamp.value)
                        if (!launchDir.isDirectory) launchDir.mkdirs()
                        labelLaunchSymlink(
                            File(launchDir, "label-font.ttf"), verified)
                    }
            }.getOrNull()
        }

    /** Bundled glyphs first, then any installed package. */
    fun clearGlyphsDirectoryCache() {
        glyphsDirectoryCache = null
        bundledGlyphsVerifiedDir = null
    }
    fun localGlyphsDirectory(): File? {
        bundledGlyphsDirectory()?.let { return it }
        // Cached: walking every package tree on each style build
        // taxed every layer switch. Complete means the Arabic
        // and Latin ranges of the one font every label names;
        // an incomplete/staging glyphs folder must never be
        // chosen, or every symbol label silently disappears.
        fun complete(dir: File): Boolean =
            File(dir, "NotoSansRegular/1536-1791.pbf").isFile &&
                File(dir, "NotoSansRegular/0-255.pbf").isFile
        glyphsDirectoryCache?.takeIf { complete(it) }?.let { return it }
        return runCatching {
            synchronized(packageLock) {
                root.listFiles()
                    ?.filter { it.isDirectory && !it.name.startsWith(".") }
                    ?.map { File(it, "glyphs") }
                    ?.firstOrNull { complete(it) }
                    .also { glyphsDirectoryCache = it }
            }
        }.getOrNull()
    }

    // Cheap identity of the installed set from directory and
    // manifest stamps only: reading and parsing every manifest
    // (plus the interrupted-install scan) under the package lock
    // on every style build made switching wait on disk work.
    // A staging/transaction directory changes the stamp, so a
    // build during an install still misses and takes the locked
    // path below instead of reading a half-installed pack.
    private fun installedStamp(): String =
        root.listFiles()?.filter { it.isDirectory }
            ?.sortedBy { it.name }
            ?.joinToString(",") { dir ->
                val manifest = File(dir, "manifest.json")
                dir.name + "@" + manifest.length() + "@" +
                    manifest.lastModified()
            } ?: ""

    fun buildOfflineStyleJson(packageId: String): String? {
        val key = packageId + "|" + installedStamp()
        styleCache[key]?.let { return it }
        // While an install transaction is swapping pack
        // directories, readers take the package lock so they can
        // never see a half-installed pack. Otherwise builds run
        // in parallel per layer and a tap never queues behind
        // background prewarming of a different layer.
        val installInFlight = root.listFiles()?.any {
            it.isDirectory && it.name.startsWith(".")
        } == true
        if (installInFlight) {
            return synchronized(packageLock) {
                val lockedKey = packageId + "|" + installedStamp()
                styleCache[lockedKey] ?: buildOfflineStyleJsonLocked(packageId)
                    ?.also { rememberBaseStyle(lockedKey, it) }
            }
        }
        val lock = styleBuildLocks.computeIfAbsent(key) { Any() }
        return synchronized(lock) {
            styleCache[key]?.let { return@synchronized it }
            val built = buildOfflineStyleJsonLocked(packageId)
            // Cache only if no pack changed under the build.
            if (built != null &&
                key == packageId + "|" + installedStamp()
            ) {
                rememberBaseStyle(key, built)
            }
            built
        }
    }

    // World/road base under (and, for the opaque JPEG imagery,
    // masked above) the Oman pack: neighbouring countries and the
    // sea stay visible instead of Oman alone in black (field
    // screenshot). Bundled Natural Earth 1:110m countries, public
    // domain, works fully offline with no extra download.
    private fun worldBaseLayers(aboveImagery: Boolean): List<JSONObject> {
        val suffix = if (aboveImagery) "-above" else ""
        fun filter(vararg parts: Any): JSONArray {
            val array = JSONArray()
            parts.forEach { array.put(it) }
            return array
        }
        val countryFilter = if (aboveImagery) {
            filter("all",
                filter("==", filter("get", "kind"), "country"),
                filter("!=", filter("get", "name"), "Oman"))
        } else filter("==", filter("get", "kind"), "country")
        val layers = mutableListOf<JSONObject>()
        if (aboveImagery) {
            // Satellite/hybrid/terrain raster tiles are JPEG with no
            // alpha: outside Oman inside the pack rectangle is opaque
            // black (or pale on terrain). This sea-coloured mask with
            // an Oman-shaped hole covers that rectangle outside Oman;
            // neighbouring land is drawn over it. The mask stays fully
            // opaque to zoom 12.5 (fading from zoom 9 let the pack
            // black sea show through as a black wedge/strip on
            // Hilal phone 2027-01-01) and is gone by zoom 14, so
            // the simplified 1:110m border never cuts real coastal
            // imagery at deep zoom.
            layers += JSONObject().put("id", "outside-oman-mask")
                .put("type", "fill").put("source", "world-base")
                .put("filter", filter("==", filter("get", "kind"),
                    "outside-oman-mask"))
                .put("paint", JSONObject().put("fill-color", "#A9C9DA")
                    .put("fill-opacity", JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(12.5).put(1.0).put(14.0).put(0.0)))
        }
        // Land fill comes from its own low-zoom source (maxzoom 6,
        // declared where the source is added): its tiles are already
        // loaded and simply scale on zoom-out, instead of the
        // GeoJSON tiler regenerating land tiles at every zoom level
        // while the sea-blue background showed through as a blue
        // board that then vanished (field screenshot, all layers).
        // Boundaries and labels keep the full-resolution source, so
        // the coast line itself stays crisp over the scaled fill.
        layers += JSONObject().put("id", "world-land$suffix")
            .put("type", "fill").put("source", "world-land-base")
            .put("filter", countryFilter)
            .put("paint", JSONObject().put("fill-color", "#EDE6D6")
                .put("fill-opacity", 1.0))
        if (!aboveImagery) {
            // Oman itself stays visible at world zoom in every layer
            // (field video: satellite showed nothing of Oman zoomed
            // out, its tiles start at a higher zoom). A warm tint
            // over the Oman polygon fades out as the real imagery /
            // relief fades in, so low zoom is a clean world base
            // with a clear Oman shape and no speckled patchwork.
            layers += JSONObject().put("id", "world-oman-tint")
                .put("type", "fill").put("source", "world-land-base")
                .put("filter", filter("all",
                    filter("==", filter("get", "kind"), "country"),
                    filter("==", filter("get", "name"), "Oman")))
                .put("paint", JSONObject().put("fill-color", "#E3C493")
                    .put("fill-opacity", JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(4.5).put(0.95).put(6.5).put(0.0)))
        }
        if (aboveImagery) {
            // The simplified mask hole sits inland of the real
            // coast in places, leaving the pack's opaque black
            // sea as a black strip along the shore (field
            // screenshot 2027-01-01, still there in 1.218.0: the
            // cover was only 5px and already fading at that zoom).
            // A sea-coloured cover line on the Oman boundary, wide
            // and fully opaque to zoom 12.5 and gone by zoom 14,
            // paints over that strip while the real coastal
            // imagery takes over when zoomed in.
            layers += JSONObject().put("id", "oman-coast-cover")
                .put("type", "line").put("source", "world-base")
                .put("filter", filter("all",
                    filter("==", filter("get", "kind"), "country"),
                    filter("==", filter("get", "name"), "Oman")))
                .put("paint", JSONObject().put("line-color", "#A9C9DA")
                    .put("line-width", JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(5.0).put(6.0).put(8.0).put(12.0)
                        .put(10.0).put(16.0).put(12.0).put(12.0)
                        .put(14.0).put(0.0))
                    .put("line-opacity", JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(12.5).put(1.0).put(14.0).put(0.0)))
        }
        layers += JSONObject().put("id", "world-boundaries$suffix")
            .put("type", "line").put("source", "world-base")
            .put("filter", filter("==", filter("get", "kind"), "country"))
            .put("paint", JSONObject().put("line-color", "#9A9588")
                .put("line-width", JSONArray().put("interpolate")
                    .put(JSONArray().put("linear"))
                    .put(JSONArray().put("zoom"))
                    .put(3.0).put(0.6).put(8.0).put(1.2))
                .put("line-opacity", 0.9))
        return layers
    }



    // Hilal's correction: قنات/قناة (Qanat) is a generic word, not a
    // wadi name, and must not appear anywhere on the map. Bare
    // generic labels draw nothing (no proper name is invented);
    // قنات بهلاء becomes وادي بهلاء; a documented river/wadi whose
    // source name lacks the generic gets وادي beside its proper
    // name. This runs in the style expression, so it applies to
    // the tiles already on the phone in all four layers with no
    // pack re-download.
    private fun cleanBuiltInLabelExpression(
        rawBase: JSONArray, sourceLayer: String
    ): JSONArray {
        // Hilal's correction on the map in all four layers: the
        // source road typo طيرق (طيرق جبرين) draws as طريق, on the
        // packs already on the phone, no re-download.
        fun typoExpr(vararg values: Any): JSONArray {
            val out = JSONArray()
            values.forEach { out.put(it) }
            return out
        }
        fun typoIndex(term: String) =
            typoExpr("index-of", term, rawBase)
        val base = typoExpr("case",
            typoExpr("==", rawBase, "طيرق"), "طريق",
            typoExpr("==", rawBase, "الطيرق"), "الطريق",
            typoExpr("==", typoIndex("طيرق "), 0),
            typoExpr("concat", "طريق ",
                typoExpr("slice", rawBase, "طيرق ".length)),
            typoExpr("==", typoIndex("الطيرق "), 0),
            typoExpr("concat", "الطريق ",
                typoExpr("slice", rawBase, "الطيرق ".length)),
            typoExpr(">=", typoIndex(" طيرق "), 0),
            typoExpr("concat",
                typoExpr("slice", rawBase, 0, typoIndex(" طيرق ")),
                " طريق ",
                typoExpr("slice", rawBase,
                    typoExpr("+", typoIndex(" طيرق "),
                        " طيرق ".length))),
            typoExpr(">=", typoIndex(" الطيرق "), 0),
            typoExpr("concat",
                typoExpr("slice", rawBase, 0, typoIndex(" الطيرق ")),
                " الطريق ",
                typoExpr("slice", rawBase,
                    typoExpr("+", typoIndex(" الطيرق "),
                        " الطيرق ".length))),
            rawBase)
        fun expr(vararg values: Any): JSONArray {
            val out = JSONArray()
            values.forEach { out.put(it) }
            return out
        }
        fun get(name: String) = expr("get", name)
        fun lower(value: Any) = expr("downcase", value)
        fun indexOf(term: String, value: Any) = expr("index-of", term, value)
        fun startsWith(term: String) = expr("==", indexOf(term, lower(base)), 0)
        fun endsWith(term: String) = expr("all",
            expr(">=", expr("length", base), term.length),
            expr("==",
                expr("slice", lower(base),
                    expr("-", expr("length", base), term.length)),
                term))
        fun contains(term: String) = expr(">=", indexOf(term, lower(base)), 0)
        fun sliceFrom(index: Any) = expr("slice", base, index)
        fun sliceTo(index: Any) = expr("slice", base, 0, index)
        val waterway = sourceLayer == "waterways"
        val properNames = linkedMapOf(
            "izki" to "إزكي", "nizwa" to "نزوى", "muscat" to "مسقط",
            "salalah" to "صلالة", "sohar" to "صحار", "sur" to "صور",
            "ibri" to "عبري", "rustaq" to "الرستاق", "bahla" to "بهلاء",
            "andam" to "عندام", "indam" to "عندام",
            "nakhal" to "نخل", "bidbid" to "بدبد", "adam" to "أدم",
            "andam" to "عندام", "indam" to "عندام",
            "manah" to "منح", "al hamra" to "الحمراء",
            "samail" to "سمائل", "seeb" to "السيب",
            "quriyat" to "قريات", "barka" to "بركاء", "duqm" to "الدقم"
        )
        fun proper(value: JSONArray): JSONArray {
            val out = expr("match", lower(value))
            properNames.forEach { (english, arabic) -> out.put(english).put(arabic) }
            out.put(value)
            return out
        }
        val cleaned = expr("case")
        for (word in listOf("قنات", "قناة", "qanat")) {
            cleaned.put(expr("==", lower(base), word)).put("")
            cleaned.put(startsWith("$word "))
                .put(if (waterway) expr("concat", "وادي ", sliceFrom(word.length + 1))
                     else sliceFrom(word.length + 1))
            cleaned.put(endsWith(" $word"))
                .put(if (waterway)
                    expr("concat", "وادي ",
                        sliceTo(expr("-", expr("length", base), word.length + 1)))
                     else sliceTo(expr("-", expr("length", base), word.length + 1)))
            val middle = " $word "
            val before = sliceTo(indexOf(middle, lower(base)))
            val after = sliceFrom(
                expr("+", indexOf(middle, lower(base)), middle.length))
            cleaned.put(contains(middle))
                .put(if (waterway) expr("concat", "وادي ", before, " ", after)
                     else expr("concat", before, " ", after))
        }
        for (prefix in listOf("wadi ", "wady ", "wādī ", "wadi-")) {
            cleaned.put(startsWith(prefix))
                .put(expr("concat", "وادي ",
                    proper(sliceFrom(prefix.length))))
        }
        cleaned.put(base)
        if (!waterway) return cleaned
        val starters = listOf(
            "وادي ", "الوادي ", "شعب ", "شعبة ", "عين ", "فلج ",
            "سد ", "خور ", "بطحاء ", "سيح ", "طوي ", "حبل ",
            "جبل ", "رملة ", "بندر ", "رأس ", "جزيرة ",
            "wadi ", "wady ", "wādī ", "ain ", "falaj ", "jabal ",
            "bandar ", "khawr ", "sayh ", "tawi ", "sadd ", "dam ",
            "قنات ", "قناة ", "qanat "
        )
        val noStarter = expr("all")
        starters.forEach { noStarter.put(expr("not", startsWith(it))) }
        val wadiClass = expr("in",
            expr("coalesce", get("waterway"), ""),
            expr("literal", JSONArray().put("river").put("wadi")))
        return expr("case",
            expr("==", cleaned, ""), "",
            expr("all", wadiClass, noStarter),
            expr("concat", "وادي ", cleaned),
            cleaned)
    }

    private fun rawLabelContainsQanat(): JSONArray {
        fun expr(vararg values: Any): JSONArray {
            val out = JSONArray()
            values.forEach { out.put(it) }
            return out
        }
        val any = expr("any")
        for (field in listOf("name_ar", "name", "name_en")) {
            val value = expr("coalesce", expr("get", field), "")
            for (word in listOf("قنات", "قناة", "qanat")) {
                any.put(expr(">=",
                    expr("index-of", word, expr("downcase", value)), 0))
            }
        }
        return any
    }

    // Arabic first wherever a translation exists (Hilal field
    // screenshot: English fortress point names beside Arabic map
    // names). The source Arabic name always wins. When the pack
    // carries no Arabic name, common landmark terms are translated
    // offline inside the style and known Oman place names use
    // their documented Arabic spelling; if no Arabic source
    // name exists, the English name stays exactly as written,
    // never deleted and never invented.
    private fun arabicLabelExpression(field: String, fallbackField: String): JSONArray {
        fun get(name: String) = JSONArray().put("get").put(name)
        fun coalesce(vararg values: Any): JSONArray {
            val out = JSONArray().put("coalesce")
            values.forEach { out.put(it) }
            return out
        }
        fun base() = coalesce(get("name"), get(fallbackField), "")
        fun lowerBase() = JSONArray().put("downcase").put(base())
        fun indexOf(term: String) = JSONArray().put("index-of").put(term).put(lowerBase())
        fun contains(term: String) = JSONArray().put(">=").put(indexOf(term)).put(0)
        fun before(term: String) = JSONArray().put("slice").put(base()).put(0)
            .put(JSONArray().put("-").put(indexOf(term)).put(1))
        fun after(term: String) = JSONArray().put("slice").put(base())
            .put(JSONArray().put("+").put(indexOf(term)).put(term.length))
        fun concat(vararg values: Any): JSONArray {
            val out = JSONArray().put("concat")
            values.forEach { out.put(it) }
            return out
        }
        val properNames = linkedMapOf(
            "izki" to "إزكي", "nizwa" to "نزوى", "muscat" to "مسقط",
            "salalah" to "صلالة", "sohar" to "صحار", "sur" to "صور",
            "ibri" to "عبري", "rustaq" to "الرستاق", "bahla" to "بهلاء",
            "nakhal" to "نخل", "bidbid" to "بدبد", "adam" to "أدم",
            "manah" to "منح", "al hamra" to "الحمراء",
            "masirah" to "مصيرة", "khasab" to "خصب",
            "buraimi" to "البريمي", "sinaw" to "سناو",
            "samail" to "سمائل", "seeb" to "السيب",
            "mutrah" to "مطرح", "quriyat" to "قريات",
            "barka" to "بركاء", "duqm" to "الدقم"
        )
        fun proper(value: JSONArray): JSONArray {
            val out = JSONArray().put("match")
                .put(JSONArray().put("downcase").put(value))
            properNames.forEach { (english, arabic) -> out.put(english).put(arabic) }
            // No documented Arabic spelling: keep the English
            // name as written (Hilal's order 2026-12-31: the
            // dubbed Arabic rendering was distorted, revert).
            out.put(value)
            return out
        }
        // Longest terms first so "ruined fortress" wins over
        // "fortress" and "archaeological site" over "site".
        val terms = listOf(
            "archaeological site" to "موقع أثري",
            "heritage site" to "موقع تراثي",
            "historic site" to "موقع تاريخي",
            "ruined fortress" to "حصن متهدم",
            "ruined castle" to "قلعة متهدمة",
            "old fortress" to "حصن قديم",
            "old castle" to "قلعة قديمة",
            "old town" to "بلدة قديمة",
            "post office" to "مكتب البريد",
            "gas station" to "محطة وقود",
            "petrol station" to "محطة وقود",
            "police station" to "مركز شرطة",
            "health centre" to "مركز صحي",
            "health center" to "مركز صحي",
            "medical centre" to "مركز طبي",
            "medical center" to "مركز طبي",
            "fortress" to "حصن", "fort" to "قلعة",
            "castle" to "قلعة",
            "mosque" to "مسجد", "school" to "مدرسة",
            "hospital" to "مستشفى", "museum" to "متحف",
            "tower" to "برج", "gate" to "بوابة",
            "market" to "سوق",
            "park" to "حديقة",
            "bridge" to "جسر", "dam" to "سد",
            "cave" to "كهف", "tomb" to "قبر", "library" to "مكتبة",
            "university" to "جامعة", "college" to "كلية",
            "clinic" to "عيادة", "pharmacy" to "صيدلية",
            "hotel" to "فندق", "restaurant" to "مطعم", "bank" to "بنك",
            "palace" to "قصر", "lighthouse" to "منارة",
            "airport" to "مطار",
            "harbor" to "ميناء", "port" to "ميناء",
            "station" to "محطة", "centre" to "مركز",
            "center" to "مركز", "mountain" to "جبل",
            "wadi" to "وادي",
            "ruins" to "آثار",
        )
        val translated = JSONArray().put("case")
        // Exact known place name first.
        translated.put(JSONArray().put("!=")
            .put(proper(base())).put(base()))
            .put(proper(base()))
        for ((english, arabic) in terms) {
            // "Izki ruined fortress" -> "حصن إزكي المتهدم" style:
            // Arabic term first, then the place name in Arabic
            // when known, otherwise kept as written.
            translated.put(contains(" $english"))
                .put(concat("$arabic ", proper(before(" $english"))))
            // "Fortress of Izki" / "Mosque Al Noor" style.
            translated.put(contains("$english of "))
                .put(concat("$arabic ", proper(after("$english of "))))
            translated.put(JSONArray().put("==").put(indexOf("$english ")).put(0))
                .put(concat("$arabic ", proper(after("$english "))))
        }
        // No documented Arabic name and no translation: keep
        // the English name exactly as written.
        translated.put(base())
        return JSONArray().put("case")
            .put(JSONArray().put("!=")
                .put(coalesce(get(field), "")).put(""))
            .put(get(field))
            .put(translated)
    }

    private fun worldLabelLayers(): List<JSONObject> =
        (0..6).map { bucket ->
            JSONObject().put("id", "world-labels-$bucket")
                .put("type", "symbol").put("source", "world-base")
                .put("minzoom", bucket.toDouble()).put("maxzoom", 8.5)
                .put("filter", JSONArray().put("all")
                    .put(JSONArray().put("in").put(JSONArray().put("get").put("kind"))
                        .put(JSONArray().put("literal")
                            .put(JSONArray().put("country-label").put("sea-label"))))
                    .put(JSONArray().put("==")
                        .put(JSONArray().put("get").put("minZoom")).put(bucket)))
                .put("layout", JSONObject()
                    .put("text-field", JSONArray().put("coalesce")
                        .put(JSONArray().put("get").put("name_ar"))
                        .put(JSONArray().put("get").put("name")))
                    .put("text-font", JSONArray().put("NotoSansRegular"))
                    .put("text-size", JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(3.0).put(11.0).put(7.0).put(15.0))
                    .put("text-allow-overlap", false)
                    .put("text-ignore-placement", false)
                    .put("text-padding", 6))
                .put("paint", JSONObject()
                    .put("text-color", JSONArray().put("match")
                        .put(JSONArray().put("get").put("kind"))
                        .put("sea-label").put("#2E6B8A").put("#4A463E"))
                    .put("text-halo-color", "#FFFFFF")
                    .put("text-halo-width", 1.4))
        }

    private fun buildOfflineStyleJsonLocked(packageId: String, overImagery: Boolean = false, reliefBase: Boolean = false): String? {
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
            val labelLayersCollected = mutableListOf<Pair<Int, JSONObject>>()
            val sourceRecords = manifest.getJSONArray("sources")
            val sourceById = (0 until sourceRecords.length()).associate { index ->
                val record = sourceRecords.getJSONObject(index)
                record.getString("id") to record
            }
            for ((assetIndex, asset) in orderedAssets.withIndex()) {
                val role = asset.getString("role")
                val fileName = asset.getString("file")
                val file = File(directory, fileName).canonicalFile
                require(file.isFile && file.path.startsWith(directory.path + File.separator)) {
                    "ملف الخريطة غير موجود داخل الحزمة"
                }
                val sourceId = if (role == "vector") "offline-vector-$assetIndex" else "offline-" + role
                val sourceRecord = sourceById[asset.getString("sourceId")]
                    ?: throw IllegalArgumentException("مصدر ملف الخريطة غير موجود")
                val source = JSONObject()
                    .put("type", role)
                    .put("url", "pmtiles://file://" + file.absolutePath)
                    .put("attribution", sourceRecord.getString("attribution"))
                // Declare the tile zoom range stored in the PMTiles header.
                // Without source maxzoom MapLibre requests tiles beyond the
                // package maximum (road 12, satellite/terrain 11), receives
                // nothing, and geometry, landmarks and labels all vanish on
                // zoom. With it, MapLibre overzooms the deepest tiles.
                pmtilesZoomRange(file)?.let { (tileMinZoom, tileMaxZoom) ->
                    // Declare the pack's true tile zoom range. Declaring
                    // minzoom 0 for raster-dem (1.18.0) made MapLibre
                    // request DEM tiles the pack does not contain; the
                    // relief then rendered as one moving square tile on
                    // a flat background at every zoom (field screenshot).
                    // With the true minimum MapLibre scales the pack's
                    // shallowest tiles down on zoom-out and overzooms
                    // the deepest tile on zoom-in, so relief covers the
                    // whole map at every camera zoom.
                    source.put("minzoom", tileMinZoom)
                        .put("maxzoom", tileMaxZoom)
                }
                // Explicit DEM bounds from the PMTiles header, so tile
                // requests stay inside the pack's real coverage instead
                // of depending on TileJSON bounds parsing for raster-dem.
                // Clip raster/DEM to the pack's true bounds (1.46.0
                // field screenshot: milky rectangle around Oman).
                // Without bounds MapLibre draws whole low-zoom tiles
                // far beyond Oman, and their opaque pale/black fill
                // outside Oman showed as a rectangle whose edges did
                // not match the world base. With bounds the imagery
                // stops at the pack edge, where the sea/land mask
                // colours match the base exactly, so no edge shows.
                if (role == "raster" || role == "raster-dem") {
                    pmtilesBounds(file)?.let { bounds ->
                        source.put("bounds", JSONArray(bounds))
                    }
                }
                // True tile sizes (1.21.0 field report): declaring
                // raster/DEM tiles as 128 in 1.19.0 made MapLibre cover
                // the screen with tiles two zoom levels deeper than the
                // camera; past the pack maximum it fell back to single
                // upscaled parent tiles — blurry squares in satellite
                // and hybrid — and DEM relief tiles vanished, taking
                // the mountains with them. Raster and DEM tiles are
                // really 256px, so declare 256: requests stay inside
                // the pack, overzoom scales the deepest tile smoothly,
                // and relief renders at every camera zoom. Vector
                // declaring 256 pulls one zoom level deeper of geometry
                // and labels at the same camera zoom.
                if (role == "raster") source.put("tileSize", 256)
                if (role == "raster-dem") source.put("tileSize", 256)
                if (role == "vector") source.put("tileSize", 256)
                if (role == "raster-dem") source.put("encoding", asset.getString("encoding"))
                sources.put(sourceId, source)

                when (role) {
                    "raster" -> layers.put(
                        JSONObject().put("id", "offline-raster-layer").put("type", "raster")
                            .put("source", sourceId)
                            // Satellite stays pure true-colour imagery;
                            // hybrid imagery is muted under its vector
                            // geometry so the two never look the same.
                            .put("paint", JSONObject()
                                // Imagery at full strength at every
                                // zoom (field video 2026-12-31: at
                                // intermediate zoom satellite/hybrid
                                // read as a flat brown layer, no
                                // imagery). No opacity fade and no
                                // brightness cap / desaturation: the
                                // old grade (brightness-max 0.82,
                                // saturation -0.04/-0.08) crushed the
                                // desert imagery into brown wash.
                                // Natural colour, detail preserved;
                                // the outside-Oman mask above covers
                                // the pack rectangle at world zoom.
                                .put("raster-opacity",
                                    1.0)
                                // Linear interpolation always: nearest
                                // neighbour is what turns deep overzoom
                                // into hard pixel squares (Hilal).
                                .put("raster-resampling", "linear")
                                // Cross-fade tile levels so parent/child
                                // swaps never flash blocky squares.
                                .put("raster-fade-duration", 100)
                                // Natural colour, highlights tamed: the
                                // installed imagery itself is over-bright
                                // (field screenshot: washed-out glaring
                                // desert), so compress the top of the
                                // brightness range and ease saturation
                                // instead of boosting anything — boosting
                                // turned desert rock fiery like a volcano.
                                // Hybrid stays slightly more muted under
                                // its vector geometry.
                                // Medium distance keeps the exact proven
                                // grade. Only past the native zoom 14,
                                // where 10 m pixels are overzoomed,
                                // contrast/saturation taper (contrast
                                // -0.22, saturation -0.28/-0.24 at zoom
                                // 18) so interpolation stays smooth,
                                // never blocky. The shallower taper
                                // tried in 1.137.0 was reverted in
                                // 1.141.0 after Hilal reported every
                                // level blurrier; the proven grade is
                                // restored exactly.
                                // Field video 2027-01-01 measured the
                                // base outside a clear area at median
                                // RGB 204/162/116 against 130/119/82
                                // inside it: pale yellow dust beside
                                // natural dark detail, seam obvious.
                                // Grade only the base to the clear
                                // area (clear layers untouched):
                                // stronger contrast, orange saturation
                                // pulled back, highlights capped, in
                                // satellite and hybrid alike at every
                                // zoom, easing deep so overzoom stays
                                // smooth. Terrain keeps its own grade.
                                .put("raster-contrast", if (installed.layerType == "terrain") 0.0 else
                                    JSONArray().put("interpolate")
                                        .put(JSONArray().put("linear"))
                                        .put(JSONArray().put("zoom"))
                                        .put(14.0).put(0.38).put(18.0).put(0.22))
                                .put("raster-saturation", if (installed.layerType == "terrain") 0.0 else
                                    JSONArray().put("interpolate")
                                        .put(JSONArray().put("linear"))
                                        .put(JSONArray().put("zoom"))
                                        .put(14.0).put(-0.28).put(18.0).put(-0.14))
                                .put("raster-brightness-min", 0.0)
                                .put("raster-brightness-max", if (installed.layerType == "terrain") 1.0 else
                                    JSONArray().put("interpolate")
                                        .put(JSONArray().put("linear"))
                                        .put(JSONArray().put("zoom"))
                                        .put(14.0).put(0.76).put(18.0).put(0.82)))
                    )
                    "vector" -> {
                        val isWaterwayLayer = asset.getString("sourceLayer") == "waterways"
                        val sourceLayer = asset.getString("sourceLayer")
                        // Landmark point layers (Hilal field screenshot:
                        // purple cultural dots with no names): a dot is
                        // drawn only for a feature that carries a source
                        // name, from the same zoom its name label starts,
                        // so no nameless dot cluster ever appears and
                        // every shown dot can be named beside it.
                        val namedPointLayers = setOf(
                            "cultural_places", "points_of_interest",
                            "health_facilities", "education_facilities",
                            "financial_services", "airports", "sea_ports")
                        val namedPointMinZoom = when (sourceLayer) {
                            "cultural_places" -> 8.0
                            "points_of_interest" -> 9.0
                            "health_facilities", "education_facilities" -> 10.0
                            "financial_services" -> 11.0
                            "airports", "sea_ports" -> 6.0
                            else -> 6.0
                        }
                        fun hasSourceName(field: String) = JSONArray().put("!=")
                            .put(JSONArray().put("coalesce")
                                .put(JSONArray().put("get").put(field)).put(""))
                            .put("")
                        val onImagery = overImagery || installed.layerType in setOf("satellite", "hybrid", "terrain")
                        if (isWaterwayLayer) {
                            // The verified HOT waterways MVT contains Point, LineString,
                            // and Polygon features. Render each native geometry explicitly.
                            layers.put(
                                JSONObject().put("id", "offline-waterway-polygons-$assetIndex").put("minzoom", 6.0)
                                    .put("type", "fill").put("source", sourceId)
                                    .put("source-layer", sourceLayer)
                                    .put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("Polygon"))
                                    .put("paint", JSONObject()
                                        .put("fill-color", "#A8C8D8")
                                        .put("fill-opacity", 0.45)
                                        .put("fill-outline-color", "#5E8CA8"))
                            )
                        }
                        if (isWaterwayLayer) {
                            val lineLayer = JSONObject()
                                .put("id", "offline-waterway-lines-$assetIndex").put("minzoom", 6.0).put("type", "line")
                                .put("source", sourceId).put("source-layer", sourceLayer)
                                .put("filter", JSONArray().put("==")
                                    .put(JSONArray().put("geometry-type")).put("LineString"))
                                .put("paint", JSONObject().put("line-color", "#5E8CA8")
                                    .put("line-width", 2.4).put("line-opacity", 0.95))
                            layers.put(lineLayer)
                        } else if (sourceLayer == "roads") {
                            // HOT's audited roads layer exposes source-backed highway classes.
                            val lineGeometry = JSONArray().put("==")
                                .put(JSONArray().put("geometry-type")).put("LineString")
                            val highwayPresent = JSONArray().put("has").put("highway")
                            val roadFilter = JSONArray().put("all").put(lineGeometry).put(highwayPresent)
                            val widthExpression = JSONArray().put("match")
                                .put(JSONArray().put("get").put("highway"))
                                .put("motorway").put(4.6).put("motorway_link").put(3.5)
                                .put("trunk").put(4.0).put("trunk_link").put(3.2)
                                .put("primary").put(3.5).put("primary_link").put(2.8)
                                .put("secondary").put(2.8).put("secondary_link").put(2.4)
                                .put("tertiary").put(2.2).put("tertiary_link").put(1.9)
                                .put("unclassified").put(1.7).put("residential").put(1.7)
                                .put("living_street").put(1.5).put("service").put(1.2)
                                .put("track").put(1.25).put("path").put(1.0)
                                .put("footway").put(0.9).put("cycleway").put(1.0)
                                .put("steps").put(0.9).put(1.5)
                            val roadColorExpression = JSONArray().put("match")
                                .put(JSONArray().put("get").put("highway"))
                                .put("motorway").put("#D66A45").put("motorway_link").put("#D98A68")
                                .put("trunk").put("#E39A52").put("trunk_link").put("#E5B078")
                                .put("primary").put("#E7B85C").put("primary_link").put("#EBCB82")
                                .put("secondary").put("#F0D99A").put("secondary_link").put("#F2E2B8")
                                .put("tertiary").put("#F5E8C8").put("tertiary_link").put("#F5E8C8")
                                .put("unclassified").put("#F8F5EC").put("residential").put("#FFFFFF")
                                .put("living_street").put("#FFFFFF").put("service").put("#D8D5CE")
                                .put("track").put("#B79A72").put("path").put("#A98E70")
                                .put("footway").put("#A98E70").put("cycleway").put("#68A89B")
                                .put("steps").put("#A98E70").put("#FFFFFF")
                            val casingWidth = JSONArray().put("+").put(widthExpression).put(1.65)
                            layers.put(JSONObject()
                                .put("id", "offline-road-casing-$assetIndex").put("minzoom", 6.0).put("type", "line")
                                .put("source", sourceId).put("source-layer", sourceLayer)
                                .put("filter", roadFilter)
                                .put("paint", JSONObject().put("line-color", "#B8B2A6")
                                    .put("line-width", casingWidth).put("line-opacity", 0.82)))
                            layers.put(JSONObject()
                                .put("id", "offline-road-hierarchy-$assetIndex").put("minzoom", 6.0).put("type", "line")
                                .put("source", sourceId).put("source-layer", sourceLayer)
                                .put("filter", roadFilter)
                                .put("paint", JSONObject().put("line-color", roadColorExpression)
                                    .put("line-width", widthExpression).put("line-opacity", 1.0)))
                        } else {
                            // Places, buildings and landmarks: draw every native
                            // geometry (polygon fill, line, point) with a colour
                            // per layer kind, appearing at its useful zoom.
                            val (fillColor, lineColor, pointColor, rawMinZoom) = when (sourceLayer) {
                                "buildings" -> listOf("#D9C2A3", "#A98A68", "#8A6A42", 8.0)
                                "populated_places" -> listOf("#F3E2C7", "#D9B98A", "#8A5A2B", 5.0)
                                "airports" -> listOf("#D7DEE8", "#7E93AD", "#33506E", 6.0)
                                "sea_ports" -> listOf("#CFE6F2", "#5E93B5", "#1F5E82", 6.0)
                                "railways" -> listOf("#E8E2D8", "#4A4A4A", "#4A4A4A", 7.0)
                                "cultural_places" -> listOf("#EADCF2", "#9A6BB5", "#6B3E8A", 8.0)
                                "health_facilities" -> listOf("#F8DCDC", "#C45555", "#A52A2A", 9.0)
                                "education_facilities" -> listOf("#DCE9F8", "#5B84B8", "#2F5E8F", 9.0)
                                "financial_services" -> listOf("#DDF0DD", "#5E9A5E", "#2E6B2E", 10.0)
                                "points_of_interest" -> listOf("#FBE8CF", "#B96F1E", "#7A4308", 8.0)
                                else -> listOf("#EFE6D8", "#D18B36", "#9A5A14", 8.0)
                            }
                            // No speckled geometry patchwork at world
                            // zoom (field video): places/buildings/
                            // points appear from zoom 6, where the
                            // imagery has faded in.
                            val minZoom = maxOf(rawMinZoom as Double, 6.0)
                            layers.put(
                                JSONObject().put("id", "offline-vector-polygons-$assetIndex")
                                    .put("type", "fill").put("source", sourceId)
                                    .put("source-layer", sourceLayer).put("minzoom", minZoom)
                                    .put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("Polygon"))
                                    .put("paint", JSONObject()
                                        .put("fill-color", fillColor)
                                        .put("fill-opacity", when {
                                            // City/place boundary polygons must never
                                            // paint pale white squares over imagery or
                                            // relief (field screenshot): near-transparent
                                            // fill, outline and labels carry the place.
                                            sourceLayer == "populated_places" && (onImagery || reliefBase) -> 0.08
                                            reliefBase && sourceLayer == "buildings" -> 0.20
                                            reliefBase -> 0.08
                                            onImagery && sourceLayer == "buildings" -> 0.55
                                            onImagery -> 0.28
                                            sourceLayer == "buildings" -> 0.82
                                            else -> 0.38
                                        })
                                        .put("fill-outline-color", lineColor))
                            )
                            layers.put(
                                JSONObject().put("id", "offline-vector-outlines-$assetIndex")
                                    .put("type", "line").put("source", sourceId)
                                    .put("source-layer", sourceLayer).put("minzoom", minZoom)
                                    .put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("Polygon"))
                                    .put("paint", JSONObject().put("line-color", lineColor)
                                        .put("line-width", if (onImagery) 1.4 else 1.0)
                                        .put("line-opacity", 0.95))
                            )
                            val linePaint = JSONObject().put("line-color", lineColor)
                                .put("line-width", if (sourceLayer == "railways") 1.8 else if (onImagery) 1.8 else 1.4)
                                .put("line-opacity", 0.95)
                            if (sourceLayer == "railways") {
                                linePaint.put("line-dasharray", JSONArray().put(3).put(2))
                            }
                            layers.put(
                                JSONObject().put("id", "offline-vector-lines-$assetIndex").put("type", "line")
                                    .put("source", sourceId).put("source-layer", sourceLayer)
                                    .put("minzoom", minZoom)
                                    .put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("LineString"))
                                    .put("paint", linePaint)
                            )
                            if (sourceLayer != "buildings") {
                                val pointFilter = JSONArray().put("all")
                                    .put(JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("Point"))
                                if (sourceLayer in namedPointLayers) {
                                    // Arabic first, then source name, then
                                    // English: the same fields the label
                                    // reads, so dot and name always agree.
                                    pointFilter.put(JSONArray().put("any")
                                        .put(hasSourceName("name_ar"))
                                        .put(hasSourceName("name"))
                                        .put(hasSourceName("name_en")))
                                }
                                layers.put(
                                    JSONObject().put("id", "offline-vector-points-$assetIndex")
                                        .put("type", "circle").put("source", sourceId)
                                        .put("source-layer", sourceLayer)
                                        .put("minzoom", if (sourceLayer in namedPointLayers)
                                            maxOf(minZoom, namedPointMinZoom) else minZoom)
                                        .put("filter", pointFilter)
                                        .put("paint", JSONObject()
                                            .put("circle-radius", JSONArray().put("interpolate")
                                                .put(JSONArray().put("linear")).put(JSONArray().put("zoom"))
                                                .put(minZoom).put(if (onImagery) 4.2 else 2.8).put(16.0).put(if (onImagery) 6.5 else 5.0))
                                            .put("circle-color", pointColor)
                                            .put("circle-stroke-color", "#FFFFFF")
                                            .put("circle-stroke-width", if (onImagery) 1.6 else 1.0)
                                            .put("circle-opacity", 0.98))
                                )
                            }
                        }
                        if (isWaterwayLayer) {
                            layers.put(
                                JSONObject().put("id", "offline-waterway-points-$assetIndex").put("minzoom", 6.0)
                                    .put("type", "circle").put("source", sourceId)
                                    .put("source-layer", sourceLayer)
                                    .put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put("Point"))
                                    .put("paint", JSONObject()
                                        .put("circle-radius", 2.5)
                                        .put("circle-color", "#5E8CA8")
                                        .put("circle-stroke-color", "#FFFFFF")
                                        .put("circle-stroke-width", 0.8)
                                        .put("circle-opacity", 0.9))
                            )
                        }
                        val labelConfigs = asset.optJSONArray("labelLayers")
                            ?: asset.optJSONObject("labels")?.let { legacy -> JSONArray().put(
                                JSONObject(legacy.toString()).put("id", "default").put("priority", 100)
                            ) }
                        labelConfigs?.let { configs ->
                            val orderedLabels = (0 until configs.length()).map { configs.getJSONObject(it) }
                                .sortedBy { it.getInt("priority") }
                            for (label in orderedLabels) {
                                // Populated-place names draw once from the
                                // deduplicated offline place index above
                                // every layer (documented Arabic first,
                                // English dubbed where none exists). The vector
                                // pack labelling the same town again beside
                                // it repeated the name (field screenshot:
                                // the town name twice side by side), so the
                                // pack's populated_places labels are skipped
                                // here in road, satellite, hybrid and
                                // terrain alike; geometry still draws.
                                if (label.optString("sourceLayer") ==
                                    "populated_places") continue
                                // Cultural names start with their dots at
                                // zoom 8 even when an older installed pack
                                // declares 9, so dot and name appear together.
                                val labelMinZoom = if (
                                    label.getString("sourceLayer") == "cultural_places" &&
                                    label.optString("geometryType") == "Point")
                                    minOf(label.getDouble("minZoom"), 8.0)
                                else label.getDouble("minZoom")
                                val rawLabelBase = JSONArray().put("case")
                                    .put(JSONArray().put("!=")
                                        .put(JSONArray().put("coalesce")
                                            .put(JSONArray().put("get")
                                                .put(label.getString("field"))).put(""))
                                        .put(""))
                                    .put(JSONArray().put("get").put(label.getString("field")))
                                    .put(JSONArray().put("coalesce")
                                        .put(JSONArray().put("get").put("name"))
                                        .put(JSONArray().put("get").put(
                                            label.optString("fallbackField").ifBlank { "name_en" }))
                                        .put(""))
                                val normalLabelBase = if (
                                    label.optString("geometryType") == "Point")
                                    arabicLabelExpression(
                                        label.getString("field"),
                                        label.optString("fallbackField").ifBlank { "name_en" })
                                else rawLabelBase
                                // قنات never draws: waterway labels are
                                // cleaned and gain وادي beside the
                                // proper name; any other label carrying
                                // the word is cleaned from its raw name,
                                // while ordinary landmark translation
                                // is untouched.
                                val labelTextField = if (
                                    label.getString("sourceLayer") in
                                        setOf("waterways", "roads"))
                                    cleanBuiltInLabelExpression(
                                        rawLabelBase,
                                        label.getString("sourceLayer"))
                                else JSONArray().put("case")
                                    .put(rawLabelContainsQanat())
                                    .put(cleanBuiltInLabelExpression(
                                        rawLabelBase,
                                        label.getString("sourceLayer")))
                                    .put(normalLabelBase)
                                // Road names only (Hilal's order): larger,
                                // dark, strongly haloed Arabic in every
                                // layer. No letter-spacing: it would break
                                // Arabic joining. Other labels unchanged.
                                val isRoadLabel =
                                    label.getString("sourceLayer") == "roads"
                                val roadTextSize =
                                    label.getDouble("textSize") + 2.5
                                val labelLayer = JSONObject()
                                    .put("id", "offline-label-$assetIndex-" + label.getString("id"))
                                    .put("type", "symbol")
                                    .put("source", sourceId)
                                    .put("source-layer", label.getString("sourceLayer"))
                                    .put("minzoom", labelMinZoom)
                                    .put("maxzoom", maxOf(label.getDouble("maxZoom"), 24.0))
                                    .put("layout", JSONObject()
                                        // Arabic first wherever a
                                        // translation exists; common
                                        // landmark terms translate offline
                                        // and English with no Arabic source
                                        // is dubbed into Arabic letters.
                                        .put("text-field", labelTextField)
                                        .put("text-font", JSONArray().put(label.getString("fontStack").replace(" ", "")))
                                        .put("text-size", JSONArray().put("interpolate").put(JSONArray().put("linear"))
                                        .put(JSONArray().put("zoom"))
                                        .put(labelMinZoom).put(
                                            if (isRoadLabel) roadTextSize
                                            else label.getDouble("textSize"))
                                        .put(16.0).put(
                                            if (isRoadLabel) roadTextSize + 3.5
                                            else label.getDouble("textSize") + 3.0)
                                        .put(20.0).put(
                                            if (isRoadLabel) roadTextSize + 5.5
                                            else label.getDouble("textSize") + 5.0))
                                        .put("symbol-sort-key", label.getInt("priority"))
                                        .put("symbol-placement", label.optString("placement", "point"))
                                        .put("text-rotation-alignment", label.optString("rotationAlignment",
                                            if (label.optString("placement", "point") == "point") "viewport" else "map"))
                                        .put("text-max-angle", label.optDouble("maxAngle", 45.0))
                                        .put("symbol-spacing", if (isRoadLabel) maxOf(label.optInt("symbolSpacing", 250), 320) else label.optInt("symbolSpacing", 250))
                                        .put("text-keep-upright", true)
                                        .put("text-anchor", "center")
                                        .put("text-allow-overlap", false)
                                        .put("text-ignore-placement", false)
                                        .put("text-padding", when {
                                            // One polygon is clipped into every tile it
                                            // crosses and each fragment labels itself, so
                                            // the same name repeated across one place
                                            // (field screenshot). A wide collision box
                                            // keeps one label per place; populated
                                            // places get the widest box.
                                            label.optString("geometryType") == "Polygon" &&
                                                label.getString("sourceLayer") == "populated_places" -> 140
                                            label.optString("geometryType") == "Polygon" -> 90
                                            // Landmark point names: a wider
                                            // collision box thins dense clusters
                                            // (mosques, shops) so names never
                                            // stack on each other or on the map
                                            // place names placed above them.
                                            label.optString("geometryType") == "Point" &&
                                                label.getString("sourceLayer") in namedPointLayers -> 30
                                            isRoadLabel -> 4
                                            else -> minOf(maxOf(label.optInt("textPadding", 1), 2), 4)
                                        }))
                                    .put("paint", JSONObject()
                                        .put("text-color", if (isRoadLabel) "#1F1A14" else label.optString("textColor", "#34312B"))
                                        .put("text-halo-color", if (isRoadLabel) "#FFFFFF" else label.optString("haloColor", "#FFF8EC"))
                                        .put("text-halo-width", if (isRoadLabel) 2.6 else if (onImagery) maxOf(label.optDouble("haloWidth", 1.25), 2.0) else label.optDouble("haloWidth", 1.25))
                                        .put("text-halo-blur", if (isRoadLabel) 0.4 else 0.0))
                                if (label.optString("placement", "point") == "point") {
                                    // Point names sit beside their dot, never
                                    // on it: eight variable anchors let the
                                    // collision engine pick the free side, so
                                    // landmark names overlap neither each
                                    // other nor the map place names above
                                    // them (text-allow-overlap stays false).
                                    // Viewport rotation is required with a
                                    // variable anchor; the pack manifest's
                                    // map rotation dropped these labels
                                    // entirely (purple dots, no names).
                                    labelLayer.getJSONObject("layout")
                                        .put("text-rotation-alignment", "viewport")
                                        .put("text-variable-anchor", JSONArray()
                                            .put("right").put("left")
                                            .put("top").put("bottom")
                                            .put("top-right").put("top-left")
                                            .put("bottom-right").put("bottom-left"))
                                        .put("text-radial-offset", 0.85)
                                        .put("text-max-width", 14.0)
                                        .put("text-justify", "auto")
                                        .remove("text-anchor")
                                }
                                label.optString("geometryType").takeIf { it.isNotBlank() }?.let { geometryType ->
                                    labelLayer.put("filter", JSONArray().put("==")
                                        .put(JSONArray().put("geometry-type")).put(geometryType))
                                }
                                labelLayersCollected.add(label.getInt("priority") to labelLayer)
                            }
                        }
                    }
                    "raster-dem" -> {
                        // Color-relief gets its own DEM source (same pack
                        // file): sharing one raster-dem source between
                        // color-relief and hillshade left a single moving
                        // relief square on the map (field screenshot), as
                        // the two layers fought over one DEM tile cache.
                        val reliefSourceId = "$sourceId-relief"
                        sources.put(reliefSourceId, JSONObject(source.toString()))
                        // Relief must stay visible at every zoom. A fixed
                        // exaggeration fades away as the map zooms out (the
                        // slope per screen pixel shrinks), so exaggeration
                        // is strongest zoomed out and eases zoomed in, the
                        // shadow/accent colours are deep enough to read on
                        // the pale terrain background, and a second booster
                        // hillshade reinforces low zooms, fading to zero by
                        // zoom 12 so nothing cuts off abruptly.
                        fun hillshadePaint(stops: List<Pair<Double, Double>>) = JSONObject()
                            .put("hillshade-exaggeration", JSONArray()
                                .put("interpolate").put(JSONArray().put("linear"))
                                .put(JSONArray().put("zoom"))
                                .also { expr -> stops.forEach { (z, v) -> expr.put(z).put(v) } })
                            .put("hillshade-shadow-color", "#4E3822")
                            .put("hillshade-highlight-color", "#E8D3AC")
                            .put("hillshade-accent-color", "#6E5233")
                            .put("hillshade-illumination-direction", 315)
                            .put("hillshade-illumination-anchor", "map")
                        // Elevation tint under the hillshade: mountain masses
                        // stay visible zoomed out even where slope shading
                        // alone fades, because colour follows height itself,
                        // not slope per screen pixel. Strongest zoomed out,
                        // gentler close in so detail stays readable.
                        layers.put(
                            JSONObject().put("id", "offline-terrain-color-relief").put("type", "color-relief")
                                .put("source", reliefSourceId)
                                .put("minzoom", 0.0).put("maxzoom", 24.0)
                                .put("paint", JSONObject()
                                    .put("color-relief-color", JSONArray()
                                        .put("interpolate").put(JSONArray().put("linear"))
                                        .put(JSONArray().put("elevation"))
                                        .put(-10.0).put("#EDE3C8")
                                        .put(0.0).put("#E7D9B8")
                                        .put(100.0).put("#D8B985")
                                        .put(300.0).put("#C49A63")
                                        .put(600.0).put("#A87E4C")
                                        .put(1000.0).put("#A67E55")
                                        .put(1500.0).put("#8C6842")
                                        .put(2500.0).put("#70502F")
                                        .put(3000.0).put("#5C4128"))
                                    .put("color-relief-opacity", JSONArray()
                                        .put("interpolate").put(JSONArray().put("linear"))
                                        .put(JSONArray().put("zoom"))
                                        .put(4.5).put(0.0).put(6.5).put(0.97).put(10.0).put(0.97)
                                        .put(13.0).put(0.94).put(16.0).put(0.90)))
                        )
                        layers.put(
                            JSONObject().put("id", "offline-terrain-hillshade").put("type", "hillshade")
                                .put("source", sourceId)
                                .put("minzoom", 0.0).put("maxzoom", 24.0)
                                .put("paint", hillshadePaint(listOf(
                                    0.0 to 0.0, 4.5 to 0.0, 6.5 to 1.25, 9.0 to 1.0,
                                    12.0 to 0.55, 15.0 to 0.40, 24.0 to 0.34)))
                        )
                    }
                }
            }
            // Mask above ALL imagery and relief (field video:
            // hybrid milky rectangle and terrain green rectangle at
            // world zoom). Terrain DEM layers render after the
            // raster, so a mask placed after the raster alone was
            // painted over by color-relief/hillshade. Here the
            // sea mask + neighbouring land + boundaries sit above
            // raster, DEM and vector fills, below labels and the
            // clear area; the mask fades out by zoom 12.
            if (installed.layerType in setOf("satellite", "hybrid", "terrain")) {
                worldBaseLayers(aboveImagery = true).forEach { layers.put(it) }
            }
            // Missing main/secondary roads above imagery/relief and
            // below the collected labels; the road-style overlay copy
            // carries them to hybrid/terrain geometry and satellite
            // names, so all four layers gain them offline.
            missingRoadsData()?.let { data ->
                sources.put("oman-missing-roads", JSONObject()
                    .put("type", "geojson").put("data", data)
                    .put("attribution", "© OpenStreetMap contributors"))
                missingRoadLayers().forEach { layers.put(it) }
            }
            // All labels render above all geometry, most important first,
            // so place names win collisions over minor labels.
            labelLayersCollected.sortedBy { it.first }.forEach { layers.put(it.second) }
            // Always provide a visible base canvas. Without a background layer,
            // MapLibre paints the empty areas black; this is especially noticeable
            // for vector packages whose first tiles start at zoom 8.
            // Sea-coloured canvas at world zoom, never black:
            // neighbouring countries and the sea remain around Oman
            // in every layer (field screenshot: Oman alone in black).
            // From zoom 7.5 the canvas is the land colour instead, so
            // while land/imagery tiles reload on zoom-out inland the
            // exposed canvas matches the land and no blue board
            // flashes then vanishes (field screenshot, all layers);
            // the sea mask and land fill draw the real coast over it.
            val backgroundLayer = JSONObject()
                .put("id", "offline-map-background")
                .put("type", "background")
                .put("paint", JSONObject().put("background-color",
                    JSONArray().put("interpolate")
                        .put(JSONArray().put("linear"))
                        .put(JSONArray().put("zoom"))
                        .put(6.5).put("#A9C9DA")
                        .put(7.5).put("#EDE6D6")))
            val renderedLayers = JSONArray().put(backgroundLayer)
            worldBaseData()?.let { world ->
                sources.put("world-base", JSONObject()
                    .put("type", "geojson").put("data", world)
                    .put("attribution", "Natural Earth"))
                // Same file, capped at zoom 6 for the land fill only:
                // zooming out scales the already-loaded land tiles
                // instead of regenerating them level by level.
                sources.put("world-land-base", JSONObject()
                    .put("type", "geojson").put("data", world)
                    .put("maxzoom", 6).put("buffer", 128)
                    .put("attribution", "Natural Earth"))
                worldBaseLayers(aboveImagery = false)
                    .forEach { renderedLayers.put(it) }
            }
            for (index in 0 until layers.length()) renderedLayers.put(layers.getJSONObject(index))
            if (sources.has("world-base")) {
                worldLabelLayers().forEach { renderedLayers.put(it) }
            }
            val style = JSONObject().put("version", 8)
                .put("metadata", JSONObject()
                    .put("mapLabelRulesVersion", MAP_LABEL_RULES_VERSION))
                .put("name", "Offline ${installed.layerType} • ${installed.region}")
                .put("sources", sources)
                .put("layers", renderedLayers)
            val bundledGlyphs = bundledGlyphsDirectory()
            if (bundledGlyphs != null) {
                style.put("glyphs", "file://" + bundledGlyphs.absolutePath + "/{fontstack}/{range}.pbf")
            } else if (manifest.optJSONObject("glyphs") != null &&
                File(directory, "glyphs/NotoSansRegular/1536-1791.pbf").isFile) {
                style.put("glyphs", "file://" + directory.absolutePath + "/glyphs/{fontstack}/{range}.pbf")
            } else {
                // Borrow complete glyphs from any installed pack
                // so satellite/hybrid/terrain labels draw even
                // when this pack carries none or the road
                // overlay build failed.
                localGlyphsDirectory()?.let { glyphsDir ->
                    style.put("glyphs", "file://" + glyphsDir.absolutePath + "/{fontstack}/{range}.pbf")
                }
            }
            // Font faces: Latin only. MapLibre Native BiDi
            // already converts Arabic to reversed presentation
            // forms for the glyph PBFs; letting HarfBuzz shape
            // that again garbled/reversed every Arabic label
            // (field screenshot 2026-12-31 11:50). Arabic and
            // presentation forms therefore fall back to the
            // bundled glyph PBFs, whose stack name now has no
            // spaces so the file URL fetches cleanly.
            bundledLabelFontFile()?.let { fontFile ->
                style.put("font-faces", JSONObject().put(
                    "NotoSansRegular",
                    JSONArray().put(JSONObject().put(
                        "url", "file://" + fontFile.absolutePath)
                        .put("unicode-range", "U+0000-024F"))))
            }
            // Satellite and hybrid must not look the same: satellite is
            // pure imagery carrying labels only (road/street, wadi and
            // landmark names, no drawn geometry), while hybrid is muted
            // imagery under the full vector geometry. Terrain carries the
            // full geometry above the relief. Overlay layers whose source
            // layer the package already carries are skipped, so a current
            // hybrid pack is never drawn twice.
            if (installed.layerType in setOf("terrain", "satellite", "hybrid")) {
                runCatching {
                    val roadPackage = listInstalledLocked()
                        .filter { it.layerType == "road" && it.packageId != packageId }
                        .sortedBy { if (it.region == installed.region) 0 else 1 }
                        .firstOrNull()
                    val roadStyle = roadPackage?.let {
                        buildOfflineStyleJsonLocked(it.packageId, overImagery = true, reliefBase = installed.layerType == "terrain")
                    }?.let { JSONObject(it) }
                    if (roadStyle != null) {
                        val roadSources = roadStyle.getJSONObject("sources")
                        // Sources are copied below, only those a
                        // kept overlay layer actually references:
                        // copying every road source (world GeoJSON
                        // twice, all twelve PMTiles) made MapLibre
                        // load unused sources on every switch.
                        val ownSourceLayers = (0 until assets.length())
                            .map { assets.getJSONObject(it).optString("sourceLayer") }
                            .filter { it.isNotBlank() }.toSet()
                        val roadLayers = roadStyle.getJSONArray("layers")
                        for (index in 0 until roadLayers.length()) {
                            val layer = roadLayers.getJSONObject(index)
                            if (layer.optString("type") == "background") continue
                            // The world base is already in this style;
                            // copying the road style's copy would paint
                            // land fill over the Oman imagery.
                            if (layer.optString("id").startsWith("world-") ||
                                layer.optString("id") == "outside-oman-mask") continue
                            if (layer.optString("source-layer") in ownSourceLayers) continue
                            // Satellite: pure imagery plus buildings,
                            // landmarks and places geometry and all labels;
                            // roads/waterways geometry stays hybrid-only.
                            if (installed.layerType == "satellite" &&
                                layer.optString("type") != "symbol" &&
                                layer.optString("source-layer") !in setOf(
                                    "buildings", "points_of_interest", "populated_places",
                                    "airports", "sea_ports", "cultural_places",
                                    "health_facilities", "education_facilities",
                                    "financial_services")) continue
                            layer.put("id", "overlay-" + layer.optString("id"))
                            if (layer.has("source")) {
                                val sourceKey = layer.optString("source")
                                if (!sources.has("overlay-$sourceKey") &&
                                    roadSources.has(sourceKey)) {
                                    sources.put("overlay-$sourceKey",
                                        roadSources.getJSONObject(sourceKey))
                                }
                                layer.put("source", "overlay-$sourceKey")
                            }
                            renderedLayers.put(layer)
                        }
                        if (!style.has("glyphs") && roadStyle.has("glyphs")) {
                            style.put("glyphs", roadStyle.getString("glyphs"))
                        }
                    }
                }
            }
            style.toString()
        }.getOrNull()
    }

    /** PMTiles v3 header bytes 100/101 hold the tile min/max zoom. */
    private fun pmtilesZoomRange(file: File): Pair<Int, Int>? = runCatching {
        val header = ByteArray(HEADER_SIZE)
        DataInputStream(FileInputStream(file)).use { it.readFully(header) }
        require(String(header, 0, 7, Charsets.US_ASCII) == "PMTiles" &&
            (header[7].toInt() and 0xff) == 3)
        val minZoom = (header[100].toInt() and 0xff).coerceIn(0, 24)
        val maxZoom = (header[101].toInt() and 0xff).coerceIn(minZoom, 24)
        minZoom to maxZoom
    }.getOrNull()

    /** PMTiles v3 header bounds: int32 lon/lat x1e7 at bytes 102..117. */
    private fun pmtilesBounds(file: File): List<Double>? = runCatching {
        val header = ByteArray(HEADER_SIZE)
        DataInputStream(FileInputStream(file)).use { it.readFully(header) }
        require(String(header, 0, 7, Charsets.US_ASCII) == "PMTiles" &&
            (header[7].toInt() and 0xff) == 3)
        fun int32(offset: Int): Int =
            (header[offset].toInt() and 0xff) or
                ((header[offset + 1].toInt() and 0xff) shl 8) or
                ((header[offset + 2].toInt() and 0xff) shl 16) or
                ((header[offset + 3].toInt() and 0xff) shl 24)
        val bounds = listOf(
            int32(102) / 1e7, int32(106) / 1e7,
            int32(110) / 1e7, int32(114) / 1e7)
        require(bounds[0] < bounds[2] && bounds[1] < bounds[3])
        bounds
    }.getOrNull()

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
            require(isSafeHttpsSourceUrl(source.optString("url"))) {
                "رابط المصدر يجب أن يستخدم HTTPS صالحاً دون بيانات اعتماد مضمّنة"
            }
            attributions += source.optString("attribution")
        }

        val assets = manifest.optJSONArray("assets") ?: throw IllegalArgumentException("قائمة الملفات مفقودة")
        require(assets.length() in 1..20) { "عدد ملفات الخرائط غير صالح" }
        val roles = mutableSetOf<String>()
        val files = mutableSetOf<String>()
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val fileName = asset.optString("file").trim()
            val role = asset.optString("role").trim()
            require(fileName.matches(Regex("[A-Za-z0-9._-]+\\.pmtiles")) && files.add(fileName)) {
                "اسم ملف PMTiles غير صالح أو مكرر"
            }
            require(role in setOf("vector", "raster", "raster-dem")) {
                "دور ملف الخريطة غير صالح"
            }
            if (role != "vector") {
                require(roles.add(role)) { "دور ملف الخريطة غير صالح أو مكرر" }
            } else {
                roles.add(role)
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
        val glyphConfig = manifest.optJSONObject("glyphs")
        val glyphFontStack = glyphConfig?.optString("fontStack")?.trim().orEmpty()
        if (glyphConfig != null) {
            require(glyphConfig.optString("template") == "glyphs/{fontstack}/{range}.pbf") {
                "قالب Glyphs غير مدعوم"
            }
            require(glyphFontStack.matches(Regex("[A-Za-z0-9._ -]{1,100}"))) {
                "اسم مجموعة الخطوط غير صالح"
            }
            val glyphFiles = glyphConfig.optJSONArray("files")
                ?: throw IllegalArgumentException("قائمة ملفات Glyphs مفقودة")
            require(glyphFiles.length() in 1..1024) { "عدد ملفات Glyphs غير صالح" }
            val seenGlyphs = mutableSetOf<String>()
            for (i in 0 until glyphFiles.length()) {
                val glyph = glyphFiles.getJSONObject(i)
                val name = glyph.optString("file").trim()
                require(name.matches(Regex("glyphs/[A-Za-z0-9._ -]{1,100}/[0-9]{1,6}-[0-9]{1,6}\\.pbf")) &&
                    name.startsWith("glyphs/$glyphFontStack/") && seenGlyphs.add(name)) {
                    "مسار ملف Glyphs غير صالح أو مكرر"
                }
                val range = Regex("([0-9]+)-([0-9]+)\\.pbf$").find(name)
                    ?: throw IllegalArgumentException("نطاق Glyphs غير صالح")
                val start = range.groupValues[1].toInt()
                val end = range.groupValues[2].toInt()
                require(start % 256 == 0 && end - start == 255) { "نطاق Glyphs يجب أن يغطي 256 رمزاً" }
                val file = File(dir, name).canonicalFile
                require(file.isFile && file.path.startsWith(dir.canonicalPath + File.separator) &&
                    file.length() in 1..MAX_GLYPH_FILE) { "ملف Glyphs مفقود أو حجمه غير صالح: $name" }
                require(sha256(file) == glyph.optString("sha256").lowercase(java.util.Locale.ROOT)) {
                    "فشل التحقق من بصمة Glyphs: $name"
                }
            }
        }
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val labelLayerIds = mutableSetOf<String>()
            val labels = asset.optJSONObject("labels")
            val labelLayers = asset.optJSONArray("labelLayers")
            require(labels == null || labelLayers == null) {
                "استخدم labels القديم أو labelLayers الجديد، وليس كليهما"
            }
            val configs = labelLayers ?: labels?.let { JSONArray().put(
                JSONObject(it.toString()).put("id", "default").put("priority", 100)
            ) } ?: continue
            require(asset.optString("role") == "vector") {
                "تسميات النصوص تتطلب ملف متجهات"
            }
            require(glyphConfig != null) { "تسميات النصوص تتطلب ملفات Glyphs محلية" }
            require(configs.length() in 1..16) { "عدد طبقات التسميات غير صالح" }
            for (labelIndex in 0 until configs.length()) {
                val label = configs.getJSONObject(labelIndex)
                val labelId = label.optString("id").trim()
                require(labelId.matches(Regex("[A-Za-z0-9_-]{1,48}")) && labelLayerIds.add(labelId)) {
                    "معرّف طبقة التسمية غير صالح أو مكرر"
                }
                require(label.optString("sourceLayer").matches(Regex("[A-Za-z0-9_.-]{1,100}"))) {
                    "طبقة مصدر التسميات غير صالحة"
                }
                require(label.optString("field").matches(Regex("[A-Za-z0-9_:.-]{1,100}"))) {
                    "حقل اسم المعلم غير صالح"
                }
                require(label.optString("fontStack") == glyphFontStack) {
                    "مجموعة الخطوط في التسميات لا تطابق ملفات Glyphs"
                }
                val minZoom = label.optDouble("minZoom", -1.0)
                val maxZoom = label.optDouble("maxZoom", -1.0)
                val textSize = label.optDouble("textSize", -1.0)
                val priority = label.optInt("priority", -1)
                val padding = label.optInt("textPadding", 2)
                val haloWidth = label.optDouble("haloWidth", 1.25)
                val placement = label.optString("placement", "point")
                val geometryType = label.optString("geometryType")
                val rotationAlignment = label.optString("rotationAlignment",
                    if (placement == "point") "viewport" else "map")
                val maxAngle = label.optDouble("maxAngle", 45.0)
                val symbolSpacing = label.optInt("symbolSpacing", 250)
                val fallbackField = label.optString("fallbackField")
                require(minZoom in 0.0..24.0 && maxZoom in 0.0..24.0 && minZoom <= maxZoom &&
                    textSize in 8.0..24.0 && priority in 0..10000 && padding in 0..256 &&
                    haloWidth in 0.0..4.0 && placement in setOf("point", "line", "line-center") &&
                    (geometryType.isBlank() || geometryType in setOf("Point", "LineString", "Polygon")) &&
                    rotationAlignment in setOf("map", "viewport") && maxAngle in 0.0..180.0 &&
                    symbolSpacing in 1..2000 &&
                    (fallbackField.isBlank() || fallbackField.matches(Regex("[A-Za-z0-9_:.-]{1,100}")))) {
                    "إعدادات أولوية أو موضع أو تكبير أو نص التسميات غير صالحة"
                }
                require(label.optString("textColor", "#34312B").matches(Regex("#[A-Fa-f0-9]{6}")) &&
                    label.optString("haloColor", "#FFF8EC").matches(Regex("#[A-Fa-f0-9]{6}"))) {
                    "ألوان التسميات غير صالحة"
                }
            }
        }

        val vectorAssetCount = (0 until assets.length()).count {
            assets.getJSONObject(it).optString("role") == "vector"
        }
        when (type) {
            "road" -> require(roles == setOf("vector") && vectorAssetCount in 1..20 && assets.length() in 1..20) {
                "حزمة الطرق تتطلب ملف MVT متجهاً واحداً أو أكثر"
            }
            "satellite" -> require(roles == setOf("raster") && assets.length() == 1) {
                "حزمة الأقمار الصناعية تتطلب ملف صور نقطية واحداً"
            }
            "hybrid" -> require(roles == setOf("vector", "raster") && vectorAssetCount >= 1 && assets.length() in 2..20) {
                "حزمة Hybrid تتطلب ملف صور واحداً وملف MVT متجهاً واحداً أو أكثر"
            }
            "terrain" -> require(
                (roles == setOf("raster-dem") && assets.length() == 1) ||
                    (roles == setOf("raster", "raster-dem") && assets.length() == 2)
            ) {
                "حزمة Terrain تتطلب ملف ارتفاعات raster-dem واحداً، واختيارياً تظليلاً مرسوماً raster"
            }
        }
        return InstalledOfflineMapPackage(id, version, region, type, assets.length(), attributions.distinct())
    }

    private fun isSafeHttpsSourceUrl(value: String): Boolean =
        runCatching {
            URL(value).let { url ->
                url.protocol.equals("https", ignoreCase = true) &&
                    !url.host.isNullOrBlank() && url.userInfo == null
            }
        }.getOrDefault(false)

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
        when (role) {
            "vector" -> require(tileType == 1) { "ملف الطرق ليس MVT" }
            "raster-dem" -> require(tileType == 2) {
                "بلاطات الارتفاع يجب أن تكون PNG غير فاقدة للحفاظ على قيم الارتفاع"
            }
            else -> require(tileType in 2..5) { "نوع بلاطات الصور غير مدعوم" }
        }
    }

    private fun summary(json: JSONObject): InstalledOfflineMapPackage {
        val sources = json.optJSONArray("sources") ?: JSONArray()
        val attribution = (0 until sources.length()).mapNotNull {
            sources.optJSONObject(it)?.optString("attribution")?.takeIf(String::isNotBlank)
        }
        val sourceReleases = (0 until sources.length()).mapNotNull { index ->
            val source = sources.optJSONObject(index) ?: return@mapNotNull null
            val name = source.optString("name").takeIf(String::isNotBlank) ?: source.optString("id")
            val release = source.optString("release").takeIf(String::isNotBlank) ?: return@mapNotNull null
            "$name: $release"
        }
        return InstalledOfflineMapPackage(
            json.getString("packageId"), json.getString("version"), json.getString("region"),
            json.getString("layerType"), json.optJSONArray("assets")?.length() ?: 0, attribution,
            json.optString("dataUpdatedAt", json.getString("version")), sourceReleases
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
        private val INSTALL_LOCKS = ConcurrentHashMap<String, Any>()
        private val GLYPHS_LOCKS = ConcurrentHashMap<String, Any>()
        private val SUPPORTED_LAYER_TYPES = setOf("road", "satellite", "hybrid", "terrain")
        private const val HEADER_SIZE = 127
        private const val MAX_MANIFEST = 1024L * 1024
        private const val MAX_ASSET = 1024L * 1024 * 1024
        private const val MAX_GLYPH_FILE = 16L * 1024 * 1024
        private const val MAX_ARCHIVE_ENTRIES = 1033
        private const val MAX_PACKAGE = 2L * 1024 * 1024 * 1024
        private const val MAX_WRAPPER_OVERHEAD = 64L * 1024 * 1024
        private const val MAX_COUNTRY_BUNDLE = 8L * 1024 * 1024 * 1024
        private const val ORPHAN_TEMP_MAX_AGE_MS = 24L * 60 * 60 * 1000
    }
}
