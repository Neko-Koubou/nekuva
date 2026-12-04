package org.nekosukuriputo.nekuva.reader.ui

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.BitmapImage
import coil3.Image

actual fun prepareWebtoonSlices(
    image: Image,
    maxSliceHeight: Int,
): PreparedWebtoonPage? {
    val bitmap = (image as? BitmapImage)?.bitmap ?: return null
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null

    if (h <= maxSliceHeight) {
        val gpuBitmap = bitmap.toGpuReadyImageBitmap()
        return PreparedWebtoonPage(
            totalWidth = w,
            totalHeight = h,
            slices = listOf(WebtoonSlice(gpuBitmap, w, h)),
            byteCount = w.toLong() * h.toLong() * 4L,
        )
    }

    val sliceCount = (h + maxSliceHeight - 1) / maxSliceHeight
    val slices = ArrayList<WebtoonSlice>(sliceCount)
    var y = 0
    while (y < h) {
        val sliceH = minOf(maxSliceHeight, h - y)
        val sub = Bitmap.createBitmap(bitmap, 0, y, w, sliceH)
        val gpuSub = sub.toGpuReadyImageBitmap(recycleSourceOnCopy = sub !== bitmap)
        slices.add(WebtoonSlice(gpuSub, w, sliceH))
        y += sliceH
    }
    return PreparedWebtoonPage(
        totalWidth = w,
        totalHeight = h,
        slices = slices,
        byteCount = w.toLong() * h.toLong() * 4L,
    )
}

private fun Bitmap.toGpuReadyImageBitmap(recycleSourceOnCopy: Boolean = false): ImageBitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && config != Bitmap.Config.HARDWARE) {
        val hw = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (hw != null) {
            if (recycleSourceOnCopy && hw !== this) {
                recycle()
            }
            return hw.asImageBitmap()
        }
    }
    return asImageBitmap()
}
