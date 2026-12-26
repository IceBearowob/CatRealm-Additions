package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.ChatLinkService;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Enhances incoming server system and player chat messages with CatRealm clickable shortcuts
 * at HUD insertion time so {@code latest.log} and the narrator keep the original clean server text.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@ModifyVariable(method = "addServerSystemMessage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Component catrealmadditions$transformServerSystemMessage(Component message) {
		return ChatLinkService.transformIncoming(message);
	}

	@ModifyVariable(method = "addPlayerMessage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Component catrealmadditions$transformPlayerMessage(Component message) {
		return ChatLinkService.transformIncoming(message);
	}
}
