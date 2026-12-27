package ice.catrealmadditions.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.special.SpecialSyncManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * Registers client-side commands under /catrealmadditions and /cradd.
 */
public final class CatRealmCommands {
	private CatRealmCommands() {
	}

	public static void init() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			registerRoot(dispatcher, "catrealmadditions");
			registerRoot(dispatcher, "cradd");
		});
	}

	private static void registerRoot(CommandDispatcher<FabricClientCommandSource> dispatcher, String rootName) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(rootName)
				.executes(ctx -> sendHelp(ctx.getSource()))
				.then(ClientCommands.literal("config")
						.executes(ctx -> openConfigScreen())
						.then(ClientCommands.literal("reload")
								.executes(ctx -> reloadConfig(ctx.getSource()))))
				.then(ClientCommands.literal("status")
						.executes(ctx -> sendStatus(ctx.getSource())))
				.then(ClientCommands.literal("sync")
						.executes(ctx -> triggerSync(ctx.getSource())))
				.then(ClientCommands.literal("cache")
						.then(ClientCommands.literal("clear")
								.executes(ctx -> clearEmojiCache(ctx.getSource()))))
				.then(ClientCommands.literal("chat")
						.then(ClientCommands.literal("test")
								.executes(ctx -> sendChatLinkTest(ctx.getSource())))
						.then(ClientCommands.literal("debug")
								.executes(ctx -> toggleChatDebug(ctx.getSource()))));

		dispatcher.register(root);
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（亦可使用 /cradd，一般設定建議透過 Mod Menu 或快捷鍵）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /cradd config : 開啟設定畫面（/cradd config reload 重載設定檔）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd status : 查看貓域伺服器連線、Gateway 與同步狀態").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd sync : 重新向 CatrealmGateway 請求貓域物品與表情資料").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd cache clear : 清除本機表情與貼圖快取").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd chat test : 在本地聊天欄輸出聊天點擊測試訊息").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd chat debug : 切換聊天元件結構除錯紀錄（輸出至 latest.log）").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int openConfigScreen() {
		CatRealmAdditionsClient.requestOpenConfigScreen();
		return 1;
	}

	private static int reloadConfig(FabricClientCommandSource source) {
		CatRealmConfig.reloadAndApply();
		source.sendFeedback(prefix().append(Component.literal("已重新載入並套用設定檔。").withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int sendStatus(FabricClientCommandSource source) {
		boolean onCatRealm = CatRealmServerTracker.isOnCatRealm();
		String rawAddress = CatRealmServerTracker.getCurrentRawAddress();
		String addressDisplay = rawAddress.isEmpty() ? "無" : rawAddress;

		source.sendFeedback(prefix().append(Component.literal("目前狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 伺服器: " + (onCatRealm ? "貓域" : "非貓域伺服器") + " (" + addressDisplay + ")").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - Gateway: " + (CatRealmGatewayBridge.isGatewayReady() ? "已就緒" : "未連線")).withStyle(ChatFormatting.GRAY));
		if (CatRealmGatewayBridge.isItemsSkipped()) {
			source.sendFeedback(Component.literal(" - SpecialSync: 已略過（偵測到官方模組 special_sync）").withStyle(ChatFormatting.GRAY));
		} else {
			SpecialSyncManager.Snapshot itemSnap = SpecialSyncManager.getSnapshot();
			String itemsError = formatErrorSuffix(CatRealmGatewayBridge.getLastItemsError());
			source.sendFeedback(Component.literal(
					" - SpecialSync: " + CatRealmGatewayBridge.getItemsState().displayName()
							+ "（物品 " + itemSnap.itemCount() + " 種 / 款式 " + itemSnap.variantCount()
							+ " 個 / 啟用頁籤 " + itemSnap.activeCategoryCount() + " 個）" + itemsError
			).withStyle(ChatFormatting.GRAY));
		}
		if (CatRealmGatewayBridge.isEmojisSkipped()) {
			source.sendFeedback(Component.literal(" - EmojiSync: 已略過（偵測到官方模組 emoji_sync）").withStyle(ChatFormatting.GRAY));
		} else {
			EmojiSyncManager.Snapshot emojiSnap = EmojiSyncManager.getSnapshot();
			EmojiImageCache cache = EmojiImageCache.get();
			String emojisError = formatErrorSuffix(CatRealmGatewayBridge.getLastEmojisError());
			source.sendFeedback(Component.literal(
					" - EmojiSync: " + CatRealmGatewayBridge.getEmojisState().displayName()
							+ "（表情 " + emojiSnap.emojiCount() + " 個 / 貼圖 " + emojiSnap.stickerCount()
							+ " 張 / 快取 GPU " + cache.getLoadedGpuTextureCount()
							+ "・磁碟 " + cache.getDiskCacheFileCount() + "）" + emojisError
			).withStyle(ChatFormatting.GRAY));
		}
		CatRealmConfig.ChatLinksConfig chatCfg = CatRealmConfig.get().chatLinks;
		GatewayPlayerIndex.Snapshot playerSnap = GatewayPlayerIndex.getSnapshot();
		source.sendFeedback(Component.literal(
				" - ChatLinks: " + (chatCfg.enabled ? "啟用" : "停用")
						+ "（指令 " + (chatCfg.commandLinks ? "開" : "關")
						+ " / 玩家 " + (chatCfg.playerLinks ? "開" : "關")
						+ " / 郵件 " + (chatCfg.mailLinks ? "開" : "關")
						+ " / 私訊 " + (chatCfg.whisperReply ? "開" : "關")
						+ " / Gateway 玩家索引 " + playerSnap.playerCount() + " 人）"
		).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int triggerSync(FabricClientCommandSource source) {
		if (CatRealmGatewayBridge.isItemsSkipped() && CatRealmGatewayBridge.isEmojisSkipped()) {
			source.sendFeedback(prefix().append(Component.literal("偵測到官方 SpecialSync 與 EmojiSync，已自動略過內建同步。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			source.sendFeedback(prefix().append(Component.literal("目前未連上貓域 Gateway，無法同步。").withStyle(ChatFormatting.RED)));
			return 0;
		}
		if (!CatRealmGatewayBridge.requestConfiguredSections()) {
			source.sendFeedback(prefix().append(Component.literal("目前沒有啟用且需同步的項目。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		source.sendFeedback(prefix().append(Component.literal("已重新請求貓域自訂物品與表情資料（30 秒內重複請求將沿用伺服器快取）。").withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int clearEmojiCache(FabricClientCommandSource source) {
		int deleted = EmojiImageCache.get().clearAllCaches();
		source.sendFeedback(prefix().append(Component.literal("已清除表情與貼圖快取（刪除 " + deleted + " 個快取檔）。").withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int sendChatLinkTest(FabricClientCommandSource source) {
		ChatLinkService.sendTestMessages(source);
		return 1;
	}

	private static int toggleChatDebug(FabricClientCommandSource source) {
		boolean enabled = ChatLinkService.toggleDebugLogging();
		source.sendFeedback(prefix().append(Component.literal(
				enabled ? "已開啟聊天元件結構除錯紀錄（輸出至 latest.log）。" : "已關閉聊天元件結構除錯紀錄。"
		).withStyle(enabled ? ChatFormatting.YELLOW : ChatFormatting.GRAY)));
		return 1;
	}

	private static String formatErrorSuffix(@org.jspecify.annotations.Nullable String error) {
		return (error != null && !error.isBlank()) ? " [" + error + "]" : "";
	}

	private static MutableComponent prefix() {
		return Component.literal("[CatRealmAdditions] ").withStyle(ChatFormatting.GOLD);
	}
}
