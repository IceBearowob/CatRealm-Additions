package ice.catrealmcore.compat;

import net.minecraft.client.gui.narration.NarratableEntry;

/**
 * Cross-version NarratableEntry interface for Minecraft 26.1.2 - 26.3.
 */
public interface CompatNarratableEntry extends NarratableEntry {
	default NarrationPriority compatNarrationPriority() {
		return NarrationPriority.NONE;
	}

	@Override
	default NarrationPriority narrationPriority() {
		return compatNarrationPriority();
	}
}
