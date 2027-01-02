package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.ChatLinkService;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts CatRealm Additions chat link clicks (confirm command / confirm URL / direct command).
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {
	protected ChatScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "handleComponentClicked", at = @At("HEAD"), cancellable = true)
	private void catrealmadditions$onHandleComponentClicked(
			Style style,
			boolean insertionMode,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (style == null || insertionMode || this.minecraft == null) {
			return;
		}
		if (style.getClickEvent() instanceof ClickEvent.Custom custom
				&& ChatLinkService.handleCustomClick(custom, this.minecraft, this)) {
			cir.setReturnValue(true);
			return;
		}
		if (style.getClickEvent() instanceof ClickEvent.RunCommand run
				&& ChatLinkService.handleDirectCommandClick(run, this.minecraft)) {
			cir.setReturnValue(true);
		}
	}
}
