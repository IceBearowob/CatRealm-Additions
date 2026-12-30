package ice.catrealmcore.util;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;

/**
 * Shared ItemStack inspection utilities across CatRealm modules.
 */
public final class ItemStackUtils {
	private ItemStackUtils() {
	}

	public static boolean hasExplicitName(ItemStack stack) {
		if (stack.has(DataComponents.CUSTOM_NAME)) {
			return true;
		}
		Component currentItemName = stack.get(DataComponents.ITEM_NAME);
		Component defaultItemName = stack.getItem().components().get(DataComponents.ITEM_NAME);
		return !Objects.equals(currentItemName, defaultItemName);
	}
}
