package ice.catrealmsync.emoji;

import ice.catrealmsync.config.CatRealmSyncConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Dispatches split chat segments in strict order respecting CatRealm's ~1 second chat cooldown.
 */
public final class EmojiChatDispatcher {
	private static boolean initialized;
	private static final Deque<String> pendingSegments = new ArrayDeque<>();
	private static long nextSendAtMs;

	private EmojiChatDispatcher() {
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientTickEvents.END_CLIENT_TICK.register(EmojiChatDispatcher::onClientTick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
	}

	public static void sendSequentially(List<String> segments) {
		if (segments == null || segments.isEmpty()) {
			return;
		}
		boolean canSendNow = pendingSegments.isEmpty() && System.currentTimeMillis() >= nextSendAtMs;
		for (String segment : segments) {
			if (segment != null && !segment.isBlank()) {
				pendingSegments.addLast(segment);
			}
		}
		if (canSendNow && !pendingSegments.isEmpty()) {
			Minecraft client = Minecraft.getInstance();
			if (client != null) {
				dispatchNext(client);
			}
		}
	}

	public static boolean isEmpty() {
		return pendingSegments.isEmpty();
	}

	public static boolean hasPendingOrCooldown() {
		return !pendingSegments.isEmpty() || System.currentTimeMillis() < nextSendAtMs;
	}

	public static void clear() {
		pendingSegments.clear();
		nextSendAtMs = 0L;
	}

	private static void onClientTick(Minecraft client) {
		if (pendingSegments.isEmpty()) {
			return;
		}
		if (System.currentTimeMillis() < nextSendAtMs) {
			return;
		}
		dispatchNext(client);
	}

	private static void dispatchNext(Minecraft client) {
		LocalPlayer player = client.player;
		if (player == null) {
			clear();
			return;
		}
		String next = pendingSegments.pollFirst();
		if (next == null) {
			return;
		}
		if (next.startsWith("/")) {
			player.connection.sendCommand(next.substring(1));
		} else {
			player.connection.sendChat(next);
		}
		long intervalMs = Math.max(0, CatRealmSyncConfig.get().emojiSync.splitSendIntervalMs);
		nextSendAtMs = System.currentTimeMillis() + intervalMs;
	}
}
