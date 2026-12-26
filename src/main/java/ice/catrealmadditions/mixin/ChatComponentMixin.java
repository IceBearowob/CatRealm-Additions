package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.ChatLinkService;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Enhances incoming server system and player chat messages with CatRealm clickable shortcuts
 * immediately after {@code ChatComponent.logChatMessage} so {@code latest.log} and the narrator
 * always keep the original clean server text without custom PUA icon glyphs.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@ModifyVariable(
			method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/components/ChatComponent;logChatMessage(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V",
					shift = At.Shift.AFTER
			),
			ordinal = 0
	)
	private GuiMessage catrealmadditions$transformAfterLog(GuiMessage guiMessage) {
		GuiMessageSource source = guiMessage.source();
		if (source != GuiMessageSource.SYSTEM_SERVER && source != GuiMessageSource.PLAYER) {
			return guiMessage;
		}
		Component original = guiMessage.content();
		Component transformed = ChatLinkService.transformIncoming(original);
		if (transformed == original) {
			return guiMessage;
		}
		return new GuiMessage(
				guiMessage.addedTime(),
				transformed,
				guiMessage.signature(),
				source,
				guiMessage.tag()
		);
	}
}
