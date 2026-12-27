package com.telegramstickers;

import java.nio.file.Path;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common constants and file locations of the Telegram Stickers mod.
 */
public final class TelegramStickers {
	public static final String MOD_ID = "telegramstickers";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private TelegramStickers() {
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static Path configPath() {
		return FabricLoader.getInstance().getConfigDir().resolve("telegram-stickers.json");
	}

	public static Path statePath() {
		return FabricLoader.getInstance().getConfigDir().resolve("telegram-stickers-state.json");
	}

	public static Path cacheDir() {
		return FabricLoader.getInstance().getConfigDir().resolve("telegram-stickers-cache");
	}
}
