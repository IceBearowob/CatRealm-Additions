package ice.catrealmadditions.mixin.compat.xaero;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import xaero.hud.minimap.radar.render.element.RadarRenderer;

/**
 * Replaces Xaero's radar label text with the CatRealm custom mob name from CatrealmGateway
 * and enables nametag rendering for confirmed custom mobs when always-nametags is active.
 */
@Mixin(value = RadarRenderer.class, remap = false)
public abstract class XaeroRadarRendererMixin {
	@Shadow
	private boolean alwaysNameTags;

	@Shadow
	private boolean name;

	@Inject(method = "setupRenderForEntity", at = @At("TAIL"), require = 0)
	private void catrealmadditions$enableConfirmedMobName(Entity entity, CallbackInfo ci) {
		if (!this.name && this.alwaysNameTags && CatRealmRadarMobService.isNamedRadarEntity(entity)) {
			this.name = true;
		}
	}

	@WrapOperation(
			method = "renderLabel",
			at = @At(
					value = "INVOKE",
					target = "Lxaero/common/misc/Misc;getFixedDisplayName(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/network/chat/Component;"
			),
			require = 0
	)
	private @Nullable Component catrealmadditions$overrideMobRadarName(
			Entity entity,
			Operation<Component> original
	) {
		Component customName = CatRealmRadarMobService.getRadarDisplayName(entity);
		return customName != null ? customName : original.call(entity);
	}
}
