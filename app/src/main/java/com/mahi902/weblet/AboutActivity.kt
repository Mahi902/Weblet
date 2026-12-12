package com.mahi902.weblet

import android.os.Bundle
import android.text.method.LinkMovementMethod
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import java.io.File
import java.util.concurrent.Executors

/**
 * About page rendered from assets/ABOUT.md. The same file lives in the repo, and the app refreshes its
 * copy from there (https only, size-capped); the bundled/cached copy is shown instantly and offline.
 */
class AboutActivity : AppCompatActivity() {
    private lateinit var body: TextView
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        column.addView(MaterialToolbar(this).apply {
            title = getString(R.string.about_title)
            navigationIcon = icon(R.drawable.ic_arrow_back, com.google.android.material.R.attr.colorOnSurface)
            navigationContentDescription = getString(R.string.close)
            setNavigationOnClickListener { finish() }
        })
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(16), dp(24), dp(32)) }
        body = TextView(this).apply {
            textSize = 15f
            setLineSpacing(0f, 1.25f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setLinkTextColor(themeColor(com.google.android.material.R.attr.colorPrimary))
            movementMethod = LinkMovementMethod.getInstance()
            setTextIsSelectable(true)
        }
        status = TextView(this).apply {
            textSize = 12f
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(24), 0, 0)
        }
        inner.addView(body); inner.addView(status)
        column.addView(ScrollView(this).apply { addView(inner) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(column)

        val cache = File(filesDir, "about_cache.md")
        val local = try { if (cache.exists()) cache.readText() else assets.open("ABOUT.md").bufferedReader().use { it.readText() } }
        catch (e: Exception) { assets.open("ABOUT.md").bufferedReader().use { it.readText() } }
        show(local)
        status.setText(R.string.about_offline)

        Executors.newSingleThreadExecutor().execute {
            try {
                val bytes = Net.download(URL, 64L * 1024, "text/plain")
                val fresh = String(bytes, Charsets.UTF_8)
                if (fresh.isNotBlank()) {
                    cache.writeText(fresh)
                    runOnUiThread { if (!isFinishing && !isDestroyed) { show(fresh); status.setText(R.string.about_online) } }
                }
            } catch (e: Exception) { /* stay on the local copy */ }
        }
    }

    private fun show(md: String) {
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        body.text = Markdown.render(
            md, themeColor(com.google.android.material.R.attr.colorPrimary),
            themeColor(com.google.android.material.R.attr.colorSurfaceVariant), mapOf("version" to version),
        )
    }

    companion object {
        const val URL = "https://raw.githubusercontent.com/Mahi902/Weblet/main/app/src/main/assets/ABOUT.md"
    }
}
