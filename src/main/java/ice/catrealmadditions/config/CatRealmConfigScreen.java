package ice.catrealmadditions.config;

import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmadditions.chat.PlayerFaceCache;
import ice.catrealmadditions.compat.ModCompat;
import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import ice.catrealmadditions.wiki.WikiDataManager;
import ice.catrealmadditions.wiki.WikiPonderController;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * Native Minecraft configuration screen for CatRealm Additions (Mod Menu, keybind, and /cradd config).
 */
public final class CatRealmConfigScreen extends Screen {
	private static final int ROW_WIDTH = 310;
	private static final int COLUMN_GAP = 10;
	private static final int HALF_WIDTH = (ROW_WIDTH - COLUMN_GAP) / 2;
	private static final int ROW_HEIGHT = 25;
	private static final int FOOTER_HEIGHT = 46;

	private final @Nullable Screen parent;
	private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, 24, FOOTER_HEIGHT);
	private CatRealmConfig draft;
	private int selectedTabIndex = 0;
	private Component feedbackMessage = Component.empty();

	private @Nullable TabManager tabManager;
	private @Nullable MenuTabBar tabNavigationBar;
	private @Nullable CycleButton<Boolean> specialEnabledBtn;
	private @Nullable CycleButton<Boolean> addCatRealmTabsBtn;
	private @Nullable CycleButton<Boolean> addToVanillaTabsBtn;
	private @Nullable CycleButton<Boolean> emojiEnabledBtn;
	private @Nullable CycleButton<Boolean> animateGifBtn;
	private @Nullable CycleButton<Boolean> keepPrefixBtn;
	private @Nullable CycleButton<Boolean> closeChatBtn;
	private @Nullable IntSlider maxRecentSlider;
	private @Nullable IntSlider splitIntervalSlider;
	private @Nullable CycleButton<Boolean> chatLinksEnabledBtn;
	private @Nullable CycleButton<Boolean> chatCommandLinksBtn;
	private @Nullable CycleButton<Boolean> chatSkipCommandConfirmBtn;
	private @Nullable CycleButton<Boolean> chatWebLinksBtn;
	private @Nullable CycleButton<Boolean> chatPlayerLinksBtn;
	private @Nullable CycleButton<Boolean> chatPlayerUuidBtn;
	private @Nullable CycleButton<Boolean> chatPlayerHeadsBtn;
	private @Nullable CycleButton<Boolean> chatMailLinksBtn;
	private @Nullable CycleButton<Boolean> chatWhisperReplyBtn;
	private @Nullable CycleButton<Boolean> guiMailComposeSplitClickBtn;
	private @Nullable CycleButton<Boolean> mobHudEnabledBtn;
	private @Nullable CycleButton<Boolean> mobHudBlocksBtn;
	private @Nullable IntSlider mobHudRefreshSlider;
	private @Nullable CycleButton<Boolean> xaeroEnabledBtn;
	private @Nullable CycleButton<Boolean> xaeroShowFurnitureBtn;
	private @Nullable CycleButton<Boolean> xaeroShowManaBallsBtn;
	private @Nullable CycleButton<Boolean> xaeroShowMagicCirclesBtn;
	private @Nullable CycleButton<Boolean> xaeroShowMagicEntitiesBtn;
	private @Nullable CycleButton<Boolean> xaeroShowMagicSummonsBtn;
	private @Nullable CycleButton<Boolean> wikiEnabledBtn;
	private @Nullable CycleButton<Boolean> wikiPlayPreviewBtn;
	private @Nullable CycleButton<Boolean> wikiSkipAnimBtn;
	private @Nullable Button wikiPonderKeyBtn;
	private InputConstants.Key draftPonderKey;
	private boolean capturingPonderKey;
	private @Nullable Button syncNowBtn;
	private @Nullable Button clearCacheBtn;
	private @Nullable StringWidget actionFeedbackLabel;

	public CatRealmConfigScreen(@Nullable Screen parent) {
		super(Component.translatable("gui.catrealm-additions.config.title"));
		this.parent = parent;
		this.draft = CatRealmConfig.get().copy();
		this.draftPonderKey = WikiPonderController.getPonderKey();
	}

	@Override
	protected void init() {
		this.layout = new HeaderAndFooterLayout(this, 24, FOOTER_HEIGHT);

		ConfigListTab syncTab = new ConfigListTab(new ConfigList(this.minecraft, this.width, this.layout));
		ConfigListTab chatTab = new ConfigListTab(new ConfigList(this.minecraft, this.width, this.layout));
		ConfigListTab jadeTab = new ConfigListTab(new ConfigList(this.minecraft, this.width, this.layout));
		List<Tab> tabs = List.of(syncTab, chatTab, jadeTab);

		populateSyncTab(syncTab.list());
		populateChatTab(chatTab.list());
		populateJadeTab(jadeTab.list());

		this.tabManager = new TabManager(
				this::addRenderableWidget,
				this::removeWidget,
				tab -> {
					int index = tabs.indexOf(tab);
					if (index >= 0) {
						this.selectedTabIndex = index;
					}
				},
				ignored -> {}
		);

		this.tabNavigationBar = MenuTabBar.builder(this.tabManager, this.width)
				.addTab(Component.translatable("gui.catrealm-additions.config.tab.sync"), syncTab)
				.addTab(Component.translatable("gui.catrealm-additions.config.tab.chat"), chatTab)
				.addTab(Component.translatable("gui.catrealm-additions.config.tab.jade"), jadeTab)
				.build();
		this.addRenderableWidget(this.tabNavigationBar);

		LinearLayout footer = this.layout.addToFooter(LinearLayout.vertical().spacing(4));
		footer.defaultCellSetting().alignHorizontallyCenter();
		this.actionFeedbackLabel = new StringWidget(this.feedbackMessage, this.font)
				.setMaxWidth(Math.max(ROW_WIDTH, this.width - 20));
		footer.addChild(this.actionFeedbackLabel);

		LinearLayout buttons = footer.addChild(LinearLayout.horizontal().spacing(8));
		buttons.addChild(Button.builder(
				Component.translatable("gui.catrealm-additions.config.reset"),
				btn -> resetToDefaults()
		).width(96).build());
		buttons.addChild(Button.builder(
				CommonComponents.GUI_CANCEL,
				btn -> onClose()
		).width(96).build());
		buttons.addChild(Button.builder(
				Component.translatable("gui.catrealm-additions.config.save"),
				btn -> saveAndClose()
		).width(102).build());

		this.layout.visitWidgets(this::addRenderableWidget);
		this.tabNavigationBar.selectTab(Math.clamp(this.selectedTabIndex, 0, tabs.size() - 1), false);
		repositionElements();
		refreshWidgetStates();
	}

	@Override
	protected void repositionElements() {
		if (this.tabNavigationBar == null || this.tabManager == null) {
			return;
		}
		this.tabNavigationBar.arrangeElements(this.width);
		int tabBottom = this.tabNavigationBar.getRectangle().bottom();
		ScreenRectangle tabArea = new ScreenRectangle(
				0,
				tabBottom,
				this.width,
				Math.max(0, this.height - this.layout.getFooterHeight() - tabBottom)
		);
		this.tabManager.setTabArea(tabArea);
		if (this.actionFeedbackLabel != null) {
			this.actionFeedbackLabel.setMaxWidth(Math.max(ROW_WIDTH, this.width - 20));
		}
		this.layout.setHeaderHeight(tabBottom);
		this.layout.arrangeElements();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.capturingPonderKey) {
			if (!event.isEscape()) {
				InputConstants.Key pressed = InputConstants.getKey(event);
				if (pressed.getType() == InputConstants.Type.KEYBOARD) {
					this.draftPonderKey = pressed;
				}
			}
			this.capturingPonderKey = false;
			updatePonderKeyButtonLabel();
			return true;
		}
		if (this.tabNavigationBar != null && this.tabNavigationBar.keyPressed(event)) {
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	protected void extractMenuBackground(GuiGraphicsExtractor guiGraphics) {
		guiGraphics.blit(
				GuiPipeline.TEXTURED,
				CreateWorldScreen.TAB_HEADER_BACKGROUND,
				0,
				0,
				0.0F,
				0.0F,
				this.width,
				this.layout.getHeaderHeight(),
				16,
				16
		);
		this.extractMenuBackground(guiGraphics, 0, this.layout.getHeaderHeight(), this.width, this.height);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	private void populateSyncTab(ConfigList list) {
		boolean itemsSkipped = CatRealmGatewayBridge.isItemsSkipped();
		boolean emojisSkipped = CatRealmGatewayBridge.isEmojisSkipped();

		// Section 1: SpecialSync
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.special_sync")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (itemsSkipped) {
			String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getSpecialSyncConflictModId())
					? "gui.catrealm-additions.config.locked.special_sync_mycompass"
					: "gui.catrealm-additions.config.locked.special_sync";
			list.addRow(headerEntry(Component.translatable(lockKey)
					.withStyle(ChatFormatting.YELLOW)));
		}

		this.specialEnabledBtn = toggle(
				"gui.catrealm-additions.config.special.enabled",
				"gui.catrealm-additions.config.special.enabled.tooltip",
				this.draft.specialSync.enabled,
				val -> {
					this.draft.specialSync.enabled = val;
					refreshWidgetStates();
				}
		);
		this.addCatRealmTabsBtn = toggle(
				"gui.catrealm-additions.config.special.catrealm_tabs",
				"gui.catrealm-additions.config.special.catrealm_tabs.tooltip",
				this.draft.specialSync.addCatRealmTabs,
				val -> this.draft.specialSync.addCatRealmTabs = val
		);
		this.addToVanillaTabsBtn = toggle(
				"gui.catrealm-additions.config.special.vanilla_tabs",
				"gui.catrealm-additions.config.special.vanilla_tabs.tooltip",
				this.draft.specialSync.addToVanillaTabs,
				val -> this.draft.specialSync.addToVanillaTabs = val
		);

		list.addRow(new PairRow(this.specialEnabledBtn, this.addCatRealmTabsBtn));
		list.addRow(new PairRow(this.addToVanillaTabsBtn, null));

		// Section 2: EmojiSync
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.emoji_sync")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (emojisSkipped) {
			String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getEmojiSyncConflictModId())
					? "gui.catrealm-additions.config.locked.emoji_sync_mycompass"
					: "gui.catrealm-additions.config.locked.emoji_sync";
			list.addRow(headerEntry(Component.translatable(lockKey)
					.withStyle(ChatFormatting.YELLOW)));
		}

		this.emojiEnabledBtn = toggle(
				"gui.catrealm-additions.config.emoji.enabled",
				"gui.catrealm-additions.config.emoji.enabled.tooltip",
				this.draft.emojiSync.enabled,
				val -> {
					this.draft.emojiSync.enabled = val;
					refreshWidgetStates();
				}
		);
		this.animateGifBtn = toggle(
				"gui.catrealm-additions.config.emoji.animate_gif",
				"gui.catrealm-additions.config.emoji.animate_gif.tooltip",
				this.draft.emojiSync.animateGifOnHover,
				val -> this.draft.emojiSync.animateGifOnHover = val
		);
		this.keepPrefixBtn = toggle(
				"gui.catrealm-additions.config.emoji.keep_prefix",
				"gui.catrealm-additions.config.emoji.keep_prefix.tooltip",
				this.draft.emojiSync.keepChannelPrefix,
				val -> this.draft.emojiSync.keepChannelPrefix = val
		);
		this.closeChatBtn = toggle(
				"gui.catrealm-additions.config.emoji.close_chat",
				"gui.catrealm-additions.config.emoji.close_chat.tooltip",
				this.draft.emojiSync.closeChatAfterSend,
				val -> this.draft.emojiSync.closeChatAfterSend = val
		);
		this.maxRecentSlider = new IntSlider(
				HALF_WIDTH,
				0,
				128,
				1,
				this.draft.emojiSync.maxRecentEmojis,
				val -> val == 0
						? Component.translatable("gui.catrealm-additions.config.emoji.max_recent.off")
						: Component.translatable("gui.catrealm-additions.config.emoji.max_recent", val),
				val -> this.draft.emojiSync.maxRecentEmojis = val
		);
		this.maxRecentSlider.setTooltip(Tooltip.create(
				Component.translatable("gui.catrealm-additions.config.emoji.max_recent.tooltip")));

		this.splitIntervalSlider = new IntSlider(
				HALF_WIDTH,
				0,
				10000,
				50,
				this.draft.emojiSync.splitSendIntervalMs,
				val -> Component.translatable("gui.catrealm-additions.config.emoji.split_interval", val),
				val -> this.draft.emojiSync.splitSendIntervalMs = val
		);
		this.splitIntervalSlider.setTooltip(Tooltip.create(
				Component.translatable("gui.catrealm-additions.config.emoji.split_interval.tooltip")));

		list.addRow(new PairRow(this.emojiEnabledBtn, this.animateGifBtn));
		list.addRow(new PairRow(this.keepPrefixBtn, this.closeChatBtn));
		list.addRow(new PairRow(this.maxRecentSlider, this.splitIntervalSlider));

		// Section 3: CatRealm Wiki
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.wiki")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

		this.wikiEnabledBtn = toggle(
				"gui.catrealm-additions.config.wiki.enabled",
				"gui.catrealm-additions.config.wiki.enabled.tooltip",
				this.draft.wiki.enabled,
				val -> {
					this.draft.wiki.enabled = val;
					refreshWidgetStates();
				}
		);
		this.wikiPlayPreviewBtn = toggle(
				"gui.catrealm-additions.config.wiki.play_preview",
				"gui.catrealm-additions.config.wiki.play_preview.tooltip",
				this.draft.wiki.playSkillPreview,
				val -> this.draft.wiki.playSkillPreview = val
		);
		this.wikiSkipAnimBtn = toggle(
				"gui.catrealm-additions.config.wiki.skip_animation",
				"gui.catrealm-additions.config.wiki.skip_animation.tooltip",
				this.draft.wiki.skipPonderAnimation,
				val -> this.draft.wiki.skipPonderAnimation = val
		);
		this.wikiPonderKeyBtn = Button.builder(
						ponderKeyButtonLabel(),
						btn -> {
							this.capturingPonderKey = !this.capturingPonderKey;
							updatePonderKeyButtonLabel();
						}
				)
				.width(HALF_WIDTH)
				.tooltip(Tooltip.create(Component.translatable("gui.catrealm-additions.config.wiki.ponder_key.tooltip")))
				.build();
		list.addRow(new PairRow(this.wikiEnabledBtn, this.wikiPlayPreviewBtn));
		list.addRow(new PairRow(this.wikiSkipAnimBtn, this.wikiPonderKeyBtn));

		// Section 4: Maintenance
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.maintenance")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

		this.syncNowBtn = Button.builder(
						Component.translatable("gui.catrealm-additions.config.action.sync"),
						btn -> handleSyncNow()
				)
				.width(HALF_WIDTH)
				.tooltip(Tooltip.create(Component.translatable("gui.catrealm-additions.config.action.sync.tooltip")))
				.build();

		this.clearCacheBtn = Button.builder(
						Component.translatable("gui.catrealm-additions.config.action.clear_cache"),
						btn -> handleClearCache()
				)
				.width(HALF_WIDTH)
				.tooltip(Tooltip.create(Component.translatable("gui.catrealm-additions.config.action.clear_cache.tooltip")))
				.build();

		list.addRow(new PairRow(this.syncNowBtn, this.clearCacheBtn));
	}

	private void populateChatTab(ConfigList list) {
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.chat_links")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (ModCompat.shouldSkipWhisperReply() || ModCompat.shouldSkipMailLinks()) {
			list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.locked.whisper_reply_mycompass")
					.withStyle(ChatFormatting.YELLOW)));
		}

		this.chatLinksEnabledBtn = toggle(
				"gui.catrealm-additions.config.chat_links.enabled",
				"gui.catrealm-additions.config.chat_links.enabled.tooltip",
				this.draft.chatLinks.enabled,
				val -> {
					this.draft.chatLinks.enabled = val;
					refreshWidgetStates();
				}
		);
		this.chatCommandLinksBtn = toggle(
				"gui.catrealm-additions.config.chat_links.commands",
				"gui.catrealm-additions.config.chat_links.commands.tooltip",
				this.draft.chatLinks.commandLinks,
				val -> {
					this.draft.chatLinks.commandLinks = val;
					refreshWidgetStates();
				}
		);
		this.chatSkipCommandConfirmBtn = toggle(
				"gui.catrealm-additions.config.chat_links.skip_command_confirm",
				"gui.catrealm-additions.config.chat_links.skip_command_confirm.tooltip",
				this.draft.chatLinks.skipCommandConfirm,
				val -> this.draft.chatLinks.skipCommandConfirm = val
		);
		this.chatPlayerLinksBtn = toggle(
				"gui.catrealm-additions.config.chat_links.players",
				"gui.catrealm-additions.config.chat_links.players.tooltip",
				this.draft.chatLinks.playerLinks,
				val -> {
					this.draft.chatLinks.playerLinks = val;
					refreshWidgetStates();
				}
		);
		this.chatPlayerUuidBtn = toggle(
				"gui.catrealm-additions.config.chat_links.player_uuid",
				"gui.catrealm-additions.config.chat_links.player_uuid.tooltip",
				this.draft.chatLinks.showPlayerUuid,
				val -> this.draft.chatLinks.showPlayerUuid = val
		);
		this.chatMailLinksBtn = toggle(
				"gui.catrealm-additions.config.chat_links.mail",
				"gui.catrealm-additions.config.chat_links.mail.tooltip",
				this.draft.chatLinks.mailLinks,
				val -> this.draft.chatLinks.mailLinks = val
		);
		this.chatWhisperReplyBtn = toggle(
				"gui.catrealm-additions.config.chat_links.whisper_reply",
				"gui.catrealm-additions.config.chat_links.whisper_reply.tooltip",
				this.draft.chatLinks.whisperReply,
				val -> this.draft.chatLinks.whisperReply = val
		);
		this.chatPlayerHeadsBtn = toggle(
				"gui.catrealm-additions.config.chat_links.player_heads",
				"gui.catrealm-additions.config.chat_links.player_heads.tooltip",
				this.draft.chatLinks.showPlayerHeads,
				val -> this.draft.chatLinks.showPlayerHeads = val
		);
		this.chatWebLinksBtn = toggle(
				"gui.catrealm-additions.config.chat_links.web_links",
				"gui.catrealm-additions.config.chat_links.web_links.tooltip",
				this.draft.chatLinks.webLinks,
				val -> this.draft.chatLinks.webLinks = val
		);

		list.addRow(new PairRow(this.chatLinksEnabledBtn, this.chatCommandLinksBtn));
		list.addRow(new PairRow(this.chatSkipCommandConfirmBtn, this.chatWebLinksBtn));
		list.addRow(new PairRow(this.chatPlayerLinksBtn, this.chatPlayerUuidBtn));
		list.addRow(new PairRow(this.chatMailLinksBtn, this.chatWhisperReplyBtn));
		list.addRow(new PairRow(this.chatPlayerHeadsBtn, null));

		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.gui")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		this.guiMailComposeSplitClickBtn = toggle(
				"gui.catrealm-additions.config.gui.mail_compose_split_click",
				"gui.catrealm-additions.config.gui.mail_compose_split_click.tooltip",
				this.draft.gui.mailComposeSplitClick,
				val -> this.draft.gui.mailComposeSplitClick = val
		);
		list.addRow(new PairRow(this.guiMailComposeSplitClickBtn, null));
	}

	private void populateJadeTab(ConfigList list) {
		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.mob_hud")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (ModCompat.shouldSkipMobHud()) {
			String lockKey = ModCompat.MYCOMPASS_MOD_ID.equals(ModCompat.getMobHudConflictModId())
					? "gui.catrealm-additions.config.locked.mob_hud_mycompass"
					: "gui.catrealm-additions.config.locked.mob_hud_special_sync";
			list.addRow(headerEntry(Component.translatable(lockKey)
					.withStyle(ChatFormatting.YELLOW)));
		}

		this.mobHudEnabledBtn = toggle(
				"gui.catrealm-additions.config.mob_hud.enabled",
				"gui.catrealm-additions.config.mob_hud.enabled.tooltip",
				this.draft.mobHud.enabled,
				val -> {
					this.draft.mobHud.enabled = val;
					refreshWidgetStates();
				}
		);
		this.mobHudBlocksBtn = toggle(
				"gui.catrealm-additions.config.mob_hud.custom_blocks",
				"gui.catrealm-additions.config.mob_hud.custom_blocks.tooltip",
				this.draft.mobHud.customBlocks,
				val -> this.draft.mobHud.customBlocks = val
		);
		this.mobHudRefreshSlider = new IntSlider(
				HALF_WIDTH,
				500,
				5000,
				100,
				this.draft.mobHud.refreshIntervalMs,
				val -> Component.translatable("gui.catrealm-additions.config.mob_hud.refresh_interval", val),
				val -> this.draft.mobHud.refreshIntervalMs = val
		);
		this.mobHudRefreshSlider.setTooltip(Tooltip.create(
				Component.translatable("gui.catrealm-additions.config.mob_hud.refresh_interval.tooltip")));

		list.addRow(new PairRow(this.mobHudEnabledBtn, this.mobHudBlocksBtn));
		list.addRow(new PairRow(this.mobHudRefreshSlider, null));

		list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.xaero_radar")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (!ModCompat.isXaeroMinimapLoaded()) {
			list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.locked.xaero_missing")
					.withStyle(ChatFormatting.YELLOW)));
		}

		this.xaeroEnabledBtn = toggle(
				"gui.catrealm-additions.config.xaero.enabled",
				"gui.catrealm-additions.config.xaero.enabled.tooltip",
				this.draft.xaeroRadar.enabled,
				val -> {
					this.draft.xaeroRadar.enabled = val;
					refreshWidgetStates();
				}
		);
		this.xaeroShowFurnitureBtn = toggle(
				"gui.catrealm-additions.config.xaero.show_furniture",
				"gui.catrealm-additions.config.xaero.show_furniture.tooltip",
				this.draft.xaeroRadar.showFurniture,
				val -> this.draft.xaeroRadar.showFurniture = val
		);
		this.xaeroShowManaBallsBtn = toggle(
				"gui.catrealm-additions.config.xaero.show_mana_balls",
				"gui.catrealm-additions.config.xaero.show_mana_balls.tooltip",
				this.draft.xaeroRadar.showManaBalls,
				val -> this.draft.xaeroRadar.showManaBalls = val
		);
		this.xaeroShowMagicCirclesBtn = toggle(
				"gui.catrealm-additions.config.xaero.show_magic_circles",
				"gui.catrealm-additions.config.xaero.show_magic_circles.tooltip",
				this.draft.xaeroRadar.showMagicCircles,
				val -> this.draft.xaeroRadar.showMagicCircles = val
		);
		this.xaeroShowMagicEntitiesBtn = toggle(
				"gui.catrealm-additions.config.xaero.show_magic_entities",
				"gui.catrealm-additions.config.xaero.show_magic_entities.tooltip",
				this.draft.xaeroRadar.showMagicEntities,
				val -> this.draft.xaeroRadar.showMagicEntities = val
		);
		this.xaeroShowMagicSummonsBtn = toggle(
				"gui.catrealm-additions.config.xaero.show_magic_summons",
				"gui.catrealm-additions.config.xaero.show_magic_summons.tooltip",
				this.draft.xaeroRadar.showMagicSummons,
				val -> this.draft.xaeroRadar.showMagicSummons = val
		);

		list.addRow(new PairRow(this.xaeroEnabledBtn, this.xaeroShowFurnitureBtn));
		list.addRow(new PairRow(this.xaeroShowManaBallsBtn, this.xaeroShowMagicCirclesBtn));
		list.addRow(new PairRow(this.xaeroShowMagicEntitiesBtn, this.xaeroShowMagicSummonsBtn));
	}

	private CycleButton<Boolean> toggle(
			String labelKey,
			String tooltipKey,
			boolean initialValue,
			Consumer<Boolean> onChange
	) {
		Tooltip tooltip = Tooltip.create(Component.translatable(tooltipKey));
		return CycleButton.onOffBuilder(initialValue)
				.withTooltip(ignored -> tooltip)
				.create(0, 0, HALF_WIDTH, 20, Component.translatable(labelKey), (btn, val) -> onChange.accept(val));
	}

	private FullWidthRow headerEntry(Component text) {
		return new FullWidthRow(new StringWidget(ROW_WIDTH, 20, text, this.font));
	}

	private void refreshWidgetStates() {
		boolean itemsSkipped = CatRealmGatewayBridge.isItemsSkipped();
		boolean emojisSkipped = CatRealmGatewayBridge.isEmojisSkipped();
		boolean whisperSkipped = ModCompat.shouldSkipWhisperReply();
		boolean mailSkipped = ModCompat.shouldSkipMailLinks();
		boolean mobHudSkipped = ModCompat.shouldSkipMobHud();
		boolean blocksSkipped = CatRealmGatewayBridge.isBlocksSkipped() || mobHudSkipped;
		boolean specialActive = !itemsSkipped && this.draft.specialSync.enabled;
		boolean emojiActive = !emojisSkipped && this.draft.emojiSync.enabled;
		boolean chatLinksActive = this.draft.chatLinks.enabled;
		boolean mobHudActive = !mobHudSkipped && this.draft.mobHud.enabled;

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

		if (this.chatCommandLinksBtn != null) {
			this.chatCommandLinksBtn.active = chatLinksActive;
		}
		if (this.chatSkipCommandConfirmBtn != null) {
			this.chatSkipCommandConfirmBtn.active = chatLinksActive && this.draft.chatLinks.commandLinks;
		}
		if (this.chatPlayerLinksBtn != null) {
			this.chatPlayerLinksBtn.active = chatLinksActive;
		}
		if (this.chatPlayerUuidBtn != null) {
			this.chatPlayerUuidBtn.active = chatLinksActive && this.draft.chatLinks.playerLinks;
		}
		if (this.chatMailLinksBtn != null) {
			this.chatMailLinksBtn.active = chatLinksActive && !mailSkipped;
		}
		if (this.chatWhisperReplyBtn != null) {
			this.chatWhisperReplyBtn.active = chatLinksActive && !whisperSkipped;
		}
		if (this.chatPlayerHeadsBtn != null) {
			this.chatPlayerHeadsBtn.active = chatLinksActive;
		}
		if (this.chatWebLinksBtn != null) {
			this.chatWebLinksBtn.active = chatLinksActive;
		}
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
			this.xaeroShowFurnitureBtn.active = xaeroLoaded && this.draft.xaeroRadar.enabled;
		}
		if (this.xaeroShowManaBallsBtn != null) {
			this.xaeroShowManaBallsBtn.active = xaeroLoaded && this.draft.xaeroRadar.enabled;
		}
		if (this.xaeroShowMagicCirclesBtn != null) {
			this.xaeroShowMagicCirclesBtn.active = xaeroLoaded && this.draft.xaeroRadar.enabled;
		}
		if (this.xaeroShowMagicEntitiesBtn != null) {
			this.xaeroShowMagicEntitiesBtn.active = xaeroLoaded && this.draft.xaeroRadar.enabled;
		}
		if (this.xaeroShowMagicSummonsBtn != null) {
			this.xaeroShowMagicSummonsBtn.active = xaeroLoaded && this.draft.xaeroRadar.enabled;
		}
		if (this.wikiPlayPreviewBtn != null) {
			this.wikiPlayPreviewBtn.active = this.draft.wiki.enabled;
		}
		if (this.wikiSkipAnimBtn != null) {
			this.wikiSkipAnimBtn.active = this.draft.wiki.enabled;
		}
		if (this.wikiPonderKeyBtn != null) {
			this.wikiPonderKeyBtn.active = this.draft.wiki.enabled;
			if (!this.draft.wiki.enabled && this.capturingPonderKey) {
				this.capturingPonderKey = false;
				updatePonderKeyButtonLabel();
			}
		}

		if (this.syncNowBtn != null) {
			boolean canSyncGateway = CatRealmGatewayBridge.isGatewayReady()
					&& (CatRealmGatewayBridge.needsItemsSync(this.draft) || !emojisSkipped
					|| (!blocksSkipped && this.draft.mobHud.enabled && this.draft.mobHud.customBlocks));
			this.syncNowBtn.active = canSyncGateway || this.draft.wiki.enabled;
		}
		if (this.clearCacheBtn != null) {
			this.clearCacheBtn.active = !emojisSkipped || this.draft.wiki.enabled || this.draft.chatLinks.showPlayerHeads;
		}
	}

	private void handleSyncNow() {
		boolean wikiRequested = this.draft.wiki.enabled;
		if (wikiRequested) {
			WikiDataManager.get().refreshIndexAsync(true);
		}
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			setFeedback(Component.translatable(
					wikiRequested
							? "gui.catrealm-additions.config.feedback.sync_requested"
							: "gui.catrealm-additions.config.feedback.not_connected"
			).withStyle(wikiRequested ? ChatFormatting.GREEN : ChatFormatting.RED));
			return;
		}
		if (CatRealmGatewayBridge.requestConfiguredSections() || wikiRequested) {
			setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.sync_requested")
					.withStyle(ChatFormatting.GREEN));
		} else {
			setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.sync_nothing")
					.withStyle(ChatFormatting.YELLOW));
		}
	}

	private void handleClearCache() {
		int deleted = (!CatRealmGatewayBridge.isEmojisSkipped() ? EmojiImageCache.get().clearAllCaches() : 0)
				+ WikiDataManager.get().clearCaches()
				+ PlayerFaceCache.get().clearAllCaches();
		setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.cache_cleared", deleted)
				.withStyle(ChatFormatting.GREEN));
	}

	private void setFeedback(Component message) {
		this.feedbackMessage = message;
		if (this.actionFeedbackLabel != null) {
			this.actionFeedbackLabel.setMessage(message);
			this.layout.arrangeElements();
		}
	}

	private void resetToDefaults() {
		this.draft = new CatRealmConfig();
		// Sound sliders live in vanilla Sound Options, so preserve current volumes on reset.
		this.draft.sound = CatRealmConfig.get().sound.copy();
		this.draftPonderKey = WikiPonderController.getDefaultPonderKey();
		this.capturingPonderKey = false;
		this.feedbackMessage = Component.translatable("gui.catrealm-additions.config.feedback.reset")
				.withStyle(ChatFormatting.YELLOW);
		this.rebuildWidgets();
	}

	private void saveAndClose() {
		this.capturingPonderKey = false;
		WikiPonderController.setPonderKey(this.draftPonderKey);
		CatRealmConfig.applyAndSave(this.draft);
		onClose();
	}

	private Component ponderKeyButtonLabel() {
		if (this.capturingPonderKey) {
			return Component.translatable("gui.catrealm-additions.config.wiki.ponder_key.listening")
					.withStyle(ChatFormatting.YELLOW);
		}
		return Component.translatable("gui.catrealm-additions.config.wiki.ponder_key", this.draftPonderKey.getDisplayName());
	}

	private void updatePonderKeyButtonLabel() {
		if (this.wikiPonderKeyBtn != null) {
			this.wikiPonderKeyBtn.setMessage(ponderKeyButtonLabel());
		}
	}

	private static final class ConfigListTab implements Tab {
		private final ConfigList list;
		private final FrameLayout layout = new FrameLayout();

		ConfigListTab(ConfigList list) {
			this.list = list;
			this.layout.addChild(list);
		}

		ConfigList list() {
			return this.list;
		}

		@Override
		public void visitChildren(Consumer<AbstractWidget> consumer) {
			consumer.accept(this.list);
		}

		@Override
		public void doLayout(ScreenRectangle rectangle) {
			this.list.updateSizeAndPosition(rectangle.width(), rectangle.height(), rectangle.top());
			this.list.setX(rectangle.left());
			this.layout.setPosition(rectangle.left(), rectangle.top());
			this.layout.setMinDimensions(rectangle.width(), rectangle.height());
			this.layout.arrangeElements();
		}

		@Override
		public Layout getLayout() {
			return this.layout;
		}
	}

	private static final class ConfigList extends ContainerObjectSelectionList<ConfigRow> {
		ConfigList(Minecraft minecraft, int width, HeaderAndFooterLayout layout) {
			super(minecraft, width, layout.getContentHeight(), layout.getHeaderHeight(), ROW_HEIGHT);
		}

		void addRow(ConfigRow row) {
			addEntry(row);
		}

		@Override
		public int getRowWidth() {
			return ROW_WIDTH;
		}

		@Override
		protected void extractListSeparators(GuiGraphicsExtractor guiGraphics) {
			guiGraphics.blit(
					GuiPipeline.TEXTURED,
					Screen.FOOTER_SEPARATOR,
					getX(),
					getBottom(),
					0.0F,
					0.0F,
					getWidth(),
					2,
					32,
					2
			);
		}
	}

	private abstract static class ConfigRow extends ContainerObjectSelectionList.Entry<ConfigRow> {
	}

	private static final class FullWidthRow extends ConfigRow {
		private final AbstractWidget widget;

		FullWidthRow(AbstractWidget widget) {
			this.widget = widget;
		}

		@Override
		public void extractContent(GuiGraphicsExtractor guiGraphics, boolean hovered) {
			this.widget.setX(getContentX());
			this.widget.setY(getContentY() + Math.max(0, (getContentHeight() - this.widget.getHeight()) / 2));
			this.widget.setWidth(getContentWidth());
			this.widget.extractRenderState(guiGraphics);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return List.of(this.widget);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return List.of(this.widget);
		}
	}

	private static final class PairRow extends ConfigRow {
		private final AbstractWidget left;
		private final @Nullable AbstractWidget right;
		private final List<AbstractWidget> widgets;

		PairRow(AbstractWidget left, @Nullable AbstractWidget right) {
			this.left = left;
			this.right = right;
			this.widgets = right != null ? List.of(left, right) : List.of(left);
		}

		@Override
		public void extractContent(GuiGraphicsExtractor guiGraphics, boolean hovered) {
			int x = getContentX();
			int y = getContentY();
			this.left.setX(x);
			this.left.setY(y);
			this.left.extractRenderState(guiGraphics);

			if (this.right != null) {
				this.right.setX(x + HALF_WIDTH + COLUMN_GAP);
				this.right.setY(y);
				this.right.extractRenderState(guiGraphics);
			}
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return this.widgets;
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return this.widgets;
		}
	}

	private static final class IntSlider extends AbstractSliderButton {
		private final int min;
		private final int max;
		private final int step;
		private final IntFunction<Component> labelFactory;
		private final IntConsumer onChange;
		private int currentValue;

		IntSlider(
				int width,
				int min,
				int max,
				int step,
				int initialValue,
				IntFunction<Component> labelFactory,
				IntConsumer onChange
		) {
			super(0, 0, width, 20, Component.empty(), normalize(initialValue, min, max));
			this.min = min;
			this.max = max;
			this.step = Math.max(1, step);
			this.labelFactory = labelFactory;
			this.onChange = onChange;
			this.currentValue = Math.clamp(initialValue, min, max);
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(this.labelFactory.apply(this.currentValue));
		}

		@Override
		protected void applyValue() {
			int raw = (int) Math.round(this.min + this.value * (this.max - this.min));
			int snapped = this.min + Math.round((float) (raw - this.min) / this.step) * this.step;
			this.currentValue = Math.clamp(snapped, this.min, this.max);
			this.onChange.accept(this.currentValue);
			updateMessage();
		}

		private static double normalize(int value, int min, int max) {
			if (max <= min) {
				return 0.0;
			}
			return (double) (Math.clamp(value, min, max) - min) / (double) (max - min);
		}
	}
}
