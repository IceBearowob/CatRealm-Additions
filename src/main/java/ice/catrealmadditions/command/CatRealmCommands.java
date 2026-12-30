package ice.catrealmadditions.command;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomBlock;
import cat.realm.gateway.api.MobLook;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import ice.catrealmadditions.CatRealmAdditionsClient;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.chat.PlayerFaceCache;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.emoji.EmojiSyncManager;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmadditions.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmadditions.mobhud.CatRealmMobLookService;
import ice.catrealmadditions.mobhud.CatRealmRadarMobService;
import ice.catrealmadditions.mobhud.MobLookCache;
import ice.catrealmadditions.server.CatRealmServerTracker;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import ice.catrealmadditions.special.SpecialSyncManager;
import ice.catrealmadditions.wiki.WikiData;
import ice.catrealmadditions.wiki.WikiDataManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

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
				.then(ClientCommands.literal("wiki")
						.executes(ctx -> openWikiIndex(ctx.getSource(), null))
						.then(ClientCommands.argument("query", StringArgumentType.greedyString())
								.executes(ctx -> openWikiIndex(ctx.getSource(), StringArgumentType.getString(ctx, "query")))))
				.then(ClientCommands.literal("status")
						.executes(ctx -> sendStatus(ctx.getSource())))
				.then(ClientCommands.literal("sync")
						.executes(ctx -> triggerSync(ctx.getSource())))
				.then(ClientCommands.literal("cache")
						.then(ClientCommands.literal("clear")
								.executes(ctx -> clearLocalCache(ctx.getSource()))))
				.then(ClientCommands.literal("chat")
						.then(ClientCommands.literal("test")
								.executes(ctx -> sendChatLinkTest(ctx.getSource())))
						.then(ClientCommands.literal("debug")
								.executes(ctx -> toggleChatDebug(ctx.getSource()))))
				.then(ClientCommands.literal("mob")
						.executes(ctx -> inspectAimedMob(ctx.getSource()))
						.then(ClientCommands.literal("near")
								.executes(ctx -> inspectNearbyRadarEntities(ctx.getSource()))))
				.then(ClientCommands.literal("block")
						.executes(ctx -> inspectAimedBlock(ctx.getSource())))
				.then(ClientCommands.literal("music")
						.executes(ctx -> listCatRealmMusic(ctx.getSource()))
						.then(ClientCommands.literal("stop")
								.executes(ctx -> stopCatRealmMusic(ctx.getSource())))
						.then(ClientCommands.argument("track", StringArgumentType.greedyString())
								.suggests(CatRealmCommands::suggestCatRealmMusic)
								.executes(ctx -> playCatRealmMusic(ctx.getSource(), StringArgumentType.getString(ctx, "track")))));

		dispatcher.register(root);
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（亦可使用 /cradd，一般設定建議透過 Mod Menu 或快捷鍵）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /cradd config : 開啟設定畫面（/cradd config reload 重載設定檔）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd wiki [關鍵字] : 開啟貓域 Wiki 總目錄（生物、魔法武器與物品）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd status : 查看貓域伺服器連線、Gateway 與同步狀態").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd sync : 重新向 CatrealmGateway 與遠端 Wiki 請求物品、方塊、表情與索引資料").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd cache clear : 清除本機表情、貼圖與 Wiki 快取").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd chat test : 在本地聊天欄輸出聊天點擊測試訊息").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd chat debug : 切換聊天元件結構除錯紀錄（輸出至 latest.log）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd mob : 查詢目前準心對準實體的 CatrealmGateway lookMob 結果（/cradd mob near 列出附近小地圖可見實體）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd block : 查詢目前準心對準方塊的貓域自訂方塊對應").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd music [曲目|stop] : 列出、播放或停止資源包內的貓域音樂").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int openConfigScreen() {
		CatRealmAdditionsClient.requestOpenConfigScreen();
		return 1;
	}

	private static int openWikiIndex(FabricClientCommandSource source, String query) {
		if (!CatRealmConfig.get().wiki.enabled) {
			source.sendFeedback(prefix().append(Component.literal("目前設定已停用 Wiki 功能（可於 /cradd config 重新啟用）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		CatRealmAdditionsClient.requestOpenWikiIndexScreen(query);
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
			String reason = formatSkipReason(ModCompat.getSpecialSyncConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - SpecialSync: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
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
			String reason = formatSkipReason(ModCompat.getEmojiSyncConflictModId(), ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - EmojiSync: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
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
		String mailStatus = ModCompat.shouldSkipMailLinks()
				? "已略過（MyCompass）"
				: (chatCfg.mailLinks ? "開" : "關");
		String whisperStatus = ModCompat.shouldSkipWhisperReply()
				? "已略過（MyCompass）"
				: (chatCfg.whisperReply ? "開" : "關");
		source.sendFeedback(Component.literal(
				" - ChatLinks: " + (chatCfg.enabled ? "啟用" : "停用")
						+ "（指令 " + (chatCfg.commandLinks ? "開" : "關")
						+ " / 連結 " + (chatCfg.webLinks ? "開" : "關")
						+ " / 玩家 " + (chatCfg.playerLinks ? "開" : "關")
						+ " / 頭像 " + (chatCfg.showPlayerHeads ? "開" : "關")
						+ " / 郵件 " + mailStatus
						+ " / 私訊 " + whisperStatus
						+ " / Gateway 玩家索引 " + playerSnap.playerCount() + " 人）"
		).withStyle(ChatFormatting.GRAY));
		if (ModCompat.shouldSkipMobHud()) {
			String reason = formatSkipReason(ModCompat.getMobHudConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - MobHud: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
		} else {
			CatRealmConfig.MobHudConfig mobCfg = CatRealmConfig.get().mobHud;
			MobLookCache.Snapshot mobSnap = CatRealmMobLookService.getSnapshot();
			boolean jadeLoaded = ModCompat.isModLoaded(ModCompat.JADE_MOD_ID);
			String blocksError = formatErrorSuffix(CatRealmGatewayBridge.getLastBlocksError());
			source.sendFeedback(Component.literal(
					" - MobHud: " + (mobCfg.enabled ? "啟用" : "停用")
							+ "（Jade " + (jadeLoaded ? "已載入" : "未安裝")
							+ " / 更新間隔 " + mobCfg.refreshIntervalMs + " ms"
							+ " / 已快取生物 " + mobSnap.customMobCount() + " 隻"
							+ " / 自訂方塊 " + (mobCfg.customBlocks ? CatRealmGatewayBridge.getBlocksState().displayName() : "停用")
							+ " " + CatRealmCustomBlockIndex.getBlockCount() + " 種"
							+ (mobSnap.unsupported() ? " / 伺服器未提供 lookMob" : "") + "）" + blocksError
			).withStyle(ChatFormatting.GRAY));
		}
		CatRealmConfig.XaeroRadarConfig xaeroCfg = CatRealmConfig.get().xaeroRadar;
		boolean xaeroLoaded = ModCompat.isXaeroMinimapLoaded();
		source.sendFeedback(Component.literal(
				" - Xaero 雷達: " + (!xaeroLoaded ? "未安裝" : (xaeroCfg.enabled ? "啟用" : "停用"))
						+ (xaeroLoaded
								? "（追蹤生物 " + CatRealmRadarMobService.getTrackedMobCount()
								+ " / 家具與法術 " + CatRealmRadarMobService.getTrackedPropCount() + "）"
								: "")
		).withStyle(ChatFormatting.GRAY));
		CatRealmConfig.WikiConfig wikiCfg = CatRealmConfig.get().wiki;
		WikiData.WikiIndex wikiIdx = WikiDataManager.get().getIndex();
		source.sendFeedback(Component.literal(
				" - Wiki: " + (wikiCfg.enabled ? "啟用" : "停用")
						+ "（來源 " + WikiDataManager.get().getIndexSource()
						+ " / 生物 " + wikiIdx.creatures().size()
						+ " 種 / 魔法武器 " + wikiIdx.magicWeapons().size()
						+ " 把 / 貓域物品 " + wikiIdx.items().size() + " 項）"
		).withStyle(ChatFormatting.GRAY));
		CatRealmConfig.SoundConfig soundCfg = CatRealmConfig.get().sound;
		Identifier manualTrack = CatRealmSoundRouter.getActiveManualMusicId(Minecraft.getInstance().getSoundManager());
		source.sendFeedback(Component.literal(
				" - 音效音量: 貓域音樂 " + Math.round(soundCfg.musicVolume * 100.0) + "%"
						+ " / 貓域音效 " + Math.round(soundCfg.sfxVolume * 100.0) + "%"
						+ (manualTrack != null ? " / 手動播放中: " + manualTrack.getPath() : "")
		).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(
				" - 介面增強: 寄信左右鍵編輯 " + (CatRealmConfig.get().gui.mailComposeSplitClick ? "開" : "關")
		).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int triggerSync(FabricClientCommandSource source) {
		if (CatRealmConfig.get().wiki.enabled) {
			WikiDataManager.get().refreshIndexAsync(true);
		}
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			source.sendFeedback(prefix().append(Component.literal("目前未連上貓域 Gateway（已於背景重新同步 Wiki 索引）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		if (!CatRealmGatewayBridge.requestConfiguredSections()) {
			source.sendFeedback(prefix().append(Component.literal("目前沒有啟用且需同步的項目。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		source.sendFeedback(prefix().append(Component.literal("已重新請求貓域自訂物品、方塊與表情資料（30 秒內重複請求將沿用伺服器快取）。").withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int clearLocalCache(FabricClientCommandSource source) {
		int deletedEmoji = EmojiImageCache.get().clearAllCaches();
		int deletedWiki = WikiDataManager.get().clearCaches();
		int deletedFaces = PlayerFaceCache.get().clearAllCaches();
		source.sendFeedback(prefix().append(Component.literal(
				"已清除本機快取（表情 " + deletedEmoji + " 個 / Wiki " + deletedWiki + " 個 / 頭像 " + deletedFaces + " 個檔案）。"
		).withStyle(ChatFormatting.GREEN)));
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

	private static CompletableFuture<Suggestions> suggestCatRealmMusic(
			CommandContext<FabricClientCommandSource> ctx,
			SuggestionsBuilder builder
	) {
		String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
		if ("stop".startsWith(remaining)) {
			builder.suggest("stop");
		}
		for (Identifier track : CatRealmSoundRouter.listAvailableMusic(Minecraft.getInstance().getSoundManager())) {
			String path = track.getPath();
			if (path.toLowerCase(Locale.ROOT).contains(remaining)
					|| track.toString().toLowerCase(Locale.ROOT).contains(remaining)) {
				builder.suggest(path);
			}
		}
		return builder.buildFuture();
	}

	private static final int MAX_LISTED_MUSIC_TRACKS = 20;

	private static int listCatRealmMusic(FabricClientCommandSource source) {
		List<Identifier> tracks = CatRealmSoundRouter.listAvailableMusic(Minecraft.getInstance().getSoundManager());
		if (tracks.isEmpty()) {
			source.sendFeedback(prefix().append(Component.literal("目前資源包內未找到貓域音樂（plugins.*）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		int shown = Math.min(tracks.size(), MAX_LISTED_MUSIC_TRACKS);
		source.sendFeedback(prefix().append(Component.literal(
				"已載入 " + tracks.size() + " 首貓域音樂（點擊曲目播放，/cradd music stop 停止）："
		).withStyle(ChatFormatting.WHITE)));
		for (int i = 0; i < shown; i++) {
			source.sendFeedback(clickableMusicLine(tracks.get(i)));
		}
		if (tracks.size() > shown) {
			source.sendFeedback(Component.literal(
					" ... 其餘 " + (tracks.size() - shown) + " 首已省略，可用 /cradd music <關鍵字> 篩選。"
			).withStyle(ChatFormatting.DARK_GRAY));
		}
		return 1;
	}

	private static int playCatRealmMusic(FabricClientCommandSource source, String query) {
		Minecraft client = Minecraft.getInstance();
		SoundManager soundManager = client.getSoundManager();
		List<Identifier> available = CatRealmSoundRouter.listAvailableMusic(soundManager);
		List<Identifier> matches = CatRealmSoundRouter.findMatchingTracks(query, available);

		Identifier target = null;
		if (matches.size() == 1) {
			target = matches.get(0);
		} else if (matches.size() > 1) {
			int shown = Math.min(matches.size(), 15);
			source.sendFeedback(prefix().append(Component.literal(
					"找到 " + matches.size() + " 首符合「" + query + "」的曲目（顯示前 " + shown + " 首，點擊播放）："
			).withStyle(ChatFormatting.YELLOW)));
			for (int i = 0; i < shown; i++) {
				source.sendFeedback(clickableMusicLine(matches.get(i)));
			}
			return 0;
		} else {
			Identifier parsed = Identifier.tryParse(query.trim());
			if (parsed != null
					&& CatRealmSoundRouter.isPluginIdentifier(parsed)
					&& soundManager.getSoundEvent(parsed) != null) {
				target = parsed;
			}
		}

		if (target == null) {
			source.sendFeedback(prefix().append(Component.literal(
					"找不到符合「" + query + "」的貓域音樂（可用 /cradd music 查看清單）。"
			).withStyle(ChatFormatting.RED)));
			return 0;
		}

		CatRealmSoundRouter.playManualMusic(soundManager, target);
		MutableComponent feedback = prefix()
				.append(Component.literal("正在播放貓域音樂: ").withStyle(ChatFormatting.GREEN))
				.append(Component.literal(target.getPath()).withStyle(ChatFormatting.AQUA));
		if (client.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F
				|| CatRealmSoundRouter.getCategoryVolume(CatRealmSoundRouter.Category.MUSIC) <= 0.0F) {
			feedback.append(Component.literal("（目前主音量或貓域音樂為 0%）").withStyle(ChatFormatting.YELLOW));
		}
		source.sendFeedback(feedback);
		return 1;
	}

	private static int stopCatRealmMusic(FabricClientCommandSource source) {
		boolean stopped = CatRealmSoundRouter.stopManualMusic(Minecraft.getInstance().getSoundManager());
		source.sendFeedback(prefix().append(Component.literal(
				stopped ? "已停止手動播放的貓域音樂。" : "目前沒有透過指令播放中的貓域音樂。"
		).withStyle(stopped ? ChatFormatting.GREEN : ChatFormatting.GRAY)));
		return stopped ? 1 : 0;
	}

	private static MutableComponent clickableMusicLine(Identifier track) {
		String path = track.getPath();
		return Component.literal(" - ")
				.withStyle(ChatFormatting.DARK_GRAY)
				.append(Component.literal(path).withStyle(style -> style
						.withColor(ChatFormatting.AQUA)
						.withClickEvent(new ClickEvent.RunCommand("/cradd music " + path))
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("點擊播放 " + path)))));
	}

	private static int inspectNearbyRadarEntities(FabricClientCommandSource source) {
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || client.player == null) {
			return 0;
		}
		Player player = client.player;
		List<Entity> visible = client.level.getEntities(
				player,
				player.getBoundingBox().inflate(12.0, 24.0, 12.0),
				entity -> !(entity instanceof Player)
						&& !entity.isRemoved()
						&& !CatRealmRadarMobService.shouldHideOnRadar(entity)
		);
		if (visible.isEmpty()) {
			source.sendFeedback(prefix().append(Component.literal("附近 12 格（上下 24 格）內沒有小地圖可見的非玩家實體。").withStyle(ChatFormatting.YELLOW)));
			return 1;
		}
		visible.sort(Comparator.comparingDouble(e -> {
			double dx = e.getX() - player.getX();
			double dz = e.getZ() - player.getZ();
			return dx * dx + dz * dz;
		}));

		DecimalFormat df = new DecimalFormat("+0.0;-0.0");
		int shown = Math.min(visible.size(), 15);
		source.sendFeedback(prefix().append(Component.literal(
				"附近小地圖可見實體（共 " + visible.size() + " 個，顯示水平最近 " + shown + " 個）："
		).withStyle(ChatFormatting.WHITE)));
		for (int i = 0; i < shown; i++) {
			Entity entity = visible.get(i);
			String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
			StringBuilder sb = new StringBuilder(" - ")
					.append(typeId)
					.append(" (dx=").append(df.format(entity.getX() - player.getX()))
					.append(", dy=").append(df.format(entity.getY() - player.getY()))
					.append(", dz=").append(df.format(entity.getZ() - player.getZ())).append(")");
			if (entity.isInvisible()) {
				sb.append(" [invisible]");
			}
			Component radarName = CatRealmRadarMobService.getRadarDisplayName(entity);
			if (radarName != null) {
				sb.append(" radar=\"").append(radarName.getString()).append("\"");
			} else if (entity.getCustomName() != null) {
				sb.append(" name=\"").append(entity.getCustomName().getString()).append("\"");
			}
			if (entity instanceof Display.ItemDisplay display) {
				ItemStack stack = display.getItemStack();
				Identifier model = stack.get(DataComponents.ITEM_MODEL);
				if (model != null) {
					sb.append(" model=").append(model);
				}
				String cmd = formatCustomModelData(stack.get(DataComponents.CUSTOM_MODEL_DATA));
				if (!cmd.isEmpty()) {
					sb.append(" cmd=").append(cmd);
				}
			}
			if (!entity.getPassengers().isEmpty()) {
				sb.append(" passengers=").append(entity.getPassengers().size());
			}
			source.sendFeedback(Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY));
		}
		return 1;
	}

	private static int inspectAimedMob(FabricClientCommandSource source) {
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			source.sendFeedback(prefix().append(Component.literal("目前未連上貓域 Gateway，無法查詢自訂生物。").withStyle(ChatFormatting.RED)));
			return 0;
		}
		Entity entity = CatRealmMobLookService.findAimedEntity(Minecraft.getInstance());
		if (entity == null) {
			source.sendFeedback(prefix().append(Component.literal("目前準心未對準任何可查詢實體。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
		Minecraft client = Minecraft.getInstance();
		CatrealmGateway.get().lookMob(entity.getUUID()).whenComplete((result, error) -> client.execute(() -> {
			if (error != null) {
				Throwable cause = error;
				while (cause instanceof CompletionException && cause.getCause() != null) {
					cause = cause.getCause();
				}
				String detail = cause.getMessage() != null ? cause.getMessage() : cause.getClass().getSimpleName();
				source.sendFeedback(prefix().append(Component.literal(
						"lookMob 查詢失敗 (" + typeId + "): " + detail
				).withStyle(ChatFormatting.RED)));
				return;
			}
			if (result == null || result.isEmpty()) {
				source.sendFeedback(prefix().append(Component.literal(
						"目標非貓域自訂生物 (" + typeId + ", " + entity.getUUID() + ")"
				).withStyle(ChatFormatting.GRAY)));
				if (!entity.isRemoved()) {
					sendEntityMetaDebug(source, entity);
					sendNearbyDisplayDebug(source, entity);
				}
				return;
			}
			MobLook mob = result.get();
			Component rawMobName = mob.name();
			Optional<Component> resolvedMobName = CatRealmDisplayItemResolver.resolveMobName(mob, entity);
			Component name = resolvedMobName.orElseGet(entity::getName);
			DecimalFormat df = new DecimalFormat("0.##");
			MutableComponent summary = prefix()
					.append(Component.literal("生物: ").withStyle(ChatFormatting.WHITE))
					.append(name);
			if (rawMobName == null) {
				summary.append(Component.literal(" (mob.name=null)").withStyle(ChatFormatting.YELLOW));
			}
			String uuidSuffix = entity.getUUID().equals(mob.uuid())
					? " | UUID: " + mob.uuid()
					: " | MobUUID: " + mob.uuid() + " | 目標UUID: " + entity.getUUID();
			summary.append(Component.literal(" | 血量: " + df.format(mob.health()) + " / " + df.format(mob.maxHealth())
					+ " | 實體: " + typeId + uuidSuffix).withStyle(ChatFormatting.GRAY));
			source.sendFeedback(summary);
			if (rawMobName == null) {
				String fallbackReason = resolvedMobName.isPresent()
						? " - Gateway mob.name() = null（已由 entity_skeleton／自訂名稱補齊）"
						: " - Gateway mob.name() = null（已退回實體預設名稱）";
				source.sendFeedback(Component.literal(fallbackReason).withStyle(ChatFormatting.YELLOW));
			} else {
				source.sendFeedback(Component.literal(
						" - Gateway mob.name(): text=\"" + rawMobName.getString() + "\" | raw=" + rawMobName
				).withStyle(ChatFormatting.DARK_GRAY));
			}
			if (!entity.isRemoved()) {
				sendEntityMetaDebug(source, entity);
				sendNearbyDisplayDebug(source, entity);
			}
		}));
		return 1;
	}

	private static int inspectAimedBlock(FabricClientCommandSource source) {
		if (ModCompat.shouldSkipMobHud() || CatRealmGatewayBridge.isBlocksSkipped()) {
			String reason = formatSkipReason(ModCompat.getMobHudConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(prefix().append(Component.literal("已略過本模組的自訂方塊索引（" + reason + "）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			source.sendFeedback(prefix().append(Component.literal("目前未連上貓域 Gateway，無法查詢自訂方塊。").withStyle(ChatFormatting.RED)));
			return 0;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || !(client.hitResult instanceof BlockHitResult blockHit)) {
			source.sendFeedback(prefix().append(Component.literal("目前準心未對準任何方塊。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		BlockState state = client.level.getBlockState(blockHit.getBlockPos());
		Optional<CustomBlock> found = CatRealmCustomBlockIndex.find(state);
		if (found.isEmpty()) {
			source.sendFeedback(prefix().append(Component.literal(
					"目標非貓域自訂方塊 (" + state + "，已索引 " + CatRealmCustomBlockIndex.getBlockCount() + " 種)"
			).withStyle(ChatFormatting.GRAY)));
			return 1;
		}
		CustomBlock block = found.get();
		source.sendFeedback(prefix()
				.append(Component.literal("自訂方塊: ").withStyle(ChatFormatting.WHITE))
				.append(block.stack().getHoverName())
				.append(Component.literal(" | key: " + block.key() + " | 狀態: " + state).withStyle(ChatFormatting.GRAY)));
		return 1;
	}

	private static final int MAX_DEBUG_ITEM_DISPLAY_GROUPS = 3;
	private static final int MAX_DEBUG_TEXT_DISPLAYS = 2;

	private static void sendEntityMetaDebug(FabricClientCommandSource source, Entity entity) {
		Component customName = entity.getCustomName();
		Entity vehicle = entity.getVehicle();
		List<Entity> passengers = entity.getPassengers();
		if (customName == null && vehicle == null && passengers.isEmpty()) {
			return;
		}
		StringBuilder sb = new StringBuilder(" - Entity:");
		if (customName != null) {
			sb.append(" customName=\"").append(customName.getString()).append("\" (").append(customName).append(")");
		}
		if (vehicle != null) {
			sb.append(" vehicle=").append(BuiltInRegistries.ENTITY_TYPE.getKey(vehicle.getType()))
					.append("(").append(vehicle.getUUID()).append(")");
		}
		if (!passengers.isEmpty()) {
			sb.append(" passengers=").append(passengers.size()).append("[");
			int shown = Math.min(passengers.size(), 4);
			for (int i = 0; i < shown; i++) {
				if (i > 0) {
					sb.append(", ");
				}
				sb.append(BuiltInRegistries.ENTITY_TYPE.getKey(passengers.get(i).getType()));
			}
			if (passengers.size() > shown) {
				sb.append(", ...");
			}
			sb.append("]");
		}
		source.sendFeedback(Component.literal(sb.toString()).withStyle(ChatFormatting.DARK_GRAY));
	}

	private static void sendNearbyDisplayDebug(FabricClientCommandSource source, Entity entity) {
		if (entity instanceof Display.TextDisplay textDisplay) {
			sendTextDisplayDebug(source, textDisplay);
		} else if (entity.level() != null) {
			List<Display.TextDisplay> nearbyTexts = entity.level().getEntitiesOfClass(
					Display.TextDisplay.class,
					entity.getBoundingBox().inflate(1.5, 2.5, 1.5)
			);
			Set<String> seenTexts = new LinkedHashSet<>();
			int shown = 0;
			for (Display.TextDisplay display : nearbyTexts) {
				String plain = display.getText().getString();
				if (plain.isBlank() || !seenTexts.add(plain)) {
					continue;
				}
				if (shown < MAX_DEBUG_TEXT_DISPLAYS) {
					sendTextDisplayDebug(source, display);
					shown++;
				}
			}
			if (seenTexts.size() > shown) {
				source.sendFeedback(Component.literal(
						" - TextDisplay: 其餘省略（共 " + seenTexts.size() + " 種不同文字）"
				).withStyle(ChatFormatting.DARK_GRAY));
			}
		}

		if (entity instanceof Display.ItemDisplay itemDisplay) {
			sendItemDisplayDebug(source, itemDisplay);
		} else if (entity.level() != null) {
			List<Display.ItemDisplay> nearbyItems = entity.level().getEntitiesOfClass(
					Display.ItemDisplay.class,
					entity.getBoundingBox().inflate(1.0)
			);
			if (nearbyItems.size() == 1) {
				sendItemDisplayDebug(source, nearbyItems.get(0));
			} else if (!nearbyItems.isEmpty()) {
				sendGroupedItemDisplayDebug(source, nearbyItems);
			}
		}
	}

	private static void sendGroupedItemDisplayDebug(FabricClientCommandSource source, List<Display.ItemDisplay> displays) {
		Map<String, List<Display.ItemDisplay>> groups = new LinkedHashMap<>();
		for (Display.ItemDisplay display : displays) {
			groups.computeIfAbsent(itemDisplayGroupKey(display.getItemStack()), k -> new ArrayList<>()).add(display);
		}

		int shown = 0;
		for (Map.Entry<String, List<Display.ItemDisplay>> entry : groups.entrySet()) {
			if (shown >= MAX_DEBUG_ITEM_DISPLAY_GROUPS) {
				break;
			}
			List<Display.ItemDisplay> members = entry.getValue();
			if (members.size() == 1) {
				sendItemDisplayDebug(source, members.get(0));
			} else {
				Set<String> sampleLeaves = new LinkedHashSet<>();
				for (Display.ItemDisplay member : members) {
					Identifier model = member.getItemStack().get(DataComponents.ITEM_MODEL);
					if (model != null) {
						String path = model.getPath();
						int slash = path.lastIndexOf('/');
						sampleLeaves.add(slash >= 0 ? path.substring(slash + 1) : path);
					}
					if (sampleLeaves.size() >= 3) {
						break;
					}
				}
				String suffix = sampleLeaves.isEmpty() ? "" : " (例: " + String.join(", ", sampleLeaves) + ")";
				source.sendFeedback(Component.literal(
						" - ItemDisplay (" + members.size() + "): " + entry.getKey() + suffix
				).withStyle(ChatFormatting.GRAY));
			}
			shown++;
		}
		if (groups.size() > shown) {
			source.sendFeedback(Component.literal(
					" - ItemDisplay: 其餘省略（共 " + groups.size() + " 組 / " + displays.size() + " 個實體）"
			).withStyle(ChatFormatting.DARK_GRAY));
		}
	}

	private static String itemDisplayGroupKey(ItemStack stack) {
		Identifier model = stack.get(DataComponents.ITEM_MODEL);
		if (model != null) {
			String path = model.getPath();
			int slash = path.lastIndexOf('/');
			if (slash > 0) {
				return model.getNamespace() + ":" + path.substring(0, slash) + "/*";
			}
			return model.toString();
		}
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	private static void sendTextDisplayDebug(FabricClientCommandSource source, Display.TextDisplay textDisplay) {
		Component text = textDisplay.getText();
		source.sendFeedback(Component.literal(
				" - TextDisplay: \"" + text.getString().replace("\n", "\\n") + "\""
		).withStyle(ChatFormatting.GRAY));
	}

	private static void sendItemDisplayDebug(FabricClientCommandSource source, Display.ItemDisplay itemDisplay) {
		ItemStack stack = itemDisplay.getItemStack();
		Identifier itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
		Identifier model = stack.get(DataComponents.ITEM_MODEL);
		CustomModelData cmd = stack.get(DataComponents.CUSTOM_MODEL_DATA);
		boolean explicitName = CatRealmDisplayItemResolver.hasExplicitName(stack);
		Optional<Component> resolved = CatRealmDisplayItemResolver.resolve(itemDisplay);
		StringBuilder sb = new StringBuilder(" - ItemDisplay: item=").append(itemId);
		if (model != null) {
			sb.append(", model=").append(model);
		}
		String cmdSummary = formatCustomModelData(cmd);
		if (!cmdSummary.isEmpty()) {
			sb.append(", cmd=").append(cmdSummary);
		}
		if (explicitName) {
			sb.append(", explicitName=true");
		}
		MutableComponent info = Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY);
		if (resolved.isPresent()) {
			info.append(Component.literal(" -> ").withStyle(ChatFormatting.DARK_GRAY)).append(resolved.get());
		}
		source.sendFeedback(info);
	}

	private static String formatCustomModelData(@org.jspecify.annotations.Nullable CustomModelData cmd) {
		if (cmd == null) {
			return "";
		}
		List<String> parts = new ArrayList<>();
		if (!cmd.strings().isEmpty()) {
			parts.add("s=" + cmd.strings());
		}
		if (!cmd.floats().isEmpty()) {
			parts.add("f=" + cmd.floats());
		}
		if (!cmd.flags().isEmpty()) {
			parts.add("b=" + cmd.flags());
		}
		if (!cmd.colors().isEmpty()) {
			parts.add("c=" + cmd.colors());
		}
		return parts.isEmpty() ? "" : String.join(" ", parts);
	}

	private static String formatSkipReason(@org.jspecify.annotations.Nullable String conflictModId, String officialModId) {
		if (ModCompat.MYCOMPASS_MOD_ID.equals(conflictModId)) {
			return "偵測到 MyCompass";
		}
		return "偵測到官方模組 " + (conflictModId != null ? conflictModId : officialModId);
	}

	private static String formatErrorSuffix(@org.jspecify.annotations.Nullable String error) {
		return (error != null && !error.isBlank()) ? " [" + error + "]" : "";
	}

	private static MutableComponent prefix() {
		return Component.literal("[CatRealmAdditions] ").withStyle(ChatFormatting.GOLD);
	}
}
