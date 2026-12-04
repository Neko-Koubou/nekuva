package org.nekosukuriputo.nekuva.reader.ui

import coil3.request.ImageRequest

// Desktop/Skia decodes at full quality and has no Android hardware-bitmap toggle.
actual fun ImageRequest.Builder.applyReaderBitmapOptions(
	enhancedColors: Boolean,
	allowHardware: Boolean,
): ImageRequest.Builder = this
