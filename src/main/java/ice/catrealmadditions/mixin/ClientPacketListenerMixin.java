package ice.catrealmadditions.mixin;

import ice.catrealmadditions.chat.WhisperTargetTracker;
import ice.catrealmadditions.compat.ModCompat;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observes outgoing whisper commands for quick-reply target resolution.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
	@Inject(method = "sendCommand", at = @At("HEAD"))
	private void catrealmadditions$onSendCommand(String command, CallbackInfo ci) {
		if (!ModCompat.shouldSkipWhisperReply()) {
			WhisperTargetTracker.recordOutgoingCommand(command);
		}
	}
}
