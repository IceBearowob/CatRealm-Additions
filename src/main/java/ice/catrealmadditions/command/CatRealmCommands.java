package ice.catrealmadditions.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ice.catrealmadditions.server.CatRealmServerState;
import ice.catrealmadditions.server.CatRealmServerTracker;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jspecify.annotations.NonNull;

/**
 * Registers client-side commands under /catrealmadditions and /cradd.
 */
public final class CatRealmCommands {
	private CatRealmCommands() {
	}

	public static void init() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			registerRoot(dispatcher, "catrealmadditions");
			registerRoot(dispatcher, "cradd");
		});
	}

	private static void registerRoot(CommandDispatcher<FabricClientCommandSource> dispatcher, @NonNull String rootName) {
		LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal(rootName)
				.executes(ctx -> sendHelp(ctx.getSource()))
				.then(ClientCommands.literal("status")
						.executes(ctx -> sendStatus(ctx.getSource())));

		dispatcher.register(root);
	}

	private static int sendHelp(FabricClientCommandSource source) {
		source.sendFeedback(prefix().append(Component.literal("可用指令（亦可使用 /cradd）：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - /cradd status : 查看貓域伺服器連線與環境狀態").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int sendStatus(FabricClientCommandSource source) {
		CatRealmServerState state = CatRealmServerTracker.getCurrentState();
		String rawAddress = CatRealmServerTracker.getCurrentRawAddress();
		String addressDisplay = rawAddress.isEmpty() ? "無" : rawAddress;

		source.sendFeedback(prefix().append(Component.literal("目前狀態：").withStyle(ChatFormatting.WHITE)));
		source.sendFeedback(Component.literal(" - 伺服器: " + (state.onCatRealm() ? "貓域" : "非貓域伺服器") + " (" + addressDisplay + ")").withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" - 環境: " + state.environmentDisplayName()).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static MutableComponent prefix() {
		return Component.literal("[CatRealmAdditions] ").withStyle(ChatFormatting.GOLD);
	}
}
