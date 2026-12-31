package com.personal.runtracker.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

object MapMarkerIcons {

    const val DEFAULT_ACCENT = 0xFF00F0FF.toInt()
    const val DEFAULT_ACCENT_2 = 0xFFFF0055.toInt()
    const val DEFAULT_MINT = 0xFF00FFAA.toInt()
    const val DEFAULT_DANGER = 0xFFFF3377.toInt()
    const val DEFAULT_DARK = 0xFF050910.toInt()

    fun createCurrentLocationDrawable(
        context: Context,
        accentColor: Int = DEFAULT_ACCENT
    ): Drawable {
        val sizePx = dpToPx(context, 28f)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = sizePx / 2f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(80, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c + 1.5f, c * 0.72f, shadowPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c * 0.68f, borderPaint)

        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c * 0.46f, innerPaint)

        return BitmapDrawable(context.resources, bmp)
    }

    fun createHeadingChevronDrawable(
        context: Context,
        accentColor: Int = DEFAULT_ACCENT,
        rotationDeg: Float = 0f
    ): Drawable {
        val sizePx = dpToPx(context, 34f)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = sizePx / 2f
        if (rotationDeg != 0f) canvas.rotate(rotationDeg, c, c)

        // White outer arrow pointing North (0 deg)
        val outer = Path().apply {
            moveTo(c, sizePx * 0.08f)
            lineTo(sizePx * 0.84f, sizePx * 0.86f)
            lineTo(c, sizePx * 0.68f)
            lineTo(sizePx * 0.16f, sizePx * 0.86f)
            close()
        }
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
            setShadowLayer(4f, 0f, 1.5f, Color.argb(90, 0, 0, 0))
        }
        canvas.drawPath(outer, whitePaint)

        val inner = Path().apply {
            moveTo(c, sizePx * 0.18f)
            lineTo(sizePx * 0.74f, sizePx * 0.78f)
            lineTo(c, sizePx * 0.62f)
            lineTo(sizePx * 0.26f, sizePx * 0.78f)
            close()
        }
        val bluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.FILL
        }
        canvas.drawPath(inner, bluePaint)

        return BitmapDrawable(context.resources, bmp)
    }

    fun createLapPinDrawable(
        context: Context,
        lapNumber: Int,
        primaryColor: Int = DEFAULT_ACCENT_2,
        secondaryColor: Int = DEFAULT_ACCENT
    ): Drawable {
        val sizePx = dpToPx(context, 24f)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val c = sizePx / 2f

        val bgColor = if (lapNumber % 2 == 1) primaryColor else secondaryColor

        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c * 0.94f, whitePaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(c, c, c * 0.78f, fillPaint)

        val text = lapNumber.toString()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = if (text.length >= 2) sizePx * 0.42f else sizePx * 0.52f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val textY = c - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, c, textY, textPaint)

        return BitmapDrawable(context.resources, bmp)
    }

    fun createEndpointPinDrawable(
        context: Context,
        isStart: Boolean,
        startColor: Int = DEFAULT_MINT,
        finishColor: Int = DEFAULT_DANGER
    ): Drawable {
        val widthPx = dpToPx(context, 36f)
        val heightPx = dpToPx(context, 44f)
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val cx = widthPx / 2f
        val cy = widthPx / 2f
        val radius = widthPx * 0.42f

        val fillColor = if (isStart) startColor else finishColor

        // Pointer tip
        val pointerPath = Path().apply {
            moveTo(cx - radius * 0.62f, cy + radius * 0.35f)
            lineTo(cx, heightPx - 2f)
            lineTo(cx + radius * 0.62f, cy + radius * 0.35f)
            close()
        }
        val pointerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawPath(pointerPath, pointerPaint)

        // Outer white ring
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, radius, whitePaint)

        // Colored circle
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, radius * 0.80f, bodyPaint)

        // Label S or F
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = radius * 1.05f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(if (isStart) "S" else "F", cx, textY, textPaint)

        return BitmapDrawable(context.resources, bmp)
    }

    private fun dpToPx(context: Context, dp: Float): Int =
        (dp * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
}
