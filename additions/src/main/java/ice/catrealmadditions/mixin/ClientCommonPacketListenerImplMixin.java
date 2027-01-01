package ice.catrealmadditions.mixin;

import ice.catrealmadditions.gui.CatRealmGuiSplitClickEnhancer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.dialog.DialogConnectionAccess;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.core.Holder;
import net.minecraft.server.dialog.Dialog;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts CatRealm's intermediate action dialogs to auto-dispatch left/right split-click actions.
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class ClientCommonPacketListenerImplMixin {
	@Inject(
			method = "showDialog(Lnet/minecraft/core/Holder;Lnet/minecraft/client/gui/screens/dialog/DialogConnectionAccess;Lnet/minecraft/client/gui/screens/Screen;)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void catrealmadditions$interceptSplitClickDialog(
			Holder<Dialog> dialogHolder,
			DialogConnectionAccess dialogAccess,
			@Nullable Screen previousScreen,
			CallbackInfo ci
	) {
		if (CatRealmGuiSplitClickEnhancer.tryInterceptDialog(dialogHolder.value(), dialogAccess, previousScreen)) {
			ci.cancel();
		}
	}
}
