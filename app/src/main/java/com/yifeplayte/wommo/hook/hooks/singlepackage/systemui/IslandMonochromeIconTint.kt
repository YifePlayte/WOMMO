package com.yifeplayte.wommo.hook.hooks.singlepackage.systemui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

import com.yifeplayte.wommo.hook.hooks.BaseHook
import com.yifeplayte.wommo.hook.utils.Log

@Suppress("unused")
object IslandMonochromeIconTint : BaseHook() {
    private const val OPACITY_THRESHOLD = 24
    private const val CHROMA_THRESHOLD = 24
    private const val DARKNESS_THRESHOLD = 160L
    private const val MIN_BITMAP_SIZE = 96
    private const val MAX_BITMAP_SIZE = 192
    private const val SAMPLE_LIMIT = 64

    override val key = "island_monochrome_icon_tint"

    override fun hook() {
        loadClass("com.android.systemui.plugins.miui.dynamicisland.DynamicIslandData")
            .findMethod {
                name("setExtras")
                paramCount(1)
            }.createHook {
                after { param ->
                    val extras = param.args[0] as? Bundle ?: return@after
                    runCatching { whitenPromotedIcons(extras) }.onFailure {
                        Log.e("Failed to tint island icons", it)
                    }
                }
            }
    }

    private fun whitenPromotedIcons(extras: Bundle) {
        val pics = extras.getBundle("miui.focus.pics") ?: return
        var replaced = false
        pics.keySet().toList().forEach { key ->
            val icon = pics.getParcelable(key, Icon::class.java) ?: return@forEach
            val tinted = tintIcon(icon)
            if (tinted !== icon) {
                pics.putParcelable(key, tinted)
                replaced = true
            }
        }
        if (replaced) extras.putBundle("miui.focus.pics", pics)
    }

    private fun tintIcon(icon: Icon): Icon = runCatching {
        val drawable = icon.loadDrawable(EzXposed.appContext) ?: return icon
        val size = intrinsicSize(drawable)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        var tinted: Icon? = null
        try {
            val bounds = drawable.copyBounds()
            drawable.setBounds(0, 0, size, size)
            try {
                drawable.draw(Canvas(bitmap))
            } finally {
                drawable.bounds = bounds
            }
            if (isDarkMonochrome(bitmap)) {
                Canvas(bitmap).drawColor(Color.WHITE, PorterDuff.Mode.SRC_IN)
                tinted = Icon.createWithBitmap(bitmap)
            }
        } finally {
            if (tinted == null) bitmap.recycle()
        }
        tinted ?: icon
    }.onFailure {
        Log.e("Failed to rasterize island icon", it)
    }.getOrDefault(icon)

    private fun intrinsicSize(drawable: android.graphics.drawable.Drawable): Int {
        val width = drawable.intrinsicWidth
        val height = drawable.intrinsicHeight
        if (width <= 0 || height <= 0) return MIN_BITMAP_SIZE
        return maxOf(width, height).coerceIn(MIN_BITMAP_SIZE, MAX_BITMAP_SIZE)
    }

    private fun isDarkMonochrome(bitmap: Bitmap): Boolean {
        val step = maxOf(1, maxOf(bitmap.width, bitmap.height) / SAMPLE_LIMIT)
        val row = IntArray(bitmap.width)
        var weightedLuma = 0L
        var weightSum = 0L
        var maxChroma = 0
        var y = 0
        while (y < bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            var x = 0
            while (x < bitmap.width) {
                val pixel = row[x]
                val alpha = pixel ushr 24
                if (alpha >= OPACITY_THRESHOLD) {
                    val red = pixel shr 16 and 0xFF
                    val green = pixel shr 8 and 0xFF
                    val blue = pixel and 0xFF
                    val chroma = maxOf(red, green, blue) - minOf(red, green, blue)
                    if (chroma > maxChroma) maxChroma = chroma
                    weightedLuma += (red * 299 + green * 587 + blue * 114) / 1000L * alpha
                    weightSum += alpha
                }
                x += step
            }
            y += step
        }
        if (weightSum == 0L) return false
        return maxChroma <= CHROMA_THRESHOLD && weightedLuma / weightSum < DARKNESS_THRESHOLD
    }
}
