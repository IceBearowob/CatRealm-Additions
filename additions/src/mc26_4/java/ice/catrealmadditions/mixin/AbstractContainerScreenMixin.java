package ice.catrealmadditions.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ice.catrealmadditions.gui.CatRealmGuiSplitClickEnhancer;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Captures left/right clicks on supported CatRealm container action slots before sending to the server (MC 26.4+).
 */
@Mixin(AbstractContainerScreen.class)
public abstract class AbstractContainerScreenMixin<T extends AbstractContainerMenu>
		implements CatRealmGuiSplitClickEnhancer.HoveredSlotAccess {
	@Shadow
	@Final
	protected T menu;

	@Shadow
	protected abstract @Nullable SlotWidget getHoveredSlot();

	@Override
	public @Nullable Slot catrealmadditions$getHoveredSlot() {
		SlotWidget widget = this.getHoveredSlot();
		return widget != null ? widget.slot() : null;
	}

	@WrapOperation(
			method = "slotClicked(Lnet/minecraft/client/gui/components/inventory/SlotWidget;IILnet/minecraft/world/inventory/ContainerInput;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/multiplayer/MultiPlayerGameMode;handleContainerInput(IIILnet/minecraft/world/inventory/ContainerInput;Lnet/minecraft/world/entity/player/Player;)V"
			)
	)
	private void catrealmadditions$captureGuiSplitClick(
			MultiPlayerGameMode gameMode,
			int containerId,
			int slotId,
			int button,
			ContainerInput input,
			Player player,
			Operation<Void> original
	) {
		Slot slot = (slotId >= 0 && slotId < this.menu.slots.size()) ? this.menu.slots.get(slotId) : null;
		int forwardedButton = CatRealmGuiSplitClickEnhancer.onContainerSlotClick(
				(AbstractContainerScreen<?>) (Object) this,
				slot,
				button,
				input,
				player
		);
		original.call(gameMode, containerId, slotId, forwardedButton, input, player);
	}
}
