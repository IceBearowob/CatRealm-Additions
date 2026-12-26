package ice.catrealmadditions.config;

import ice.catrealmadditions.emoji.EmojiImageCache;
import ice.catrealmadditions.gateway.CatRealmGatewayBridge;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;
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

	private final @Nullable Screen parent;
	private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, 33, 36);
	private CatRealmConfig draft;

	private @Nullable ConfigList list;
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
	private @Nullable CycleButton<Boolean> chatPlayerLinksBtn;
	private @Nullable CycleButton<Boolean> chatPlayerUuidBtn;
	private @Nullable CycleButton<Boolean> chatMailLinksBtn;
	private @Nullable CycleButton<Boolean> chatWhisperReplyBtn;
	private @Nullable Button syncNowBtn;
	private @Nullable Button clearCacheBtn;
	private @Nullable StringWidget actionFeedbackLabel;

	public CatRealmConfigScreen(@Nullable Screen parent) {
		super(Component.translatable("gui.catrealm-additions.config.title"));
		this.parent = parent;
		this.draft = CatRealmConfig.get().copy();
	}

	@Override
	protected void init() {
		this.layout.addTitleHeader(this.title, this.font);
		this.list = this.layout.addToContents(new ConfigList(this.minecraft, this.width, this.layout));
		populateEntries();

		LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
		footer.addChild(Button.builder(
				Component.translatable("gui.catrealm-additions.config.reset"),
				btn -> resetToDefaults()
		).width(96).build());
		footer.addChild(Button.builder(
				CommonComponents.GUI_CANCEL,
				btn -> onClose()
		).width(96).build());
		footer.addChild(Button.builder(
				Component.translatable("gui.catrealm-additions.config.save"),
				btn -> saveAndClose()
		).width(102).build());

		this.layout.visitWidgets(this::addRenderableWidget);
		repositionElements();
		refreshWidgetStates();
	}

	@Override
	protected void repositionElements() {
		this.layout.arrangeElements();
		if (this.list != null) {
			this.list.updateSize(this.width, this.layout);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	private void populateEntries() {
		if (this.list == null) {
			return;
		}
		boolean itemsSkipped = CatRealmGatewayBridge.isItemsSkipped();
		boolean emojisSkipped = CatRealmGatewayBridge.isEmojisSkipped();

		// Section 1: SpecialSync
		this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.special_sync")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (itemsSkipped) {
			this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.locked.special_sync")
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

		this.list.addRow(new PairRow(this.specialEnabledBtn, this.addCatRealmTabsBtn));
		this.list.addRow(new PairRow(this.addToVanillaTabsBtn, null));

		// Section 2: EmojiSync
		this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.emoji_sync")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
		if (emojisSkipped) {
			this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.locked.emoji_sync")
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

		this.list.addRow(new PairRow(this.emojiEnabledBtn, this.animateGifBtn));
		this.list.addRow(new PairRow(this.keepPrefixBtn, this.closeChatBtn));
		this.list.addRow(new PairRow(this.maxRecentSlider, this.splitIntervalSlider));

		// Section 3: Chat Links
		this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.chat_links")
				.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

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
				val -> this.draft.chatLinks.commandLinks = val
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

		this.list.addRow(new PairRow(this.chatLinksEnabledBtn, this.chatCommandLinksBtn));
		this.list.addRow(new PairRow(this.chatPlayerLinksBtn, this.chatPlayerUuidBtn));
		this.list.addRow(new PairRow(this.chatMailLinksBtn, this.chatWhisperReplyBtn));

		// Section 4: Maintenance
		this.list.addRow(headerEntry(Component.translatable("gui.catrealm-additions.config.section.maintenance")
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

		this.list.addRow(new PairRow(this.syncNowBtn, this.clearCacheBtn));

		this.actionFeedbackLabel = new StringWidget(ROW_WIDTH, 20, Component.empty(), this.font);
		this.list.addRow(new FullWidthRow(this.actionFeedbackLabel));
	}

	private CycleButton<Boolean> toggle(
			String labelKey,
			String tooltipKey,
			boolean initialValue,
			java.util.function.Consumer<Boolean> onChange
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
		boolean specialActive = !itemsSkipped && this.draft.specialSync.enabled;
		boolean emojiActive = !emojisSkipped && this.draft.emojiSync.enabled;
		boolean chatLinksActive = this.draft.chatLinks.enabled;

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
		if (this.chatPlayerLinksBtn != null) {
			this.chatPlayerLinksBtn.active = chatLinksActive;
		}
		if (this.chatPlayerUuidBtn != null) {
			this.chatPlayerUuidBtn.active = chatLinksActive && this.draft.chatLinks.playerLinks;
		}
		if (this.chatMailLinksBtn != null) {
			this.chatMailLinksBtn.active = chatLinksActive;
		}
		if (this.chatWhisperReplyBtn != null) {
			this.chatWhisperReplyBtn.active = chatLinksActive;
		}

		if (this.syncNowBtn != null) {
			boolean canSync = CatRealmGatewayBridge.isGatewayReady() && (!itemsSkipped || !emojisSkipped);
			this.syncNowBtn.active = canSync;
		}
		if (this.clearCacheBtn != null) {
			this.clearCacheBtn.active = !emojisSkipped;
		}
	}

	private void handleSyncNow() {
		if (!CatRealmGatewayBridge.isGatewayReady()) {
			setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.not_connected")
					.withStyle(ChatFormatting.RED));
			return;
		}
		if (CatRealmGatewayBridge.requestConfiguredSections()) {
			setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.sync_requested")
					.withStyle(ChatFormatting.GREEN));
		} else {
			setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.sync_nothing")
					.withStyle(ChatFormatting.YELLOW));
		}
	}

	private void handleClearCache() {
		int deleted = EmojiImageCache.get().clearAllCaches();
		setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.cache_cleared", deleted)
				.withStyle(ChatFormatting.GREEN));
	}

	private void setFeedback(Component message) {
		if (this.actionFeedbackLabel != null) {
			this.actionFeedbackLabel.setMessage(message);
		}
	}

	private void resetToDefaults() {
		this.draft = new CatRealmConfig();
		if (this.specialEnabledBtn != null) {
			this.specialEnabledBtn.setValue(this.draft.specialSync.enabled);
		}
		if (this.addCatRealmTabsBtn != null) {
			this.addCatRealmTabsBtn.setValue(this.draft.specialSync.addCatRealmTabs);
		}
		if (this.addToVanillaTabsBtn != null) {
			this.addToVanillaTabsBtn.setValue(this.draft.specialSync.addToVanillaTabs);
		}
		if (this.emojiEnabledBtn != null) {
			this.emojiEnabledBtn.setValue(this.draft.emojiSync.enabled);
		}
		if (this.animateGifBtn != null) {
			this.animateGifBtn.setValue(this.draft.emojiSync.animateGifOnHover);
		}
		if (this.keepPrefixBtn != null) {
			this.keepPrefixBtn.setValue(this.draft.emojiSync.keepChannelPrefix);
		}
		if (this.closeChatBtn != null) {
			this.closeChatBtn.setValue(this.draft.emojiSync.closeChatAfterSend);
		}
		if (this.maxRecentSlider != null) {
			this.maxRecentSlider.setIntValue(this.draft.emojiSync.maxRecentEmojis);
		}
		if (this.splitIntervalSlider != null) {
			this.splitIntervalSlider.setIntValue(this.draft.emojiSync.splitSendIntervalMs);
		}
		if (this.chatLinksEnabledBtn != null) {
			this.chatLinksEnabledBtn.setValue(this.draft.chatLinks.enabled);
		}
		if (this.chatCommandLinksBtn != null) {
			this.chatCommandLinksBtn.setValue(this.draft.chatLinks.commandLinks);
		}
		if (this.chatPlayerLinksBtn != null) {
			this.chatPlayerLinksBtn.setValue(this.draft.chatLinks.playerLinks);
		}
		if (this.chatPlayerUuidBtn != null) {
			this.chatPlayerUuidBtn.setValue(this.draft.chatLinks.showPlayerUuid);
		}
		if (this.chatMailLinksBtn != null) {
			this.chatMailLinksBtn.setValue(this.draft.chatLinks.mailLinks);
		}
		if (this.chatWhisperReplyBtn != null) {
			this.chatWhisperReplyBtn.setValue(this.draft.chatLinks.whisperReply);
		}
		refreshWidgetStates();
		setFeedback(Component.translatable("gui.catrealm-additions.config.feedback.reset")
				.withStyle(ChatFormatting.YELLOW));
	}

	private void saveAndClose() {
		CatRealmConfig.applyAndSave(this.draft);
		onClose();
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

		void setIntValue(int value) {
			this.currentValue = Math.clamp(value, this.min, this.max);
			this.value = normalize(this.currentValue, this.min, this.max);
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
