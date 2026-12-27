package com.telegramstickers.client;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

import com.telegramstickers.telegram.StickerAnimation;
import com.telegramstickers.telegram.StickerImage;

/**
 * Generates small test stickers used by {@code /tgstickers test} and {@code /tgstickers testanim}.
 */
public final class TestStickerFactory {
	private TestStickerFactory() {
	}

	public static StickerImage create(int size) {
		BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		Graphics2D graphics = image.createGraphics();
		try {
			drawSmiley(graphics, size, 0.0F, 0.0F);
		} finally {
			graphics.dispose();
		}
		int[] pixels = image.getRGB(0, 0, size, size, null, 0, size);
		return new StickerImage(size, size, pixels);
	}

	/**
	 * A smiley that bounces up and down and blinks, for checking animated sticker rendering.
	 */
	public static StickerAnimation createAnimation(int size, int frameCount, float fps) {
		int[] pixels = new int[size * size * frameCount];
		for (int frame = 0; frame < frameCount; frame++) {
			double phase = 2.0 * Math.PI * frame / frameCount;
			float bounce = (float) (Math.sin(phase) * size * 0.10);
			boolean blink = frame % frameCount >= frameCount - 2;
			BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
			Graphics2D graphics = image.createGraphics();
			try {
				drawSmiley(graphics, size, 0.0F, bounce, blink);
			} finally {
				graphics.dispose();
			}
			image.getRGB(0, 0, size, size, pixels, frame * size * size, size);
		}
		return new StickerAnimation(size, size, frameCount, fps, pixels);
	}

	private static void drawSmiley(Graphics2D graphics, int size, float dx, float dy) {
		drawSmiley(graphics, size, dx, dy, false);
	}

	private static void drawSmiley(Graphics2D graphics, int size, float dx, float dy, boolean blink) {
		graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		graphics.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		graphics.translate(dx, dy);

		int margin = Math.max(2, size / 24);
		int diameter = size - margin * 2;
		graphics.setColor(new Color(255, 205, 60, 255));
		graphics.fillOval(margin, margin, diameter, diameter);
		graphics.setColor(new Color(120, 80, 0, 255));
		graphics.setStroke(new BasicStroke(Math.max(2.0F, size / 28.0F)));
		graphics.drawOval(margin, margin, diameter, diameter);

		graphics.setColor(new Color(40, 30, 10, 255));
		if (blink) {
			graphics.setStroke(new BasicStroke(Math.max(2.0F, size / 24.0F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			graphics.drawLine(size * 33 / 100, size * 40 / 100, size * 43 / 100, size * 40 / 100);
			graphics.drawLine(size * 57 / 100, size * 40 / 100, size * 67 / 100, size * 40 / 100);
		} else {
			graphics.fillOval(size * 33 / 100, size * 34 / 100, size / 10, size / 7);
			graphics.fillOval(size * 57 / 100, size * 34 / 100, size / 10, size / 7);
		}

		graphics.setStroke(new BasicStroke(Math.max(3.0F, size / 16.0F), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		graphics.drawArc(size * 28 / 100, size * 40 / 100, size * 44 / 100, size * 38 / 100, 200, 140);
	}
}
