package com.dave.nusacore.client;

import io.wispforest.owo.ui.base.BaseComponent;
import io.wispforest.owo.ui.core.OwoUIDrawContext;
import io.wispforest.owo.ui.core.Size;
import io.wispforest.owo.ui.core.Sizing;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Wrapped text drawn at a scale other than 1.
 *
 * <p>owo's {@code LabelComponent} draws at the font's own size, and the menu headings are 1.5x. Rather than drop the
 * scale — which would change the panel's whole hierarchy — this keeps the original drawing call inside a component, so
 * the pixels are the ones the hand-drawn screen produced and owo still owns the layout.
 */
final class ScaledTextComponent extends BaseComponent {
    /** The gap between wrapped lines, before the scale is applied. */
    private static final int LINE_GAP = 2;

    private final Component text;
    private final float scale;
    private final int color;
    private final List<FormattedCharSequence> lines = new ArrayList<>();

    ScaledTextComponent(Component text, float scale, int color) {
        this.text = text;
        this.scale = scale;
        this.color = color;
        horizontalSizing(Sizing.fill(100));
        verticalSizing(Sizing.content());
    }

    @Override public void inflate(Size space) {
        Font font = Minecraft.getInstance().font;
        lines.clear();
        lines.addAll(font.split(text, Math.max(1, (int) (space.width() / scale))));
        this.width = space.width();
        this.height = Math.max(0, (int) Math.ceil((font.lineHeight + LINE_GAP) * scale) * lines.size());
    }

    @Override public void draw(OwoUIDrawContext context, int mouseX, int mouseY, float partialTick, float delta) {
        Font font = Minecraft.getInstance().font;
        float y = this.y;
        for (FormattedCharSequence line : lines) {
            context.pose().pushPose();
            context.pose().translate(this.x, y, 0);
            context.pose().scale(scale, scale, scale);
            context.drawString(font, line, 0, 0, color, false);
            context.pose().popPose();
            y += (font.lineHeight + LINE_GAP) * scale;
        }
    }
}
