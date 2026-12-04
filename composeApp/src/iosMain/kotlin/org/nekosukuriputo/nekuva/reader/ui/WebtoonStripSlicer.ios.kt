package org.nekosukuriputo.nekuva.reader.ui

import androidx.compose.ui.graphics.toComposeImageBitmap
import coil3.BitmapImage
import coil3.Image
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image as SkiaImage

actual fun prepareWebtoonSlices(
    image: Image,
    maxSliceHeight: Int,
): PreparedWebtoonPage? {
    val bitmap = (image as? BitmapImage)?.bitmap ?: return null
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null

    if (h <= maxSliceHeight) {
        val img = SkiaImage.makeFromBitmap(bitmap).toComposeImageBitmap()
        return PreparedWebtoonPage(
            totalWidth = w,
            totalHeight = h,
            slices = listOf(WebtoonSlice(img, w, h)),
            byteCount = w.toLong() * h.toLong() * 4L,
        )
    }

    val sliceCount = (h + maxSliceHeight - 1) / maxSliceHeight
    val slices = ArrayList<WebtoonSlice>(sliceCount)
    var y = 0
    while (y < h) {
        val sliceH = minOf(maxSliceHeight, h - y)
        val sub = Bitmap()
        val img = if (bitmap.extractSubset(sub, IRect.makeXYWH(0, y, w, sliceH))) {
            SkiaImage.makeFromBitmap(sub).toComposeImageBitmap()
        } else {
            SkiaImage.makeFromBitmap(bitmap).toComposeImageBitmap()
        }
        slices.add(WebtoonSlice(img, w, sliceH))
        y += sliceH
    }
    return PreparedWebtoonPage(
        totalWidth = w,
        totalHeight = h,
        slices = slices,
        byteCount = w.toLong() * h.toLong() * 4L,
    )
}
