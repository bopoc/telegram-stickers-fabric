package com.telegramstickers.telegram;

import java.util.Arrays;

/**
 * Decoded animated sticker: a sequence of square ARGB frames (row-major, {@code 0xAARRGGBB}).
 *
 * <p>All frames are stored consecutively in {@link #pixels()}: frame {@code i} starts at
 * {@code i * width * height}. The animation loops at {@link #fps()} frames per second.
 */
public record StickerAnimation(int width, int height, int frameCount, float fps, int[] pixels) {
	public StickerAnimation {
		if (width <= 0 || height <= 0 || frameCount <= 0 || !(fps > 0.0F) || pixels == null
			|| pixels.length != width * height * frameCount) {
			throw new IllegalArgumentException("Invalid sticker animation");
		}
	}

	public int frameSize() {
		return width * height;
	}

	/**
	 * @return pixels of the given frame (wrapped around the loop)
	 */
	public int[] framePixels(int frame) {
		int size = frameSize();
		int offset = Math.floorMod(frame, frameCount) * size;
		return Arrays.copyOfRange(pixels, offset, offset + size);
	}
}
