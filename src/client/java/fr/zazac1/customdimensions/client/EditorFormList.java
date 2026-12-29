package fr.zazac1.customdimensions.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;

/** Native scroll/focus container shared by every page of the dimension editor. */
final class EditorFormList extends ContainerObjectSelectionList<EditorFormList.Row> {
    private final net.minecraft.client.gui.Font font;

    EditorFormList(Minecraft client, int x, int y, int width, int height) {
        super(client, width, height, y, 40);
        this.font = client.font;
        setX(x);
        centerListVertically = false;
    }

    @Override public int getRowWidth() { return getWidth() - 16; }
    @Override protected int scrollBarX() { return getRight() - 6; }
    @Override protected void extractListBackground(GuiGraphicsExtractor graphics) { ScreenStyle.panel(graphics,getX(),getY(),getWidth(),getHeight()); }
    @Override protected void extractListSeparators(GuiGraphicsExtractor graphics) {}

    EditBox text(String key, String value, Consumer<String> change, String hint) {
        EditBox field = new EditBox(font, 0, 0, getRowWidth(), 20, Component.translatable(key));
        field.setMaxLength(200);
        field.setValue(value);
        if (hint != null) field.setTooltip(Tooltip.create(Component.translatable(hint)));
        field.setResponder(change);
        row(Component.translatable(key), List.of(field), 40);
        return field;
    }

    Button action(String labelKey, Component message, Runnable action, String hint) {
        Button button = Button.builder(message, ignored -> action.run()).size(getRowWidth(), 20).build();
        if (hint != null) button.setTooltip(Tooltip.create(Component.translatable(hint)));
        row(labelKey == null ? Component.empty() : Component.translatable(labelKey), List.of(button), labelKey == null ? 28 : 40);
        return button;
    }

    private int noteColor=ScreenStyle.MUTED;
    void noteColor(int color){noteColor=color;}

    void note(Component message) {
        int height = font.split(message, getRowWidth() - 8).size() * 10 + 12;
        addEntry(new Row(message, List.of(), null, true), height);
    }

    void actions(Component label, List<Button> buttons) {
        row(label, new ArrayList<AbstractWidget>(buttons), 40);
    }

    void clearRows() { clearEntries(); }

    void drawing(int height, Consumer<DrawContext> draw) { addEntry(new Row(Component.empty(), List.of(), draw, false), height); }

    private void row(Component label, List<AbstractWidget> widgets, int height) { addEntry(new Row(label, widgets, null, false), height); }

    record DrawContext(GuiGraphicsExtractor graphics, int x, int y, int width) {}

    final class Row extends ContainerObjectSelectionList.Entry<Row> {
        private final Component label;
        private final List<AbstractWidget> widgets;
        private final Consumer<DrawContext> drawing;
        private final boolean multiline;

        Row(Component label, List<AbstractWidget> widgets, Consumer<DrawContext> drawing, boolean multiline) {
            this.label = label;
            this.widgets = new ArrayList<>(widgets);
            this.drawing = drawing;
            this.multiline = multiline;
        }

        private void layout() {
            int count = widgets.size();
            int widgetWidth = count == 0 ? 0 : Math.max(20, (getContentWidth() - 4 - (count - 1) * 6) / count);
            for (int i = 0; i < count; i++) {
                AbstractWidget widget = widgets.get(i);
                widget.setX(getContentX() + 2 + i * (widgetWidth + 6));
                widget.setY(getContentY() + (label.getString().isEmpty() ? 2 : 13));
                widget.setWidth(widgetWidth);
            }
        }

        @Override public void setX(int x) { super.setX(x); layout(); }
        @Override public void setY(int y) { super.setY(y); layout(); }
        @Override public void setWidth(int width) { super.setWidth(width); layout(); }

        @Override public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY, boolean hovered, float delta) {
            layout();
            if (multiline) {
                int y = getContentY() + 3;
                for (var line : font.split(label, getContentWidth() - 4)) {
                    if(y+9>EditorFormList.this.getBottom())break;
                    if(y>=EditorFormList.this.getY())graphics.text(font, line, getContentX() + 2, y, noteColor, false);
                    y += 10;
                }
            } else if (!label.getString().isEmpty()) {
                String text = label.getString();
                if (font.width(text) > getContentWidth() - 4) text = font.plainSubstrByWidth(text, getContentWidth() - 14) + "…";
                graphics.text(font, text, getContentX() + 2, getContentY() + 1, 0xFFFFDD88, false);
            }
            if (drawing != null) drawing.accept(new DrawContext(graphics, getContentX(), getContentY(), getContentWidth()));
            for (AbstractWidget widget : widgets) {
                // A clipped row must never show a tooltip when the pointer is over the footer.
                boolean inside = mouseY >= EditorFormList.this.getY() && mouseY < EditorFormList.this.getBottom();
                widget.extractRenderState(graphics, inside ? mouseX : -10000, inside ? mouseY : -10000, delta);
            }
        }

        @Override public List<? extends GuiEventListener> children() { return widgets; }
        @Override public List<? extends NarratableEntry> narratables() { return widgets; }
    }
}
