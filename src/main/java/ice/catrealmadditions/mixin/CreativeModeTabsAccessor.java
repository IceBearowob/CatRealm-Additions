package ice.catrealmadditions.mixin;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes CreativeModeTabs.CACHED_PARAMETERS so SpecialSync can force a full rebuild
 * whenever CatRealm custom items arrive or clear.
 */
@Mixin(CreativeModeTabs.class)
public interface CreativeModeTabsAccessor {
	@Accessor("CACHED_PARAMETERS")
	static void catrealmadditions$setCachedParameters(CreativeModeTab.@Nullable ItemDisplayParameters parameters) {
		throw new AssertionError();
	}
}
