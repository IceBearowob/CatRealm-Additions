package ice.catrealmadditions.mixin;

import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds CatRealm Music and CatRealm SFX sliders to Minecraft's Music & Sounds options screen.
 */
@Mixin(SoundOptionsScreen.class)
public abstract class SoundOptionsScreenMixin extends OptionsSubScreen {
	@Unique
	private boolean catrealmadditions$soundDirty;

	@Unique
	private boolean catrealmadditions$removeHooked;

	protected SoundOptionsScreenMixin(Screen lastScreen, Options options, Component title) {
		super(lastScreen, options, title);
	}

	@Inject(
			method = "addOptions",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/components/OptionsList;addSmall([Lnet/minecraft/client/OptionInstance;)V",
					ordinal = 0,
					shift = At.Shift.AFTER
			)
	)
	private void catrealmadditions$addCatRealmSoundOptions(CallbackInfo ci) {
		if (!CatRealmSoundRouter.isEnabled()) {
			return;
		}
		Runnable onChanged = () -> this.catrealmadditions$soundDirty = true;
		this.list.addSmall(
				CatRealmSoundRouter.createMusicOption(onChanged),
				CatRealmSoundRouter.createSfxOption(onChanged)
		);
		if (!this.catrealmadditions$removeHooked) {
			this.catrealmadditions$removeHooked = true;
			ScreenEvents.remove(this).register(screen -> {
				if (this.catrealmadditions$soundDirty) {
					this.catrealmadditions$soundDirty = false;
					CatRealmConfig.save();
				}
			});
		}
	}
}
