package ice.catrealmcore.config;

import cat.realm.gateway.api.CatrealmGateway;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Unified native Minecraft configuration screen hosting all installed CatRealm module tabs.
 */
public final class CatRealmConfigScreen extends Screen implements CatRealmConfigRegistry.ConfigScreenHost {
	private static final int FOOTER_HEIGHT = 46;

	private final @Nullable Screen parent;
	private final List<TabEntry> entries = new ArrayList<>();
	private HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this, 24, FOOTER_HEIGHT);
	private int selectedTabIndex;
	private Component feedbackMessage = Component.empty();

	private @Nullable TabManager tabManager;
	private @Nullable MenuTabBar tabNavigationBar;
	private @Nullable StringWidget actionFeedbackLabel;
	private final List<Button> syncButtons = new ArrayList<>();
	private final List<Button> clearCacheButtons = new ArrayList<>();

	public CatRealmConfigScreen(@Nullable Screen parent, @Nullable String initialTabId) {
		super(Component.translatable("gui.catrealm-core.config.title"));
		this.parent = parent;
		List<CatRealmConfigRegistry.ConfigTabProvider> providers = CatRealmConfigRegistry.getTabs();
		for (int i = 0; i < providers.size(); i++) {
			CatRealmConfigRegistry.ConfigTabProvider provider = providers.get(i);
			this.entries.add(new TabEntry(provider, provider.createSession()));
			if (initialTabId != null && provider.id().equals(initialTabId)) {
				this.selectedTabIndex = i;
			}
		}
	}

	@Override
	protected void init() {
		this.layout = new HeaderAndFooterLayout(this, 24, FOOTER_HEIGHT);
		this.syncButtons.clear();
		this.clearCacheButtons.clear();

		List<Tab> tabs = new ArrayList<>();
		if (!this.entries.isEmpty()) {
			for (int i = 0; i < this.entries.size(); i++) {
				TabEntry entry = this.entries.get(i);
				ConfigListTab listTab = new ConfigListTab(new CatRealmConfigUi.ConfigList(this.minecraft, this.width, this.layout));
				entry.session().populate(listTab.list(), this);
				if (i == 0 && (!CatRealmConfigRegistry.getSyncActions().isEmpty()
						|| !CatRealmConfigRegistry.getCacheClearActions().isEmpty())) {
					appendMaintenanceSection(listTab.list());
				}
				tabs.add(listTab);
			}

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

			MenuTabBar.Builder barBuilder = MenuTabBar.builder(this.tabManager, this.width);
			for (int i = 0; i < this.entries.size(); i++) {
				barBuilder.addTab(this.entries.get(i).provider().title(), tabs.get(i));
			}
			this.tabNavigationBar = barBuilder.build();
			this.addRenderableWidget(this.tabNavigationBar);
		} else {
			this.tabManager = null;
			this.tabNavigationBar = null;
		}

		LinearLayout footer = this.layout.addToFooter(LinearLayout.vertical().spacing(4));
		footer.defaultCellSetting().alignHorizontallyCenter();
		this.actionFeedbackLabel = new StringWidget(this.feedbackMessage, this.font)
				.setMaxWidth(Math.max(CatRealmConfigUi.ROW_WIDTH, this.width - 20));
		footer.addChild(this.actionFeedbackLabel);

		LinearLayout buttons = footer.addChild(LinearLayout.horizontal().spacing(8));
		buttons.addChild(Button.builder(
				Component.translatable("gui.catrealm-core.config.reset"),
				btn -> resetToDefaults()
		).width(96).build());
		buttons.addChild(Button.builder(
				CommonComponents.GUI_CANCEL,
				btn -> onClose()
		).width(96).build());
		buttons.addChild(Button.builder(
				Component.translatable("gui.catrealm-core.config.save"),
				btn -> saveAndClose()
		).width(102).build());

		this.layout.visitWidgets(this::addRenderableWidget);
		if (this.tabNavigationBar != null && !tabs.isEmpty()) {
			this.tabNavigationBar.selectTab(Math.clamp(this.selectedTabIndex, 0, tabs.size() - 1), false);
		}
		repositionElements();
		refreshAll();
	}

	private void appendMaintenanceSection(CatRealmConfigUi.ConfigList list) {
		boolean hasSync = !CatRealmConfigRegistry.getSyncActions().isEmpty();
		boolean hasCache = !CatRealmConfigRegistry.getCacheClearActions().isEmpty();
		if (!hasSync && !hasCache) {
			return;
		}

		list.addRow(CatRealmConfigUi.headerEntry(this.font,
				Component.translatable("gui.catrealm-core.config.section.maintenance")
						.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

		Button syncNowBtn = null;
		if (hasSync) {
			syncNowBtn = Button.builder(
							Component.translatable("gui.catrealm-core.config.action.sync"),
							btn -> triggerSyncNow()
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-core.config.action.sync.tooltip")))
					.build();
			this.syncButtons.add(syncNowBtn);
		}

		Button clearCacheBtn = null;
		if (hasCache) {
			clearCacheBtn = Button.builder(
							Component.translatable("gui.catrealm-core.config.action.clear_cache"),
							btn -> triggerClearCache()
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-core.config.action.clear_cache.tooltip")))
					.build();
			this.clearCacheButtons.add(clearCacheBtn);
		}

		if (syncNowBtn != null && clearCacheBtn != null) {
			list.addRow(new CatRealmConfigUi.PairRow(syncNowBtn, clearCacheBtn));
		} else if (syncNowBtn != null) {
			list.addRow(new CatRealmConfigUi.PairRow(syncNowBtn, null));
		} else if (clearCacheBtn != null) {
			list.addRow(new CatRealmConfigUi.PairRow(clearCacheBtn, null));
		}
	}

	@Override
	protected void repositionElements() {
		if (this.tabNavigationBar != null && this.tabManager != null) {
			this.tabNavigationBar.arrangeElements(this.width);
			int tabBottom = this.tabNavigationBar.getRectangle().bottom();
			ScreenRectangle tabArea = new ScreenRectangle(
					0,
					tabBottom,
					this.width,
					Math.max(0, this.height - this.layout.getFooterHeight() - tabBottom)
			);
			this.tabManager.setTabArea(tabArea);
			this.layout.setHeaderHeight(tabBottom);
		}
		if (this.actionFeedbackLabel != null) {
			this.actionFeedbackLabel.setMaxWidth(Math.max(CatRealmConfigUi.ROW_WIDTH, this.width - 20));
		}
		this.layout.arrangeElements();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		for (TabEntry entry : this.entries) {
			if (entry.session().handleKeyPressed(event)) {
				return true;
			}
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

	@Override
	public Font font() {
		return this.font;
	}

	@Override
	public void refreshAll() {
		for (TabEntry entry : this.entries) {
			entry.session().refreshWidgetStates();
		}
		boolean canSync = canSyncNow();
		for (Button btn : this.syncButtons) {
			btn.active = canSync;
		}
		boolean canClear = canClearCache();
		for (Button btn : this.clearCacheButtons) {
			btn.active = canClear;
		}
	}

	@Override
	public void setFeedback(Component message) {
		this.feedbackMessage = message;
		if (this.actionFeedbackLabel != null) {
			this.actionFeedbackLabel.setMessage(message);
			this.layout.arrangeElements();
		}
	}

	@Override
	public boolean canSyncNow() {
		for (CatRealmConfigRegistry.SyncAction action : CatRealmConfigRegistry.getSyncActions()) {
			if (action.canRun().getAsBoolean()) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean canClearCache() {
		for (CatRealmConfigRegistry.CacheClearAction action : CatRealmConfigRegistry.getCacheClearActions()) {
			if (action.canRun().getAsBoolean()) {
				return true;
			}
		}
		return false;
	}

	@Override
	public void triggerSyncNow() {
		boolean triggered = false;
		for (CatRealmConfigRegistry.SyncAction action : CatRealmConfigRegistry.getSyncActions()) {
			if (action.trigger().getAsBoolean()) {
				triggered = true;
			}
		}
		if (triggered) {
			setFeedback(Component.translatable("gui.catrealm-core.config.feedback.sync_requested")
					.withStyle(ChatFormatting.GREEN));
		} else if (!CatrealmGateway.get().isReady()) {
			setFeedback(Component.translatable("gui.catrealm-core.config.feedback.not_connected")
					.withStyle(ChatFormatting.RED));
		} else {
			setFeedback(Component.translatable("gui.catrealm-core.config.feedback.sync_nothing")
					.withStyle(ChatFormatting.YELLOW));
		}
	}

	@Override
	public void triggerClearCache() {
		int deleted = 0;
		for (CatRealmConfigRegistry.CacheClearAction action : CatRealmConfigRegistry.getCacheClearActions()) {
			deleted += action.clear().getAsInt();
		}
		setFeedback(Component.translatable("gui.catrealm-core.config.feedback.cache_cleared", deleted)
				.withStyle(ChatFormatting.GREEN));
	}

	private void resetToDefaults() {
		for (TabEntry entry : this.entries) {
			entry.session().resetToDefaults();
		}
		this.feedbackMessage = Component.translatable("gui.catrealm-core.config.feedback.reset")
				.withStyle(ChatFormatting.YELLOW);
		this.rebuildWidgets();
	}

	private void saveAndClose() {
		for (TabEntry entry : this.entries) {
			entry.session().saveAndApply();
		}
		onClose();
	}

	private record TabEntry(
			CatRealmConfigRegistry.ConfigTabProvider provider,
			CatRealmConfigRegistry.ConfigTabSession session
	) {
	}

	private static final class ConfigListTab implements Tab {
		private final CatRealmConfigUi.ConfigList list;
		private final FrameLayout layout = new FrameLayout();

		ConfigListTab(CatRealmConfigUi.ConfigList list) {
			this.list = list;
			this.layout.addChild(list);
		}

		CatRealmConfigUi.ConfigList list() {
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
}
