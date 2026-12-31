package ice.catrealmsync.mixin;

import ice.catrealmsync.emoji.EmojiChatScreenRenderBridge;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks {@link ChatScreen#extractRenderState(GuiGraphicsExtractor)} for Minecraft 26.4+.
 */
@Mixin(ChatScreen.class)
public abstract class EmojiChatScreenRenderMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void catrealmsync$onExtractRenderState(GuiGraphicsExtractor guiGraphics, CallbackInfo ci) {
		((EmojiChatScreenRenderBridge) this).catrealmsync$renderOverlay(
				guiGraphics,
				guiGraphics.mouseX(),
				guiGraphics.mouseY(),
				0.0F
		);
	}
}
