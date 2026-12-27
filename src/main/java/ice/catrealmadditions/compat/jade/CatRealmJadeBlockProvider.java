package ice.catrealmadditions.compat.jade;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import net.minecraft.resources.Identifier;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.TooltipPosition;
import snownee.jade.api.config.IPluginConfig;

/**
 * Strips vanilla backing-block noise (such as Note Block instrument/pitch) from CatRealm custom blocks.
 */
public enum CatRealmJadeBlockProvider implements IBlockComponentProvider {
	INSTANCE;

	public static final Identifier UID = Identifier.fromNamespaceAndPath(
			CatRealmAdditionsClient.MOD_ID,
			"catrealm_block"
	);

	@Override
	public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
		if (CatRealmCustomBlockIndex.find(accessor.getBlockState()).isEmpty()) {
			return;
		}
		tooltip.remove(JadeIds.MC_NOTE_BLOCK);
	}

	@Override
	public Identifier getUid() {
		return UID;
	}

	@Override
	public int getDefaultPriority() {
		return TooltipPosition.TAIL + 100;
	}
}
