package ice.catrealmwiki.config;

import cat.realm.gateway.api.CatrealmGateway;
import com.mojang.blaze3d.platform.InputConstants;
import ice.catrealmcore.compat.McInputCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.config.CatRealmConfigUi;
import ice.catrealmwiki.wiki.WikiDataManager;
import ice.catrealmwiki.wiki.WikiPonderController;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Contributes the CatRealm Wiki settings tab to the shared CatRealm configuration screen.
 */
public final class WikiConfigTab implements CatRealmConfigRegistry.ConfigTabProvider {
	public static final String TAB_ID = "wiki_main";

	@Override
	public String id() {
		return TAB_ID;
	}

	@Override
	public int order() {
		return 40;
	}

	@Override
	public Component title() {
		return Component.translatable("gui.catrealm-wiki.config.tab.wiki");
	}

	@Override
	public CatRealmConfigRegistry.ConfigTabSession createSession() {
		return new Session();
	}

	private static final class Session implements CatRealmConfigRegistry.ConfigTabSession {
		private CatRealmWikiConfig draft = CatRealmWikiConfig.get().copy();
		private InputConstants.Key draftPonderKey = WikiPonderController.getPonderKey();
		private boolean capturingPonderKey;

		private @Nullable CycleButton<Boolean> wikiEnabledBtn;
		private @Nullable CycleButton<Boolean> wikiPlayPreviewBtn;
		private @Nullable CycleButton<Boolean> wikiSkipAnimBtn;
		private @Nullable Button wikiPonderKeyBtn;
		private @Nullable Button wikiSyncBtn;
		private @Nullable Button wikiClearCacheBtn;

		@Override
		public void populate(CatRealmConfigUi.ConfigList list, CatRealmConfigRegistry.ConfigScreenHost host) {
			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-wiki.config.section.wiki")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));

			this.wikiEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-wiki.config.wiki.enabled",
					"gui.catrealm-wiki.config.wiki.enabled.tooltip",
					this.draft.enabled,
					val -> {
						this.draft.enabled = val;
						host.refreshAll();
					}
			);
			this.wikiPlayPreviewBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-wiki.config.wiki.play_preview",
					"gui.catrealm-wiki.config.wiki.play_preview.tooltip",
					this.draft.playSkillPreview,
					val -> this.draft.playSkillPreview = val
			);
			this.wikiSkipAnimBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-wiki.config.wiki.skip_animation",
					"gui.catrealm-wiki.config.wiki.skip_animation.tooltip",
					this.draft.skipPonderAnimation,
					val -> this.draft.skipPonderAnimation = val
			);
			this.wikiPonderKeyBtn = Button.builder(
							ponderKeyButtonLabel(),
							btn -> {
								this.capturingPonderKey = !this.capturingPonderKey;
								updatePonderKeyButtonLabel();
							}
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-wiki.config.wiki.ponder_key.tooltip")))
					.build();

			list.addRow(new CatRealmConfigUi.PairRow(this.wikiEnabledBtn, this.wikiPlayPreviewBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.wikiSkipAnimBtn, this.wikiPonderKeyBtn));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-core.config.section.maintenance")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			this.wikiSyncBtn = Button.builder(
							Component.translatable("gui.catrealm-wiki.config.action.sync"),
							btn -> {
								WikiDataManager.get().refreshIndexAsync(true);
								if (CatrealmGateway.get().isReady()) {
									CatrealmGateway.get().items().request();
								}
								host.setFeedback(Component.translatable("gui.catrealm-wiki.config.feedback.sync_requested")
										.withStyle(ChatFormatting.GREEN));
							}
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-wiki.config.action.sync.tooltip")))
					.build();
			this.wikiClearCacheBtn = Button.builder(
							Component.translatable("gui.catrealm-wiki.config.action.clear_cache"),
							btn -> {
								btn.active = false;
								WikiDataManager.get().clearCachesAsync(deleted -> {
									btn.active = true;
									host.setFeedback(Component.translatable(
											"gui.catrealm-wiki.config.feedback.cache_cleared",
											deleted
									).withStyle(ChatFormatting.GREEN));
								});
							}
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-wiki.config.action.clear_cache.tooltip")))
					.build();
			list.addRow(new CatRealmConfigUi.PairRow(this.wikiSyncBtn, this.wikiClearCacheBtn));
		}

		@Override
		public void refreshWidgetStates() {
			if (this.wikiPlayPreviewBtn != null) {
				this.wikiPlayPreviewBtn.active = this.draft.enabled;
			}
			if (this.wikiSkipAnimBtn != null) {
				this.wikiSkipAnimBtn.active = this.draft.enabled;
			}
			if (this.wikiPonderKeyBtn != null) {
				this.wikiPonderKeyBtn.active = this.draft.enabled;
				if (!this.draft.enabled && this.capturingPonderKey) {
					this.capturingPonderKey = false;
					updatePonderKeyButtonLabel();
				}
			}
			if (this.wikiSyncBtn != null) {
				this.wikiSyncBtn.active = this.draft.enabled;
			}
		}

		@Override
		public boolean handleKeyPressed(KeyEvent event) {
			if (!this.capturingPonderKey) {
				return false;
			}
			if (!event.isEscape()) {
				InputConstants.Key pressed = InputConstants.getKey(event);
				if (pressed.getType() == McInputCompat.keyboardType()) {
					this.draftPonderKey = pressed;
				}
			}
			this.capturingPonderKey = false;
			updatePonderKeyButtonLabel();
			return true;
		}

		@Override
		public void onTabDeselected() {
			if (this.capturingPonderKey) {
				this.capturingPonderKey = false;
				updatePonderKeyButtonLabel();
				refreshWidgetStates();
			}
		}

		@Override
		public void resetToDefaults() {
			this.draft = new CatRealmWikiConfig();
			this.draftPonderKey = WikiPonderController.getDefaultPonderKey();
			this.capturingPonderKey = false;
		}

		@Override
		public void saveAndApply() {
			this.capturingPonderKey = false;
			WikiPonderController.setPonderKey(this.draftPonderKey);
			CatRealmWikiConfig.applyAndSave(this.draft);
		}

		private Component ponderKeyButtonLabel() {
			if (this.capturingPonderKey) {
				return Component.translatable("gui.catrealm-wiki.config.wiki.ponder_key.listening")
						.withStyle(ChatFormatting.YELLOW);
			}
			return Component.translatable("gui.catrealm-wiki.config.wiki.ponder_key", this.draftPonderKey.getDisplayName());
		}

		private void updatePonderKeyButtonLabel() {
			if (this.wikiPonderKeyBtn != null) {
				this.wikiPonderKeyBtn.setMessage(ponderKeyButtonLabel());
			}
		}
	}
}
