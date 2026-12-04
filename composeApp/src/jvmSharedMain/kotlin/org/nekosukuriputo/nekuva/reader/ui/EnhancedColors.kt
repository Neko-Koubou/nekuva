package org.nekosukuriputo.nekuva.reader.ui

import coil3.request.ImageRequest

/**
 * Apply reader bitmap options: hardware-backed textures on Android API 26+ when [allowHardware] is true
 * (zero-copy GPU upload during scroll), or CPU-accessible ARGB_8888 / RGB_565 when software access
 * (border crop or webtoon slicing) is required. Desktop & iOS Skia decode at full quality natively.
 */
expect fun ImageRequest.Builder.applyReaderBitmapOptions(
	enhancedColors: Boolean,
	allowHardware: Boolean = true,
): ImageRequest.Builder

/** Compatibility overload preserving existing callers. */
fun ImageRequest.Builder.applyEnhancedColors(enabled: Boolean): ImageRequest.Builder =
	applyReaderBitmapOptions(enhancedColors = enabled, allowHardware = true)
