package com.mahi902.weblet

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView

/** Credits screen: author, links, and open-source acknowledgements. */
class CreditsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val onSurface = themeColor(com.google.android.material.R.attr.colorOnSurface)
        val variant = themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        column.addView(MaterialToolbar(this).apply {
            title = getString(R.string.credits_title)
            navigationIcon = icon(R.drawable.ic_arrow_back, com.google.android.material.R.attr.colorOnSurface)
            navigationContentDescription = getString(R.string.close)
            setNavigationOnClickListener { finish() }
        })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(8), dp(20), dp(32))
        }

        // hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(32), dp(16), dp(32))
            background = GradientDrawable().apply { setColor(0xFFFFF59D.toInt()) }
                .apply { cornerRadius = dp(28).toFloat() }
        }
        hero.addView(ImageView(this).apply {
            setImageDrawable(android.graphics.drawable.LayerDrawable(arrayOf(
                androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_bg),
                androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_launcher_foreground),
            )))
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(24).toFloat()) }
            }
            contentDescription = getString(R.string.app_name)
        }, LinearLayout.LayoutParams(dp(96), dp(96)))
        hero.addView(TextView(this).apply {
            text = getString(R.string.app_name); textSize = 28f; setTextColor(0xFF111111.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        })
        hero.addView(TextView(this).apply {
            text = getString(R.string.launch_tagline); textSize = 14f; setTextColor(0xCC111111.toInt()); gravity = Gravity.CENTER
        })
        body.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(label(getString(R.string.credits_made_by)))
        body.addView(linkCard("Mahi902", getString(R.string.credits_profile), R.drawable.ic_person, "https://github.com/Mahi902"))
        body.addView(linkCard("Mahi902/Weblet", getString(R.string.credits_repo), R.drawable.ic_code, "https://github.com/Mahi902/Weblet"))

        body.addView(label(getString(R.string.credits_thanks)))
        body.addView(TextView(this).apply {
            text = getString(R.string.credits_libs); textSize = 14f; setTextColor(variant); setLineSpacing(0f, 1.2f)
            setPadding(dp(4), dp(4), dp(4), dp(4))
        })
        body.addView(TextView(this).apply {
            text = "v" + (try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { "" }); textSize = 12f; setTextColor(variant); gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        column.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(column)
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 14f; isAccessibilityHeading = true
        setTextColor(themeColor(com.google.android.material.R.attr.colorPrimary))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(24); bottomMargin = dp(8) }
    }

    private fun linkCard(title: String, sub: String, iconRes: Int, url: String): View {
        val card = MaterialCardView(this).apply {
            radius = dp(16).toFloat(); isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8) }
            contentDescription = "$title, $sub"
            setOnClickListener {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (e: ActivityNotFoundException) { Toast.makeText(this@CreditsActivity, R.string.credits_open_failed, Toast.LENGTH_SHORT).show() }
            }
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(14), dp(16), dp(14)) }
        row.addView(ImageView(this).apply { setImageDrawable(icon(iconRes, com.google.android.material.R.attr.colorPrimary)) }, LinearLayout.LayoutParams(dp(28), dp(28)))
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(8), 0) }
        t.addView(TextView(this).apply { text = title; textSize = 17f; setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface)) })
        t.addView(TextView(this).apply { text = sub; textSize = 13f; setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant)) })
        row.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(ImageView(this).apply { setImageDrawable(icon(R.drawable.ic_open_in_new)) }, LinearLayout.LayoutParams(dp(24), dp(24)))
        card.addView(row)
        return card
    }
}
