package ice.catrealmadditions.compat.jade;

import net.minecraft.world.entity.Entity;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/**
 * Optional Jade plugin entrypoint for displaying CatRealm custom mob names and health.
 */
@WailaPlugin
public final class CatRealmJadePlugin implements IWailaPlugin {
	@Override
	public void registerClient(IWailaClientRegistration registration) {
		registration.registerEntityComponent(CatRealmJadeEntityProvider.INSTANCE, Entity.class);
		registration.markAsClientFeature(CatRealmJadeEntityProvider.UID);
	}
}
