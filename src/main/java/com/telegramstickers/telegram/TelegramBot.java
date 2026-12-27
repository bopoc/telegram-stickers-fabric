package com.telegramstickers.telegram;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.ProxySelector;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import javax.net.ssl.SSLException;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import com.telegramstickers.TelegramStickers;
import com.telegramstickers.config.TelegramStickersConfig;

/**
 * Minimal Telegram Bot API client based on long polling ({@code getUpdates}).
 *
 * <p>Runs on its own daemon thread and never touches Minecraft classes: decoded stickers are
 * delivered to a {@link Listener}, which the client side hops onto the render thread.
 */
public final class TelegramBot {
	private static final String DEFAULT_API_BASE = "https://api.telegram.org";
	private static final int MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024;
	private static final int MAX_CACHE_FILES = 300;

	public enum Status {
		DISABLED,
		CONNECTING,
		RUNNING,
		ERROR,
		STOPPED
	}

	public interface Listener {
		void onSticker(StickerMessage message);

		void onText(TextMessage message);
	}

	public record StickerMessage(long chatId, String chatTitle, String sender, String emoji, String setName, String uniqueId, StickerImage image, StickerAnimation animation) {
		public StickerMessage(long chatId, String chatTitle, String sender, String emoji, String setName, String uniqueId, StickerImage image) {
			this(chatId, chatTitle, sender, emoji, setName, uniqueId, image, null);
		}

		public boolean hasVisual() {
			return image != null || animation != null;
		}
	}

	public record TextMessage(long chatId, String chatTitle, String sender, String text) {
	}

	private final Path statePath;
	private final Path cacheDir;
	private final Listener listener;
	/** Non-null only in tests: overrides {@code apiBase} from the config. */
	private final String apiBaseOverride;
	private final Object lifecycleLock = new Object();
	private volatile HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(15))
		.followRedirects(HttpClient.Redirect.NORMAL)
		.build();

	private volatile TelegramStickersConfig config = new TelegramStickersConfig();
	private volatile boolean running;
	private volatile long runId;
	private volatile Status status = Status.DISABLED;
	private volatile String botUsername = "";
	private volatile String lastError = "";
	private volatile boolean connectionProblem;
	private volatile long offset;
	private Thread thread;

	public TelegramBot(Path statePath, Path cacheDir, Listener listener) {
		this(statePath, cacheDir, listener, null);
	}

	/**
	 * @param apiBase optional Bot API root without a trailing slash; {@code null} means
	 *                "use {@code apiBase} from the config"
	 */
	public TelegramBot(Path statePath, Path cacheDir, Listener listener, String apiBase) {
		this.statePath = statePath;
		this.cacheDir = cacheDir;
		this.listener = listener;
		this.apiBaseOverride = apiBase == null ? null : (apiBase.endsWith("/") ? apiBase.substring(0, apiBase.length() - 1) : apiBase);
	}

	/**
	 * Stops the current polling thread (if any) and starts a new one with the given config.
	 */
	public void start(TelegramStickersConfig newConfig) {
		synchronized (lifecycleLock) {
			stopLocked();
			this.config = newConfig;
			this.botUsername = "";
			this.lastError = "";
			this.connectionProblem = false;
			this.http = buildHttpClient(newConfig);
			this.offset = TelegramState.load(statePath).lastUpdateId;
			if (!newConfig.hasToken()) {
				this.status = Status.DISABLED;
				return;
			}
			this.status = Status.CONNECTING;
			this.running = true;
			long id = ++runId;
			Thread newThread = new Thread(() -> runLoop(id), "TelegramStickers-Bot");
			newThread.setDaemon(true);
			this.thread = newThread;
			newThread.start();
		}
	}

	private static HttpClient buildHttpClient(TelegramStickersConfig cfg) {
		HttpClient.Builder builder = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(15))
			.followRedirects(HttpClient.Redirect.NORMAL);
		InetSocketAddress proxy = parseProxy(cfg.trimmedProxy());
		if (proxy != null) {
			builder.proxy(ProxySelector.of(proxy));
			TelegramStickers.LOGGER.info("Using HTTP proxy {}:{} for the Telegram API", proxy.getHostString(), proxy.getPort());
		}
		return builder.build();
	}

	/**
	 * Parses values like {@code 127.0.0.1:2080}, {@code http://127.0.0.1:2080} or {@code host}.
	 *
	 * @return proxy address, or {@code null} for a direct connection
	 */
	private static InetSocketAddress parseProxy(String value) {
		if (value == null || value.isEmpty()) {
			return null;
		}
		String text = value.trim();
		String lower = text.toLowerCase(Locale.ROOT);
		if (lower.startsWith("socks")) {
			TelegramStickers.LOGGER.warn("SOCKS proxy '{}' is not supported; use the HTTP/mixed port of your proxy client or leave 'proxy' empty", value);
			return null;
		}
		if (lower.startsWith("http://")) {
			text = text.substring("http://".length());
		} else if (lower.startsWith("https://")) {
			text = text.substring("https://".length());
		}
		int slash = text.indexOf('/');
		if (slash >= 0) {
			text = text.substring(0, slash);
		}

		String host;
		int port = 8080;
		if (text.startsWith("[")) {
			int close = text.indexOf(']');
			if (close < 0) {
				TelegramStickers.LOGGER.warn("Invalid proxy '{}' in config, connecting directly", value);
				return null;
			}
			host = text.substring(1, close);
			if (close + 1 < text.length() && text.charAt(close + 1) == ':') {
				port = parsePort(text.substring(close + 2), value);
				if (port <= 0) {
					return null;
				}
			}
		} else {
			int colon = text.lastIndexOf(':');
			if (colon >= 0) {
				host = text.substring(0, colon);
				port = parsePort(text.substring(colon + 1), value);
				if (port <= 0) {
					return null;
				}
			} else {
				host = text;
			}
		}
		if (host.isEmpty()) {
			TelegramStickers.LOGGER.warn("Invalid proxy '{}' in config, connecting directly", value);
			return null;
		}
		return InetSocketAddress.createUnresolved(host, port);
	}

	private static int parsePort(String text, String original) {
		try {
			int port = Integer.parseInt(text.trim());
			if (port >= 1 && port <= 65535) {
				return port;
			}
		} catch (NumberFormatException ignored) {
		}
		TelegramStickers.LOGGER.warn("Invalid proxy port in '{}', connecting directly", original);
		return -1;
	}

	private String apiBase() {
		return apiBaseOverride != null ? apiBaseOverride : config.effectiveApiBase();
	}

	public void stop() {
		synchronized (lifecycleLock) {
			stopLocked();
		}
	}

	private void stopLocked() {
		running = false;
		runId++;
		Thread current = thread;
		thread = null;
		if (current != null) {
			current.interrupt();
			try {
				current.join(1000L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		if (status != Status.DISABLED) {
			status = Status.STOPPED;
		}
	}

	public Status getStatus() {
		return status;
	}

	public String getBotUsername() {
		return botUsername;
	}

	public String getLastError() {
		return lastError;
	}

	/**
	 * @return {@code true} if the last failure was a network problem (cannot reach the Bot API)
	 */
	public boolean isConnectionProblem() {
		return connectionProblem;
	}

	public long getOffset() {
		return offset;
	}

	public TelegramStickersConfig getConfig() {
		return config;
	}

	private void runLoop(long id) {
		int backoffMs = 1000;
		try {
			while (running && runId == id) {
				try {
					if (botUsername.isEmpty()) {
						JsonObject me = call("getMe", Map.of());
						if (!isOk(me)) {
							if (handleApiError(me)) {
								setStatus(id, Status.ERROR);
								return;
							}
							Thread.sleep(backoffMs);
							backoffMs = Math.min(backoffMs * 2, 30000);
							continue;
						}
						JsonObject result = me.getAsJsonObject("result");
						botUsername = result != null && result.has("username") ? result.get("username").getAsString() : "";
						setStatus(id, Status.RUNNING);
						lastError = "";
						connectionProblem = false;
						backoffMs = 1000;
					}

					TelegramStickersConfig cfg = this.config;
					Map<String, String> params = new LinkedHashMap<>();
					params.put("offset", Long.toString(offset));
					params.put("timeout", Integer.toString(cfg.effectivePollTimeout()));
					params.put("allowed_updates", "[\"message\"]");
					JsonObject response = call("getUpdates", params);
					if (!isOk(response)) {
						if (handleApiError(response)) {
							setStatus(id, Status.ERROR);
							return;
						}
						Thread.sleep(backoffMs);
						backoffMs = Math.min(backoffMs * 2, 30000);
						continue;
					}

					backoffMs = 1000;
					lastError = "";
					connectionProblem = false;
					JsonArray result = response.getAsJsonArray("result");
					if (result != null) {
						for (JsonElement element : result) {
							if (!running || runId != id) {
								break;
							}
							if (!element.isJsonObject()) {
								continue;
							}
							try {
								handleUpdate(element.getAsJsonObject());
							} catch (Exception e) {
								TelegramStickers.LOGGER.warn("Failed to handle Telegram update: {}", e.toString());
							}
						}
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				} catch (Exception e) {
					if (!running || runId != id) {
						return;
					}
					lastError = shortError(e);
					connectionProblem = isConnectionError(e);
					TelegramStickers.LOGGER.warn("Telegram polling failed: {}", lastError);
					try {
						Thread.sleep(backoffMs);
					} catch (InterruptedException ie) {
						Thread.currentThread().interrupt();
						return;
					}
					backoffMs = Math.min(backoffMs * 2, 30000);
				}
			}
		} finally {
			if (runId == id && status != Status.ERROR && status != Status.DISABLED) {
				status = Status.STOPPED;
			}
		}
	}

	private void setStatus(long id, Status newStatus) {
		if (runId == id) {
			status = newStatus;
		}
	}

	private JsonObject call(String method, Map<String, String> params) throws IOException, InterruptedException {
		TelegramStickersConfig cfg = this.config;
		StringBuilder url = new StringBuilder(apiBase()).append("/bot").append(cfg.trimmedToken()).append('/').append(method);
		if (!params.isEmpty()) {
			url.append('?');
			boolean first = true;
			for (Map.Entry<String, String> entry : params.entrySet()) {
				if (!first) {
					url.append('&');
				}
				first = false;
				url.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
				url.append('=');
				url.append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
			}
		}

		HttpRequest request = HttpRequest.newBuilder(URI.create(url.toString()))
			.timeout(Duration.ofSeconds(cfg.effectivePollTimeout() + 20L))
			.header("Accept", "application/json")
			.GET()
			.build();
		HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		String body = response.body();
		try {
			JsonElement parsed = JsonParser.parseString(body);
			if (parsed != null && parsed.isJsonObject()) {
				return parsed.getAsJsonObject();
			}
		} catch (JsonParseException ignored) {
		}
		throw new IOException("Telegram API returned HTTP " + response.statusCode() + " with a non-JSON body");
	}

	private static boolean isOk(JsonObject response) {
		return response != null && response.has("ok") && response.get("ok").isJsonPrimitive() && response.get("ok").getAsBoolean();
	}

	/**
	 * Records the API error and returns {@code true} if polling must stop (bad token, webhook conflict, ...).
	 */
	private boolean handleApiError(JsonObject response) throws InterruptedException {
		int code = response.has("error_code") ? response.get("error_code").getAsInt() : 0;
		String description = response.has("description") ? response.get("description").getAsString() : "unknown error";
		lastError = code + ": " + description;
		connectionProblem = false;
		TelegramStickers.LOGGER.warn("Telegram API error: {}", lastError);
		if (code == 401 || code == 404 || code == 409) {
			return true;
		}
		if (code == 429 && response.has("parameters") && response.get("parameters").isJsonObject()) {
			JsonObject parameters = response.getAsJsonObject("parameters");
			int retryAfter = parameters.has("retry_after") ? parameters.get("retry_after").getAsInt() : 5;
			Thread.sleep(Math.clamp((long) retryAfter, 1, 60) * 1000L);
		}
		return false;
	}

	private void handleUpdate(JsonObject update) {
		if (!update.has("update_id")) {
			return;
		}
		long updateId = update.get("update_id").getAsLong();
		if (updateId >= offset) {
			offset = updateId + 1;
			TelegramState state = new TelegramState();
			state.lastUpdateId = offset;
			state.save(statePath);
		}

		if (!update.has("message") || !update.get("message").isJsonObject()) {
			return;
		}
		JsonObject message = update.getAsJsonObject("message");
		if (!message.has("chat") || !message.get("chat").isJsonObject()) {
			return;
		}
		JsonObject chat = message.getAsJsonObject("chat");
		long chatId = chat.get("id").getAsLong();
		TelegramStickersConfig cfg = this.config;
		if (cfg == null || !cfg.isChatAllowed(chatId)) {
			return;
		}

		String chatTitle = chat.has("title") ? sanitize(chat.get("title").getAsString(), 64) : "";
		String sender = senderName(message);

		if (message.has("sticker") && message.get("sticker").isJsonObject()) {
			handleSticker(message.getAsJsonObject("sticker"), chatId, chatTitle, sender);
			return;
		}

		if (cfg.forwardTextMessages && message.has("text") && message.get("text").isJsonPrimitive()) {
			String text = sanitize(message.get("text").getAsString(), 500);
			if (!text.isBlank()) {
				listener.onText(new TextMessage(chatId, chatTitle, sender, text));
			}
		}
	}

	private void handleSticker(JsonObject sticker, long chatId, String chatTitle, String sender) {
		String uniqueId = sticker.has("file_unique_id") ? sticker.get("file_unique_id").getAsString() : "";
		String emoji = sticker.has("emoji") ? sticker.get("emoji").getAsString() : "";
		String setName = sticker.has("set_name") ? sticker.get("set_name").getAsString() : "";
		boolean animated = sticker.has("is_animated") && sticker.get("is_animated").getAsBoolean();
		boolean video = sticker.has("is_video") && sticker.get("is_video").getAsBoolean();

		StickerImage image = null;
		StickerAnimation animation = null;
		if (animated && sticker.has("file_id")) {
			// Animated stickers are .tgs files (gzipped Lottie JSON): render them into a short frame sequence.
			String fullFileId = sticker.get("file_id").getAsString();
			if (!fullFileId.isEmpty()) {
				try {
					byte[] data = loadStickerBytes(fullFileId, uniqueId + ":tgs");
					if (data != null) {
						animation = TgsDecoder.decode(data);
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				} catch (Exception e) {
					TelegramStickers.LOGGER.warn("Failed to load animated Telegram sticker {}: {}", uniqueId, shortError(e));
				}
			}
		}

		if (animation == null) {
			String fileId = null;
			String cacheKey = uniqueId;
			if (!animated && !video && sticker.has("file_id")) {
				// Static sticker: download the full .webp file.
				fileId = sticker.get("file_id").getAsString();
			} else {
				// Video stickers (.webm, VP9 with alpha) and animated stickers whose .tgs could not be
				// decoded fall back to their static thumbnail when Telegram provides one.
				JsonObject thumbnail = null;
				if (sticker.has("thumbnail") && sticker.get("thumbnail").isJsonObject()) {
					thumbnail = sticker.getAsJsonObject("thumbnail");
				} else if (sticker.has("thumb") && sticker.get("thumb").isJsonObject()) {
					thumbnail = sticker.getAsJsonObject("thumb");
				}
				if (thumbnail != null && thumbnail.has("file_id")) {
					fileId = thumbnail.get("file_id").getAsString();
					cacheKey = uniqueId + ":thumb";
				}
			}
			if (fileId != null && !fileId.isEmpty()) {
				try {
					byte[] data = loadStickerBytes(fileId, cacheKey);
					if (data != null) {
						image = StickerImageDecoder.decode(data);
					}
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					return;
				} catch (Exception e) {
					TelegramStickers.LOGGER.warn("Failed to load Telegram sticker {}: {}", uniqueId, shortError(e));
				}
			}
		}

		listener.onSticker(new StickerMessage(chatId, chatTitle, sender, emoji, setName, uniqueId, image, animation));
	}

	private byte[] loadStickerBytes(String fileId, String uniqueId) throws IOException, InterruptedException {
		Path cached = null;
		if (uniqueId != null && !uniqueId.isEmpty()) {
			cached = cacheDir.resolve(Hashing.sha256Hex(uniqueId).substring(0, 32) + ".img");
			if (Files.isRegularFile(cached)) {
				try {
					byte[] data = Files.readAllBytes(cached);
					if (data.length > 0) {
						return data;
					}
				} catch (IOException ignored) {
				}
			}
		}

		JsonObject response = call("getFile", Map.of("file_id", fileId));
		if (!isOk(response)) {
			int code = response.has("error_code") ? response.get("error_code").getAsInt() : 0;
			String description = response.has("description") ? response.get("description").getAsString() : "unknown error";
			TelegramStickers.LOGGER.warn("Telegram getFile failed for sticker {}: {} {}", uniqueId, code, description);
			return null;
		}
		JsonObject result = response.getAsJsonObject("result");
		if (result == null || !result.has("file_path")) {
			return null;
		}
		String filePath = result.get("file_path").getAsString();
		String url = apiBase() + "/file/bot" + config.trimmedToken() + "/" + filePath;
		HttpRequest request = HttpRequest.newBuilder(URI.create(url))
			.timeout(Duration.ofSeconds(30))
			.GET()
			.build();
		HttpResponse<byte[]> fileResponse = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
		if (fileResponse.statusCode() != 200) {
			throw new IOException("Sticker download failed with HTTP " + fileResponse.statusCode());
		}
		byte[] data = fileResponse.body();
		if (data == null || data.length == 0) {
			throw new IOException("Sticker file is empty");
		}
		if (data.length > MAX_DOWNLOAD_BYTES) {
			throw new IOException("Sticker file is too large (" + data.length + " bytes)");
		}

		if (cached != null) {
			try {
				Files.createDirectories(cacheDir);
				Path temp = cached.resolveSibling(cached.getFileName() + ".tmp");
				Files.write(temp, data);
				Files.move(temp, cached, StandardCopyOption.REPLACE_EXISTING);
				pruneCache();
			} catch (IOException e) {
				TelegramStickers.LOGGER.debug("Could not write sticker cache: {}", e.toString());
			}
		}
		return data;
	}

	private void pruneCache() {
		try (Stream<Path> files = Files.list(cacheDir)) {
			List<Path> images = new ArrayList<>(files.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".img")).toList());
			if (images.size() <= MAX_CACHE_FILES) {
				return;
			}
			images.sort(Comparator.comparingLong(p -> {
				try {
					return Files.getLastModifiedTime(p).toMillis();
				} catch (IOException e) {
					return 0L;
				}
			}));
			int toDelete = images.size() - MAX_CACHE_FILES;
			for (int i = 0; i < toDelete; i++) {
				try {
					Files.deleteIfExists(images.get(i));
				} catch (IOException ignored) {
				}
			}
		} catch (IOException ignored) {
		}
	}

	private static String senderName(JsonObject message) {
		if (!message.has("from") || !message.get("from").isJsonObject()) {
			return "Unknown";
		}
		JsonObject from = message.getAsJsonObject("from");
		String first = from.has("first_name") ? from.get("first_name").getAsString() : "";
		String last = from.has("last_name") ? from.get("last_name").getAsString() : "";
		String name = (first + " " + last).trim();
		if (name.isEmpty() && from.has("username")) {
			name = "@" + from.get("username").getAsString();
		}
		name = sanitize(name, 48);
		return name.isEmpty() ? "Unknown" : name;
	}

	private static String sanitize(String value, int maxLength) {
		if (value == null) {
			return "";
		}
		StringBuilder builder = new StringBuilder(Math.min(value.length(), maxLength));
		for (int i = 0; i < value.length() && builder.length() < maxLength; i++) {
			char c = value.charAt(i);
			if (c == '\n' || c == '\t' || (c >= 0x20 && c != 0x7F)) {
				builder.append(c);
			}
		}
		return builder.toString().trim();
	}

	private static boolean isConnectionError(Throwable error) {
		for (Throwable t = error; t != null; t = t.getCause()) {
			if (t instanceof ConnectException || t instanceof HttpConnectTimeoutException || t instanceof HttpTimeoutException
				|| t instanceof UnknownHostException || t instanceof NoRouteToHostException || t instanceof SocketTimeoutException
				|| t instanceof SocketException || t instanceof SSLException) {
				return true;
			}
			if (t.getCause() == t) {
				break;
			}
		}
		return false;
	}

	private static String shortError(Throwable error) {
		String message = error.getMessage();
		return error.getClass().getSimpleName() + (message != null && !message.isEmpty() ? ": " + message : "");
	}
}
