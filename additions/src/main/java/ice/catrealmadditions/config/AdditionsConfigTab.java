package ice.catrealmadditions.config;

import ice.catrealmadditions.chat.PlayerFaceCache;
import ice.catrealmcore.compat.ModCompat;
import ice.catrealmcore.config.CatRealmConfigRegistry;
import ice.catrealmcore.config.CatRealmConfigUi;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Contributes the Chat & GUI settings tab to the shared CatRealm configuration screen.
 */
public final class AdditionsConfigTab implements CatRealmConfigRegistry.ConfigTabProvider {
	public static final String TAB_ID = "additions_chat";

	@Override
	public String id() {
		return TAB_ID;
	}

	@Override
	public int order() {
		return 20;
	}

	@Override
	public Component title() {
		return Component.translatable("gui.catrealm-additions.config.tab.chat");
	}

	@Override
	public CatRealmConfigRegistry.ConfigTabSession createSession() {
		return new Session();
	}

	private static final class Session implements CatRealmConfigRegistry.ConfigTabSession {
		private CatRealmConfig draft = CatRealmConfig.get().copy();
		private @Nullable CycleButton<Boolean> chatLinksEnabledBtn;
		private @Nullable CycleButton<Boolean> chatCommandLinksBtn;
		private @Nullable CycleButton<Boolean> chatSkipCommandConfirmBtn;
		private @Nullable CycleButton<Boolean> chatWebLinksBtn;
		private @Nullable CycleButton<Boolean> chatPlayerLinksBtn;
		private @Nullable CycleButton<Boolean> chatPlayerUuidBtn;
		private @Nullable CycleButton<Boolean> chatPlayerHeadsBtn;
		private @Nullable CycleButton<Boolean> chatMailLinksBtn;
		private @Nullable CycleButton<Boolean> chatWhisperReplyBtn;
		private @Nullable CycleButton<Boolean> publicWarpEnabledBtn;
		private @Nullable CycleButton<Boolean> chatLogCleanEnabledBtn;
		private @Nullable CycleButton<Boolean> guiMailComposeSplitClickBtn;
		private @Nullable CycleButton<Boolean> soundEnabledBtn;

		@Override
		public void populate(CatRealmConfigUi.ConfigList list, CatRealmConfigRegistry.ConfigScreenHost host) {
			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-additions.config.section.chat_links")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			if (ModCompat.shouldSkipWhisperReply() || ModCompat.shouldSkipMailLinks()) {
				list.addRow(CatRealmConfigUi.headerEntry(host.font(),
						Component.translatable("gui.catrealm-additions.config.locked.whisper_reply_mycompass")
								.withStyle(ChatFormatting.YELLOW)));
			}

			this.chatLinksEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.enabled",
					"gui.catrealm-additions.config.chat_links.enabled.tooltip",
					this.draft.chatLinks.enabled,
					val -> {
						this.draft.chatLinks.enabled = val;
						host.refreshAll();
					}
			);
			this.chatCommandLinksBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.commands",
					"gui.catrealm-additions.config.chat_links.commands.tooltip",
					this.draft.chatLinks.commandLinks,
					val -> {
						this.draft.chatLinks.commandLinks = val;
						host.refreshAll();
					}
			);
			this.chatSkipCommandConfirmBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.skip_command_confirm",
					"gui.catrealm-additions.config.chat_links.skip_command_confirm.tooltip",
					this.draft.chatLinks.skipCommandConfirm,
					val -> this.draft.chatLinks.skipCommandConfirm = val
			);
			this.chatPlayerLinksBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.players",
					"gui.catrealm-additions.config.chat_links.players.tooltip",
					this.draft.chatLinks.playerLinks,
					val -> {
						this.draft.chatLinks.playerLinks = val;
						host.refreshAll();
					}
			);
			this.chatPlayerUuidBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.player_uuid",
					"gui.catrealm-additions.config.chat_links.player_uuid.tooltip",
					this.draft.chatLinks.showPlayerUuid,
					val -> this.draft.chatLinks.showPlayerUuid = val
			);
			this.chatMailLinksBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.mail",
					"gui.catrealm-additions.config.chat_links.mail.tooltip",
					this.draft.chatLinks.mailLinks,
					val -> this.draft.chatLinks.mailLinks = val
			);
			this.chatWhisperReplyBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.whisper_reply",
					"gui.catrealm-additions.config.chat_links.whisper_reply.tooltip",
					this.draft.chatLinks.whisperReply,
					val -> this.draft.chatLinks.whisperReply = val
			);
			this.chatPlayerHeadsBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.player_heads",
					"gui.catrealm-additions.config.chat_links.player_heads.tooltip",
					this.draft.chatLinks.showPlayerHeads,
					val -> {
						this.draft.chatLinks.showPlayerHeads = val;
						host.refreshAll();
					}
			);
			this.chatWebLinksBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_links.web_links",
					"gui.catrealm-additions.config.chat_links.web_links.tooltip",
					this.draft.chatLinks.webLinks,
					val -> this.draft.chatLinks.webLinks = val
			);

			list.addRow(new CatRealmConfigUi.PairRow(this.chatLinksEnabledBtn, this.chatCommandLinksBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.chatSkipCommandConfirmBtn, this.chatWebLinksBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.chatPlayerLinksBtn, this.chatPlayerUuidBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.chatMailLinksBtn, this.chatWhisperReplyBtn));
			list.addRow(new CatRealmConfigUi.PairRow(this.chatPlayerHeadsBtn, null));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-additions.config.section.chat_log_and_warp")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			this.publicWarpEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.public_warp.enabled",
					"gui.catrealm-additions.config.public_warp.enabled.tooltip",
					this.draft.publicWarp.enabled,
					val -> this.draft.publicWarp.enabled = val
			);
			this.chatLogCleanEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.chat_log.enabled",
					"gui.catrealm-additions.config.chat_log.enabled.tooltip",
					this.draft.chatLog.enabled,
					val -> this.draft.chatLog.enabled = val
			);
			list.addRow(new CatRealmConfigUi.PairRow(this.publicWarpEnabledBtn, this.chatLogCleanEnabledBtn));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-additions.config.section.gui")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			this.guiMailComposeSplitClickBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.gui.mail_compose_split_click",
					"gui.catrealm-additions.config.gui.mail_compose_split_click.tooltip",
					this.draft.gui.mailComposeSplitClick,
					val -> this.draft.gui.mailComposeSplitClick = val
			);
			list.addRow(new CatRealmConfigUi.PairRow(this.guiMailComposeSplitClickBtn, null));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-additions.config.section.sound")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			this.soundEnabledBtn = CatRealmConfigUi.toggle(
					"gui.catrealm-additions.config.sound.enabled",
					"gui.catrealm-additions.config.sound.enabled.tooltip",
					this.draft.sound.enabled,
					val -> this.draft.sound.enabled = val
			);
			list.addRow(new CatRealmConfigUi.PairRow(this.soundEnabledBtn, null));

			list.addRow(CatRealmConfigUi.headerEntry(host.font(),
					Component.translatable("gui.catrealm-core.config.section.maintenance")
							.withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
			Button clearFaceCacheBtn = Button.builder(
							Component.translatable("gui.catrealm-additions.config.action.clear_face_cache"),
							btn -> {
								int deleted = PlayerFaceCache.get().clearAllCaches();
								host.setFeedback(Component.translatable(
										"gui.catrealm-additions.config.feedback.face_cache_cleared",
										deleted
								).withStyle(ChatFormatting.GREEN));
							}
					)
					.width(CatRealmConfigUi.HALF_WIDTH)
					.tooltip(Tooltip.create(Component.translatable("gui.catrealm-additions.config.action.clear_face_cache.tooltip")))
					.build();
			list.addRow(new CatRealmConfigUi.PairRow(clearFaceCacheBtn, null));
		}

		@Override
		public void refreshWidgetStates() {
			boolean whisperSkipped = ModCompat.shouldSkipWhisperReply();
			boolean mailSkipped = ModCompat.shouldSkipMailLinks();
			boolean chatLinksActive = this.draft.chatLinks.enabled;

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
		}

		@Override
		public void resetToDefaults() {
			this.draft = new CatRealmConfig();
			// Sound sliders live in vanilla Sound Options, so preserve current volumes on reset.
			CatRealmConfig.SoundConfig currentSound = CatRealmConfig.get().sound;
			this.draft.sound.musicVolume = currentSound.musicVolume;
			this.draft.sound.sfxVolume = currentSound.sfxVolume;
		}

		@Override
		public void saveAndApply() {
			CatRealmConfig.applyAndSave(this.draft);
		}
	}
}
