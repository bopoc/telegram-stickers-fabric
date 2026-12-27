package com.telegramstickers.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import com.telegramstickers.TelegramStickers;

/**
 * User-editable configuration stored in {@code config/telegram-stickers.json}.
 */
public final class TelegramStickersConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	/** Bot token received from @BotFather. Leave empty to disable the mod. */
	public String botToken = "";

	/** Chat IDs to accept messages from. An empty list accepts every chat the bot can see. */
	public List<Long> allowedChatIds = new ArrayList<>();

	/** Forward plain text messages from Telegram to the Minecraft chat. */
	public boolean forwardTextMessages = true;

	/** Show the Telegram sender name in front of the sticker. */
	public boolean showSenderName = true;

	/** How many chat lines are reserved for one sticker (2..10). Four lines are 36 chat pixels. */
	public int stickerSizeLines = 4;

	/** Long polling timeout in seconds (0..50). */
	public int pollTimeoutSeconds = 25;

	/**
	 * Optional HTTP proxy used to reach Telegram, for example {@code http://127.0.0.1:2080}.
	 * Leave empty for a direct connection. SOCKS-only proxies are not supported by the mod:
	 * use the HTTP/mixed port of your VPN or proxy client.
	 */
	public String proxy = "";

	/** Telegram Bot API root URL. Change only for a local Bot API server or a reverse proxy. */
	public String apiBase = "https://api.telegram.org";

	public boolean hasToken() {
		return botToken != null && !botToken.trim().isEmpty();
	}

	public String trimmedToken() {
		return botToken == null ? "" : botToken.trim();
	}

	public String trimmedProxy() {
		return proxy == null ? "" : proxy.trim();
	}

	public String effectiveApiBase() {
		String base = apiBase == null ? "" : apiBase.trim();
		if (base.isEmpty()) {
			base = "https://api.telegram.org";
		}
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		return base;
	}

	public boolean isChatAllowed(long chatId) {
		return allowedChatIds == null || allowedChatIds.isEmpty() || allowedChatIds.contains(chatId);
	}

	public int effectiveStickerLines() {
		return Math.clamp((long) stickerSizeLines, 2, 10);
	}

	public int effectivePollTimeout() {
		return Math.clamp((long) pollTimeoutSeconds, 0, 50);
	}

	public static TelegramStickersConfig load(Path path) {
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				TelegramStickersConfig config = GSON.fromJson(reader, TelegramStickersConfig.class);
				if (config != null) {
					config.normalize();
					// Rewrite the file so newly added options show up for the user.
					config.save(path);
					return config;
				}
			} catch (Exception e) {
				TelegramStickers.LOGGER.warn("Could not read config {}, creating a new one: {}", path, e.toString());
				try {
					Files.move(path, path.resolveSibling(path.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
				} catch (IOException ignored) {
				}
			}
		}

		TelegramStickersConfig config = new TelegramStickersConfig();
		config.save(path);
		return config;
	}

	public void save(Path path) {
		normalize();
		try {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			TelegramStickers.LOGGER.warn("Could not write config {}: {}", path, e.toString());
		}
	}

	private void normalize() {
		if (botToken == null) {
			botToken = "";
		}
		if (proxy == null) {
			proxy = "";
		}
		if (apiBase == null || apiBase.trim().isEmpty()) {
			apiBase = "https://api.telegram.org";
		}
		if (allowedChatIds == null) {
			allowedChatIds = new ArrayList<>();
		}
		allowedChatIds.removeIf(Objects::isNull);
		stickerSizeLines = effectiveStickerLines();
		pollTimeoutSeconds = effectivePollTimeout();
	}
}
