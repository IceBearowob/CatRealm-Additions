package ice.catrealmadditions.compat.jade;

import cat.realm.gateway.api.MobLook;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.JadeIds;
import snownee.jade.api.TooltipPosition;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.theme.IThemeHelper;

import java.util.Optional;

/**
 * Replaces Jade's entity title and health bar with {@link MobLook} data from CatrealmGateway
 * when looking at a confirmed CatRealm custom mob.
 */
public enum CatRealmJadeEntityProvider implements IEntityComponentProvider {
	INSTANCE;

	public static final Identifier UID = Identifier.fromNamespaceAndPath(
			CatRealmAdditionsClient.MOD_ID,
			"catrealm_mob"
	);

	@Override
	public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
		Optional<MobLook> looked = CatRealmMobLookService.getOrRequest(accessor.getEntity());
		if (looked.isEmpty()) {
			if (accessor.getEntity() instanceof Display.ItemDisplay itemDisplay) {
				CatRealmDisplayItemResolver.resolve(itemDisplay).ifPresent(name -> {
					Component title = IThemeHelper.get().title(name);
					if (!tooltip.replace(JadeIds.CORE_OBJECT_NAME, title)) {
						tooltip.add(0, title, JadeIds.CORE_OBJECT_NAME);
					}
				});
			}
			return;
		}
		MobLook mob = looked.get();

		Component displayName = CatRealmDisplayItemResolver.resolveMobName(mob, accessor.getEntity())
				.orElseGet(() -> accessor.getEntity().getName());
		Component title = IThemeHelper.get().title(displayName);
		if (!tooltip.replace(JadeIds.CORE_OBJECT_NAME, title)) {
			tooltip.add(0, title, JadeIds.CORE_OBJECT_NAME);
		}

		if (config.get(JadeIds.MC_ENTITY_HEALTH) && mob.maxHealth() > 0.0F) {
			tooltip.remove(JadeIds.MC_ENTITY_HEALTH);
			CatRealmHealthElement healthElement = new CatRealmHealthElement(mob.health(), mob.maxHealth(), config);
			int insertIndex = Math.min(1, tooltip.size());
			tooltip.add(insertIndex, healthElement.tag(JadeIds.MC_ENTITY_HEALTH));
		}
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
