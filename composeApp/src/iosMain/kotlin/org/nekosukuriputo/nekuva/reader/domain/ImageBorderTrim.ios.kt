package org.nekosukuriputo.nekuva.reader.domain

import kotlin.math.abs
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.IRect

private const val THRESHOLD = 0x10
private const val STRIDE = 4

actual fun trimImageBorders(bitmap: Bitmap): Bitmap {
    val w = bitmap.width
    val h = bitmap.height
    if (w < 8 || h < 8) return bitmap

    val dstInfo = bitmap.imageInfo.withColorType(ColorType.BGRA_8888)
    val bytes = bitmap.readPixels(dstInfo, w * 4, 0, 0)
    if (bytes != null && bytes.size >= w * h * 4) {
        val bgB = bytes[0].toInt() and 0xFF
        val bgG = bytes[1].toInt() and 0xFF
        val bgR = bytes[2].toInt() and 0xFF

        fun pixelClose(idx: Int): Boolean =
            abs((bytes[idx].toInt() and 0xFF) - bgB) <= THRESHOLD &&
                abs((bytes[idx + 1].toInt() and 0xFF) - bgG) <= THRESHOLD &&
                abs((bytes[idx + 2].toInt() and 0xFF) - bgR) <= THRESHOLD

        fun rowUniform(y: Int): Boolean {
            val rowBase = y * w * 4
            var x = 0
            while (x < w) {
                if (!pixelClose(rowBase + x * 4)) return false
                x += STRIDE
            }
            return true
        }

        fun colUniform(x: Int): Boolean {
            val colByte = x * 4
            val rowStep = w * 4 * STRIDE
            var idx = colByte
            val limit = h * w * 4
            while (idx < limit) {
                if (!pixelClose(idx)) return false
                idx += rowStep
            }
            return true
        }

        var top = 0
        while (top < h - 1 && rowUniform(top)) top++
        var bottom = h - 1
        while (bottom > top && rowUniform(bottom)) bottom--
        var left = 0
        while (left < w - 1 && colUniform(left)) left++
        var right = w - 1
        while (right > left && colUniform(right)) right--

        val nw = right - left + 1
        val nh = bottom - top + 1
        if (nw <= 0 || nh <= 0 || (nw >= w && nh >= h)) return bitmap
        val out = Bitmap()
        return if (bitmap.extractSubset(out, IRect.makeXYWH(left, top, nw, nh))) out else bitmap
    }

    val bg = bitmap.getColor(0, 0)

    fun rowUniform(y: Int): Boolean {
        var x = 0
        while (x < w) {
            if (!colorClose(bitmap.getColor(x, y), bg)) return false
            x += STRIDE
        }
        return true
    }

    fun colUniform(x: Int): Boolean {
        var y = 0
        while (y < h) {
            if (!colorClose(bitmap.getColor(x, y), bg)) return false
            y += STRIDE
        }
        return true
    }

    var top = 0
    while (top < h - 1 && rowUniform(top)) top++
    var bottom = h - 1
    while (bottom > top && rowUniform(bottom)) bottom--
    var left = 0
    while (left < w - 1 && colUniform(left)) left++
    var right = w - 1
    while (right > left && colUniform(right)) right--

    val nw = right - left + 1
    val nh = bottom - top + 1
    if (nw <= 0 || nh <= 0 || (nw >= w && nh >= h)) return bitmap
    val out = Bitmap()
    return if (bitmap.extractSubset(out, IRect.makeXYWH(left, top, nw, nh))) out else bitmap
}

private fun colorClose(a: Int, b: Int): Boolean =
    abs(((a ushr 16) and 0xFF) - ((b ushr 16) and 0xFF)) <= THRESHOLD &&
        abs(((a ushr 8) and 0xFF) - ((b ushr 8) and 0xFF)) <= THRESHOLD &&
        abs((a and 0xFF) - (b and 0xFF)) <= THRESHOLD
