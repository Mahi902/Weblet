package com.mahi902.weblet

import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A verified, immutable .weblet package. */
class LoadedPackage(
    val id: String,
    val version: String,
    val spec: WidgetSpec,
    val assets: Map<String, ByteArray>,
    val sha256: String,
    val createdAt: String,
    val builder: String,
)

/** An editable .wledit project. */
class Project(
    var projectId: String,
    var widgetId: String,
    var version: String,
    var spec: WidgetSpec,
    val assets: MutableMap<String, ByteArray>,
    var created: String,
    var modified: String,
)

object Packages {
    private val entryRx = Regex("^(manifest\\.json|widget\\.json|project\\.json|assets/[A-Za-z0-9._-]{1,64}\\.(png|jpg|jpeg|webp))$")
    private const val FIXED_TIME = 315619200000L // 1980-01-02, keeps archives reproducible

    fun sha256(b: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    /** Reads a zip defensively: whitelisted names, entry/size caps counted on real bytes, no directories. */
    fun readZip(bytes: ByteArray): Map<String, ByteArray> {
        if (bytes.size > Limits.MAX_PACKAGE_BYTES) throw ValidationException("File is too large")
        val out = LinkedHashMap<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name
                    if (!entryRx.matches(name)) throw ValidationException("Unexpected file in package: $name")
                    if (out.containsKey(name)) throw ValidationException("Duplicate file in package: $name")
                    if (out.size >= Limits.MAX_ENTRIES) throw ValidationException("Package contains too many files")
                    val cap = if (name.startsWith("assets/")) Limits.MAX_ASSET_BYTES else Limits.MAX_JSON_FILE
                    val buf = ByteArrayOutputStream()
                    val tmp = ByteArray(8192)
                    var n = 0L
                    while (true) {
                        val r = zin.read(tmp)
                        if (r < 0) break
                        n += r
                        if (n > cap) throw ValidationException("$name is too large")
                        buf.write(tmp, 0, r)
                    }
                    total += n
                    if (total > Limits.MAX_PACKAGE_BYTES) throw ValidationException("Package is too large when unpacked")
                    out[name] = buf.toByteArray()
                }
            }
        } catch (e: ZipException) {
            throw ValidationException("Not a valid Weblet file (corrupt archive)")
        } catch (e: IOException) {
            throw ValidationException("Could not read file: ${e.message}")
        }
        return out
    }

    /** "weblet", "wledit" or null. */
    fun kind(bytes: ByteArray): String? {
        val f = readZip(bytes)
        return when {
            f.containsKey("manifest.json") -> "weblet"
            f.containsKey("project.json") -> "wledit"
            else -> null
        }
    }

    private fun json(files: Map<String, ByteArray>, name: String): JSONObject {
        val b = files[name] ?: throw ValidationException("Missing $name")
        return try {
            JSONObject(String(b, Charsets.UTF_8))
        } catch (e: JSONException) {
            throw ValidationException("$name is not valid JSON")
        }
    }

    private fun checkVersions(o: JSONObject) {
        val fv = o.optInt("formatVersion", -1)
        if (fv < 1) throw ValidationException("Missing or invalid formatVersion")
        if (fv > FORMAT_VERSION) throw ValidationException("This file needs a newer version of Weblet (format $fv)")
        if (o.optInt("minAppVersion", 1) > APP_VERSION_CODE) throw ValidationException("This file needs a newer version of Weblet")
    }

    // ------------------------------------------------------------ .weblet

    fun readWeblet(bytes: ByteArray): LoadedPackage {
        val files = readZip(bytes)
        if (!files.containsKey("manifest.json")) {
            throw ValidationException(
                if (files.containsKey("project.json")) "This is an editable .wledit project, not a .weblet package"
                else "Not a Weblet package (manifest.json missing)",
            )
        }
        val m = json(files, "manifest.json")
        if (m.optString("format") != "weblet") throw ValidationException("Not a .weblet package")
        checkVersions(m)
        val id = m.optString("id")
        if (!Rx.id.matches(id)) throw ValidationException("Invalid widget id in manifest")
        val version = m.optString("version")
        if (!Rx.version.matches(version)) throw ValidationException("Invalid version in manifest")
        val declared = m.optJSONObject("files") ?: throw ValidationException("Manifest has no file list")
        val actual = files.keys.filter { it != "manifest.json" }.toSet()
        val declaredNames = declared.keys().asSequence().toSet()
        if (declaredNames != actual) throw ValidationException("File list does not match the manifest")
        for (name in actual) {
            if (!declared.optString(name).equals(sha256(files.getValue(name)), ignoreCase = true)) {
                throw ValidationException("Integrity check failed for $name")
            }
        }
        val spec = parseWidget(json(files, "widget.json"))
        val assets = files.filterKeys { it.startsWith("assets/") }
        val problems = Validation.validate(spec, assets.keys)
        if (problems.isNotEmpty()) throw ValidationException(problems)
        return LoadedPackage(id, version, spec, assets, sha256(bytes), m.optString("createdAt"), m.optString("builder"))
    }

    fun writeWeblet(spec: WidgetSpec, id: String, version: String, assets: Map<String, ByteArray>, createdAt: String): ByteArray {
        val used = assets.filterKeys { k -> spec.elements.any { it.type == "image" && it.asset == k } }
        val problems = Validation.validateExport(spec, used.keys, id, version)
        if (problems.isNotEmpty()) throw ValidationException(problems)
        val widgetBytes = spec.toJson().toString(2).toByteArray(Charsets.UTF_8)
        val files = JSONObject().put("widget.json", sha256(widgetBytes))
        val sorted = used.toSortedMap()
        sorted.forEach { (n, b) -> files.put(n, sha256(b)) }
        val manifest = JSONObject()
            .put("format", "weblet").put("formatVersion", FORMAT_VERSION).put("minAppVersion", if (spec.tapZones.isNotEmpty()) 3 else if (spec.script.isNotEmpty()) 2 else 1)
            .put("immutable", true).put("id", id).put("version", version)
            .put("name", spec.name).put("author", spec.author)
            .put("createdAt", createdAt).put("builder", BUILDER_NAME).put("files", files)
        val entries = mutableListOf("manifest.json" to manifest.toString(2).toByteArray(Charsets.UTF_8), "widget.json" to widgetBytes)
        sorted.forEach { (n, b) -> entries += n to b }
        return zipOf(entries)
    }

    // ------------------------------------------------------------ .wledit

    fun readWledit(bytes: ByteArray): Project {
        val files = readZip(bytes)
        if (!files.containsKey("project.json")) {
            throw ValidationException(
                if (files.containsKey("manifest.json")) "This is a finalized .weblet package; it cannot be opened for editing"
                else "Not a Weblet project (project.json missing)",
            )
        }
        val o = json(files, "project.json")
        if (o.optString("format") != "wledit") throw ValidationException("Not a .wledit project")
        checkVersions(o)
        val widgetId = o.optString("widgetId")
        val version = o.optString("version", "1.0.0")
        val spec = parseWidget(o.optJSONObject("widget") ?: throw ValidationException("Project has no widget"))
        val assets = files.filterKeys { it.startsWith("assets/") }.toMutableMap()
        return Project(
            projectId = o.optString("projectId").ifEmpty { UUID.randomUUID().toString() },
            widgetId = widgetId, version = version, spec = spec, assets = assets,
            created = o.optString("createdAt", nowIso()), modified = o.optString("modifiedAt", nowIso()),
        )
    }

    fun writeWledit(p: Project): ByteArray {
        val used = p.assets.filterKeys { k -> p.spec.elements.any { it.type == "image" && it.asset == k } }.toSortedMap()
        val o = JSONObject()
            .put("format", "wledit").put("formatVersion", FORMAT_VERSION).put("minAppVersion", if (p.spec.tapZones.isNotEmpty()) 3 else if (p.spec.script.isNotEmpty()) 2 else 1)
            .put("projectId", p.projectId).put("widgetId", p.widgetId).put("version", p.version)
            .put("createdAt", p.created).put("modifiedAt", p.modified).put("builder", BUILDER_NAME)
            .put("widget", p.spec.toJson())
        val entries = mutableListOf("project.json" to o.toString(2).toByteArray(Charsets.UTF_8))
        used.forEach { (n, b) -> entries += n to b }
        return zipOf(entries)
    }

    internal fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            for ((name, data) in entries) {
                val e = ZipEntry(name)
                e.time = FIXED_TIME
                z.putNextEntry(e)
                z.write(data)
                z.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
