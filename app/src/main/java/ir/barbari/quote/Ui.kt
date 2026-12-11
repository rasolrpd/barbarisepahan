package ir.barbari.quote

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Ui {
    val BROWN = 0xFF6F4E37.toInt()
    val ACCENT = 0xFFC08552.toInt()
    val BG = 0xFFFBF6F0.toInt()
    val LINE = 0xFFE8D5C4.toInt()
    val DEEP = 0xFF3E2723.toInt()
    val MUTED = 0xFF7A6552.toInt()
    val GREEN = 0xFF16A34A.toInt()
    val RED = 0xFFB91C1C.toInt()

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun rounded(c: Context, fill: Int, stroke: Int = 0, radiusDp: Int = 14, strokeDp: Int = 1): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(fill)
        g.cornerRadius = dp(c, radiusDp).toFloat()
        if (stroke != 0) g.setStroke(dp(c, strokeDp), stroke)
        return g
    }

    fun text(
        c: Context,
        s: String,
        size: Float = 15f,
        bold: Boolean = false,
        color: Int = DEEP,
        center: Boolean = false
    ): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        if (center) t.gravity = Gravity.CENTER_HORIZONTAL
        t.setLineSpacing(0f, 1.3f)
        return t
    }

    fun button(c: Context, label: String, filled: Boolean = true, onClick: () -> Unit): Button {
        val b = Button(c)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.setTypeface(b.typeface, Typeface.BOLD)
        b.minHeight = dp(c, 52)
        b.minimumHeight = dp(c, 52)
        b.stateListAnimator = null
        if (filled) {
            b.setTextColor(Color.WHITE)
            b.background = rounded(c, BROWN)
        } else {
            b.setTextColor(BROWN)
            b.background = rounded(c, Color.WHITE, BROWN, 14, 2)
        }
        b.setOnClickListener { onClick() }
        return b
    }

    fun input(c: Context, hint: String, lines: Int = 1, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
        val e = EditText(c)
        e.hint = hint
        e.textSize = 15f
        e.setTextColor(DEEP)
        e.setHintTextColor(0xFF9CA3AF.toInt())
        if (lines > 1) {
            e.inputType = type or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            e.minLines = lines
            e.gravity = Gravity.TOP or Gravity.START
        } else {
            e.inputType = type
        }
        e.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        e.background = rounded(c, Color.WHITE, LINE, 14, 1)
        e.minHeight = dp(c, 50)
        return e
    }

    fun column(c: Context, padDp: Int = 20): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(c, padDp), dp(c, padDp), dp(c, padDp), dp(c, padDp))
        return l
    }

    fun card(c: Context): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12))
        l.background = rounded(c, Color.WHITE, LINE, 16, 1)
        return l
    }

    fun page(c: Context, content: View): ScrollView {
        val s = ScrollView(c)
        s.setBackgroundColor(BG)
        s.isFillViewport = true
        s.addView(content)
        return s
    }
}

fun LinearLayout.addv(v: View, topDp: Int = 0, bottomDp: Int = 0) {
    val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    lp.topMargin = Ui.dp(context, topDp)
    lp.bottomMargin = Ui.dp(context, bottomDp)
    addView(v, lp)
}
