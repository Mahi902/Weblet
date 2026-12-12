package com.mahi902.weblet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlin.math.roundToInt

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun Context.themeColor(attr: Int, def: Int = 0xFF888888.toInt()): Int {
    val tv = TypedValue()
    return if (theme.resolveAttribute(attr, tv, true)) {
        if (tv.resourceId != 0) ContextCompat.getColor(this, tv.resourceId) else tv.data
    } else def
}

fun Context.selectableBg(): Drawable? {
    val tv = TypedValue()
    theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)
    return ContextCompat.getDrawable(this, tv.resourceId)
}

/** Tinted vector icon from the Material Symbols set shipped in res/drawable. */
fun Context.icon(res: Int, attr: Int = com.google.android.material.R.attr.colorOnSurfaceVariant): Drawable? =
    ContextCompat.getDrawable(this, res)?.mutate()?.also { DrawableCompat.setTint(it, themeColor(attr)) }

fun errorText(e: Throwable): String = when (e) {
    is ValidationException -> e.problems.joinToString("\n") { "• $it" }
    else -> e.message ?: e.javaClass.simpleName
}

fun Context.showError(title: String, e: Throwable) = showMessage(title, errorText(e))

fun Context.showMessage(title: String, msg: String) {
    MaterialAlertDialogBuilder(this).setTitle(title).setMessage(msg).setPositiveButton(android.R.string.ok, null).show()
}

fun Context.hintText(text: String): TextView = TextView(this).apply {
    this.text = text
    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
    setPadding(0, dp(8), 0, dp(8))
}

fun Context.field(
    hint: String,
    value: String,
    inputType: Int = InputType.TYPE_CLASS_TEXT,
    multiline: Boolean = false,
    validator: ((String) -> String?)? = null,
    onChange: (String) -> Unit,
): TextInputLayout {
    val til = TextInputLayout(this)
    til.hint = hint
    til.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(8) }
    val et = TextInputEditText(til.context)
    Symbols.suggestOn(et)
    et.setText(value)
    et.inputType = inputType or if (multiline) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
    til.addView(et)
    et.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
        override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) {
            val t = s?.toString() ?: ""
            til.error = validator?.invoke(t)
            onChange(t)
        }
    })
    if (validator != null) til.error = validator(value)
    return til
}

fun Context.intField(hint: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit): TextInputLayout =
    field(
        hint, value.toString(), InputType.TYPE_CLASS_NUMBER,
        validator = { t -> if (t.toIntOrNull()?.let { it in min..max } == true) null else "Enter a number from $min to $max" },
    ) { t -> t.toIntOrNull()?.let { if (it in min..max) onChange(it) } }

fun Context.colorField(hint: String, value: String, allowEmpty: Boolean = false, onChange: (String) -> Unit): TextInputLayout =
    field(
        hint, value,
        validator = { t -> if ((allowEmpty && t.isEmpty()) || Rx.color.matches(t)) null else "Use #RRGGBB or #AARRGGBB" },
    ) { onChange(it) }

fun Context.spinnerRow(label: String, options: List<String>, selected: Int, onSelected: (Int) -> Unit): View {
    val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, 0) }
    box.addView(TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
    })
    val sp = Spinner(this)
    sp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, options)
    sp.setSelection(selected)
    sp.contentDescription = label
    sp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = onSelected(pos)
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }
    box.addView(sp, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    return box
}

fun Context.textButton(label: String, desc: String, onClick: () -> Unit): TextView = TextView(this).apply {
    text = label
    textSize = 18f
    gravity = Gravity.CENTER
    minWidth = dp(48)
    minHeight = dp(48)
    contentDescription = desc
    isClickable = true
    isFocusable = true
    background = selectableBg()
    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
    setOnClickListener { onClick() }
}

class Row(
    val title: String,
    val subtitle: String,
    val thumb: Bitmap?,
    val onClick: () -> Unit,
    val onMore: ((View) -> Unit)? = null,
)

class RowAdapter : RecyclerView.Adapter<RowAdapter.VH>() {
    var rows: List<Row> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class VH(val card: MaterialCardView, val thumb: ImageView, val title: TextView, val sub: TextView, val more: TextView) :
        RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val card = MaterialCardView(c).apply {
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { setMargins(c.dp(12), c.dp(6), c.dp(12), c.dp(6)) }
            radius = c.dp(20).toFloat()
            cardElevation = c.dp(1).toFloat()
            setCardBackgroundColor(ContextCompat.getColor(c, R.color.card_bg))
            strokeWidth = c.dp(1)
            strokeColor = c.themeColor(com.google.android.material.R.attr.colorOutline).let { (it and 0x00FFFFFF) or 0x40000000 }
            isClickable = true
            isFocusable = true
        }
        val line = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(c.dp(12), c.dp(12), c.dp(4), c.dp(12)) }
        val thumb = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        line.addView(thumb, LinearLayout.LayoutParams(c.dp(84), c.dp(84)))
        val texts = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(c.dp(14), 0, c.dp(8), 0) }
        val title = TextView(c).apply {
            textSize = 17f
            setTextColor(c.themeColor(com.google.android.material.R.attr.colorOnSurface))
        }
        val sub = TextView(c).apply {
            textSize = 13f
            setTextColor(c.themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        }
        texts.addView(title); texts.addView(sub)
        line.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val more = c.textButton("", c.getString(R.string.more_options)) {}.apply { setCompoundDrawablesWithIntrinsicBounds(c.icon(R.drawable.ic_more_vert), null, null, null) }
        line.addView(more)
        card.addView(line)
        return VH(card, thumb, title, sub, more)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        h.title.text = r.title
        h.sub.text = r.subtitle
        h.thumb.setImageBitmap(r.thumb)
        h.thumb.contentDescription = h.card.context.getString(R.string.preview_of, r.title)
        h.card.setOnClickListener { r.onClick() }
        h.more.visibility = if (r.onMore == null) View.GONE else View.VISIBLE
        h.more.setOnClickListener { v -> r.onMore?.invoke(v) }
    }

    override fun getItemCount() = rows.size
}
