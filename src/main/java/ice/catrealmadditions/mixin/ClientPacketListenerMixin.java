package ice.catrealmadditions.mixin;

import ice.catrealmadditions.server.CatRealmServerTracker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Listens for Tab list header/footer updates to detect CatRealm test server environments.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "handleTabListCustomisation", at = @At("TAIL"))
	private void catrealmadditions$onTabListCustomisation(ClientboundTabListPacket packet, CallbackInfo ci) {
		CatRealmServerTracker.onTabListUpdated(packet.header(), packet.footer());
	}
}
