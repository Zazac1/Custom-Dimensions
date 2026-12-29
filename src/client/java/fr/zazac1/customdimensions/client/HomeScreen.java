package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.client.integration.PartnerLink;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Custom Recipe-style home. Target-aware entry point for local blueprints. */
public final class HomeScreen extends Screen {
    private final Screen parent;
    private final boolean targetLocked;
    private EditorTarget target;
    private ProjectWorkspace workspace;

    ProjectWorkspace workspace() { return workspace; }

    void saveWork(Screen origin, Runnable after) {
        try {
            workspace.commit();
            minecraft.gui.setScreen(new ProjectMessageScreen(Component.translatable("customdimensions.work.saved"),
                    Component.translatable("customdimensions.work.install"),after,null));
        } catch (java.io.IOException | RuntimeException error) {
            fr.zazac1.customdimensions.CustomDimensionsMod.LOGGER.warn("Cannot commit dimension library",error);
            Runnable back = () -> minecraft.gui.setScreen(origin);
            minecraft.gui.setScreen(new ProjectMessageScreen(Component.translatable("customdimensions.editor.save_failed"),
                    Component.translatable("customdimensions.work.retry"),back,null));
        }
    }

    private void leave(Runnable next) {
        if (!workspace.dirty()) {
            workspace.discard();
            next.run();
            return;
        }
        minecraft.gui.setScreen(new SaveChangesScreen(this, () -> saveWork(this,next),
                () -> { workspace.discard(); next.run(); }));
    }

    public HomeScreen(Screen parent) {
        this(parent, EditorPreferences.get().selectedTarget(), false);
    }

    public HomeScreen(Screen parent, EditorTarget target, boolean targetLocked) {
        super(Component.translatable("customdimensions.title"));
        this.parent = parent;
        this.target = target.validated(targetLocked);
        this.targetLocked = targetLocked;
        workspace = new ProjectWorkspace(this.target);
    }

    public static HomeScreen fromPauseMenu(Screen parent) {
        return new HomeScreen(parent, EditorTarget.currentWorld(), true);
    }

    public EditorTarget target() { return target; }
    public boolean targetLocked() { return targetLocked; }

    void selectTarget(EditorTarget selected) {
        if (targetLocked) return;
        try { selected = selected.validated(false); }
        catch (IllegalArgumentException unavailable) {
            notice(Component.translatable("customdimensions.worlds.title"),
                    Component.translatable("customdimensions.error.target_unavailable"));
            return;
        }
        if (!EditorPreferences.get().select(selected)) {
            notice(title, Component.translatable("customdimensions.error.preferences_save"));
            return;
        }
        target = selected;
        workspace = new ProjectWorkspace(target);
        minecraft.gui.setScreen(this);
    }

    private void notice(Component heading, Component message) {
        minecraft.gui.setScreen(new AlertScreen(() -> minecraft.gui.setScreen(this), heading, message,
                Component.translatable("customdimensions.button.back"), true) {
            @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mx, int my, float delta) {
                graphics.fillGradient(0, 0, width, height, 0xC0101010, 0xD0101010);
                super.extractRenderState(graphics, mx, my, delta);
            }
            @Override public void onClose() { minecraft.gui.setScreen(HomeScreen.this); }
        });
    }

    @Override public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fillGradient(0, 0, width, height, 0xC0101010, 0xD0101010);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    @Override protected void init() {
        var layout = HomeLayout.of(width, height);
        addRenderableOnly((g, mx, my, dt) -> g.centeredText(font, title, width / 2, layout.titleY(), ScreenStyle.TEXT));

        Component name = target.isGlobal() ? Component.translatable("customdimensions.home.global") : target.displayName();
        String folder = target.folderName();
        Component subtitle = Component.literal("(").append(name).append(")");
        if (!folder.isEmpty() && !folder.equals(target.name())) {
            int room = layout.width() - 64 - font.width(" · ");
            String suffix = font.width(folder) <= room / 2 ? folder
                    : "…" + font.plainSubstrByWidth(folder, room / 2 - font.width("…"), true);
            subtitle = Component.literal(fit(target.name(), room - font.width(suffix)) + " · " + suffix);
        }
        Button select = entry(layout, 0, targetLocked ? "customdimensions.home.current" : "customdimensions.home.select_world",
                subtitle, CustomDimensionsSprites.GLOBE,
                () -> leave(() -> minecraft.gui.setScreen(new WorldTargetSelectScreen(this))));
        select.active = !targetLocked;
        var hint = Component.translatable(targetLocked
                ? "customdimensions.home.current_world_locked" : "customdimensions.home.select_world_hint");
        if (!target.isGlobal()) hint.append("\n").append(name).append("\n").append(folder);
        select.setTooltip(Tooltip.create(hint));

        entry(layout, 1, "customdimensions.home.library", null, CustomDimensionsSprites.LIBRARY,
                () -> minecraft.gui.setScreen(new DimensionLibraryScreen(this)));
        boolean supported = PartnerLink.available();
        String status = supported ? "available" : FabricLoader.getInstance().isModLoaded("custombiomes")
                ? "incompatible" : "optional";
        entry(layout, 2, supported ? "customdimensions.integration.biomes" : "customdimensions.home.discover",
                Component.translatable("customdimensions.home.biomes." + status), CustomDimensionsSprites.SAPLING,
                () -> {
                    if (!supported || !PartnerLink.open(this)) minecraft.gui.setScreen(new PartnerInfoScreen(this, supported));
                });
        entry(layout, 3, "customdimensions.home.create", null, CustomDimensionsSprites.CREATE,
                () -> minecraft.gui.setScreen(new DimensionEditorScreen(this, this, null)));
        entry(layout, 4, "customdimensions.home.dimensions", null, CustomDimensionsSprites.BIOME,
                () -> minecraft.gui.setScreen(new DimensionCatalogScreen(this)));
        var save = entry(layout, 5, "customdimensions.home.save", workspace.dirty()
                ? Component.translatable("customdimensions.work.dirty") : null, CustomDimensionsSprites.SAVE,
                () -> saveWork(this, () -> minecraft.gui.setScreen(this)));
        if (!workspace.dirty()) pending(save, "customdimensions.home.save_hint");
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.export"),
                b -> minecraft.gui.setScreen(new ProjectFilesScreen(this,false)))
                .bounds(width / 2 - 104, layout.filesY(), 100, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("customdimensions.button.import"),
                b -> minecraft.gui.setScreen(new ProjectFilesScreen(this,true)))
                .bounds(width / 2 + 4, layout.filesY(), 100, 20).build());

        var help = Component.translatable("customdimensions.home.help");
        addRenderableWidget(Button.builder(Component.literal("?"),
                        b -> minecraft.gui.setScreen(new DimensionHelpScreen(this,false)))
                .createNarration(n -> help.copy()).tooltip(Tooltip.create(help))
                .bounds(width - 52, layout.utilitiesY(height), 20, 20).build());
        var settings = Component.translatable("customdimensions.settings.title");
        addRenderableWidget(Button.builder(Component.empty(), b -> minecraft.gui.setScreen(new EditorSettingsScreen(this)))
                .createNarration(n -> settings.copy()).tooltip(Tooltip.create(settings))
                .bounds(width - 28, layout.utilitiesY(height), 20, 20).build());
        addRenderableOnly((g, mx, my, dt) -> {
            g.nextStratum();
            CustomDimensionsSprites.draw(g, CustomDimensionsSprites.SETTINGS, width - 26, layout.utilitiesY(height) + 2, 16);
        });
    }

    private void pending(Button button, String reason) {
        button.active = false;
        var hint = Component.translatable(reason);
        if (!reason.equals("customdimensions.home.export_hint") || button.getX() < 116) {
            button.setTooltip(Tooltip.create(hint));
            return;
        }
        // Keep the save button visible when the native tooltip would flip above Export.
        addRenderableOnly((g, mx, my, dt) -> {
            if (button.isHoveredOrFocused()) {
                var lines = font.split(hint, Math.min(button.getX() - 48, 180));
                g.setTooltipForNextFrame(font, lines, 0, height - 18 - lines.size() * 10);
            }
        });
    }

    private Button entry(HomeLayout layout, int row, String key, Component subtitle, Identifier icon, Runnable action) {
        int x = layout.left(), y = layout.rowY(row);
        Component label = Component.translatable(key);
        Button button = addRenderableWidget(Button.builder(Component.empty(), ignored -> action.run())
                .createNarration(n -> subtitle == null ? label.copy() : label.copy().append(". ").append(subtitle))
                .bounds(x, y, layout.width(), HomeLayout.HEIGHT).build());
        addRenderableOnly((g, mx, my, dt) -> {
            g.nextStratum();
            g.centeredText(font, fit(label.getString(), layout.width() - 64), width / 2,
                    y + (subtitle == null ? 10 : 4), button.active ? ScreenStyle.TEXT : row == 0 ? 0xFFCCCCCC : 0xFF777777);
            if (subtitle != null) g.centeredText(font, fit(subtitle.getString(), layout.width() - 64),
                    width / 2, y + 15, button.active ? 0xFFB8B8B8 : 0xFFEEEEEE);
            CustomDimensionsSprites.draw(g, icon, x + (icon.equals(CustomDimensionsSprites.GLOBE) ? 11 : 12), y + 6, 16);
        });
        return button;
    }

    private String fit(String text, int limit) {
        return font.width(text) <= limit ? text : font.plainSubstrByWidth(text, Math.max(0, limit - font.width("…"))) + "…";
    }

    @Override public void onClose() { leave(() -> minecraft.gui.setScreen(parent)); }
}
