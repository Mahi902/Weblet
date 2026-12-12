package com.mahi902.weblet

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.UnknownHostException
import kotlin.math.abs

/** HTTPS-only networking with size caps, timeouts, manual redirect checks and a private-network block. */
object Net {
    private const val UA = "Weblet/1.0 (Android)"

    private fun checkHost(host: String) {
        val addrs = try {
            InetAddress.getAllByName(host)
        } catch (e: UnknownHostException) {
            throw IOException("Could not find server $host")
        }
        for (a in addrs) {
            val b = a.address
            val uniqueLocal6 = b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC
            if (a.isLoopbackAddress || a.isAnyLocalAddress || a.isSiteLocalAddress || a.isLinkLocalAddress ||
                a.isMulticastAddress || uniqueLocal6
            ) throw IOException("Addresses on private networks are not allowed")
        }
    }

    fun download(url: String, maxBytes: Long, accept: String = "*/*"): ByteArray {
        var current = url
        repeat(6) {
            if (!Validation.isHttps(current)) throw IOException("Only secure https:// addresses are allowed")
            val u = URL(current)
            checkHost(u.host)
            val conn = u.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", accept)
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: throw IOException("Redirect without a location")
                    current = URL(u, loc).toString()
                    return@repeat
                }
                if (code != 200) throw IOException("Server responded with HTTP $code")
                if (conn.contentLengthLong > maxBytes) throw IOException("Response is too large")
                conn.inputStream.use { ins ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        total += r
                        if (total > maxBytes) throw IOException("Response is too large")
                        out.write(buf, 0, r)
                    }
                    return out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    private fun resolve(root: Any, path: String): Any? {
        var cur: Any? = root
        for (seg in path.split('.')) {
            cur = when (cur) {
                is JSONObject -> if (cur.has(seg)) cur.get(seg) else return null
                is JSONArray -> {
                    val i = seg.toIntOrNull() ?: return null
                    if (i in 0 until cur.length()) cur.get(i) else return null
                }
                else -> return null
            }
        }
        return if (cur == null || cur == JSONObject.NULL) null else cur
    }

    private fun format(v: Any): String? = when (v) {
        is String -> v.take(200)
        is Double -> if (v % 1.0 == 0.0 && abs(v) < 1e15) v.toLong().toString() else v.toString()
        is Number, is Boolean -> v.toString()
        else -> null // objects/arrays are not rendered
    }

    /** Fetches the JSON document and extracts every declared variable; missing values fall back to defaults. */
    fun fetchVars(src: DataSource): Map<String, String> {
        val body = download(src.url, Limits.MAX_JSON_RESPONSE.toLong(), "application/json")
        val root = try {
            JSONTokener(String(body, Charsets.UTF_8)).nextValue()
        } catch (e: JSONException) {
            throw IOException("Response is not valid JSON")
        }
        if (root !is JSONObject && root !is JSONArray) throw IOException("Response must be a JSON object or array")
        val out = LinkedHashMap<String, String>()
        for (v in src.vars) out[v.name] = resolve(root, v.path)?.let { format(it) } ?: v.default
        return out
    }
}
