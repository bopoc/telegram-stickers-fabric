package com.telegramstickers.telegram;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

import org.jetbrains.skia.Bitmap;
import org.jetbrains.skia.ColorAlphaType;
import org.jetbrains.skia.ColorType;
import org.jetbrains.skia.ImageInfo;
import org.jetbrains.skia.Surface;
import org.jetbrains.skia.skottie.Animation;
import org.jetbrains.skia.skottie.AnimationBuilder;

import com.telegramstickers.TelegramStickers;

/**
 * Decodes Telegram animated stickers ({@code .tgs}: gzip-compressed Lottie JSON) into a short
 * sequence of small ARGB frames using Skia's Skottie renderer (Skiko native bindings).
 *
 * <p>Telegram limits animated stickers to 3 seconds / 60 fps / 512x512. Rendering every frame at
 * full rate would cost too much memory in chat, so the animation is resampled to
 * {@link #TARGET_FPS} and at most {@link #MAX_FRAMES} frames of {@link #TARGET_SIZE} pixels.
 */
public final class TgsDecoder {
	public static final int TARGET_SIZE = 96;
	public static final float TARGET_FPS = 15.0F;
	public static final int MAX_FRAMES = 45;
	private static final int MAX_JSON_BYTES = 8 * 1024 * 1024;

	private TgsDecoder() {
	}

	/**
	 * @return decoded animation, or {@code null} if the data is not a valid Lottie animation
	 */
	public static StickerAnimation decode(byte[] data) {
		if (data == null || data.length == 0) {
			return null;
		}
		Animation animation = null;
		Surface surface = null;
		Bitmap bitmap = null;
		try {
			String json = readJson(data);
			animation = new AnimationBuilder().buildFromString(json);
			if (animation == null) {
				TelegramStickers.LOGGER.debug("Skottie could not parse animated sticker");
				return null;
			}
			float fps = animation.getFPS();
			float duration = animation.getDuration();
			if (!(fps > 0.0F) || !(duration > 0.0F)) {
				TelegramStickers.LOGGER.debug("Animated sticker has invalid timing: fps={} duration={}", fps, duration);
				return null;
			}

			int totalFrames = Math.max(1, Math.round(fps * duration));
			int frameCount = Math.clamp(Math.round(duration * TARGET_FPS), 1, Math.min(MAX_FRAMES, totalFrames));
			float effectiveFps = frameCount / duration;
			int size = TARGET_SIZE;

			surface = Surface.Companion.makeRasterN32Premul(size, size);
			ImageInfo info = new ImageInfo(size, size, ColorType.BGRA_8888, ColorAlphaType.PREMUL);
			bitmap = new Bitmap();
			bitmap.allocPixels(info);

			int frameSize = size * size;
			int[] pixels = new int[frameCount * frameSize];
			float inPoint = animation.getInPoint();
			for (int i = 0; i < frameCount; i++) {
				int sourceFrame = Math.min(totalFrames - 1, Math.round(i * (float) totalFrames / frameCount));
				animation.seekFrame(inPoint + sourceFrame);
				surface.getCanvas().clear(0);
				animation.render(surface.getCanvas(), 0.0F, 0.0F, (float) size, (float) size);
				surface.readPixels(bitmap, 0, 0);
				byte[] bgra = bitmap.readPixels(info, size * 4, 0, 0);
				if (bgra == null || bgra.length < frameSize * 4) {
					TelegramStickers.LOGGER.debug("Skottie returned no pixels for animated sticker");
					return null;
				}
				int base = i * frameSize;
				for (int p = 0; p < frameSize; p++) {
					int o = p * 4;
					int b = bgra[o] & 0xFF;
					int g = bgra[o + 1] & 0xFF;
					int r = bgra[o + 2] & 0xFF;
					int a = bgra[o + 3] & 0xFF;
					if (a > 0 && a < 255) {
						// Skia raster surfaces are premultiplied; chat textures expect straight alpha.
						r = Math.min(255, r * 255 / a);
						g = Math.min(255, g * 255 / a);
						b = Math.min(255, b * 255 / a);
					}
					pixels[base + p] = (a << 24) | (r << 16) | (g << 8) | b;
				}
			}
			return new StickerAnimation(size, size, frameCount, effectiveFps, pixels);
		} catch (Throwable t) {
			// Includes LinkageError/UnsatisfiedLinkError when the Skiko native library is unavailable.
			TelegramStickers.LOGGER.warn("Failed to decode animated sticker: {}", t.toString());
			return null;
		} finally {
			if (bitmap != null) {
				bitmap.close();
			}
			if (surface != null) {
				surface.close();
			}
			if (animation != null) {
				animation.close();
			}
		}
	}

	private static String readJson(byte[] data) throws IOException {
		boolean gzip = data.length > 2 && (data[0] & 0xFF) == 0x1F && (data[1] & 0xFF) == 0x8B;
		if (!gzip) {
			return new String(data, StandardCharsets.UTF_8);
		}
		try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
			ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(data.length * 4, MAX_JSON_BYTES));
			byte[] buffer = new byte[8192];
			int total = 0;
			int read;
			while ((read = in.read(buffer)) != -1) {
				total += read;
				if (total > MAX_JSON_BYTES) {
					throw new IOException("Animated sticker JSON is too large");
				}
				out.write(buffer, 0, read);
			}
			return out.toString(StandardCharsets.UTF_8);
		}
	}
}
