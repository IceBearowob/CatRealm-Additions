package ice.catrealmcore.config;

import cat.realm.gateway.api.CatrealmGateway;
import ice.catrealmcore.compat.McGuiCompat;
import ice.catrealmcore.compat.McScreenCompat;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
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
	private @Nullable ConfigTabBarCompat tabNavigationBar;
	private @Nullable StringWidget actionFeedbackLabel;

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

		if (!this.entries.isEmpty()) {
			List<ConfigTabBarTypes.TabSpec> specs = new ArrayList<>(this.entries.size());
			for (int i = 0; i < this.entries.size(); i++) {
				TabEntry entry = this.entries.get(i);
				CatRealmConfigUi.ConfigList list = new CatRealmConfigUi.ConfigList(this.minecraft, this.width, this.layout);
				entry.session().populate(list, this);
				specs.add(new ConfigTabBarTypes.TabSpec(entry.provider().title(), list));
			}

			this.tabManager = new TabManager(
					this::addRenderableWidget,
					this::removeWidget,
					tab -> {
						if (this.tabNavigationBar != null) {
							int index = this.tabNavigationBar.indexOf(tab);
							if (index >= 0) {
								this.selectedTabIndex = index;
							}
						}
					},
					tab -> {
						if (this.tabNavigationBar != null) {
							int index = this.tabNavigationBar.indexOf(tab);
							if (index >= 0 && index < this.entries.size()) {
								this.entries.get(index).session().onTabDeselected();
							}
						}
					}
			);

			this.tabNavigationBar = ConfigTabBarCompat.create(this.tabManager, this.width, specs);
			this.tabNavigationBar.attachTo(this::addRenderableWidget);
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
		if (this.tabNavigationBar != null && this.tabNavigationBar.tabCount() > 0) {
			this.tabNavigationBar.selectTab(Math.clamp(this.selectedTabIndex, 0, this.tabNavigationBar.tabCount() - 1), false);
		}
		repositionElements();
		refreshAll();
	}

	@Override
	protected void repositionElements() {
		if (this.tabNavigationBar != null && this.tabManager != null) {
			this.tabNavigationBar.arrange(this.width);
			int tabBottom = this.tabNavigationBar.bottom();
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
		if (this.selectedTabIndex >= 0 && this.selectedTabIndex < this.entries.size()) {
			if (this.entries.get(this.selectedTabIndex).session().handleKeyPressed(event)) {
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
		McGuiCompat.blitTextured(
				guiGraphics,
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
		McScreenCompat.setScreen(this.minecraft, this.parent);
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
}
