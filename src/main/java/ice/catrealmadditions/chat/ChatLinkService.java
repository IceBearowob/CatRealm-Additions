package ice.catrealmadditions.chat;

import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Coordinates incoming chat message enhancement, command confirmation screen handling,
 * and local test message generation.
 */
public final class ChatLinkService {
	public static final Identifier CONFIRM_COMMAND_ID = Identifier.fromNamespaceAndPath(
			CatRealmAdditionsClient.MOD_ID,
			"confirm_command"
	);

	private static final ChatComponentTransformer TRANSFORMER = ChatComponentTransformer.createDefault();
	private static boolean initialized;
	private static volatile boolean debugLogging;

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
		initialized = true;

		ClientReceiveMessageEvents.MODIFY_GAME.register((message, overlay) -> {
			if (overlay) {
				return message;
			}
			return transformIncoming(message);
		});
	}

	public static ClickEvent.Custom createConfirmCommandClickEvent(String normalizedCommand) {
		return new ClickEvent.Custom(CONFIRM_COMMAND_ID, Optional.of(StringTag.valueOf(normalizedCommand)));
	}

	public static Component transformIncoming(Component message) {
		CatRealmConfig.ChatLinksConfig config = CatRealmConfig.get().chatLinks;
		if (!config.enabled || !CatRealmServerTracker.isOnCatRealm()) {
			return message;
		}
		if (debugLogging) {
			CatRealmAdditionsClient.LOGGER.info("[CRAdd][ChatDebug] Incoming: {}", describeComponent(message));
		}
		return transformWithCurrentPlayers(message, config, List.of());
	}

	private static String describeComponent(Component component) {
		StringBuilder sb = new StringBuilder("{text=");
		sb.append(component.getContents());
		var style = component.getStyle();
		if (style.getColor() != null) {
			sb.append(", color=").append(style.getColor().serialize());
		}
		if (style.getClickEvent() != null) {
			sb.append(", click=").append(style.getClickEvent().action());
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

	/**
	 * Intercepts {@link #CONFIRM_COMMAND_ID} custom click events in {@code ChatScreen}
	 * and opens a native confirmation screen before executing the command.
	 */
	public static boolean handleCustomClick(ClickEvent.Custom custom, Minecraft client) {
		if (!CONFIRM_COMMAND_ID.equals(custom.id())) {
			return false;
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

		MutableComponent body = Component.translatable("gui.catrealm-additions.chat_links.confirm.message")
				.withStyle(ChatFormatting.WHITE)
				.append(Component.literal("\n\n"))
				.append(ChatLinkIcons.commandPreview(eval.normalizedCommand()));

		if (eval.isCaution()) {
			body.append(Component.literal("\n\n"))
					.append(Component.translatable("gui.catrealm-additions.chat_links.confirm.warning_caution")
							.withStyle(ChatFormatting.YELLOW));
		}

		ConfirmScreen confirmScreen = new ConfirmScreen(
				confirmed -> {
					client.gui.setScreen(null);
					if (confirmed && client.player != null) {
						client.player.connection.sendCommand(eval.withoutLeadingSlash());
					}
				},
				Component.translatable("gui.catrealm-additions.chat_links.confirm.title"),
				body,
				Component.translatable("gui.catrealm-additions.chat_links.confirm.execute"),
				CommonComponents.GUI_CANCEL
		);
		client.gui.setScreen(confirmScreen);
		return true;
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

		Component sample1 = Component.literal("<nekofumi_yuyu> ").withStyle(ChatFormatting.WHITE)
				.append(Component.literal("/to by nekofumi_yuyu").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("/menu").withStyle(ChatFormatting.GRAY))
				.append(Component.literal(" | ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("/guide plush").withStyle(ChatFormatting.GRAY));

		Component sample2 = Component.literal("<MohDragon> hello .JakeMitten4510").withStyle(ChatFormatting.WHITE);

		Component sample3 = Component.literal("收到了由 '").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(".JakeMitten4510").withStyle(ChatFormatting.WHITE))
				.append(Component.literal("' 發送來的新郵件 [希望和你成為朋友]").withStyle(ChatFormatting.GOLD));

		source.sendFeedback(Component.literal("[CatRealmAdditions] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal("聊天點擊測試訊息（本地預覽，不送往伺服器）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(transformWithCurrentPlayers(sample1, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample2, config, samplePlayers));
		source.sendFeedback(transformWithCurrentPlayers(sample3, config, samplePlayers));
	}

	private static Component transformWithCurrentPlayers(
			Component message,
			CatRealmConfig.ChatLinksConfig config,
			List<GatewayPlayerIndex.PlayerEntry> extraPlayers
	) {
		List<GatewayPlayerIndex.PlayerEntry> onlineEntries = collectOnlinePlayers();
		if (!extraPlayers.isEmpty()) {
			onlineEntries = new ArrayList<>(onlineEntries);
			onlineEntries.addAll(extraPlayers);
		}
		GatewayPlayerIndex.Snapshot merged = GatewayPlayerIndex.mergeWithOnlinePlayers(
				GatewayPlayerIndex.getSnapshot(),
				onlineEntries
		);
		ChatLinkContext context = ChatLinkContext.create(config, message.getString(), merged);
		return TRANSFORMER.transform(message, context);
	}

	private static List<GatewayPlayerIndex.PlayerEntry> collectOnlinePlayers() {
		Minecraft client = Minecraft.getInstance();
		ClientPacketListener connection = client.getConnection();
		if (connection == null) {
			return List.of();
		}
		var online = connection.getOnlinePlayers();
		if (online.isEmpty()) {
			return List.of();
		}
		List<GatewayPlayerIndex.PlayerEntry> result = new ArrayList<>(online.size());
		for (PlayerInfo info : online) {
			String name = info.getProfile().name();
			if (name != null && !name.isEmpty()) {
				result.add(GatewayPlayerIndex.PlayerEntry.onlinePlayer(name, info.getProfile().id()));
			}
		}
		return result;
	}
}
