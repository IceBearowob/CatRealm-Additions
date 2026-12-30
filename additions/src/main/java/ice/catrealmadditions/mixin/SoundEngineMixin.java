package ice.catrealmadditions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import net.minecraft.client.Options;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Routes CatRealm plugin sounds to the dedicated CatRealm Music and CatRealm SFX volume sliders.
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@Shadow
	@Final
	private Options options;

	@WrapOperation(
			method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"
			)
	)
	private float catrealmadditions$routePlayVolume(
			SoundEngine instance,
			float volume,
			SoundSource source,
			Operation<Float> original,
			@Local(argsOnly = true) SoundInstance soundInstance
	) {
		CatRealmSoundRouter.Category category = CatRealmSoundRouter.classify(soundInstance);
		if (category != CatRealmSoundRouter.Category.NONE) {
			if (category == CatRealmSoundRouter.Category.MUSIC) {
				CatRealmSoundRouter.onMusicStarted(soundInstance);
			}
			float master = this.options.getSoundSourceVolume(SoundSource.MASTER);
			return CatRealmSoundRouter.calculateVolume(volume, master, category);
		}
		return original.call(instance, volume, source);
	}

	@WrapOperation(
			method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/resources/sounds/SoundInstance;canStartSilent()Z"
			)
	)
	private boolean catrealmadditions$allowSilentCatRealmMusic(
			SoundInstance soundInstance,
			Operation<Boolean> original
	) {
		if (CatRealmSoundRouter.classify(soundInstance) == CatRealmSoundRouter.Category.MUSIC) {
			return true;
		}
		return original.call(soundInstance);
	}

	@Inject(
			method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
			at = @At("HEAD"),
			cancellable = true
	)
	private void catrealmadditions$routeInstanceVolume(
			SoundInstance soundInstance,
			CallbackInfoReturnable<Float> cir
	) {
		CatRealmSoundRouter.Category category = CatRealmSoundRouter.classify(soundInstance);
		if (category != CatRealmSoundRouter.Category.NONE) {
			float master = this.options.getSoundSourceVolume(SoundSource.MASTER);
			cir.setReturnValue(CatRealmSoundRouter.calculateVolume(soundInstance.getVolume(), master, category));
		}
	}

	@Inject(method = "reload", at = @At("TAIL"))
	private void catrealmadditions$onReload(CallbackInfo ci) {
		CatRealmSoundRouter.invalidateMusicCache();
	}

	@Inject(method = "stopAll", at = @At("TAIL"))
	private void catrealmadditions$onStopAll(CallbackInfo ci) {
		CatRealmSoundRouter.clearActiveMusicRefs();
	}
}
