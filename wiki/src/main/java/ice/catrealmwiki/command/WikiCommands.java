package ice.catrealmwiki.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import ice.catrealmcore.command.CatRealmCommandRegistry;
import ice.catrealmwiki.CatRealmWikiClient;
import ice.catrealmwiki.config.CatRealmWikiConfig;
import ice.catrealmwiki.wiki.WikiData;
import ice.catrealmwiki.wiki.WikiDataManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Registers /crwiki standalone command and /cradd wiki subcommand + status provider.
 */
public final class WikiCommands {
	private WikiCommands() {
	}

	public static void init() {
		CatRealmCommandRegistry.registerSubcommand(
				10,
				root -> root.then(ClientCommands.literal("wiki")
						.executes(ctx -> openWikiIndex(ctx.getSource(), null))
						.then(ClientCommands.argument("query", StringArgumentType.greedyString())
								.executes(ctx -> openWikiIndex(ctx.getSource(), StringArgumentType.getString(ctx, "query"))))),
				List.of("/cradd wiki [關鍵字] : 開啟貓域 Wiki 總目錄（生物、魔法武器與物品）")
		);

		CatRealmCommandRegistry.registerStatusProvider(30, WikiCommands::sendStatus);
	}

	private static int openWikiIndex(FabricClientCommandSource source, @Nullable String query) {
		if (!CatRealmWikiConfig.get().enabled) {
			source.sendFeedback(CatRealmCommandRegistry.prefix().append(
					Component.literal("目前設定已停用 Wiki 功能（可於 /cradd config 重新啟用）。").withStyle(ChatFormatting.YELLOW)));
			return 0;
		}
		CatRealmWikiClient.requestOpenWikiIndexScreen(query);
		return 1;
	}

	private static void sendStatus(FabricClientCommandSource source) {
		CatRealmWikiConfig wikiCfg = CatRealmWikiConfig.get();
		WikiData.WikiIndex wikiIdx = WikiDataManager.get().getIndex();
		source.sendFeedback(Component.literal(
				" - Wiki: " + (wikiCfg.enabled ? "啟用" : "停用")
						+ "（來源 " + WikiDataManager.get().getIndexSource()
						+ " / 生物 " + wikiIdx.creatures().size()
						+ " 種 / 魔法武器 " + wikiIdx.magicWeapons().size()
						+ " 把 / 貓域物品 " + wikiIdx.items().size() + " 項）"
		).withStyle(ChatFormatting.GRAY));
	}
}
