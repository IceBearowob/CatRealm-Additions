package ice.catrealmwiki.wiki;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.compat.McInputCompat;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.compat.McScreenEventsCompat;
import ice.catrealmwiki.config.CatRealmWikiConfig;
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
	private static WikiItemResolver.@Nullable ResolvedTarget hoveredTarget;
	private static long lastTooltipSeenMs;

	private static @Nullable String holdingTargetKey;
	private static long holdStartMs;
	private static boolean requireKeyRelease;

	// Single-entry render-thread tooltip lookup cache (caches both hits and misses)
	private static @Nullable ItemStack lastCheckedStack;
	private static WikiData.@Nullable WikiIndex lastCheckedIndex;
	private static WikiItemResolver.@Nullable GatewaySnapshot lastCheckedSnapshot;
	private static Optional<WikiItemResolver.ResolvedTarget> lastCheckedResult = Optional.empty();

	private WikiPonderController() {
	}

	public static void init(KeyMapping.Category keyCategory) {
		if (initialized) {
			return;
		}
		initialized = true;

		ponderKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.catrealm-wiki.wiki_ponder",
				McInputCompat.keyboardType(),
				InputConstants.KEY_W,
				keyCategory
		));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof CatRealmWikiScreen) {
				resetHoldState();
				return;
			}
			McScreenEventsCompat.onBeforeExtract(screen, (s, graphics) -> {
				extractingScreen = true;
				activeScreen = s;
			});
			McScreenEventsCompat.onAfterExtract(screen, (s, graphics) -> {
				extractingScreen = false;
				evaluateHoldState(client, s);
			});
			ScreenEvents.remove(screen).register(s -> {
				if (activeScreen == s) {
					extractingScreen = false;
					activeScreen = null;
					resetHoldState();
					clearTooltipCache();
				}
			});
		});

		ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
			if (!extractingScreen || !CatRealmWikiConfig.get().enabled) {
				return;
			}
			Minecraft client = Minecraft.getInstance();
			if (!client.isSameThread()) {
				return;
			}
			Screen screen = McScreenCompat.getScreen(client);
			if (screen == null || screen instanceof CatRealmWikiScreen) {
				return;
			}
			Optional<WikiItemResolver.ResolvedTarget> resolvedOpt = resolveTooltipTargetCached(stack);
			if (resolvedOpt.isEmpty()) {
				return;
			}

			WikiItemResolver.ResolvedTarget target = resolvedOpt.get();
			long now = System.currentTimeMillis();
			if (hoveredStack == null || !ItemStack.isSameItemSameComponents(hoveredStack, stack)) {
				hoveredStack = stack.copy();
			}
			hoveredTarget = target;
			lastTooltipSeenMs = now;

			double progress = computeCurrentProgress(screen, holdKeyFor(target), now);
			appendTooltipPrompt(lines, target.entry(), progress);
		});
	}

	public static void notifyWikiScreenClosed() {
		resetHoldState();
		requireKeyRelease = true;
	}

	public static InputConstants.Key getDefaultPonderKey() {
		return ponderKey != null
				? ponderKey.getDefaultKey()
				: McInputCompat.keyboardType().getOrCreate(InputConstants.KEY_W);
	}

	public static InputConstants.Key getPonderKey() {
		if (ponderKey == null) {
			return McInputCompat.keyboardType().getOrCreate(InputConstants.KEY_W);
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
		CatRealmWikiConfig wikiCfg = CatRealmWikiConfig.get();
		if (!wikiCfg.enabled) {
			resetHoldState();
			return;
		}
		boolean keyDown = isPonderKeyDown();
		if (!keyDown) {
			requireKeyRelease = false;
			holdingTargetKey = null;
			holdStartMs = 0L;
			return;
		}
		if (requireKeyRelease || isTypingInTextField(screen)) {
			holdingTargetKey = null;
			holdStartMs = 0L;
			return;
		}

		long now = System.currentTimeMillis();
		WikiItemResolver.ResolvedTarget target = hoveredTarget;
		ItemStack stack = hoveredStack;
		if (target == null || stack == null || stack.isEmpty() || now - lastTooltipSeenMs > TOOLTIP_STALE_MS) {
			holdingTargetKey = null;
			holdStartMs = 0L;
			return;
		}

		if (wikiCfg.skipPonderAnimation) {
			openWikiScreen(client, screen, target, stack);
			return;
		}

		String targetKey = holdKeyFor(target);
		if (!targetKey.equals(holdingTargetKey)) {
			holdingTargetKey = targetKey;
			holdStartMs = now;
			return;
		}

		if (now - holdStartMs >= HOLD_DURATION_MS) {
			openWikiScreen(client, screen, target, stack);
		}
	}

	private static void openWikiScreen(
			Minecraft client,
			Screen parentScreen,
			WikiItemResolver.ResolvedTarget target,
			ItemStack stack
	) {
		ItemStack targetStack = stack.copy();
		resetHoldState();
		requireKeyRelease = true;
		client.execute(() -> {
			if (McScreenCompat.getScreen(client) == parentScreen) {
				McScreenCompat.setScreen(client, new CatRealmWikiScreen(
						parentScreen,
						target.entry(),
						targetStack,
						target.preferredVariant()
				));
			}
		});
	}

	private static String holdKeyFor(WikiItemResolver.ResolvedTarget target) {
		return target.preferredVariant() != null
				? target.entry().itemKey() + "|" + target.preferredVariant()
				: target.entry().itemKey();
	}

	private static double computeCurrentProgress(Screen screen, String targetKey, long now) {
		if (CatRealmWikiConfig.get().skipPonderAnimation
				|| requireKeyRelease
				|| isTypingInTextField(screen)
				|| !isPonderKeyDown()) {
			return 0.0;
		}
		if (!targetKey.equals(holdingTargetKey) || holdStartMs <= 0L) {
			return 0.0;
		}
		return computeHoldProgress(now - holdStartMs, HOLD_DURATION_MS);
	}

	private static void appendTooltipPrompt(List<Component> lines, WikiData.ResolvedEntry entry, double progress) {
		Component keyName = ponderKey != null ? ponderKey.getTranslatedKeyMessage() : Component.literal("W");
		String actionKey = CatRealmWikiConfig.get().skipPonderAnimation
				? "gui.catrealm-wiki.wiki.tooltip.ponder_instant"
				: "gui.catrealm-wiki.wiki.tooltip.ponder";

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
		if (bound.getType() != McInputCompat.keyboardType() || bound.getValue() == InputConstants.UNKNOWN.getValue()) {
			return false;
		}
		return McInputCompat.isKeyDown(Minecraft.getInstance(), bound.getValue());
	}

	private static boolean isTypingInTextField(Screen screen) {
		return screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput();
	}

	private static Optional<WikiItemResolver.ResolvedTarget> resolveTooltipTargetCached(ItemStack stack) {
		WikiData.WikiIndex currentIndex = WikiDataManager.get().getIndex();
		WikiItemResolver.GatewaySnapshot currentSnapshot = WikiItemResolver.currentGatewaySnapshot();
		if (lastCheckedStack != null
				&& lastCheckedIndex == currentIndex
				&& lastCheckedSnapshot == currentSnapshot
				&& ItemStack.isSameItemSameComponents(lastCheckedStack, stack)) {
			return lastCheckedResult;
		}
		Optional<WikiItemResolver.ResolvedTarget> resolved = WikiItemResolver.resolveTarget(stack);
		lastCheckedStack = stack.copy();
		lastCheckedIndex = currentIndex;
		lastCheckedSnapshot = currentSnapshot;
		lastCheckedResult = resolved;
		return resolved;
	}

	private static void clearTooltipCache() {
		lastCheckedStack = null;
		lastCheckedIndex = null;
		lastCheckedSnapshot = null;
		lastCheckedResult = Optional.empty();
	}

	private static void resetHoldState() {
		hoveredStack = null;
		hoveredTarget = null;
		holdingTargetKey = null;
		holdStartMs = 0L;
	}
}
