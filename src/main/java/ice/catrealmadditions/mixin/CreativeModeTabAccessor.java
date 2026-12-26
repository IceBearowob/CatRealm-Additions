package ice.catrealmadditions.mixin;

import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Exposes CreativeModeTab.iconItemStack so CatRealm tabs can refresh their custom item icons
 * after server items finish syncing.
 */
@Mixin(CreativeModeTab.class)
public interface CreativeModeTabAccessor {
	@Accessor("iconItemStack")
	void catrealmadditions$setIconItemStack(@Nullable ItemStack stack);
}
