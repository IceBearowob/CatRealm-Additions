package ice.catrealmadditions.mixin;

import ice.catrealmadditions.compat.ModCompat;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Conditionally applies optional compatibility mixins only when the corresponding target mod is loaded.
 */
public final class CatRealmMixinPlugin implements IMixinConfigPlugin {
	private static final String JADE_MIXIN_PREFIX = "ice.catrealmadditions.mixin.compat.jade.";
	private static final String XAERO_MIXIN_PREFIX = "ice.catrealmadditions.mixin.compat.xaero.";

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public @Nullable String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		if (mixinClassName.startsWith(JADE_MIXIN_PREFIX)) {
			return ModCompat.isModLoaded(ModCompat.JADE_MOD_ID) && !ModCompat.shouldSkipMobHud();
		}
		if (mixinClassName.startsWith(XAERO_MIXIN_PREFIX)) {
			return ModCompat.isXaeroMinimapLoaded();
		}
		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public @Nullable List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
