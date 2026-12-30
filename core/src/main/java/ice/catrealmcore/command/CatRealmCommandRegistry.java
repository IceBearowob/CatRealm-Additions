package ice.catrealmcore.command;

import cat.realm.gateway.api.CatrealmGateway;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ice.catrealmcore.CatRealmCoreClient;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Shared client command registry powering /catrealmadditions, /cradd, and /crtools across all installed modules.
 */
public final class CatRealmCommandRegistry {
	private record SubcommandEntry(
			int order,
			Consumer<LiteralArgumentBuilder<FabricClientCommandSource>> registrar,
			List<String> helpLines
	) {
	}

	private record StatusEntry(int order, Consumer<FabricClientCommandSource> provider) {
	}

	private static boolean initialized;
	private static final List<SubcommandEntry> SUBCOMMANDS = new CopyOnWriteArrayList<>();
	private static final List<StatusEntry> STATUS_PROVIDERS = new CopyOnWriteArrayList<>();

	private CatRealmCommandRegistry() {
	}

	public static synchronized void init() {
		if (initialized) {
			return;
		}
		initialized = true;
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				registerRoot(dispatcher, "cradd"));
	}

	public static void registerSubcommand(
			int order,
			Consumer<LiteralArgumentBuilder<FabricClientCommandSource>> registrar,
			List<String> helpLines
	) {
		SUBCOMMANDS.add(new SubcommandEntry(order, registrar, List.copyOf(helpLines)));
	}

	public static void registerStatusProvider(int order, Consumer<FabricClientCommandSource> provider) {
		STATUS_PROVIDERS.add(new StatusEntry(order, provider));
	}

	public static MutableComponent prefix() {
		return Component.literal("[CatRealm] ").withStyle(ChatFormatting.GOLD);
	}

	private static void registerRoot(CommandDispatcher<FabricClientCommandSource> dispatcher, String rootName) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(rootName)
				.executes(ctx -> sendHelp(ctx.getSource()))
				.then(ClientCommands.literal("config")
						.executes(ctx -> openConfigScreen())
						.then(ClientCommands.literal("reload")
								.executes(ctx -> reloadConfig(ctx.getSource()))))
				.then(ClientCommands.literal("status")
						.executes(ctx -> sendStatus(ctx.getSource())));

		if (!CatRealmConfigRegistry.getSyncActions().isEmpty()) {
			root.then(ClientCommands.literal("sync")
					.executes(ctx -> triggerSync(ctx.getSource())));
		}
		List<CatRealmConfigRegistry.CacheClearAction> cacheActions = CatRealmConfigRegistry.getCacheClearActions();
		if (!cacheActions.isEmpty()) {
			LiteralArgumentBuilder<FabricClientCommandSource> clearCmd = ClientCommands.literal("clear")
					.executes(ctx -> clearLocalCache(ctx.getSource()));
			for (CatRealmConfigRegistry.CacheClearAction action : cacheActions) {
				clearCmd.then(ClientCommands.literal(action.id())
						.executes(ctx -> clearSingleCache(ctx.getSource(), action)));
			}
			root.then(ClientCommands.literal("cache").then(clearCmd));
		}

		List<SubcommandEntry> sorted = new ArrayList<>(SUBCOMMANDS);
		sorted.sort(Comparator.comparingInt(SubcommandEntry::order));
		for (SubcommandEntry entry : sorted) {
			entry.registrar().accept(root);
		}
		dispatcher.register(root);
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（一般設定建議透過 Mod Menu 或快捷鍵）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /cradd config : 開啟設定畫面（/cradd config reload 重載設定檔）").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - /cradd status : 查看貓域伺服器連線、Gateway 與各模組狀態").withStyle(ChatFormatting.GRAY));
		if (!CatRealmConfigRegistry.getSyncActions().isEmpty()) {
			source.sendFeedback(Component.literal(" - /cradd sync : 重新同步已啟用模組的貓域資料").withStyle(ChatFormatting.GRAY));
		}
		List<CatRealmConfigRegistry.CacheClearAction> cacheActions = CatRealmConfigRegistry.getCacheClearActions();
		if (!cacheActions.isEmpty()) {
			String targets = cacheActions.size() > 1
					? " [" + String.join("|", cacheActions.stream().map(CatRealmConfigRegistry.CacheClearAction::id).toList()) + "]"
					: "";
			source.sendFeedback(Component.literal(" - /cradd cache clear" + targets + " : 清除全部或指定項目的本機快取").withStyle(ChatFormatting.GRAY));
		}
		List<SubcommandEntry> sorted = new ArrayList<>(SUBCOMMANDS);
		sorted.sort(Comparator.comparingInt(SubcommandEntry::order));
		for (SubcommandEntry entry : sorted) {
			for (String line : entry.helpLines()) {
				source.sendFeedback(Component.literal(" - " + line).withStyle(ChatFormatting.GRAY));
			}
		}
		return 1;
	}

	private static int openConfigScreen() {
		CatRealmCoreClient.requestOpenConfigScreen();
		return 1;
	}

	private static int reloadConfig(FabricClientCommandSource source) {
		CatRealmConfigRegistry.reloadAllConfigs();
		source.sendFeedback(prefix().append(Component.literal("已重新載入並套用所有已安裝模組的設定檔。").withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int sendStatus(FabricClientCommandSource source) {
		boolean onCatRealm = CatRealmServerTracker.isOnCatRealm();
		String rawAddress = CatRealmServerTracker.getCurrentRawAddress();
		String addressDisplay = rawAddress.isEmpty() ? "無" : rawAddress;

		source.sendFeedback(prefix().append(Component.literal("目前狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 伺服器: " + (onCatRealm ? "貓域" : "非貓域伺服器") + " (" + addressDisplay + ")").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - Gateway: " + (CatrealmGateway.get().isReady() ? "已就緒" : "未連線")).withStyle(ChatFormatting.GRAY));

		List<StatusEntry> sorted = new ArrayList<>(STATUS_PROVIDERS);
		sorted.sort(Comparator.comparingInt(StatusEntry::order));
		for (StatusEntry entry : sorted) {
			entry.provider().accept(source);
		}
		return 1;
	}

	private static int triggerSync(FabricClientCommandSource source) {
		boolean triggered = false;
		for (CatRealmConfigRegistry.SyncAction action : CatRealmConfigRegistry.getSyncActions()) {
			if (action.trigger().getAsBoolean()) {
				triggered = true;
			}
		}
		if (triggered) {
			source.sendFeedback(prefix().append(Component.literal("已重新請求同步貓域資料（30 秒內重複請求將沿用伺服器快取）。").withStyle(ChatFormatting.GREEN)));
			return 1;
		}
		if (!CatrealmGateway.get().isReady()) {
			source.sendFeedback(prefix().append(Component.literal("目前未連上貓域 Gateway。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		source.sendFeedback(prefix().append(Component.literal("目前沒有啟用且需同步的項目。").withStyle(ChatFormatting.YELLOW)));
		return 0;
	}

	private static int clearLocalCache(FabricClientCommandSource source) {
		List<String> parts = new ArrayList<>();
		for (CatRealmConfigRegistry.CacheClearAction action : CatRealmConfigRegistry.getCacheClearActions()) {
			int count = action.clear().getAsInt();
			parts.add(action.label() + " " + count + " 個");
		}
		if (parts.isEmpty()) {
			source.sendFeedback(prefix().append(Component.literal("目前沒有可清除的本機快取。").withStyle(ChatFormatting.GRAY)));
			return 0;
		}
		source.sendFeedback(prefix().append(Component.literal(
				"已清除本機快取（" + String.join(" / ", parts) + "檔案）。"
		).withStyle(ChatFormatting.GREEN)));
		return 1;
	}

	private static int clearSingleCache(
			FabricClientCommandSource source,
			CatRealmConfigRegistry.CacheClearAction action
	) {
		int count = action.clear().getAsInt();
		source.sendFeedback(prefix().append(Component.literal(
				"已清除" + action.label() + "快取（刪除 " + count + " 個檔案）。"
		).withStyle(ChatFormatting.GREEN)));
		return 1;
	}
}
