package com.telegramstickers.client;

import java.util.function.Supplier;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;

import net.minecraft.client.renderer.texture.DynamicTexture;

/**
 * Dynamic texture for a sticker. Unlike vanilla {@link DynamicTexture} it uses linear filtering
 * with clamp-to-edge addressing, so downscaling a 128x128 sticker to a few chat lines stays smooth
 * and transparent edges do not bleed in from the opposite side.
 */
public final class StickerTexture extends DynamicTexture {
	public StickerTexture(Supplier<String> label, NativeImage image) {
		super(label, image);
		this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
	}
}
