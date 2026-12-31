package ice.catrealmcore.compat;

import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.narration.NarrationTrigger;

/**
 * Cross-version NarratableEntry interface for Minecraft 26.4+.
 */
public interface CompatNarratableEntry extends NarratableEntry {
	default NarrationPriority compatNarrationPriority() {
		return NarrationPriority.NONE;
	}

	@Override
	default NarrationPriority narrationPriority(NarrationTrigger trigger) {
		return compatNarrationPriority();
	}
}
