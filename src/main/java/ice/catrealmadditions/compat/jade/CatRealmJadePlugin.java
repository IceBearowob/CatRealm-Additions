package ice.catrealmadditions.compat.jade;

import cat.realm.gateway.api.CustomBlock;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

import java.util.Optional;

/**
 * Optional Jade plugin entrypoint for displaying CatRealm custom mobs and custom blocks.
 */
@WailaPlugin
public final class CatRealmJadePlugin implements IWailaPlugin {
	@Override
	public void registerClient(IWailaClientRegistration registration) {
		if (ModCompat.shouldSkipMobHud()) {
			return;
		}
		registration.registerEntityComponent(CatRealmJadeEntityProvider.INSTANCE, Entity.class);
		registration.markAsClientFeature(CatRealmJadeEntityProvider.UID);

		registration.registerBlockComponent(CatRealmJadeBlockProvider.INSTANCE, Block.class);
		registration.markAsClientFeature(CatRealmJadeBlockProvider.UID);

		// Run before Jade CorePlugin.hideBlocks (-10000) so barrier-backed custom blocks also display properly.
		registration.addRayTraceCallback(-20000, (hit, accessor, original) -> {
			if (accessor instanceof BlockAccessor blockAccessor) {
				Optional<CustomBlock> customBlock = CatRealmCustomBlockIndex.find(blockAccessor.getBlockState());
				if (customBlock.isPresent()) {
					ItemStack rep = customBlock.get().stack();
					if (!rep.isEmpty()) {
						return registration.blockAccessor()
								.from(blockAccessor)
								.serversideRep(rep)
								.build();
					}
				}
			}
			return accessor;
		});
	}
}
