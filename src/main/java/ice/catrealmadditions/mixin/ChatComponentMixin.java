package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.ChatLinkService;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Enhances incoming player chat messages with CatRealm clickable shortcuts.
 * System messages are handled via Fabric's {@code ClientReceiveMessageEvents.MODIFY_GAME}.
 */
@Mixin(ChatComponent.class)
public abstract class ChatComponentMixin {
	@ModifyVariable(method = "addPlayerMessage", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private Component catrealmadditions$transformPlayerMessage(Component message) {
		return ChatLinkService.transformIncoming(message);
	}
}
