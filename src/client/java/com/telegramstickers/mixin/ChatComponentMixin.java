package com.telegramstickers.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;

import com.telegramstickers.client.StickerChatRenderer;
import com.telegramstickers.client.TelegramStickersClient;

/**
 * Paints sticker images over the blank lines reserved by sticker chat messages.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@Shadow
	@Final
	private List<GuiMessage.Line> trimmedMessages;

	@Shadow
	private int chatScrollbarPos;

	@Inject(
		method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V",
		at = @At("TAIL")
	)
	private void telegramstickers$renderStickerImages(GuiGraphicsExtractor graphics, Font font, int ticks, int mouseX, int mouseY, ChatComponent.DisplayMode displayMode, boolean changeCursorOnInsertions, CallbackInfo ci) {
		TelegramStickersClient mod = TelegramStickersClient.getInstance();
		if (mod == null) {
			return;
		}
		StickerChatRenderer renderer = mod.getChatRenderer();
		renderer.render(graphics, ticks, displayMode.foreground, this.trimmedMessages, this.chatScrollbarPos);
	}
}
