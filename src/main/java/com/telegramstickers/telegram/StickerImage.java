package com.telegramstickers.telegram;

/**
 * Decoded, square sticker image in ARGB format (row-major, {@code 0xAARRGGBB}).
 */
public record StickerImage(int width, int height, int[] pixels) {
	public StickerImage {
		if (width <= 0 || height <= 0 || pixels == null || pixels.length != width * height) {
			throw new IllegalArgumentException("Invalid sticker image");
		}
	}
}
