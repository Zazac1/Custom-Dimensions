package fr.zazac1.customdimensions.client.tutorial;

import java.util.Optional;
import java.util.function.Function;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/** Passive drawing only. The host resolves current widgets after layout and owns narration. */
public final class TutorialOverlay {
    private static final int GOLD = 0xFFFFD56A;
    private static final int MARGIN = 4;
    private static final int PAD = 6;

    public record Box(int x, int y, int width, int height) {
        public int right() { return x + width; }
        public int bottom() { return y + height; }
    }

    /** Empty hint means that the host must present the full text elsewhere. */
    public record Layout(Optional<Box> focus, Optional<Box> hint) {
        private static final Layout EMPTY = new Layout(Optional.empty(), Optional.empty());
    }

    private TutorialOverlay() {}

    private static Optional<Box> focus(AbstractWidget widget, int width, int height) {
        if (widget == null || !widget.visible || !widget.active
                || widget.getWidth() <= 0 || widget.getHeight() <= 0
                || widget.getX() < 0 || widget.getY() < 0
                || widget.getRight() > width || widget.getBottom() > height) return Optional.empty();
        int x = Math.max(0, widget.getX() - 2), y = Math.max(0, widget.getY() - 2);
        return Optional.of(new Box(x, y, Math.min(width, widget.getRight() + 2) - x,
                Math.min(height, widget.getBottom() + 2) - y));
    }

    private static Optional<Box> place(Optional<Box> focus, int width, int height, int w, int h) {
        int x = (width - w) / 2, y = (height - h) / 2;
        if (focus.isPresent()) {
            Box box = focus.get();
            x = Math.clamp(box.x() + (box.width() - w) / 2, MARGIN, width - MARGIN - w);
            y = box.bottom() + MARGIN;
            if (y + h > height - MARGIN) y = box.y() - MARGIN - h;
        }
        if (y < MARGIN || y + h > height - MARGIN) return Optional.empty();
        return Optional.of(new Box(x, y, w, h));
    }

    /** Call after the host's widgets. Return null from resolve for absent or scrolled-out targets. */
    public static Layout draw(GuiGraphicsExtractor graphics, Font font, int width, int height,
                              TutorialSession.View<?> view, Function<String, AbstractWidget> resolve,
                              Component hint) {
        if (view.done() || width <= 2 * (MARGIN + PAD) || height <= 2 * MARGIN) return Layout.EMPTY;
        String target = view.current().orElseThrow().target();
        var focus = focus(target.isEmpty() ? null : resolve.apply(target), width, height);
        int maxWidth = Math.min(344, width - 2 * MARGIN);
        var lines = font.split(hint, maxWidth - 2 * PAD);
        int panelWidth = Math.min(maxWidth, lines.stream().mapToInt(font::width).max().orElse(0) + 2 * PAD);
        int lineHeight = font.lineHeight + 2;
        var panel = lines.isEmpty() ? Optional.<Box>empty()
                : place(focus, width, height, panelWidth, lines.size() * lineHeight + 2 * PAD);
        graphics.nextStratum();
        focus.ifPresent(box -> graphics.outline(box.x(), box.y(), box.width(), box.height(), GOLD));
        panel.ifPresent(box -> {
            graphics.fill(box.x(), box.y(), box.right(), box.bottom(), 0xF0141A20);
            graphics.outline(box.x(), box.y(), box.width(), box.height(), 0xFF526783);
            for (int i = 0; i < lines.size(); i++)
                graphics.centeredText(font, lines.get(i), box.x() + box.width() / 2,
                        box.y() + PAD + i * lineHeight, 0xFFFFFFFF);
        });
        return new Layout(focus, panel);
    }
}
