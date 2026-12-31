package io.github.musenwill.pedesis

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.min

/**
 * The round clear button in the bottom-left corner (promote.md 5.2): a light grey disc with a
 * grey trash glyph, a shade darker while pressed. Nothing else: no ripple, text, sound or
 * vibration. A click means press and release inside; sliding off before releasing does nothing,
 * which is what the default clickable View already does.
 */
class ClearButton(context: Context) : View(context) {
    private val sizePx = dp(SIZE_DP).toInt()
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GLYPH
        style = Paint.Style.STROKE
        strokeWidth = dp(GLYPH_STROKE_DP)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** Trash can in dp around the origin, [SIZE_DP] tall in all. */
    private val trash = Path().apply {
        moveTo(-8f, -7f); lineTo(8f, -7f)                               // lid
        moveTo(-2.5f, -7f); lineTo(-2.5f, -11f); lineTo(2.5f, -11f)     // handle
        lineTo(2.5f, -7f)
        moveTo(-6f, -7f); lineTo(-6f, 11f); lineTo(6f, 11f); lineTo(6f, -7f)   // body
        moveTo(-2.5f, -2f); lineTo(-2.5f, 7f)                           // ribs
        moveTo(2.5f, -2f); lineTo(2.5f, 7f)
    }

    init {
        isClickable = true
        contentDescription = context.getString(R.string.clear)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(sizePx, widthMeasureSpec), resolveSize(sizePx, heightMeasureSpec))
    }

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        invalidate()                    // no background to redraw itself
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        disc.color = if (isPressed) PRESSED else REST
        canvas.drawCircle(cx, cy, min(width, height) / 2f, disc)
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(width / SIZE_DP, height / SIZE_DP)
        canvas.drawPath(trash, glyph)
        canvas.restore()
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    private companion object {
        const val SIZE_DP = 48f
        const val GLYPH_STROKE_DP = 1.8f
        const val REST = 0xFFEDEDED.toInt()
        const val PRESSED = 0xFFE0E0E0.toInt()
        const val GLYPH = 0xFF9E9E9E.toInt()
    }
}
