package com.telegramstickers.client;

import java.util.ArrayDeque;
import java.util.Deque;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import com.telegramstickers.TelegramStickers;
import com.telegramstickers.client.command.TelegramStickersCommands;
import com.telegramstickers.config.TelegramStickersConfig;
import com.telegramstickers.telegram.StickerAnimation;
import com.telegramstickers.telegram.StickerImage;
import com.telegramstickers.telegram.StickerImageDecoder;
import com.telegramstickers.telegram.TelegramBot;

/**
 * Client entry point: owns the config, the Telegram bot and the sticker chat renderer.
 */
public final class TelegramStickersClient implements ClientModInitializer, TelegramBot.Listener {
	private static final int MAX_PENDING_ACTIONS = 32;

	private static TelegramStickersClient instance;

	private final StickerTextureCache textureCache = new StickerTextureCache();
	private final StickerChatRenderer chatRenderer = new StickerChatRenderer(textureCache);
	private final Deque<Runnable> pendingActions = new ArrayDeque<>();

	private TelegramStickersConfig config = new TelegramStickersConfig();
	private TelegramBot bot;
	private int testCounter;

	public static TelegramStickersClient getInstance() {
		return instance;
	}

	@Override
	public void onInitializeClient() {
		instance = this;
		config = TelegramStickersConfig.load(TelegramStickers.configPath());
		bot = new TelegramBot(TelegramStickers.statePath(), TelegramStickers.cacheDir(), this);
		bot.start(config);

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> TelegramStickersCommands.register(dispatcher));
		ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> bot.stop());
	}

	public TelegramBot getBot() {
		return bot;
	}

	public TelegramStickersConfig getConfig() {
		return config;
	}

	public StickerChatRenderer getChatRenderer() {
		return chatRenderer;
	}

	public TelegramStickersConfig reloadConfig() {
		config = TelegramStickersConfig.load(TelegramStickers.configPath());
		bot.start(config);
		return config;
	}

	public void testSticker() {
		StickerImage image = TestStickerFactory.create(StickerImageDecoder.TARGET_SIZE);
		showSticker(new TelegramBot.StickerMessage(0L, "", "Test", "\uD83D\uDE42", "test", "test-" + (testCounter++), image));
	}

	public void testAnimatedSticker() {
		StickerAnimation animation = TestStickerFactory.createAnimation(StickerImageDecoder.TARGET_SIZE, 24, 12.0F);
		showSticker(new TelegramBot.StickerMessage(0L, "", "Test", "\uD83D\uDE04", "test-anim", "test-anim-" + (testCounter++), null, animation));
	}

	@Override
	public void onSticker(TelegramBot.StickerMessage message) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			if (minecraft.player == null || minecraft.level == null) {
				enqueue(() -> showSticker(message));
			} else {
				showSticker(message);
			}
		});
	}

	@Override
	public void onText(TelegramBot.TextMessage message) {
		Minecraft minecraft = Minecraft.getInstance();
		minecraft.execute(() -> {
			if (minecraft.player == null || minecraft.level == null) {
				enqueue(() -> showText(message));
			} else {
				showText(message);
			}
		});
	}

	private void onEndTick(Minecraft minecraft) {
		if (minecraft.player == null || minecraft.level == null || pendingActions.isEmpty()) {
			return;
		}
		while (!pendingActions.isEmpty()) {
			Runnable action = pendingActions.poll();
			if (action != null) {
				action.run();
			}
		}
	}

	private void enqueue(Runnable action) {
		while (pendingActions.size() >= MAX_PENDING_ACTIONS) {
			pendingActions.poll();
		}
		pendingActions.add(action);
	}

	private void showSticker(TelegramBot.StickerMessage message) {
		int imageLines = message.hasVisual() ? config.effectiveStickerLines() : 0;
		MutableComponent component = buildStickerComponent(message, imageLines);
		if (message.animation() != null) {
			Identifier[] textures = textureCache.getOrCreateAnimation(message.uniqueId(), message.animation());
			chatRenderer.add(component, textures, message.animation().fps(), imageLines);
		} else if (message.image() != null) {
			Identifier texture = textureCache.getOrCreate(message.uniqueId(), message.image());
			chatRenderer.add(component, texture, imageLines);
		}
		Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(component);
	}

	private void showText(TelegramBot.TextMessage message) {
		MutableComponent line = Component.translatable("telegramstickers.chat.label").withStyle(ChatFormatting.AQUA);
		appendSender(line, message.sender());
		line.append(Component.literal(" " + message.text()).withStyle(ChatFormatting.WHITE));
		Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(line);
	}

	private MutableComponent buildStickerComponent(TelegramBot.StickerMessage message, int imageLines) {
		MutableComponent line = Component.translatable("telegramstickers.chat.label").withStyle(ChatFormatting.AQUA);
		appendSender(line, message.sender());
		if (message.emoji() != null && !message.emoji().isEmpty()) {
			line.append(Component.literal(" " + message.emoji()).withStyle(ChatFormatting.WHITE));
		}
		if (imageLines <= 0) {
			line.append(Component.literal(" ")).append(Component.translatable("telegramstickers.chat.sticker").withStyle(ChatFormatting.DARK_GRAY));
		} else {
			// Reserve blank chat lines; the sticker image is drawn over them by StickerChatRenderer.
			for (int i = 0; i < imageLines; i++) {
				line.append(Component.literal("\n "));
			}
		}
		return line;
	}

	private void appendSender(MutableComponent line, String sender) {
		if (!config.showSenderName) {
			return;
		}
		line.append(Component.literal(" ").withStyle(ChatFormatting.RESET));
		line.append(Component.literal(sender).withStyle(ChatFormatting.GOLD));
		line.append(Component.literal(":").withStyle(ChatFormatting.GRAY));
	}
}
