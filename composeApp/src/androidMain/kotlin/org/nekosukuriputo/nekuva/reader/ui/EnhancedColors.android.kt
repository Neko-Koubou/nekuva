package org.nekosukuriputo.nekuva.reader.ui

import android.graphics.Bitmap
import android.os.Build
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig

actual fun ImageRequest.Builder.applyReaderBitmapOptions(
	enhancedColors: Boolean,
	allowHardware: Boolean,
): ImageRequest.Builder {
	val hwAllowed = allowHardware && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
	allowHardware(hwAllowed)
	if (!hwAllowed) {
		bitmapConfig(if (enhancedColors) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565)
	}
	return this
}
