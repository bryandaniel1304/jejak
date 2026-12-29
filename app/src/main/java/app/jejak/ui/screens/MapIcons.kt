package app.jejak.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory

/**
 * Google Maps' BitmapDescriptorFactory.fromResource() does not reliably render
 * VectorDrawables on all devices (markers show up invisible), so rasterise the
 * vector into a real bitmap first and create the descriptor from that bitmap.
 */
internal fun vectorMarkerDescriptor(
    context: Context,
    @DrawableRes resId: Int,
    sizeDp: Float,
): BitmapDescriptor? {
    val drawable = ContextCompat.getDrawable(context, resId) ?: return null
    val density = context.resources.displayMetrics.density
    val px = (sizeDp * density).toInt().coerceAtLeast(24)
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, px, px)
    drawable.draw(canvas)
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}

/**
 * Rounded price pill drawn on the route like Google Maps' toll badge ("Tol Rp 23.000").
 * Rasterised once per label and cached by the map overlay.
 */
internal fun tollPillDescriptor(
    context: Context,
    text: String,
    background: Int,
    foreground: Int,
): BitmapDescriptor? {
    val density = context.resources.displayMetrics.density
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = foreground
        textSize = 12.5f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    val padH = 10f * density
    val height = 28f * density
    val textWidth = textPaint.measureText(text)
    val width = (textWidth + padH * 2f).coerceAtLeast(height)
    val bitmap = Bitmap.createBitmap(
        width.toInt().coerceAtLeast(24),
        height.toInt().coerceAtLeast(24),
        Bitmap.Config.ARGB_8888,
    )
    val canvas = Canvas(bitmap)
    val rect = RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
    val radius = bitmap.height / 2f
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = background }
    canvas.drawRoundRect(rect, radius, radius, bgPaint)
    val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = foreground
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        alpha = 210
    }
    val inset = border.strokeWidth / 2f
    canvas.drawRoundRect(RectF(inset, inset, bitmap.width - inset, bitmap.height - inset), radius, radius, border)
    val baseline = bitmap.height / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
    canvas.drawText(text, bitmap.width / 2f, baseline, textPaint)
    return BitmapDescriptorFactory.fromBitmap(bitmap)
}
