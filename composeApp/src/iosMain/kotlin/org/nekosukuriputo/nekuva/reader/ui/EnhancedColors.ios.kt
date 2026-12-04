package org.nekosukuriputo.nekuva.reader.ui

import coil3.request.ImageRequest

actual fun ImageRequest.Builder.applyReaderBitmapOptions(
	enhancedColors: Boolean,
	allowHardware: Boolean,
): ImageRequest.Builder = this
