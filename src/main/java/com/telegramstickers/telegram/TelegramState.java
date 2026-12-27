package com.telegramstickers.telegram;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import com.telegramstickers.TelegramStickers;

/**
 * Persisted long-polling state, so old stickers are not replayed after a restart.
 */
public final class TelegramState {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public long lastUpdateId = 0L;

	public static TelegramState load(Path path) {
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				TelegramState state = GSON.fromJson(reader, TelegramState.class);
				if (state != null && state.lastUpdateId >= 0L) {
					return state;
				}
			} catch (Exception e) {
				TelegramStickers.LOGGER.debug("Could not read Telegram state {}: {}", path, e.toString());
			}
		}
		return new TelegramState();
	}

	public void save(Path path) {
		try {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path temp = path.resolveSibling(path.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
			Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			TelegramStickers.LOGGER.debug("Could not write Telegram state {}: {}", path, e.toString());
		}
	}
}
