package ice.catrealmadditions.chat;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmcore.compat.McScreenCompat;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

import java.net.URI;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Coordinates incoming chat message enhancement, command confirmation screen handling,
 * and local test message generation.
 */
public final class ChatLinkService {
	public static final Identifier CONFIRM_COMMAND_ID = Identifier.fromNamespaceAndPath(
			CatRealmAdditionsClient.MOD_ID,
			"confirm_command"
	);
	public static final Identifier CONFIRM_URL_ID = Identifier.fromNamespaceAndPath(
			CatRealmAdditionsClient.MOD_ID,
			"confirm_url"
	);

	private static final ChatComponentTransformer TRANSFORMER = ChatComponentTransformer.createDefault();
	private static final Pattern DIRECT_PLAYER_SHOW_PATTERN = Pattern.compile(
			"^/?(?i)player\\s+show\\s+(\\.?[A-Za-z0-9_]{1,16})$"
	);
	private static final int MAX_PENDING_HEAD_PATCHES = 32;
	private static final long PENDING_HEAD_TTL_MS = 15_000L;
	private static final long PLAYER_CACHE_TTL_MS = 1_000L;
	private static final Deque<PendingHeadPatch> PENDING_HEAD_PATCHES = new ArrayDeque<>();
	private static @Nullable CachedPlayerContext cachedPlayers;
	private static boolean initialized;
	private static volatile boolean debugLogging;

	public interface ChatHeadBackfill {
		boolean catrealmadditions$applyPendingHead(Component targetContent, String cacheKey, int insertOffset);

		void catrealmadditions$refreshTrimmedMessages();
	}

	private record PendingHeadPatch(Component targetContent, String cacheKey, int insertOffset, long createdAtMs) {
	}

	private record CachedPlayerContext(
			GatewayPlayerIndex.Snapshot gatewaySnapshot,
			GatewayPlayerIndex.Snapshot mergedSnapshot,
			Map<String, String> tabDisplayNames,
			long cachedAtMs
	) {
	}

	private ChatLinkService() {
	}

	public static boolean toggleDebugLogging() {
		debugLogging = !debugLogging;
		return debugLogging;
	}

	public static void init() {
		if (initialized) {
			return;
		}
		PlayerFaceCache.get().init();
		// Incoming system and player messages are enhanced via ChatComponentMixin so
		// ChatListener logs the original server text to latest.log without PUA icon glyphs.
		CatRealmServerTracker.registerListener(onCatRealm -> {
			cachedPlayers = null;
			if (!onCatRealm) {
				WhisperTargetTracker.clear();
				PENDING_HEAD_PATCHES.clear();
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(ChatLinkService::drainFaceUploads);
		initialized = true;
	}

	private static void drainFaceUploads(Minecraft client) {
		boolean[] anyPatched = {false};
		PlayerFaceCache.get().drainUploads(cacheKey -> {
			if (onPlayerFaceReady(client, cacheKey)) {
				anyPatched[0] = true;
			}
		});
		if (anyPatched[0] && McScreenCompat.getChat(client) instanceof ChatHeadBackfill backfill) {
			backfill.catrealmadditions$refreshTrimmedMessages();
		}
	}

	private static void recordPendingHeadPatch(Component targetContent, String cacheKey, int insertOffset) {
		long now = System.currentTimeMillis();
		pruneExpiredPendingPatches(now);
		while (PENDING_HEAD_PATCHES.size() >= MAX_PENDING_HEAD_PATCHES) {
			PENDING_HEAD_PATCHES.pollFirst();
		}
		PENDING_HEAD_PATCHES.addLast(new PendingHeadPatch(targetContent, cacheKey, insertOffset, now));
	}

	private static boolean onPlayerFaceReady(Minecraft client, String cacheKey) {
		long now = System.currentTimeMillis();
		pruneExpiredPendingPatches(now);
		if (PENDING_HEAD_PATCHES.isEmpty()) {
			return false;
		}
		if (!(McScreenCompat.getChat(client) instanceof ChatHeadBackfill backfill)) {
			return false;
		}
		boolean anyPatched = false;
		Iterator<PendingHeadPatch> it = PENDING_HEAD_PATCHES.iterator();
		while (it.hasNext()) {
			PendingHeadPatch patch = it.next();
			if (patch.cacheKey().equals(cacheKey)) {
				if (backfill.catrealmadditions$applyPendingHead(patch.targetContent(), cacheKey, patch.insertOffset())) {
					anyPatched = true;
				}
				it.remove();
			}
		}
		return anyPatched;
	}

	private static void pruneExpiredPendingPatches(long now) {
		while (!PENDING_HEAD_PATCHES.isEmpty() && now - PENDING_HEAD_PATCHES.peekFirst().createdAtMs() > PENDING_HEAD_TTL_MS) {
			PENDING_HEAD_PATCHES.pollFirst();
		}
	}

	public static ClickEvent.Custom createConfirmCommandClickEvent(String normalizedCommand) {
		return new ClickEvent.Custom(CONFIRM_COMMAND_ID, Optional.of(StringTag.valueOf(normalizedCommand)));
	}

	public static ClickEvent.Custom createConfirmUrlClickEvent(String normalizedUrl) {
		return new ClickEvent.Custom(CONFIRM_URL_ID, Optional.of(StringTag.valueOf(normalizedUrl)));
	}

	public static Component transformIncoming(Component message) {
		CatRealmConfig.ChatLinksConfig config = CatRealmConfig.get().chatLinks;
		if (!config.enabled || !CatRealmServerTracker.isOnCatRealm()) {
			return message;
		}
		if (debugLogging) {
			CatRealmAdditionsClient.LOGGER.info("[CRAdd][ChatDebug] Incoming: {}", describeComponent(message));
		}
		Component result = transformWithCurrentPlayers(message, config, List.of());
		if (debugLogging && result != message) {
			CatRealmAdditionsClient.LOGGER.info("[CRAdd][ChatDebug] Transformed: {}", describeComponent(result));
		}
		return result;
	}

	private static String describeComponent(Component component) {
		StringBuilder sb = new StringBuilder("{text=");
		sb.append(escapeNonPrintable(component.getContents().toString()));
		var style = component.getStyle();
		if (style.getColor() != null) {
			sb.append(", color=").append(style.getColor().serialize());
		}
		if (!FontDescription.DEFAULT.equals(style.getFont())) {
			sb.append(", font=").append(style.getFont());
		}
		if (style.getClickEvent() != null) {
			sb.append(", click=").append(style.getClickEvent().action());
		}
		if (style.getHoverEvent() != null) {
			sb.append(", hover=").append(style.getHoverEvent().action());
		}
		if (style.getInsertion() != null) {
			sb.append(", insertion=").append(style.getInsertion());
		}
		if (!component.getSiblings().isEmpty()) {
			sb.append(", extra=[");
			for (int i = 0; i < component.getSiblings().size(); i++) {
				if (i > 0) {
					sb.append(", ");
				}
				sb.append(describeComponent(component.getSiblings().get(i)));
			}
			sb.append(']');
		}
		sb.append('}');
		return sb.toString();
	}

	private static String escapeNonPrintable(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			int type = Character.getType(c);
			if (type == Character.PRIVATE_USE || type == Character.CONTROL || type == Character.FORMAT) {
				sb.append(String.format("\\u%04X", (int) c));
			} else {
				sb.append(c);
			}
		}
		return sb.toString();
	}

	/**
	 * Intercepts {@link #CONFIRM_COMMAND_ID} and {@link #CONFIRM_URL_ID} custom click events
	 * in {@code ChatScreen} and opens a native confirmation screen before executing or opening.
	 */
	public static boolean handleCustomClick(ClickEvent.Custom custom, Minecraft client, @Nullable Screen parentScreen) {
		if (CONFIRM_URL_ID.equals(custom.id())) {
			if (!CatRealmServerTracker.isOnCatRealm() || !CatRealmConfig.get().chatLinks.enabled) {
				return true;
			}
			return handleConfirmUrlClick(custom, parentScreen);
		}
		if (!CONFIRM_COMMAND_ID.equals(custom.id())) {
			return false;
		}
		if (!CatRealmServerTracker.isOnCatRealm() || !CatRealmConfig.get().chatLinks.enabled) {
			return true;
		}

		Optional<Tag> payload = custom.payload();
		if (payload.isEmpty() || !(payload.get() instanceof StringTag stringTag)) {
			return true;
		}

		CatRealmCommandPolicy.Evaluation eval = CatRealmCommandPolicy.evaluate(stringTag.value(), true);
		if (eval == null) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Rejected unapproved command in confirmation click: {}", stringTag.value());
			return true;
		}

		if (CatRealmConfig.get().chatLinks.skipCommandConfirm) {
			McScreenCompat.setScreen(client, null);
			if (client.player != null) {
				client.player.connection.sendCommand(eval.withoutLeadingSlash());
			}
			return true;
		}

		MutableComponent body = Component.translatable("gui.catrealm-additions.chat_links.confirm.message")
				.withStyle(ChatFormatting.WHITE)
				.append(Component.literal("\n\n"))
				.append(ChatLinkIcons.commandPreview(eval.normalizedCommand()));

		ConfirmScreen confirmScreen = new ConfirmScreen(
				confirmed -> {
					McScreenCompat.setScreen(client, null);
					if (confirmed && client.player != null) {
						client.player.connection.sendCommand(eval.withoutLeadingSlash());
					}
				},
				Component.translatable("gui.catrealm-additions.chat_links.confirm.title"),
				body,
				Component.translatable("gui.catrealm-additions.chat_links.confirm.execute"),
				CommonComponents.GUI_CANCEL
		);
		McScreenCompat.setScreen(client, confirmScreen);
		return true;
	}

	private static boolean handleConfirmUrlClick(ClickEvent.Custom custom, @Nullable Screen parentScreen) {
		Optional<Tag> payload = custom.payload();
		if (payload.isEmpty() || !(payload.get() instanceof StringTag stringTag)) {
			return true;
		}
		URI uri = WebLinkRule.parseValidHttpsUri(stringTag.value());
		if (uri == null) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Rejected invalid URL in confirmation click: {}", stringTag.value());
			return true;
		}
		ConfirmLinkScreen.confirmLinkNow(parentScreen, uri, false);
		return true;
	}

	/**
	 * Executes safe {@code /player show <name>} and {@code /mail} click events directly via
	 * {@link ClientPacketListener#sendCommand(String)} so vanilla's unattended command check
	 * does not pop up a confirmation prompt for player profiles or mail notifications.
	 */
	public static boolean handleDirectCommandClick(ClickEvent.RunCommand run, Minecraft client) {
		if (!CatRealmServerTracker.isOnCatRealm() || !CatRealmConfig.get().chatLinks.enabled || client.player == null) {
			return false;
		}
		String directCommand = extractDirectCommand(run.command());
		if (directCommand == null) {
			return false;
		}
		McScreenCompat.setScreen(client, null);
		client.player.connection.sendCommand(directCommand);
		return true;
	}

	static @Nullable String extractDirectCommand(@Nullable String command) {
		if (command == null) {
			return null;
		}
		String trimmed = command.trim();
		if (trimmed.equalsIgnoreCase("/mail") || trimmed.equalsIgnoreCase("mail")) {
			return "mail";
		}
		String playerName = extractDirectPlayerShowTarget(trimmed);
		return playerName != null ? "player show " + playerName : null;
	}

	static @Nullable String extractDirectPlayerShowTarget(@Nullable String command) {
		if (command == null) {
			return null;
		}
		Matcher matcher = DIRECT_PLAYER_SHOW_PATTERN.matcher(command.trim());
		return matcher.matches() ? matcher.group(1) : null;
	}

	public static void sendTestMessages(FabricClientCommandSource source) {
		CatRealmConfig.ChatLinksConfig config = CatRealmConfig.get().chatLinks;
		List<GatewayPlayerIndex.PlayerEntry> samplePlayers = List.of(
				new GatewayPlayerIndex.PlayerEntry(
						"nekofumi_yuyu",
						UUID.fromString("5eba1869-12b7-454b-b963-ecb092baa68a"),
						null,
						GatewayPlayerIndex.Relation.FRIEND,
						true,
						false,
						false,
						"公傳點測試好友"
				),
				new GatewayPlayerIndex.PlayerEntry(
						"MohDragon",
						UUID.fromString("11111111-2222-3333-4444-555555555555"),
						null,
						GatewayPlayerIndex.Relation.ONLINE,
						true,
						false,
						false,
						""
				),
				new GatewayPlayerIndex.PlayerEntry(
						".JakeMitten4510",
						UUID.fromString("22222222-3333-4444-5555-666666666666"),
						null,
						GatewayPlayerIndex.Relation.ONLINE,
						true,
						false,
						false,
						""
				)
		);

		Style codeSpanStyle = Style.EMPTY.withColor(TextColor.fromRgb(0xBFBFBF));
		Component sample1 = Component.literal("<nekofumi_yuyu> ").withStyle(ChatFormatting.WHITE)
				.append(Component.literal("/to by nekofumi_yuyu").withStyle(codeSpanStyle))
				.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("/menu").withStyle(codeSpanStyle))
				.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("/guide plush").withStyle(codeSpanStyle));

		Component sample2 = Component.literal("<MohDragon> hello .JakeMitten4510").withStyle(ChatFormatting.WHITE);

		Component sample3 = Component.literal("收到了由 '").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(".JakeMitten4510").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("' 發送來的新郵件 [希望和你成為朋友]").withStyle(ChatFormatting.GOLD));

		Component sample4 = Component.literal("[M] ").withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("<我> → <").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("系統貓").withStyle(ChatFormatting.GREEN))
				.append(Component.literal("> 1").withStyle(ChatFormatting.WHITE));

		Component sample5 = Component.literal("[M] ").withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("<MohDragon> → <我> 哈囉！").withStyle(ChatFormatting.WHITE));

		Component sample6 = Component.literal("<MohDragon> 連結測試 ")
				.append(Component.literal("https://discord.gg/XdGzTBvED7"))
				.append(Component.literal(" 與 https://www.youtube.com/watch?v=wPUbv26AnMw"));

		Component sample7 = Component.literal("<MohDragon> DC 圖片測試 ")
				.append(Component.empty()
						.withStyle(Style.EMPTY.withInsertion("https://cdn.discordapp.com/emojis/1560982860687740959.png?size=48"))
						.append(Component.empty()
								.withStyle(Style.EMPTY.withFont(new FontDescription.Resource(Identifier.withDefaultNamespace("image"))))
								.append(Component.literal("ĕ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(0xE20215))))));

		source.sendFeedback(Component.literal("[CatRealmAdditions] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal("聊天點擊測試訊息（本地預覽，不送往伺服器）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(transformWithCurrentPlayers(sample1, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample2, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample3, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample4, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample5, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample6, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample7, config, samplePlayers));
	}

	private static Component transformWithCurrentPlayers(
			Component message,
			CatRealmConfig.ChatLinksConfig config,
			List<GatewayPlayerIndex.PlayerEntry> extraPlayers
	) {
		GatewayPlayerIndex.Snapshot merged;
		Map<String, String> tabDisplayNames;
		if (extraPlayers.isEmpty()) {
			CachedPlayerContext playerCtx = getOrBuildPlayerContext();
			merged = playerCtx.mergedSnapshot();
			tabDisplayNames = playerCtx.tabDisplayNames();
		} else {
			OnlinePlayerData onlineData = collectOnlinePlayers();
			List<GatewayPlayerIndex.PlayerEntry> onlineEntries = new ArrayList<>(onlineData.entries());
			onlineEntries.addAll(extraPlayers);
			merged = GatewayPlayerIndex.mergeWithOnlinePlayers(GatewayPlayerIndex.getSnapshot(), onlineEntries);
			tabDisplayNames = onlineData.tabDisplayNames();
		}
		ChatLinkContext context = ChatLinkContext.create(config, message.getString(), merged, tabDisplayNames);
		return TRANSFORMER.transform(message, context, PlayerFaceCache.get()::requestFace, ChatLinkService::recordPendingHeadPatch);
	}

	private static CachedPlayerContext getOrBuildPlayerContext() {
		GatewayPlayerIndex.Snapshot gatewaySnapshot = GatewayPlayerIndex.getSnapshot();
		long now = System.currentTimeMillis();
		CachedPlayerContext current = cachedPlayers;
		if (current != null
				&& current.gatewaySnapshot() == gatewaySnapshot
				&& now - current.cachedAtMs() < PLAYER_CACHE_TTL_MS) {
			return current;
		}
		OnlinePlayerData onlineData = collectOnlinePlayers();
		GatewayPlayerIndex.Snapshot merged = GatewayPlayerIndex.mergeWithOnlinePlayers(
				gatewaySnapshot,
				onlineData.entries()
		);
		CachedPlayerContext built = new CachedPlayerContext(gatewaySnapshot, merged, onlineData.tabDisplayNames(), now);
		cachedPlayers = built;
		return built;
	}

	private static OnlinePlayerData collectOnlinePlayers() {
		Minecraft client = Minecraft.getInstance();
		ClientPacketListener connection = client.getConnection();
		if (connection == null) {
			return OnlinePlayerData.EMPTY;
		}
		var online = connection.getOnlinePlayers();
		if (online.isEmpty()) {
			return OnlinePlayerData.EMPTY;
		}
		List<GatewayPlayerIndex.PlayerEntry> result = new ArrayList<>(online.size());
		Map<String, String> tabDisplayNames = new HashMap<>();
		for (PlayerInfo info : online) {
			String name = info.getProfile().name();
			if (name != null && !name.isEmpty()) {
				result.add(GatewayPlayerIndex.PlayerEntry.onlinePlayer(name, info.getProfile().id()));
				Component tabDisplay = info.getTabListDisplayName();
				if (tabDisplay != null) {
					String cleaned = WhisperReplyEnhancer.cleanPartyDisplayText(tabDisplay.getString());
					if (!cleaned.isEmpty() && !cleaned.equalsIgnoreCase(name)) {
						tabDisplayNames.putIfAbsent(cleaned.toLowerCase(Locale.ROOT), name);
					}
				}
			}
		}
		return new OnlinePlayerData(result, tabDisplayNames.isEmpty() ? Map.of() : Map.copyOf(tabDisplayNames));
	}

	private record OnlinePlayerData(
			List<GatewayPlayerIndex.PlayerEntry> entries,
			Map<String, String> tabDisplayNames
	) {
		private static final OnlinePlayerData EMPTY = new OnlinePlayerData(List.of(), Map.of());
	}
}
