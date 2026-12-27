package com.telegramstickers.client.command;

import java.util.Locale;
import java.util.stream.Collectors;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import com.telegramstickers.client.TelegramStickersClient;
import com.telegramstickers.config.TelegramStickersConfig;
import com.telegramstickers.telegram.TelegramBot;

/**
 * Client-side {@code /tgstickers} command: status, reload and a local test sticker.
 */
public final class TelegramStickersCommands {
	private TelegramStickersCommands() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommands.literal("tgstickers")
			.executes(context -> status(context.getSource()))
			.then(ClientCommands.literal("status").executes(context -> status(context.getSource())))
			.then(ClientCommands.literal("reload").executes(context -> reload(context.getSource())))
			.then(ClientCommands.literal("test").executes(context -> test(context.getSource())))
			.then(ClientCommands.literal("testanim").executes(context -> testAnimated(context.getSource()))));
	}

	private static int status(FabricClientCommandSource source) {
		TelegramStickersClient mod = TelegramStickersClient.getInstance();
		TelegramBot bot = mod.getBot();
		TelegramStickersConfig config = mod.getConfig();

		source.sendFeedback(Component.translatable("commands.telegramstickers.status.header").withStyle(ChatFormatting.AQUA));
		source.sendFeedback(Component.translatable("commands.telegramstickers.status.state",
			Component.translatable("commands.telegramstickers.state." + bot.getStatus().name().toLowerCase(Locale.ROOT))));
		if (!bot.getBotUsername().isEmpty()) {
			source.sendFeedback(Component.translatable("commands.telegramstickers.status.bot", bot.getBotUsername()));
		}
		if (!config.allowedChatIds.isEmpty()) {
			String ids = config.allowedChatIds.stream().map(String::valueOf).collect(Collectors.joining(", "));
			source.sendFeedback(Component.translatable("commands.telegramstickers.status.chats.list", ids));
		} else {
			source.sendFeedback(Component.translatable("commands.telegramstickers.status.chats.all"));
		}
		String proxy = config.trimmedProxy();
		if (!proxy.isEmpty()) {
			source.sendFeedback(Component.translatable("commands.telegramstickers.status.proxy", proxy));
		}
		if (!bot.getLastError().isEmpty()) {
			source.sendFeedback(Component.translatable("commands.telegramstickers.status.error", bot.getLastError()).withStyle(ChatFormatting.RED));
		}
		if (bot.isConnectionProblem()) {
			if (proxy.isEmpty()) {
				source.sendFeedback(Component.translatable("commands.telegramstickers.hint.no_connection").withStyle(ChatFormatting.YELLOW));
			} else {
				source.sendFeedback(Component.translatable("commands.telegramstickers.hint.proxy_failed", proxy).withStyle(ChatFormatting.YELLOW));
			}
		}
		return 1;
	}

	private static int reload(FabricClientCommandSource source) {
		TelegramStickersClient.getInstance().reloadConfig();
		source.sendFeedback(Component.translatable("commands.telegramstickers.reloaded").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int test(FabricClientCommandSource source) {
		TelegramStickersClient.getInstance().testSticker();
		source.sendFeedback(Component.translatable("commands.telegramstickers.test").withStyle(ChatFormatting.GREEN));
		return 1;
	}

	private static int testAnimated(FabricClientCommandSource source) {
		TelegramStickersClient.getInstance().testAnimatedSticker();
		source.sendFeedback(Component.translatable("commands.telegramstickers.testanim").withStyle(ChatFormatting.GREEN));
		return 1;
	}
}
