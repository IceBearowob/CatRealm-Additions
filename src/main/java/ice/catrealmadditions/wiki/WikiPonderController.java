package ice.catrealmadditions.wiki;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.config.CatRealmConfig;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * Create-style "Hold [W] to ponder" tooltip prompt and hold timer for CatRealm magic weapons and custom items.
 */
public final class WikiPonderController {
	public static final long HOLD_DURATION_MS = 600L;
	public static final int PROGRESS_SEGMENTS = 14;
	private static final long TOOLTIP_STALE_MS = 180L;

	private static boolean initialized;
	private static @Nullable KeyMapping ponderKey;

	// Render-thread state guarded by ScreenEvents.beforeExtract / afterExtract
	private static boolean extractingScreen;
	private static @Nullable Screen activeScreen;
	private static @Nullable ItemStack hoveredStack;
	private static WikiData.@Nullable ResolvedEntry hoveredEntry;
	private static long lastTooltipSeenMs;

	private static @Nullable String holdingItemKey;
	private static long holdStartMs;
	private static boolean requireKeyRelease;

	private WikiPonderController() {
	}

	public static void init(KeyMapping.Category keyCategory) {
		if (initialized) {
			return;
		}
		initialized = true;

		ponderKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-additions.wiki_ponder",
				InputConstants.Type.KEYBOARD,
				InputConstants.KEY_W,
				keyCategory
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof CatRealmWikiScreen) {
				resetHoldState();
				return;
			}
			ScreenEvents.beforeExtract(screen).register((s, graphics) -> {
				extractingScreen = true;
				activeScreen = s;
			});
			ScreenEvents.afterExtract(screen).register((s, graphics) -> {
				extractingScreen = false;
				evaluateHoldState(client, s);
			});
			ScreenEvents.remove(screen).register(s -> {
				if (activeScreen == s) {
					extractingScreen = false;
					activeScreen = null;
					hoveredStack = null;
					hoveredEntry = null;
					holdingItemKey = null;
					holdStartMs = 0L;
				}
			});
		});

		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!extractingScreen || !CatRealmConfig.get().wiki.enabled) {
				return;
			}
			Minecraft client = Minecraft.getInstance();
			if (!client.isSameThread()) {
				return;
			}
			Screen screen = client.gui.screen();
			if (screen == null || screen instanceof CatRealmWikiScreen) {
				return;
			}
			Optional<WikiData.ResolvedEntry> resolvedOpt = WikiItemResolver.resolve(stack);
			if (resolvedOpt.isEmpty()) {
				return;
			}

			WikiData.ResolvedEntry entry = resolvedOpt.get();
			long now = System.currentTimeMillis();
			if (hoveredStack == null || !ItemStack.isSameItemSameComponents(hoveredStack, stack)) {
				hoveredStack = stack.copy();
			}
			hoveredEntry = entry;
			lastTooltipSeenMs = now;

			double progress = computeCurrentProgress(screen, entry.itemKey(), now);
			appendTooltipPrompt(lines, entry, progress);
		});
	}

	public static void notifyWikiScreenClosed() {
		resetHoldState();
		requireKeyRelease = true;
	}

	public static InputConstants.Key getDefaultPonderKey() {
		return ponderKey != null
				? ponderKey.getDefaultKey()
				: InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_W);
	}

	public static InputConstants.Key getPonderKey() {
		if (ponderKey == null) {
			return InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_W);
		}
		return KeyMappingHelper.getBoundKeyOf(ponderKey);
	}

	public static void setPonderKey(InputConstants.Key key) {
		if (ponderKey == null) {
			return;
		}
		ponderKey.setKey(key);
		KeyMapping.resetMapping();
		Minecraft.getInstance().options.save();
	}

	private static void evaluateHoldState(Minecraft client, Screen screen) {
		CatRealmConfig.WikiConfig wikiCfg = CatRealmConfig.get().wiki;
		if (!wikiCfg.enabled) {
			resetHoldState();
			return;
		}
		boolean keyDown = isPonderKeyDown();
		if (!keyDown) {
			requireKeyRelease = false;
			holdingItemKey = null;
			holdStartMs = 0L;
			return;
		}
		if (requireKeyRelease || isTypingInTextField(screen)) {
			holdingItemKey = null;
			holdStartMs = 0L;
			return;
		}

		long now = System.currentTimeMillis();
		WikiData.ResolvedEntry entry = hoveredEntry;
		ItemStack stack = hoveredStack;
		if (entry == null || stack == null || stack.isEmpty() || now - lastTooltipSeenMs > TOOLTIP_STALE_MS) {
			holdingItemKey = null;
			holdStartMs = 0L;
			return;
		}

		if (wikiCfg.skipPonderAnimation) {
			openWikiScreen(client, screen, entry, stack);
			return;
		}

		if (!entry.itemKey().equals(holdingItemKey)) {
			holdingItemKey = entry.itemKey();
			holdStartMs = now;
			return;
		}

		if (now - holdStartMs >= HOLD_DURATION_MS) {
			openWikiScreen(client, screen, entry, stack);
		}
	}

	private static void openWikiScreen(Minecraft client, Screen parentScreen, WikiData.ResolvedEntry entry, ItemStack stack) {
		ItemStack targetStack = stack.copy();
		resetHoldState();
		requireKeyRelease = true;
		client.execute(() -> {
			if (client.gui.screen() == parentScreen) {
				client.gui.setScreen(new CatRealmWikiScreen(parentScreen, entry, targetStack));
			}
		});
	}

	private static double computeCurrentProgress(Screen screen, String itemKey, long now) {
		if (CatRealmConfig.get().wiki.skipPonderAnimation
				|| requireKeyRelease
				|| isTypingInTextField(screen)
				|| !isPonderKeyDown()) {
			return 0.0;
		}
		if (!itemKey.equals(holdingItemKey) || holdStartMs <= 0L) {
			return 0.0;
		}
		return computeHoldProgress(now - holdStartMs, HOLD_DURATION_MS);
	}

	private static void appendTooltipPrompt(List<Component> lines, WikiData.ResolvedEntry entry, double progress) {
		Component keyName = ponderKey != null ? ponderKey.getTranslatedKeyMessage() : Component.literal("W");
		String actionKey = CatRealmConfig.get().wiki.skipPonderAnimation
				? "gui.catrealm-additions.wiki.tooltip.ponder_instant"
				: "gui.catrealm-additions.wiki.tooltip.ponder";

		ChatFormatting textColor = progress > 0.0 ? ChatFormatting.WHITE : ChatFormatting.DARK_GRAY;
		ChatFormatting keyColor = progress > 0.0 ? ChatFormatting.YELLOW : ChatFormatting.GRAY;

		MutableComponent keyBadge = Component.literal("[").withStyle(textColor)
				.append(keyName.copy().withStyle(keyColor))
				.append(Component.literal("]").withStyle(textColor));

		lines.add(Component.translatable(actionKey, keyBadge).withStyle(textColor));

		if (progress > 0.0) {
			lines.add(buildProgressBarComponent(progress, PROGRESS_SEGMENTS));
		}
	}

	public static double computeHoldProgress(long elapsedMs, long durationMs) {
		if (durationMs <= 0L || elapsedMs <= 0L) {
			return 0.0;
		}
		return Math.min(1.0, (double) elapsedMs / durationMs);
	}

	public static MutableComponent buildProgressBarComponent(double progress, int segments) {
		int clampedSegments = Math.max(1, segments);
		int filled = (int) Math.round(Math.clamp(progress, 0.0, 1.0) * clampedSegments);
		StringBuilder filledBar = new StringBuilder(filled);
		for (int i = 0; i < filled; i++) {
			filledBar.append('█');
		}
		StringBuilder emptyBar = new StringBuilder(clampedSegments - filled);
		for (int i = filled; i < clampedSegments; i++) {
			emptyBar.append('░');
		}
		return Component.literal("[").withStyle(ChatFormatting.DARK_GRAY)
				.append(Component.literal(filledBar.toString()).withStyle(ChatFormatting.GOLD))
				.append(Component.literal(emptyBar.toString()).withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("]").withStyle(ChatFormatting.DARK_GRAY));
	}

	private static boolean isPonderKeyDown() {
		if (ponderKey == null) {
			return false;
		}
		InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(ponderKey);
		if (bound.getType() != InputConstants.Type.KEYBOARD || bound.getValue() == InputConstants.UNKNOWN.getValue()) {
			return false;
		}
		return InputConstants.isKeyDown(bound.getValue());
	}

	private static boolean isTypingInTextField(Screen screen) {
		return screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput();
	}

	private static void resetHoldState() {
		hoveredStack = null;
		hoveredEntry = null;
		holdingItemKey = null;
		holdStartMs = 0L;
	}
}
