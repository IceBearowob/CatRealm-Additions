package ice.catrealmadditions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.ChatLogCleanFeature;
import ice.catrealmadditions.chat.PlayerHeadEnhancer;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/**
 * Enhances incoming server system and player chat messages with CatRealm clickable shortcuts
 * immediately after {@code ChatComponent.logChatMessage} so {@code latest.log} and the narrator
 * always keep the original clean server text without custom PUA icon glyphs.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin implements ChatLinkService.ChatHeadBackfill {
	@Shadow
	@Final
	private List<GuiMessage> allMessages;

	@Shadow
	private void refreshTrimmedMessages() {
	}

	@WrapOperation(
			method = "logChatMessage",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/network/chat/Component;getString()Ljava/lang/String;"
			)
	)
	private String catrealmadditions$cleanChatLogMessage(Component content, Operation<String> original) {
		String cleaned = ChatLogCleanFeature.isActive() ? ChatLogCleanFeature.formatForLog(content) : null;
		ChatLogCleanFeature.logDebugIfEnabled(content, cleaned);
		if (cleaned != null) {
			return cleaned;
		}
		return original.call(content);
	}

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

	@Override
	public boolean catrealmadditions$applyPendingHead(Component targetContent, String cacheKey, int insertOffset) {
		boolean updated = false;
		for (int i = 0; i < this.allMessages.size(); i++) {
			GuiMessage existing = this.allMessages.get(i);
			if (existing.content() == targetContent) {
				Component patched = PlayerHeadEnhancer.insertHeadAtOffset(existing.content(), insertOffset, cacheKey);
				if (patched != existing.content()) {
					this.allMessages.set(i, new GuiMessage(
							existing.addedTime(),
							patched,
							existing.signature(),
							existing.source(),
							existing.tag()
					));
					updated = true;
				}
			}
		}
		return updated;
	}

	@Override
	public void catrealmadditions$refreshTrimmedMessages() {
		this.refreshTrimmedMessages();
	}
}
