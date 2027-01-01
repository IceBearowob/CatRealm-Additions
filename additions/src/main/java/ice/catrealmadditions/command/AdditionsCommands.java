package ice.catrealmadditions.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import ice.catrealmadditions.chat.ChatLinkService;
import ice.catrealmadditions.chat.ChatLogCleanFeature;
import ice.catrealmadditions.chat.GatewayPlayerIndex;
import ice.catrealmadditions.config.CatRealmConfig;
import ice.catrealmadditions.sound.CatRealmSoundRouter;
import ice.catrealmadditions.warp.CatRealmEnvironmentTracker;
import ice.catrealmadditions.warp.PublicWarpSuggestionFeature;
import ice.catrealmcore.command.CatRealmCommandRegistry;
import ice.catrealmcore.compat.ModCompat;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/**
 * Registers CatRealm Additions subcommands (/cradd chat, /cradd public, /cradd log, /cradd music) and status lines.
 */
public final class AdditionsCommands {
	private static final int MAX_LISTED_MUSIC_TRACKS = 20;

	private AdditionsCommands() {
	}

	public static void init() {
		CatRealmCommandRegistry.registerSubcommand(
				20,
				root -> root
						.then(ClientCommands.literal("chat")
								.then(ClientCommands.literal("test")
										.executes(ctx -> sendChatLinkTest(ctx.getSource())))
								.then(ClientCommands.literal("debug")
										.executes(ctx -> toggleChatDebug(ctx.getSource()))))
						.then(ClientCommands.literal("public")
								.executes(ctx -> sendPublicWarpStatus(ctx.getSource()))
								.then(ClientCommands.literal("toggle")
										.executes(ctx -> togglePublicWarp(ctx.getSource())))
								.then(ClientCommands.literal("refresh")
										.executes(ctx -> refreshPublicWarps(ctx.getSource())))
								.then(ClientCommands.literal("status")
										.executes(ctx -> sendPublicWarpStatus(ctx.getSource()))))
						.then(ClientCommands.literal("log")
								.executes(ctx -> sendChatLogStatus(ctx.getSource()))
								.then(ClientCommands.literal("toggle")
										.executes(ctx -> toggleChatLogClean(ctx.getSource())))
								.then(ClientCommands.literal("debug")
										.executes(ctx -> toggleChatLogDebug(ctx.getSource())))
								.then(ClientCommands.literal("status")
										.executes(ctx -> sendChatLogStatus(ctx.getSource()))))
						.then(ClientCommands.literal("music")
								.executes(ctx -> listCatRealmMusic(ctx.getSource()))
								.then(ClientCommands.literal("stop")
										.executes(ctx -> stopCatRealmMusic(ctx.getSource())))
								.then(ClientCommands.argument("track", StringArgumentType.greedyString())
										.suggests(AdditionsCommands::suggestCatRealmMusic)
										.executes(ctx -> playCatRealmMusic(ctx.getSource(), StringArgumentType.getString(ctx, "track"))))),
				List.of(
						"/cradd chat test : 在本地聊天欄輸出聊天點擊測試訊息",
						"/cradd chat debug : 切換聊天元件結構除錯紀錄（輸出至 latest.log）",
						"/cradd public [toggle|refresh|status] : 開關、更新或查看 /to by 公傳點離線補全",
						"/cradd log [toggle|debug|status] : 開關聊天 Log 淨化、除錯紀錄或查看狀態",
						"/cradd music [曲目|stop] : 列出、播放或停止資源包內的貓域音樂"
				)
		);

		CatRealmCommandRegistry.registerStatusProvider(20, AdditionsCommands::sendStatus);
	}

	private static void sendStatus(FabricClientCommandSource source) {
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

		CatRealmConfig.SoundConfig soundCfg = CatRealmConfig.get().sound;
		Identifier manualTrack = CatRealmSoundRouter.getActiveManualMusicId(Minecraft.getInstance().getSoundManager());
		source.sendFeedback(Component.literal(
				" - 音效分流: " + (soundCfg.enabled ? "啟用" : "停用")
						+ "（貓域音樂 " + Math.round(soundCfg.musicVolume * 100.0) + "%"
						+ " / 貓域音效 " + Math.round(soundCfg.sfxVolume * 100.0) + "%"
						+ (manualTrack != null ? " / 手動播放中: " + manualTrack.getPath() : "")
						+ "）"
		).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(
				" - 介面增強: 左右鍵快捷操作 " + (CatRealmConfig.get().gui.mailComposeSplitClick ? "開" : "關")
		).withStyle(ChatFormatting.GRAY));

		CatRealmEnvironmentTracker.State envState = CatRealmEnvironmentTracker.getCurrentState();
		long fetchedAt = PublicWarpSuggestionFeature.getLastFetchedAtMs();
		String fetchedDisplay = fetchedAt > 0L
				? Math.max(0L, (System.currentTimeMillis() - fetchedAt) / 1000L) + " 秒前"
				: "尚未更新";
		source.sendFeedback(Component.literal(
				" - 公傳點補全: " + (PublicWarpSuggestionFeature.isEnabled() ? "啟用" : "停用")
						+ "（環境 " + envState.environmentDisplayName()
						+ " / 快取 " + PublicWarpSuggestionFeature.getCachedCount() + " 個"
						+ " / 上次更新 " + fetchedDisplay + "）"
		).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(
				" - 聊天 Log 淨化: " + (ChatLogCleanFeature.isEnabled() ? "啟用" : "停用")
						+ "（除錯紀錄 " + (ChatLogCleanFeature.isDebugEnabled() ? "開" : "關") + "）"
		).withStyle(ChatFormatting.GRAY));
	}

	private static int togglePublicWarp(FabricClientCommandSource source) {
		CatRealmConfig next = CatRealmConfig.get().copy();
		next.publicWarp.enabled = !next.publicWarp.enabled;
		CatRealmConfig.applyAndSave(next);
		boolean enabled = next.publicWarp.enabled;
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("公傳點離線補全已").withStyle(ChatFormatting.WHITE))
				.append(Component.literal(enabled ? "開啟" : "關閉")
						.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
		return 1;
	}

	private static int refreshPublicWarps(FabricClientCommandSource source) {
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("正在更新公傳點清單...").withStyle(ChatFormatting.GRAY)));
		Minecraft client = source.getClient();
		PublicWarpSuggestionFeature.refreshNow().thenAccept(result -> client.execute(() -> {
			if (client.player == null) {
				return;
			}
			MutableComponent msg = CatRealmCommandRegistry.prefix().append(
					Component.literal(result.success()
									? "公傳點清單更新完成，共 " + result.count() + " 個活躍公傳點"
									: "公傳點清單更新失敗：" + result.message())
							.withStyle(result.success() ? ChatFormatting.GREEN : ChatFormatting.RED));
			source.sendFeedback(msg);
		}));
		return 1;
	}

	private static int sendPublicWarpStatus(FabricClientCommandSource source) {
		CatRealmEnvironmentTracker.State envState = CatRealmEnvironmentTracker.getCurrentState();
		String apiUrl = envState.publicsApiUrl();
		long fetchedAt = PublicWarpSuggestionFeature.getLastFetchedAtMs();
		String fetchedDisplay = fetchedAt > 0L
				? Math.max(0L, (System.currentTimeMillis() - fetchedAt) / 1000L) + " 秒前"
				: "尚未更新";
		String lastError = PublicWarpSuggestionFeature.getLastError();

		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("公傳點離線補全狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 功能開關: " + (PublicWarpSuggestionFeature.isEnabled() ? "開啟" : "關閉"))
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 貓域環境: " + envState.environmentDisplayName())
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 快取數量: " + PublicWarpSuggestionFeature.getCachedCount() + " 個")
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - API 來源: " + (apiUrl != null ? apiUrl : "無"))
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 上次更新: " + fetchedDisplay)
				.withStyle(ChatFormatting.GRAY));
		if (!lastError.isEmpty()) {
			source.sendFeedback(Component.literal(" - 最近錯誤: " + lastError).withStyle(ChatFormatting.RED));
		}
		return 1;
	}

	private static int toggleChatLogClean(FabricClientCommandSource source) {
		CatRealmConfig next = CatRealmConfig.get().copy();
		next.chatLog.enabled = !next.chatLog.enabled;
		CatRealmConfig.applyAndSave(next);
		boolean enabled = next.chatLog.enabled;
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("聊天 Log 圖片／頭像淨化已").withStyle(ChatFormatting.WHITE))
				.append(Component.literal(enabled ? "開啟" : "關閉")
						.withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.RED)));
		return 1;
	}

	private static int toggleChatLogDebug(FabricClientCommandSource source) {
		boolean debug = ChatLogCleanFeature.toggleDebugEnabled();
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("聊天 Log 除錯紀錄已").withStyle(ChatFormatting.WHITE))
				.append(Component.literal(debug ? "開啟" : "關閉")
						.withStyle(debug ? ChatFormatting.GREEN : ChatFormatting.RED))
				.append(Component.literal(debug ? "（原始 Component 結構將寫入 latest.log）" : "")
						.withStyle(ChatFormatting.GRAY)));
		return 1;
	}

	private static int sendChatLogStatus(FabricClientCommandSource source) {
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("聊天 Log 淨化狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 淨化開關: " + (ChatLogCleanFeature.isEnabled() ? "開啟" : "關閉"))
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 目前啟用中: " + (ChatLogCleanFeature.isActive() ? "是（已連上貓域）" : "否"))
				.withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 除錯紀錄: " + (ChatLogCleanFeature.isDebugEnabled() ? "開啟" : "關閉"))
				.withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int sendChatLinkTest(FabricClientCommandSource source) {
		ChatLinkService.sendTestMessages(source);
		return 1;
	}

	private static int toggleChatDebug(FabricClientCommandSource source) {
		boolean enabled = ChatLinkService.toggleDebugLogging();
		source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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

	private static int listCatRealmMusic(FabricClientCommandSource source) {
		List<Identifier> tracks = CatRealmSoundRouter.listAvailableMusic(Minecraft.getInstance().getSoundManager());
		if (tracks.isEmpty()) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("目前資源包內未找到貓域音樂（plugins.*）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		int shown = Math.min(tracks.size(), MAX_LISTED_MUSIC_TRACKS);
		source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
					"找不到符合「" + query + "」的貓域音樂（可用 /cradd music 查看清單）。"
			).withStyle(ChatFormatting.RED)));
			return 0;
		}

		CatRealmSoundRouter.playManualMusic(soundManager, target);
		MutableComponent feedback = CatRealmCommandRegistry.prefix()
				.append(Component.literal("正在播放貓域音樂: ").withStyle(ChatFormatting.GREEN))
				.append(Component.literal(target.getPath()).withStyle(ChatFormatting.AQUA));
		boolean soundRoutingEnabled = CatRealmSoundRouter.isEnabled();
		boolean muted = client.options.getSoundSourceVolume(SoundSource.MASTER) <= 0.0F
				|| (soundRoutingEnabled
						? CatRealmSoundRouter.getCategoryVolume(CatRealmSoundRouter.Category.MUSIC) <= 0.0F
						: client.options.getSoundSourceVolume(SoundSource.MUSIC) <= 0.0F);
		if (muted) {
			feedback.append(Component.literal(
					soundRoutingEnabled ? "（目前主音量或貓域音樂為 0%）" : "（目前主音量或音樂音量為 0%）"
			).withStyle(ChatFormatting.YELLOW));
		}
		source.sendFeedback(feedback);
		return 1;
	}

	private static int stopCatRealmMusic(FabricClientCommandSource source) {
		boolean stopped = CatRealmSoundRouter.stopManualMusic(Minecraft.getInstance().getSoundManager());
		source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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
}
