package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.WhisperTargetTracker;
import ice.catrealmadditions.warp.CatRealmEnvironmentTracker;
import ice.catrealmcore.compat.ModCompat;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes outgoing whisper commands for quick-reply target resolution
 * and Tab list header/footer updates for CatRealm test-server environment detection.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "sendCommand", at = @At("HEAD"))
	private void catrealmadditions$onSendCommand(String command, CallbackInfo ci) {
		if (!ModCompat.shouldSkipWhisperReply()) {
			WhisperTargetTracker.recordOutgoingCommand(command);
		}
	}

	@Inject(method = "handleTabListCustomisation", at = @At("TAIL"))
	private void catrealmadditions$onTabListCustomisation(ClientboundTabListPacket packet, CallbackInfo ci) {
		CatRealmEnvironmentTracker.onTabListUpdated(packet.header(), packet.footer());
	}
}
