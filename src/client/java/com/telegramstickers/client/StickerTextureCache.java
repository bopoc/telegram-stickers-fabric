package com.telegramstickers.client;

import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import com.telegramstickers.TelegramStickers;
import com.telegramstickers.telegram.Hashing;
import com.telegramstickers.telegram.StickerAnimation;
import com.telegramstickers.telegram.StickerImage;

/**
 * Registers decoded stickers as dynamic GPU textures and releases them once no chat message
 * references them anymore. Must only be used on the render thread.
 *
 * <p>Animated stickers get one texture per frame; the chat renderer picks the frame from the
 * current time, so no per-frame uploads are needed.
 */
public final class StickerTextureCache {
	private final LinkedHashMap<String, Identifier> textures = new LinkedHashMap<>(16, 0.75F, true);

	public Identifier getOrCreate(String key, StickerImage image) {
		String safeKey = key == null || key.isEmpty() ? "pixels-" + Arrays.hashCode(image.pixels()) : key;
		Identifier existing = textures.get(safeKey);
		if (existing != null) {
			return existing;
		}
		Identifier id = register(safeKey, image.width(), image.height(), image.pixels());
		textures.put(safeKey, id);
		return id;
	}

	/**
	 * Registers (or reuses) one texture per frame of an animated sticker.
	 */
	public Identifier[] getOrCreateAnimation(String key, StickerAnimation animation) {
		String safeKey = key == null || key.isEmpty() ? "anim-" + Arrays.hashCode(animation.pixels()) : key;
		int count = animation.frameCount();
		Identifier[] ids = new Identifier[count];
		boolean complete = true;
		for (int i = 0; i < count; i++) {
			ids[i] = textures.get(safeKey + "#" + i);
			if (ids[i] == null) {
				complete = false;
				break;
			}
		}
		if (complete) {
			return ids;
		}
		for (int i = 0; i < count; i++) {
			if (ids[i] != null) {
				continue;
			}
			String frameKey = safeKey + "#" + i;
			Identifier id = register(frameKey, animation.width(), animation.height(), animation.framePixels(i));
			textures.put(frameKey, id);
			ids[i] = id;
		}
		return ids;
	}

	private static Identifier register(String key, int width, int height, int[] pixels) {
		NativeImage nativeImage = new NativeImage(NativeImage.Format.RGBA, width, height, false);
		for (int y = 0; y < height; y++) {
			int row = y * width;
			for (int x = 0; x < width; x++) {
				nativeImage.setPixel(x, y, pixels[row + x]);
			}
		}

		Identifier id = TelegramStickers.id("stickers/" + Hashing.sha256Hex(key).substring(0, 24));
		StickerTexture texture = new StickerTexture(() -> "telegram-sticker/" + key, nativeImage);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		return id;
	}

	/**
	 * Releases every cached texture that is not in {@code inUse}.
	 */
	public void retainOnly(Set<Identifier> inUse) {
		if (textures.isEmpty()) {
			return;
		}
		Iterator<Map.Entry<String, Identifier>> iterator = textures.entrySet().iterator();
		while (iterator.hasNext()) {
			Map.Entry<String, Identifier> entry = iterator.next();
			if (!inUse.contains(entry.getValue())) {
				iterator.remove();
				Minecraft.getInstance().getTextureManager().release(entry.getValue());
			}
		}
	}

	public void clear() {
		retainOnly(Set.of());
	}
}
