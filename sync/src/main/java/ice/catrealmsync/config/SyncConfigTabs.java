package ice.catrealmsync.config;

import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.config.CatRealmConfigUi;
import ice.catrealmsync.emoji.EmojiImageCache;
import ice.catrealmsync.gateway.SyncGatewayBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Contributes the Sync (SpecialSync + EmojiSync) and Jade/Minimap tabs to the shared CatRealm config screen.
 */
public final class SyncConfigTabs {
	public static final String SYNC_TAB_ID = "sync_main";
	public static final String JADE_TAB_ID = "sync_jade";

	private SyncConfigTabs() {
	}

	public static void register() {
		CatRealmConfigRegistry.registerTab(new SyncMainTabProvider());
		CatRealmConfigRegistry.registerTab(new JadeRadarTabProvider());
	}

	private static final class SyncMainTabProvider implements CatRealmConfigRegistry.ConfigTabProvider {
		@Override
		public String id() {
			return SYNC_TAB_ID;
		}

		@Override
		public int order() {
			return 10;
		}

		@Override
		public Component title() {
			return Component.translatable("gui.catrealm-sync.config.tab.sync");
		}

		@Override
		public CatRealmConfigRegistry.ConfigTabSession createSession() {
			return new SyncMainSession();
		}
	}

	private static final class JadeRadarTabProvider implements CatRealmConfigRegistry.ConfigTabProvider {
		@Override
		public String id() {
			return JADE_TAB_ID;
		}

		@Override
		public int order() {
			return 30;
		}

		@Override
		public Component title() {
			return Component.translatable("gui.catrealm-sync.config.tab.jade");
		}

		@Override
		public CatRealmConfigRegistry.ConfigTabSession createSession() {
			return new JadeRadarSession();
		}
	}

	private static final class SyncMainSession implements CatRealmConfigRegistry.ConfigTabSession {
		private CatRealmSyncConfig.SpecialSyncConfig specialDraft = CatRealmSyncConfig.get().specialSync.copy();
		private CatRealmSyncConfig.EmojiSyncConfig emojiDraft = CatRealmSyncConfig.get().emojiSync.copy();

		private @Nullable CycleButton<Boolean> specialEnabledBtn;
		private @Nullable CycleButton<Boolean> addCatRealmTabsBtn;
		private @Nullable CycleButton<Boolean> addToVanillaTabsBtn;
		private @Nullable CycleButton<Boolean> emojiEnabledBtn;
		private @Nullable CycleButton<Boolean> animateGifBtn;
		private @Nullable CycleButton<Boolean> keepPrefixBtn;
		private @Nullable CycleButton<Boolean> closeChatBtn;
		private CatRealmConfigUi.@Nullable IntSlider maxRecentSlider;
		private CatRealmConfigUi.@Nullable IntSlider splitIntervalSlider;
		private @Nullable Button syncNowBtn;
		private @Nullable Button clearEmojiCacheBtn;

		@Override
		public void populate(CatRealmConfigUi.ConfigList list, CatRealmConfigRegistry.ConfigScreenHost host) {
			boolean itemsSkipped = SyncGatewayBridge.isItemsSkipped();
			boolean emojisSkipped = SyncGatewayBridge.isEmojisSkipped();

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-sync.config.section.special_sync")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			if (itemsSkipped) {
				String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getSpecialSyncConflictModId())
						? "gui.catrealm-sync.config.locked.special_sync_mycompass"
						: "gui.catrealm-sync.config.locked.special_sync";
				list.addRow(CatRealmConfigUi.headerEntry(host.font(),
						Component.translatable(lockKey).withStyle(ChatFormatting.YELLOW)));
			}

			this.specialEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.special.enabled",
					"gui.catrealm-sync.config.special.enabled.tooltip",
					this.specialDraft.enabled,
					val -> {
						this.specialDraft.enabled = val;
						host.refreshAll();
					}
			);
			this.addCatRealmTabsBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.special.catrealm_tabs",
					"gui.catrealm-sync.config.special.catrealm_tabs.tooltip",
					this.specialDraft.addCatRealmTabs,
					val -> this.specialDraft.addCatRealmTabs = val
			);
			this.addToVanillaTabsBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.special.vanilla_tabs",
					"gui.catrealm-sync.config.special.vanilla_tabs.tooltip",
					this.specialDraft.addToVanillaTabs,
					val -> this.specialDraft.addToVanillaTabs = val
			);

			list.addRow(new CatRealmConfigUi.PairRow(this.specialEnabledBtn, this.addCatRealmTabsBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.addToVanillaTabsBtn, null));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-sync.config.section.emoji_sync")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			if (emojisSkipped) {
				String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getEmojiSyncConflictModId())
						? "gui.catrealm-sync.config.locked.emoji_sync_mycompass"
						: "gui.catrealm-sync.config.locked.emoji_sync";
				list.addRow(CatRealmConfigUi.headerEntry(host.font(),
						Component.translatable(lockKey).withStyle(ChatFormatting.YELLOW)));
			}

			this.emojiEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.emoji.enabled",
					"gui.catrealm-sync.config.emoji.enabled.tooltip",
					this.emojiDraft.enabled,
					val -> {
						this.emojiDraft.enabled = val;
						host.refreshAll();
					}
			);
			this.animateGifBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.emoji.animate_gif",
					"gui.catrealm-sync.config.emoji.animate_gif.tooltip",
					this.emojiDraft.animateGifOnHover,
					val -> this.emojiDraft.animateGifOnHover = val
			);
			this.keepPrefixBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.emoji.keep_prefix",
					"gui.catrealm-sync.config.emoji.keep_prefix.tooltip",
					this.emojiDraft.keepChannelPrefix,
					val -> this.emojiDraft.keepChannelPrefix = val
			);
			this.closeChatBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.emoji.close_chat",
					"gui.catrealm-sync.config.emoji.close_chat.tooltip",
					this.emojiDraft.closeChatAfterSend,
					val -> this.emojiDraft.closeChatAfterSend = val
			);
			this.maxRecentSlider = new CatRealmConfigUi.IntSlider(
					CatRealmConfigUi.HALF_WIDTH,
					0,
					128,
					1,
					this.emojiDraft.maxRecentEmojis,
					val -> val == 0
							? Component.translatable("gui.catrealm-sync.config.emoji.max_recent.off")
							: Component.translatable("gui.catrealm-sync.config.emoji.max_recent", val),
					val -> this.emojiDraft.maxRecentEmojis = val
			);
			this.maxRecentSlider.setTooltip(Tooltip.create(
					Component.translatable("gui.catrealm-sync.config.emoji.max_recent.tooltip")));

			this.splitIntervalSlider = new CatRealmConfigUi.IntSlider(
					CatRealmConfigUi.HALF_WIDTH,
					0,
					10000,
					50,
					this.emojiDraft.splitSendIntervalMs,
					val -> Component.translatable("gui.catrealm-sync.config.emoji.split_interval", val),
					val -> this.emojiDraft.splitSendIntervalMs = val
			);
			this.splitIntervalSlider.setTooltip(Tooltip.create(
					Component.translatable("gui.catrealm-sync.config.emoji.split_interval.tooltip")));

			list.addRow(new CatRealmConfigUi.PairRow(this.emojiEnabledBtn, this.animateGifBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.keepPrefixBtn, this.closeChatBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.maxRecentSlider, this.splitIntervalSlider));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-core.config.section.maintenance")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			this.syncNowBtn = Button.builder(
							Component.translatable("gui.catrealm-sync.config.action.sync"),
							btn -> handleSyncNow(host)
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-sync.config.action.sync.tooltip")))
					.build();
			this.clearEmojiCacheBtn = Button.builder(
							Component.translatable("gui.catrealm-sync.config.action.clear_emoji_cache"),
							btn -> handleClearEmojiCache(host)
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-sync.config.action.clear_emoji_cache.tooltip")))
					.build();
			list.addRow(new CatRealmConfigUi.PairRow(this.syncNowBtn, this.clearEmojiCacheBtn));
		}

		private CatRealmSyncConfig buildEffectiveConfig() {
			CatRealmSyncConfig effective = CatRealmSyncConfig.get().copy();
			effective.specialSync = this.specialDraft.copy();
			effective.emojiSync = this.emojiDraft.copy();
			return effective;
		}

		private void handleSyncNow(CatRealmConfigRegistry.ConfigScreenHost host) {
			if (!SyncGatewayBridge.isGatewayReady()) {
				host.setFeedback(Component.translatable("gui.catrealm-core.config.feedback.not_connected")
						.withStyle(ChatFormatting.RED));
				return;
			}
			if (SyncGatewayBridge.requestConfiguredSections(buildEffectiveConfig())) {
				host.setFeedback(Component.translatable("gui.catrealm-sync.config.feedback.sync_requested")
						.withStyle(ChatFormatting.GREEN));
			} else {
				host.setFeedback(Component.translatable("gui.catrealm-core.config.feedback.sync_nothing")
						.withStyle(ChatFormatting.YELLOW));
			}
		}

		private void handleClearEmojiCache(CatRealmConfigRegistry.ConfigScreenHost host) {
			if (SyncGatewayBridge.isEmojisSkipped()) {
				host.setFeedback(Component.translatable(
						"gui.catrealm-sync.config.feedback.emoji_cache_cleared",
						0
				).withStyle(ChatFormatting.GREEN));
				return;
			}
			if (this.clearEmojiCacheBtn != null) {
				this.clearEmojiCacheBtn.active = false;
			}
			EmojiImageCache.get().clearAllCachesAsync(deleted -> {
				if (this.clearEmojiCacheBtn != null) {
					this.clearEmojiCacheBtn.active = !SyncGatewayBridge.isEmojisSkipped();
				}
				host.setFeedback(Component.translatable(
						"gui.catrealm-sync.config.feedback.emoji_cache_cleared",
						deleted
				).withStyle(ChatFormatting.GREEN));
			});
		}

		@Override
		public void refreshWidgetStates() {
			boolean itemsSkipped = SyncGatewayBridge.isItemsSkipped();
			boolean emojisSkipped = SyncGatewayBridge.isEmojisSkipped();
			boolean specialActive = !itemsSkipped && this.specialDraft.enabled;
			boolean emojiActive = !emojisSkipped && this.emojiDraft.enabled;

			if (this.specialEnabledBtn != null) {
				this.specialEnabledBtn.active = !itemsSkipped;
			}
			if (this.addCatRealmTabsBtn != null) {
				this.addCatRealmTabsBtn.active = specialActive;
			}
			if (this.addToVanillaTabsBtn != null) {
				this.addToVanillaTabsBtn.active = specialActive;
			}
			if (this.emojiEnabledBtn != null) {
				this.emojiEnabledBtn.active = !emojisSkipped;
			}
			if (this.animateGifBtn != null) {
				this.animateGifBtn.active = emojiActive;
			}
			if (this.keepPrefixBtn != null) {
				this.keepPrefixBtn.active = emojiActive;
			}
			if (this.closeChatBtn != null) {
				this.closeChatBtn.active = emojiActive;
			}
			if (this.maxRecentSlider != null) {
				this.maxRecentSlider.active = emojiActive;
			}
			if (this.splitIntervalSlider != null) {
				this.splitIntervalSlider.active = emojiActive;
			}
			if (this.syncNowBtn != null) {
				this.syncNowBtn.active = SyncGatewayBridge.isGatewayReady()
						&& SyncGatewayBridge.hasAnyConfiguredSection(buildEffectiveConfig());
			}
			if (this.clearEmojiCacheBtn != null) {
				this.clearEmojiCacheBtn.active = !emojisSkipped;
			}
		}

		@Override
		public void resetToDefaults() {
			this.specialDraft = new CatRealmSyncConfig.SpecialSyncConfig();
			this.emojiDraft = new CatRealmSyncConfig.EmojiSyncConfig();
		}

		@Override
		public void saveAndApply() {
			CatRealmSyncConfig next = CatRealmSyncConfig.get().copy();
			next.specialSync = this.specialDraft.copy();
			next.emojiSync = this.emojiDraft.copy();
			CatRealmSyncConfig.applyAndSave(next);
		}
	}

	private static final class JadeRadarSession implements CatRealmConfigRegistry.ConfigTabSession {
		private CatRealmSyncConfig.MobHudConfig mobHudDraft = CatRealmSyncConfig.get().mobHud.copy();
		private CatRealmSyncConfig.XaeroRadarConfig xaeroDraft = CatRealmSyncConfig.get().xaeroRadar.copy();

		private @Nullable CycleButton<Boolean> mobHudEnabledBtn;
		private @Nullable CycleButton<Boolean> mobHudBlocksBtn;
		private CatRealmConfigUi.@Nullable IntSlider mobHudRefreshSlider;
		private @Nullable CycleButton<Boolean> xaeroEnabledBtn;
		private @Nullable CycleButton<Boolean> xaeroShowFurnitureBtn;
		private @Nullable CycleButton<Boolean> xaeroShowManaBallsBtn;
		private @Nullable CycleButton<Boolean> xaeroShowMagicCirclesBtn;
		private @Nullable CycleButton<Boolean> xaeroShowMagicEntitiesBtn;
		private @Nullable CycleButton<Boolean> xaeroShowMagicSummonsBtn;

		@Override
		public void populate(CatRealmConfigUi.ConfigList list, CatRealmConfigRegistry.ConfigScreenHost host) {
			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-sync.config.section.mob_hud")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			if (ModCompat.shouldSkipMobHud()) {
				String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getMobHudConflictModId())
						? "gui.catrealm-sync.config.locked.mob_hud_mycompass"
						: "gui.catrealm-sync.config.locked.mob_hud_special_sync";
				list.addRow(CatRealmConfigUi.headerEntry(host.font(),
						Component.translatable(lockKey).withStyle(ChatFormatting.YELLOW)));
			}

			this.mobHudEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.mob_hud.enabled",
					"gui.catrealm-sync.config.mob_hud.enabled.tooltip",
					this.mobHudDraft.enabled,
					val -> {
						this.mobHudDraft.enabled = val;
						host.refreshAll();
					}
			);
			this.mobHudBlocksBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.mob_hud.custom_blocks",
					"gui.catrealm-sync.config.mob_hud.custom_blocks.tooltip",
					this.mobHudDraft.customBlocks,
					val -> this.mobHudDraft.customBlocks = val
			);
			this.mobHudRefreshSlider = new CatRealmConfigUi.IntSlider(
					CatRealmConfigUi.HALF_WIDTH,
					500,
					5000,
					100,
					this.mobHudDraft.refreshIntervalMs,
					val -> Component.translatable("gui.catrealm-sync.config.mob_hud.refresh_interval", val),
					val -> this.mobHudDraft.refreshIntervalMs = val
			);
			this.mobHudRefreshSlider.setTooltip(Tooltip.create(
					Component.translatable("gui.catrealm-sync.config.mob_hud.refresh_interval.tooltip")));

			list.addRow(new CatRealmConfigUi.PairRow(this.mobHudEnabledBtn, this.mobHudBlocksBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.mobHudRefreshSlider, null));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-sync.config.section.xaero_radar")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			if (!ModCompat.isXaeroMinimapLoaded()) {
				list.addRow(CatRealmConfigUi.headerEntry(host.font(),
						Component.translatable("gui.catrealm-sync.config.locked.xaero_missing")
								.withStyle(ChatFormatting.YELLOW)));
			}

			this.xaeroEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.enabled",
					"gui.catrealm-sync.config.xaero.enabled.tooltip",
					this.xaeroDraft.enabled,
					val -> {
						this.xaeroDraft.enabled = val;
						host.refreshAll();
					}
			);
			this.xaeroShowFurnitureBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.show_furniture",
					"gui.catrealm-sync.config.xaero.show_furniture.tooltip",
					this.xaeroDraft.showFurniture,
					val -> this.xaeroDraft.showFurniture = val
			);
			this.xaeroShowManaBallsBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.show_mana_balls",
					"gui.catrealm-sync.config.xaero.show_mana_balls.tooltip",
					this.xaeroDraft.showManaBalls,
					val -> this.xaeroDraft.showManaBalls = val
			);
			this.xaeroShowMagicCirclesBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.show_magic_circles",
					"gui.catrealm-sync.config.xaero.show_magic_circles.tooltip",
					this.xaeroDraft.showMagicCircles,
					val -> this.xaeroDraft.showMagicCircles = val
			);
			this.xaeroShowMagicEntitiesBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.show_magic_entities",
					"gui.catrealm-sync.config.xaero.show_magic_entities.tooltip",
					this.xaeroDraft.showMagicEntities,
					val -> this.xaeroDraft.showMagicEntities = val
			);
			this.xaeroShowMagicSummonsBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-sync.config.xaero.show_magic_summons",
					"gui.catrealm-sync.config.xaero.show_magic_summons.tooltip",
					this.xaeroDraft.showMagicSummons,
					val -> this.xaeroDraft.showMagicSummons = val
			);

			list.addRow(new CatRealmConfigUi.PairRow(this.xaeroEnabledBtn, this.xaeroShowFurnitureBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.xaeroShowManaBallsBtn, this.xaeroShowMagicCirclesBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.xaeroShowMagicEntitiesBtn, this.xaeroShowMagicSummonsBtn));
		}

		@Override
		public void refreshWidgetStates() {
			boolean mobHudSkipped = ModCompat.shouldSkipMobHud();
			boolean mobHudActive = !mobHudSkipped && this.mobHudDraft.enabled;
			if (this.mobHudEnabledBtn != null) {
				this.mobHudEnabledBtn.active = !mobHudSkipped;
			}
			if (this.mobHudBlocksBtn != null) {
				this.mobHudBlocksBtn.active = mobHudActive;
			}
			if (this.mobHudRefreshSlider != null) {
				this.mobHudRefreshSlider.active = mobHudActive;
			}
			boolean xaeroLoaded = ModCompat.isXaeroMinimapLoaded();
			if (this.xaeroEnabledBtn != null) {
				this.xaeroEnabledBtn.active = xaeroLoaded;
			}
			if (this.xaeroShowFurnitureBtn != null) {
				this.xaeroShowFurnitureBtn.active = xaeroLoaded && this.xaeroDraft.enabled;
			}
			if (this.xaeroShowManaBallsBtn != null) {
				this.xaeroShowManaBallsBtn.active = xaeroLoaded && this.xaeroDraft.enabled;
			}
			if (this.xaeroShowMagicCirclesBtn != null) {
				this.xaeroShowMagicCirclesBtn.active = xaeroLoaded && this.xaeroDraft.enabled;
			}
			if (this.xaeroShowMagicEntitiesBtn != null) {
				this.xaeroShowMagicEntitiesBtn.active = xaeroLoaded && this.xaeroDraft.enabled;
			}
			if (this.xaeroShowMagicSummonsBtn != null) {
				this.xaeroShowMagicSummonsBtn.active = xaeroLoaded && this.xaeroDraft.enabled;
			}
		}

		@Override
		public void resetToDefaults() {
			this.mobHudDraft = new CatRealmSyncConfig.MobHudConfig();
			this.xaeroDraft = new CatRealmSyncConfig.XaeroRadarConfig();
		}

		@Override
		public void saveAndApply() {
			CatRealmSyncConfig next = CatRealmSyncConfig.get().copy();
			next.mobHud = this.mobHudDraft.copy();
			next.xaeroRadar = this.xaeroDraft.copy();
			CatRealmSyncConfig.applyAndSave(next);
		}
	}
}
