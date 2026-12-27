package ice.catrealmadditions.compat.jade;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;
import snownee.jade.api.JadeIds;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.theme.IThemeHelper;
import snownee.jade.api.ui.Element;
import snownee.jade.api.ui.IDisplayHelper;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/**
 * Renders CatRealm custom mob health in Jade's native visual style using only Jade's public API.
 */
final class CatRealmHealthElement extends Element {
	private static final Identifier HEART_CONTAINER = Identifier.withDefaultNamespace("hud/heart/container");
	private static final Identifier HEART_FULL = Identifier.withDefaultNamespace("hud/heart/full");
	private static final Identifier HEART_HALF = Identifier.withDefaultNamespace("hud/heart/half");
	private static final DecimalFormat HEALTH_FORMAT = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.ROOT));

	private final float health;
	private final @Nullable String text;
	private final int iconsPerLine;
	private final int lineCount;
	private final int iconCount;

	CatRealmHealthElement(float health, float maxHealth, IPluginConfig config) {
		this.health = Math.max(0.0F, health);
		float safeMax = Math.max(0.0F, maxHealth);
		int totalPoints = Mth.ceil(safeMax);
		if (totalPoints > config.getInt(JadeIds.MC_ENTITY_HEALTH_MAX_FOR_RENDER)) {
			float displayHealth = this.health;
			float displayMax = safeMax;
			if (!config.get(JadeIds.MC_ENTITY_HEALTH_SHOW_FRACTIONS)) {
				displayHealth = Mth.ceil(displayHealth);
				displayMax = Mth.ceil(displayMax);
			}
			this.text = HEALTH_FORMAT.format(displayHealth) + "/" + HEALTH_FORMAT.format(displayMax);
			this.iconCount = 1;
			this.iconsPerLine = 1;
			this.lineCount = 1;
			this.width = Minecraft.getInstance().font.width(this.text) + 10;
			this.height = 9;
		} else {
			int maxHeartsPerLine = Math.max(1, config.getInt(JadeIds.MC_ENTITY_HEALTH_ICONS_PER_LINE));
			this.text = null;
			this.iconCount = Math.max(1, Mth.ceil(totalPoints * 0.5F));
			this.iconsPerLine = Math.min(maxHeartsPerLine, this.iconCount);
			this.lineCount = Mth.ceil((float) this.iconCount / maxHeartsPerLine);
			this.width = 8 * this.iconsPerLine + 1;
			this.height = 5 + 4 * this.lineCount;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTicks) {
		IDisplayHelper helper = IDisplayHelper.get();
		float hearts = Math.round(this.health) * 0.5F;
		int xOffset = (this.iconCount - 1) % this.iconsPerLine * 8;
		int yOffset = this.lineCount * 4 - 4;

		for (int i = this.iconCount; i > 0; --i) {
			int xPos = getX() + xOffset;
			int yPos = getY() + yOffset;
			helper.blitSprite(graphics, GuiPipeline.TEXTURED, HEART_CONTAINER, xPos, yPos, 9, 9);

			if (i <= Mth.floor(hearts)) {
				helper.blitSprite(graphics, GuiPipeline.TEXTURED, HEART_FULL, xPos, yPos, 9, 9);
			} else if (i < hearts + 1.0F) {
				helper.blitSprite(graphics, GuiPipeline.TEXTURED, HEART_HALF, xPos, yPos, 9, 9);
			}

			xOffset -= 8;
			if (xOffset < 0) {
				xOffset = this.iconsPerLine * 8 - 8;
				yOffset -= 4;
			}
		}

		if (this.text != null) {
			helper.drawText(graphics, this.text, getX() + 10, getY() + 1, IThemeHelper.get().getNormalColor());
		}
	}

	@Override
	public Component getNarration() {
		return Component.translatable("narration.jade.health", Mth.ceil(this.health));
	}
}
