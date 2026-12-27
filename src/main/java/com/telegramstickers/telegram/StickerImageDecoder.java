package com.telegramstickers.telegram;

import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.spi.IIORegistry;
import javax.imageio.stream.ImageInputStream;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import com.telegramstickers.TelegramStickers;

/**
 * Decodes Telegram sticker files (WebP, JPEG or PNG) into a small square ARGB image.
 *
 * <p>Telegram serves static stickers as {@code .webp} (lossy VP8 with alpha or lossless VP8L)
 * and thumbnails of animated/video stickers as {@code .webp} or {@code .jpg}. The WebP reader
 * comes from TwelveMonkeys ImageIO, which is bundled as a jar-in-jar dependency.
 */
public final class StickerImageDecoder {
	public static final int TARGET_SIZE = 128;

	static {
		try {
			IIORegistry.getDefaultInstance().registerServiceProvider(new WebPImageReaderSpi());
		} catch (Throwable t) {
			TelegramStickers.LOGGER.debug("Could not register WebP ImageIO provider explicitly: {}", t.toString());
		}
	}

	private StickerImageDecoder() {
	}

	/**
	 * @return decoded and downscaled image, or {@code null} if the data is not a supported image
	 */
	public static StickerImage decode(byte[] data) {
		if (data == null || data.length == 0) {
			return null;
		}
		try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
			if (input == null) {
				return null;
			}
			Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				TelegramStickers.LOGGER.debug("No ImageIO reader found for sticker data ({} bytes)", data.length);
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(input, true, true);
				BufferedImage source = reader.read(0);
				return toStickerImage(source, TARGET_SIZE);
			} finally {
				reader.dispose();
			}
		} catch (Throwable t) {
			TelegramStickers.LOGGER.debug("Failed to decode sticker image: {}", t.toString());
			return null;
		}
	}

	private static StickerImage toStickerImage(BufferedImage source, int size) {
		BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = scaled.createGraphics();
		try {
			graphics.setComposite(AlphaComposite.Src);
			graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			graphics.drawImage(source, 0, 0, size, size, null);
		} finally {
			graphics.dispose();
		}
		int[] pixels = scaled.getRGB(0, 0, size, size, null, 0, size);
		return new StickerImage(size, size, pixels);
	}
}
