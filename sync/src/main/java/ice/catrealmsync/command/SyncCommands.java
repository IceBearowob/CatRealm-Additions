package ice.catrealmsync.command;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.CustomBlock;
import cat.realm.gateway.api.MobLook;
import ice.catrealmcore.command.CatRealmCommandRegistry;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmsync.config.CatRealmSyncConfig;
import ice.catrealmsync.emoji.EmojiImageCache;
import ice.catrealmsync.emoji.EmojiSyncManager;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import ice.catrealmsync.mobhud.CatRealmCustomBlockIndex;
import ice.catrealmsync.mobhud.CatRealmDisplayItemResolver;
import ice.catrealmsync.mobhud.CatRealmMobLookService;
import ice.catrealmsync.mobhud.CatRealmRadarMobService;
import ice.catrealmsync.mobhud.MobLookCache;
import ice.catrealmsync.special.SpecialSyncManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;

/**
 * Registers CatRealm Sync subcommands under /cradd (mob, block) and standalone /crsync.
 */
public final class SyncCommands {
	private static final int MAX_DEBUG_ITEM_DISPLAY_GROUPS = 3;
	private static final int MAX_DEBUG_TEXT_DISPLAYS = 2;

	private SyncCommands() {
	}

	public static void init() {
		CatRealmCommandRegistry.registerSubcommand(
				30,
				root -> root
						.then(ClientCommands.literal("mob")
								.executes(ctx -> inspectAimedMob(ctx.getSource()))
								.then(ClientCommands.literal("near")
										.executes(ctx -> inspectNearbyRadarEntities(ctx.getSource()))))
						.then(ClientCommands.literal("block")
								.executes(ctx -> inspectAimedBlock(ctx.getSource()))),
				List.of(
						"/cradd mob : 查詢目前準心對準實體的 CatrealmGateway lookMob 結果（/cradd mob near 列出附近小地圖可見實體）",
						"/cradd block : 查詢目前準心對準方塊的貓域自訂方塊對應"
				)
		);

		CatRealmCommandRegistry.registerStatusProvider(10, SyncCommands::sendStatus);
	}

	private static void sendStatus(FabricClientCommandSource source) {
		if (SyncGatewayBridge.isItemsSkipped()) {
			String reason = formatSkipReason(ModCompat.getSpecialSyncConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - SpecialSync: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
		} else {
			SpecialSyncManager.Snapshot itemSnap = SpecialSyncManager.getSnapshot();
			String itemsError = formatErrorSuffix(SyncGatewayBridge.getLastItemsError());
			source.sendFeedback(Component.literal(
					" - SpecialSync: " + SyncGatewayBridge.getItemsState().displayName()
							+ "（物品 " + itemSnap.itemCount() + " 種 / 款式 " + itemSnap.variantCount()
							+ " 個 / 啟用頁籤 " + itemSnap.activeCategoryCount() + " 個）" + itemsError
			).withStyle(ChatFormatting.GRAY));
		}

		if (SyncGatewayBridge.isEmojisSkipped()) {
			String reason = formatSkipReason(ModCompat.getEmojiSyncConflictModId(), ModCompat.OFFICIAL_EMOJI_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - EmojiSync: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
		} else {
			EmojiSyncManager.Snapshot emojiSnap = EmojiSyncManager.getSnapshot();
			EmojiImageCache cache = EmojiImageCache.get();
			String emojisError = formatErrorSuffix(SyncGatewayBridge.getLastEmojisError());
			source.sendFeedback(Component.literal(
					" - EmojiSync: " + SyncGatewayBridge.getEmojisState().displayName()
							+ "（表情 " + emojiSnap.emojiCount() + " 個 / 貼圖 " + emojiSnap.stickerCount()
							+ " 張 / 快取 GPU " + cache.getLoadedGpuTextureCount()
							+ "・磁碟 " + cache.getDiskCacheFileCount() + "）" + emojisError
			).withStyle(ChatFormatting.GRAY));
		}

		if (ModCompat.shouldSkipMobHud()) {
			String reason = formatSkipReason(ModCompat.getMobHudConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(Component.literal(" - MobHud: 已略過（" + reason + "）").withStyle(ChatFormatting.GRAY));
		} else {
			CatRealmSyncConfig.MobHudConfig mobCfg = CatRealmSyncConfig.get().mobHud;
			MobLookCache.Snapshot mobSnap = CatRealmMobLookService.getSnapshot();
			boolean jadeLoaded = ModCompat.isModLoaded(ModCompat.JADE_MOD_ID);
			String blocksError = formatErrorSuffix(SyncGatewayBridge.getLastBlocksError());
			source.sendFeedback(Component.literal(
					" - MobHud: " + (mobCfg.enabled ? "啟用" : "停用")
							+ "（Jade " + (jadeLoaded ? "已載入" : "未安裝")
							+ " / 更新間隔 " + mobCfg.refreshIntervalMs + " ms"
							+ " / 已快取生物 " + mobSnap.customMobCount() + " 隻"
							+ " / 自訂方塊 " + (mobCfg.customBlocks ? SyncGatewayBridge.getBlocksState().displayName() : "停用")
							+ " " + CatRealmCustomBlockIndex.getBlockCount() + " 種"
							+ (mobSnap.unsupported() ? " / 伺服器未提供 lookMob" : "") + "）" + blocksError
			).withStyle(ChatFormatting.GRAY));
		}

		CatRealmSyncConfig.XaeroRadarConfig xaeroCfg = CatRealmSyncConfig.get().xaeroRadar;
		boolean xaeroLoaded = ModCompat.isXaeroMinimapLoaded();
		source.sendFeedback(Component.literal(
				" - Xaero 雷達: " + (!xaeroLoaded ? "未安裝" : (xaeroCfg.enabled ? "啟用" : "停用"))
						+ (xaeroLoaded
								? "（追蹤生物 " + CatRealmRadarMobService.getTrackedMobCount()
								+ " / 家具與法術 " + CatRealmRadarMobService.getTrackedPropCount() + "）"
								: "")
		).withStyle(ChatFormatting.GRAY));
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
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("附近 12 格（上下 24 格）內沒有小地圖可見的非玩家實體。").withStyle(ChatFormatting.YELLOW)));
			return 1;
		}
		visible.sort(Comparator.comparingDouble(e -> {
			double dx = e.getX() - player.getX();
			double dz = e.getZ() - player.getZ();
			return dx * dx + dz * dz;
		}));

		DecimalFormat df = new DecimalFormat("+0.0;-0.0");
		int shown = Math.min(visible.size(), 15);
		source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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
		if (!SyncGatewayBridge.isGatewayReady()) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("目前未連上貓域 Gateway，無法查詢自訂生物。").withStyle(ChatFormatting.RED)));
			return 0;
		}
		Entity entity = CatRealmMobLookService.findAimedEntity(Minecraft.getInstance());
		if (entity == null) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("目前準心未對準任何可查詢實體。").withStyle(ChatFormatting.YELLOW)));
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
				source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
						"lookMob 查詢失敗 (" + typeId + "): " + detail
				).withStyle(ChatFormatting.RED)));
				return;
			}
			if (result == null || result.isEmpty()) {
				source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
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
			MutableComponent summary = CatRealmCommandRegistry.prefix()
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
		if (ModCompat.shouldSkipMobHud() || SyncGatewayBridge.isBlocksSkipped()) {
			String reason = formatSkipReason(ModCompat.getMobHudConflictModId(), ModCompat.OFFICIAL_SPECIAL_SYNC_MOD_ID);
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("已略過本模組的自訂方塊索引（" + reason + "）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		if (!SyncGatewayBridge.isGatewayReady()) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("目前未連上貓域 Gateway，無法查詢自訂方塊。").withStyle(ChatFormatting.RED)));
			return 0;
		}
		Minecraft client = Minecraft.getInstance();
		if (client.level == null || !(client.hitResult instanceof BlockHitResult blockHit)) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal("目前準心未對準任何方塊。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		BlockState state = client.level.getBlockState(blockHit.getBlockPos());
		Optional<CustomBlock> found = CatRealmCustomBlockIndex.find(state);
		if (found.isEmpty()) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(Component.literal(
					"目標非貓域自訂方塊 (" + state + "，已索引 " + CatRealmCustomBlockIndex.getBlockCount() + " 種)"
			).withStyle(ChatFormatting.GRAY)));
			return 1;
		}
		CustomBlock block = found.get();
		source.sendFeedback(CatRealmCommandRegistry.prefix()
				.append(Component.literal("自訂方塊: ").withStyle(ChatFormatting.WHITE))
				.append(block.stack().getHoverName())
				.append(Component.literal(" | key: " + block.key() + " | 狀態: " + state).withStyle(ChatFormatting.GRAY)));
		return 1;
	}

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

	private static String formatCustomModelData(@Nullable CustomModelData cmd) {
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

	private static String formatSkipReason(@Nullable String conflictModId, String officialModId) {
		if (ModCompat.MYCOMPASS_MOD_ID.equals(conflictModId)) {
			return "偵測到 MyCompass";
		}
		return "偵測到官方模組 " + (conflictModId != null ? conflictModId : officialModId);
	}

	private static String formatErrorSuffix(@Nullable String error) {
		return (error != null && !error.isBlank()) ? " [" + error + "]" : "";
	}
}
