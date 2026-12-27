package com.telegramstickers.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;

/**
 * Draws sticker images inside the vanilla chat.
 *
 * <p>A sticker message is a normal client system message whose first line is the label
 * ("[TG] Name: emoji") followed by N blank lines. This renderer locates the message's lines in
 * the chat layout and paints the sticker texture over the reserved blank lines, so the image
 * scrolls, fades and hides together with the rest of the chat.
 */
public final class StickerChatRenderer {
	private record Entry(Component component, Identifier[] textures, float fps, int lines) {
		Identifier textureAt(long nanoTime) {
			if (textures.length == 1 || fps <= 0.0F) {
				return textures[0];
			}
			long frame = (long) (nanoTime * 1.0E-9 * fps);
			return textures[(int) Math.floorMod(frame, textures.length)];
		}
	}

	private final StickerTextureCache textureCache;
	private final List<Entry> entries = new ArrayList<>();

	public StickerChatRenderer(StickerTextureCache textureCache) {
		this.textureCache = textureCache;
	}

	public void add(Component component, Identifier texture, int lines) {
		entries.add(new Entry(component, new Identifier[] {texture}, 0.0F, lines));
	}

	public void add(Component component, Identifier[] textures, float fps, int lines) {
		entries.add(new Entry(component, textures, fps, lines));
	}

	public void render(GuiGraphicsExtractor graphics, int ticks, boolean focused, List<GuiMessage.Line> trimmedMessages, int scrollbarPos) {
		if (entries.isEmpty()) {
			return;
		}
		if (trimmedMessages.isEmpty()) {
			// Chat history was cleared (world change, F3+D, ...): drop stale stickers and textures.
			entries.clear();
			textureCache.clear();
			return;
		}

		Minecraft minecraft = Minecraft.getInstance();
		double scale = minecraft.options.chatScale().get();
		double spacing = minecraft.options.chatLineSpacing().get();
		int lineHeight = (int) (9.0 * (spacing + 1.0));
		if (lineHeight <= 0 || scale <= 0.0) {
			return;
		}
		double chatHeightOption = focused ? minecraft.options.chatHeightFocused().get() : minecraft.options.chatHeightUnfocused().get();
		int linesPerPage = ChatComponent.getHeight(chatHeightOption) / lineHeight;
		int maxLineIndex = Math.min(trimmedMessages.size() - scrollbarPos, linesPerPage) - 1;
		if (maxLineIndex < 0) {
			return;
		}

		// Forget stickers whose messages were pushed out of the chat history.
		entries.removeIf(entry -> !isPresent(entry.component(), trimmedMessages));
		Set<Identifier> inUse = new HashSet<>();
		for (Entry entry : entries) {
			inUse.addAll(Arrays.asList(entry.textures()));
		}
		textureCache.retainOnly(inUse);
		if (entries.isEmpty()) {
			return;
		}

		int chatBottom = Mth.floor((graphics.guiHeight() - 40) / (float) scale);
		float textOpacity = minecraft.options.chatOpacity().get().floatValue() * 0.9F + 0.1F;
		// Visible chat area in GUI pixels: from the top of the oldest visible line to chatBottom.
		int clipTop = Math.max(0, (int) Math.floor((chatBottom - (maxLineIndex + 1) * lineHeight) * scale));
		int clipBottom = Math.min(graphics.guiHeight(), (int) Math.floor(chatBottom * scale));
		if (clipTop >= clipBottom) {
			return;
		}

		long now = System.nanoTime();
		for (Entry entry : entries) {
			// Lowest visible line of this message (the last reserved blank line).
			int visibleIndex = -1;
			for (int j = 0; j <= maxLineIndex; j++) {
				int index = j + scrollbarPos;
				if (trimmedMessages.get(index).parent().content() == entry.component()) {
					visibleIndex = index;
					break;
				}
			}
			if (visibleIndex < 0) {
				continue;
			}

			// Walk down to the true bottom line of the message, which may be scrolled below the window.
			int bottomIndex = visibleIndex;
			while (bottomIndex > 0 && trimmedMessages.get(bottomIndex - 1).parent().content() == entry.component()) {
				bottomIndex--;
			}

			float alpha = focused ? 1.0F : timeBasedAlpha(ticks, trimmedMessages.get(visibleIndex).addedTime());
			if (alpha <= 1.0E-5F) {
				continue;
			}

			// The sticker covers the N lines ending at bottomIndex. Line indices grow upwards,
			// so the top of the sticker is at the higher index (bottomLine + N).
			int bottomLine = bottomIndex - scrollbarPos;
			int topLine = bottomLine + entry.lines();
			int y0 = (int) Math.floor((chatBottom - topLine * lineHeight) * scale);
			int y1 = (int) Math.floor((chatBottom - bottomLine * lineHeight) * scale);
			int size = y1 - y0;
			if (size <= 0) {
				continue;
			}
			int x = (int) Math.round(4.0 * scale);
			int color = ARGB.white(alpha * textOpacity);

			boolean clipped = y0 < clipTop || y1 > clipBottom;
			if (clipped) {
				graphics.enableScissor(0, clipTop, graphics.guiWidth(), clipBottom);
			}
			graphics.blit(RenderPipelines.GUI_TEXTURED, entry.textureAt(now), x, y0, 0.0F, 0.0F, size, size, size, size, color);
			if (clipped) {
				graphics.disableScissor();
			}
		}
	}

	private static boolean isPresent(Component component, List<GuiMessage.Line> lines) {
		for (GuiMessage.Line line : lines) {
			if (line.parent().content() == component) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Same fade-out curve as vanilla chat ({@code ChatComponent.AlphaCalculator.timeBased}).
	 */
	private static float timeBasedAlpha(int ticks, int addedTime) {
		double d = 1.0 - (double) (ticks - addedTime) / 200.0;
		d = Mth.clamp(d * 10.0, 0.0, 1.0);
		return (float) (d * d);
	}
}
