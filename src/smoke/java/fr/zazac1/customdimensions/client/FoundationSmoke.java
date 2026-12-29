package fr.zazac1.customdimensions.client;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import fr.zazac1.customdimensions.client.integration.CustomDimensionsClientApiV1;
import fr.zazac1.customdimensions.client.integration.PartnerLink;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

/** New Dimensions-specific checks, confined to this project's own run-smoke-* profiles. */
public final class FoundationSmoke implements ClientModInitializer {
    private final List<String> checks = new ArrayList<>();
    private final List<Scene> scenes = new ArrayList<>();
    private final Map<Path, byte[]> hashes = new LinkedHashMap<>();
    private Screen title;
    private HomeScreen home;
    private WorldTargetSelectScreen picker;
    private int ticks, index, settle, pauseState, nativeScale;
    private boolean opened, requested, verified, finished;
    private boolean family;
    private final String guide=System.getProperty("customdimensions.guideValidation");
    private int titleTicks;
    private final boolean quickScreens=Boolean.getBoolean("customdimensions.quickScreens");
    private final String targetLocale = System.getProperty("customdimensions.targetValidation", "");
    private final String libraryLocale = System.getProperty("customdimensions.libraryValidation", "");
    private final boolean homeOnly = System.getProperty("customdimensions.homeValidation") != null;
    private final boolean tutorialApi = Boolean.getBoolean("customdimensions.tutorialApiValidation");
    private int pauseScaleIndex;
    private volatile boolean captured;

    @Override public void onInitializeClient() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(Minecraft client) {
        if (finished) return;
        if (++ticks > 2400) { finish(client, "Client validation watchdog exceeded"); return; }
        try {
            if(guide!=null && scenes.isEmpty()){
                if(client.gui.screen() instanceof TitleScreen visible && client.gui.overlay()==null){
                    title=visible;
                    titleTicks++;
                    return;
                }
                if(!(client.gui.screen() instanceof DimensionHelpScreen))return;
                require(title!=null&&titleTicks>=39&&client.gameDirectory.getName().startsWith("run-smoke-guide"),"Guide started too early");
                require(client.getLanguageManager().getSelected().equals(guide),"Guide language");
                guideChecks(client);
                return;
            }
            if (title == null) {
                if (!(client.gui.screen() instanceof TitleScreen) || client.gui.overlay() != null || ticks < 80) return;
                require(client.gameDirectory.getName().startsWith("run-smoke-"), "Isolated profile required");
                verifyClientArtifacts(client);
                title = client.gui.screen();
                if (!targetLocale.isEmpty()) {
                    require(client.getLanguageManager().getSelected().equals(targetLocale), "Wrong locale");
                    checks.add("locale-" + targetLocale);
                    if (targetLocale.equals("fr_fr")) prepare(client);
                    targetChecks(client);
                    return;
                }
                if(System.getProperty("customdimensions.filesValidation")!=null){
                    require(client.getLanguageManager().getSelected().equals(System.getProperty("customdimensions.filesValidation")),"File locale");
                    fileChecks(client);
                    return;
                }
                if (!libraryLocale.isEmpty()) {
                    require(client.getLanguageManager().getSelected().equals(libraryLocale), "Wrong locale");
                    checks.add("locale-" + libraryLocale);
                    libraryChecks(client);
                    return;
                }
                if (homeOnly) {
                    addHomeChecks(client);
                    return;
                }
                if (tutorialApi) {
                    client.getWindow().setWindowed(960,720);
                    client.options.guiScale().set(3);
                    client.resizeGui();
                    var probe = new TutorialApiChecks();
                    probe.verifySession(checks);
                    scenes.add(new Scene("api-focus-above", () -> probe, probe::verifyFirst));
                    scenes.add(new Scene("api-focus-below", () -> probe, probe::verifySecond));
                    scenes.add(new Scene("api-target-missing", () -> probe, probe::verifyFallback));
                    scenes.add(new Scene("api-complete", () -> probe, probe::verifyDone));
                    return;
                }
                client.options.guiScale().set(3); client.resizeGui();
                prepare(client);
                family = FabricLoader.getInstance().isModLoaded("customrecipe")
                        && FabricLoader.getInstance().isModLoaded("customloottables");
                scenes.add(new Scene("01-title", () -> title, () -> verifyEntry(client)));
                if (family) for (int value : new int[]{1, 2, 3, 4}) {
                    int scale = value;
                    scenes.add(new Scene("family-title-scale-" + scale, () -> {
                        client.options.guiScale().set(scale); client.resizeGui(); return title;
                    }, () -> verifyFamilyMenu(client.gui.screen(), true)));
                }
                scenes.add(new Scene("02-home", () -> home = new HomeScreen(title), () -> {
                    require(buttons(home).get(0).active, "Target selection unavailable");
                    require(buttons(home).get(4).active && buttons(home).get(3).active
                            && !buttons(home).get(5).active, "Unimplemented actions must be disabled");
                    require(buttons(home).get(2).active, "Partner action must always be present");
                    require(client.options.guiScale().get() == 3, "Home changed native scale");
                    verifyApi(client);
                }));
                scenes.add(new Scene("03-worlds", () -> {
                    press(home, 0); picker = (WorldTargetSelectScreen) client.gui.screen(); return picker;
                }, () -> {
                    require(list().children().size() == 15, "Expected 14 metadata fixtures and one playable world");
                    require(list().maxScrollAmount() > 0, "Long list must scroll");
                    picker.mouseScrolled(list().getX() + 10, list().getY() + 20, 0, -4);
                    require(list().scrollAmount() > 0, "Mouse wheel did not scroll");
                }));
                scenes.add(new Scene("04-search", () -> { search().setValue("BRUMES"); return picker; }, () -> {
                    search().setValue("BRUMES"); require(list().children().size() == 2, "Same-name search failed");
                    search().setValue("cd-fixture-01"); require(list().children().size() == 1, "Folder search failed");
                }));
                scenes.add(new Scene("05-selected-world", () -> {
                    var entry = (net.minecraft.client.gui.components.events.GuiEventListener) list().children().getFirst();
                    list().setFocused(entry); picker.setFocused(list());
                    require(picker.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)), "Enter not handled");
                    require(client.gui.screen() == home, "Selection lost parent");
                    return home;
                }, () -> {
                    require(home.target().savePath().endsWith("cd-fixture-01"), "Wrong homonymous world selected");
                    require(new HomeScreen(title).target().equals(home.target()), "Selection was not remembered");
                    try {
                        var json = com.google.gson.JsonParser.parseString(Files.readString(client.gameDirectory.toPath()
                                .resolve("config/customdimensions-editor.json"))).getAsJsonObject();
                        require(json.get("selected_world_path").getAsString().equals(home.target().savePath()), "Exact path not persisted");
                    } catch (Exception error) { throw new IllegalStateException(error); }
                }));
                scenes.add(new Scene("06-library", () -> { press(home, 1); return client.gui.screen(); }, () -> {
                    require(client.gui.screen() instanceof DimensionLibraryScreen, "Library missing");
                    client.gui.screen().onClose(); require(client.gui.screen() == home, "Library lost parent");
                }));
                scenes.add(new Scene("07-partner", () -> { press(home, 2); return client.gui.screen(); }, () -> {
                    if (!PartnerLink.available()) {
                        require(client.gui.screen() instanceof PartnerInfoScreen, "Missing partner presentation");
                        require(!buttons(client.gui.screen()).getFirst().active, "Unknown Modrinth URL must be disabled");
                    } else {
                        require(client.gui.screen().getClass().getName().startsWith("fr.zazac1.custombiomes."), "Partner API did not open Biomes");
                        verifyPartnerContext(client.gui.screen(), home.target(), false);
                        verifyReciprocal(client, home.target(), false);
                    }
                    client.gui.screen().onClose(); require(client.gui.screen() == home, "Partner lost parent");
                }));
                scenes.add(new Scene("08-settings", () -> {
                    client.gui.setScreen(home); press(home, 9); return client.gui.screen();
                }, () -> require(client.gui.screen() instanceof EditorSettingsScreen, "Settings missing")));
                scenes.add(new Scene("09-no-results", () -> {
                    client.gui.setScreen(home); press(home, 0); picker = (WorldTargetSelectScreen) client.gui.screen(); search().setValue("no-world-matches-this"); return picker;
                }, () -> { search().setValue("no-world-matches-this"); require(list().children().isEmpty(), "No-results failed"); }));
                scenes.add(new Scene("10-global", () -> { press(picker, 0); return home; }, () -> {
                    require(home.target().isGlobal(), "Global selection failed");
                    home.onClose(); require(client.gui.screen() == title, "Home lost original parent");
                }));
                if(Boolean.getBoolean("customdimensions.editorValidation")){
                    if(quickScreens)scenes.clear();
                    var edit=new EditorSmokeChecks();
                    scenes.add(new Scene("editor-catalog",()->edit.catalog(title),()->require(client.gui.screen().width==640,"Catalog reference width")));
                    scenes.add(new Scene(PartnerLink.available()?"editor-catalog-managed":"editor-catalog-s1",edit::smallCatalog,edit::verifyCatalog));
                    scenes.add(new Scene("editor-flat",edit::flat,edit::verifyFlat));
                    scenes.add(new Scene("editor-general",()->edit.create(title),edit::verifyGeneral));
                    scenes.add(new Scene("editor-biomes",edit::biomes,edit::selectClimate));
                    scenes.add(new Scene("editor-climate",edit::climate,edit::editClimate));
                    scenes.add(new Scene("editor-json",edit::json,edit::editJson));
                    scenes.add(new Scene("editor-native-data",edit::nativeData,edit::editNoise));
                    scenes.add(new Scene("editor-dimension-json",edit::dimensionJson,edit::editDimensionJson));
                    scenes.add(new Scene("editor-export",edit::export,edit::verifyExport));
                    scenes.add(new Scene("editor-reopen",edit::reopen,edit::verifyReopen));
                    scenes.add(new Scene("editor-discard",edit::discard,edit::verifyDiscard));
                    scenes.add(new Scene("editor-io-failure",edit::ioFailure,edit::verifyIoFailure));
                    scenes.add(new Scene("editor-compact",edit::compact,edit::verifyCompact));
                    scenes.add(new Scene("editor-compact-json",edit::compactJson,edit::verifyCompactJson));
                    if(quickScreens)return;
                }
                scenes.add(new Scene("11-native-scale-home", () -> {
                    client.options.guiScale().set(4); client.resizeGui();
                    return home = new HomeScreen(title);
                }, () -> require(client.options.guiScale().get() == (PartnerLink.available() ? 3 : 4), "Unexpected GUI scale owner")));
                scenes.add(new Scene("12-compact-home", () -> {
                    client.getWindow().setWindowed(960, 720);
                    client.options.guiScale().set(3); client.resizeGui();
                    nativeScale = client.options.guiScale().get();
                    return home = new HomeScreen(title);
                }, () -> require(client.options.guiScale().get() == (PartnerLink.available() ? 3 : nativeScale), "Unexpected GUI scale owner")));
                scenes.add(new Scene("13-compact-partner", () -> { press(home, 2); return client.gui.screen(); }, () -> {}));
            }
            if (index >= scenes.size()) {
                if (quickScreens || homeOnly || !libraryLocale.isEmpty() || tutorialApi || targetLocale.equals("en_us")) { finish(client, ""); return; }
                if (pauseState == 0) {
                    client.options.renderDistance().set(2); client.options.simulationDistance().set(5);
                    client.createWorldOpenFlows().openWorld("cd-playable", () -> client.gui.setScreen(title));
                    pauseState = 1; return;
                }
                if (pauseState == 1) {
                    if (client.player == null || client.level == null || client.gui.overlay() != null) return;
                    if(Boolean.getBoolean("customdimensions.editorValidation")&&fr.zazac1.customdimensions.DimensionCatalog.forWorld(Path.of(EditorTarget.currentWorld().savePath())).world()==null)return;
                    Screen pause = new PauseScreen(true); client.gui.setScreen(pause);
                    Button entry = buttons(pause).stream().filter(button -> button.getX() == pause.width - 28
                            && button.getY() == EditorMenuButton.y(pause.height, false)).findFirst().orElseThrow();
                    press(entry); home = (HomeScreen) client.gui.screen();
                    require(home.targetLocked(), "Pause target not locked");
                    require(home.target().savePath().endsWith("cd-playable"), "Pause used display name instead of exact save path");
                    require(!buttons(home).getFirst().active, "Locked selector active");
                    try { new WorldTargetSelectScreen(home); throw new AssertionError("Locked selector constructed"); }
                    catch (IllegalArgumentException expected) { }
                    var apiHome = (HomeScreen) CustomDimensionsClientApiV1.createHome(home, context(home.target(), true));
                    require(apiHome.targetLocked() && apiHome.target().equals(home.target()), "API lost locked world");
                    client.gui.setScreen(apiHome); apiHome.onClose(); require(client.gui.screen() == home, "API lost parent");
                    press(home, 2);
                    if (PartnerLink.available()) {
                        verifyPartnerContext(client.gui.screen(), home.target(), true);
                        verifyReciprocal(client, home.target(), true);
                    }
                    client.gui.screen().onClose(); require(client.gui.screen() == home, "Locked partner return lost parent");
                    home.onClose(); require(client.gui.screen() == pause, "Pause return lost parent");
                    client.gui.setScreen(home);
                    if(Boolean.getBoolean("customdimensions.editorValidation")){
                        EditorSmokeChecks.live(home);
                        checks.add("loaded-world-native-preset-expanded-through-UI");
                        checks.add("live-export-rejects-missing-biome-keeps-draft-and-allows-repair");
                    }
                    checks.add("pause-exact-save-lock-and-API-context");
                    pauseState = 2; settle = 0; requested = false; captured = false; return;
                }
                if (++settle < (quickScreens?10:25)) return;
                if (pauseState == 2) {
                    if (!requested) { capture(client, "14-pause-locked"); return; }
                    if (!captured) return;
                    if (family) {
                        client.getWindow().setWindowed(1920, 1080);
                        client.gui.setScreen(new PauseScreen(true));
                        pauseState = 3; settle = 0; requested = false; captured = false; return;
                    }
                }
                if (family && pauseState == 3) {
                    if (pauseScaleIndex == 4) {
                        pauseState = 4;
                    } else {
                        // The first complete pause tick releases the editor's GUI scale owner.
                        client.options.guiScale().set(pauseScaleIndex + 1); client.resizeGui();
                        client.gui.setScreen(new PauseScreen(true));
                        pauseState = 5; settle = 0; requested = false; captured = false; return;
                    }
                }
                if (family && pauseState == 5) {
                    verifyFamilyMenu(client.gui.screen(), false);
                    if (!requested) { capture(client, "family-pause-scale-" + (pauseScaleIndex + 1)); return; }
                    if (!captured) return;
                    checks.add("family-pause-scale-" + (pauseScaleIndex + 1));
                    pauseScaleIndex++; pauseState = 3; settle = 0; requested = false; captured = false; return;
                }
                for (var entry : hashes.entrySet()) require(java.util.Arrays.equals(entry.getValue(), hash(entry.getKey())), "World picker modified metadata");
                for (Path file : hashes.keySet()) require(!Files.exists(file.getParent().resolve("session.lock")), "Picker locked a fixture");
                checks.add("metadata-fixtures-byte-identical-no-world-lock");
                finish(client, ""); return;
            }
            Scene scene = scenes.get(index);
            if (!opened) {
                client.gui.setScreen(scene.open().get()); opened = true; settle = 0; captured = false;
            }
            if (client.gui.overlay() != null || !ready(client.gui.screen()) || ++settle < (quickScreens?10:25)) return;
            bounds(client.gui.screen());
            if (!requested) { capture(client, scene.name()); return; }
            if (!captured) return;
            if (!verified) { scene.verify().run(); verified = true; }
            checks.add(scene.name()); index++; opened = false; requested = false; verified = false;
        } catch (Throwable error) { error.printStackTrace(); finish(client, error.toString()); }
    }

    private void targetChecks(Minecraft client) {
        client.getWindow().setWindowed(854, 480);
        client.options.guiScale().set(1);
        client.resizeGui();
        scenes.add(new Scene("target-title", () -> title, () -> {
            Button entry = buttons(title).stream().filter(b -> b.getX() == title.width - 28
                    && b.getY() == EditorMenuButton.y(title.height, true)).findFirst().orElseThrow();
            click(title, entry, InputConstants.MOUSE_BUTTON_LEFT);
            home = (HomeScreen) client.gui.screen();
            click(home, buttons(home).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
            picker = (WorldTargetSelectScreen) client.gui.screen();
        }));
        boolean empty = targetLocale.equals("en_us");
        scenes.add(new Scene("target-854x480-s1", () -> picker, () -> {
            require(picker.width == 854 && picker.height == 480, "Reference resolution");
            require(search().getX() == 327 && search().getY() == 52
                    && search().getWidth() == 200 && search().getHeight() == 18, "Search geometry");
            require(list().children().size() == (empty ? 0 : 15), "Wrong world count");
            require(picker.keyPressed(new KeyEvent(InputConstants.KEY_F5, 0, 0)), "F5 refresh");
        }));
        scenes.add(new Scene("target-1920x1080-s3", () -> {
            client.getWindow().setWindowed(1920,1080);
            client.options.guiScale().set(3);
            client.resizeGui();
            return picker;
        }, () -> {
            require(picker.width == 640 && picker.height == 360, "Logical resolution");
            require(list().children().size() == (empty ? 0 : 15), "Refresh lost fixtures");
            if (empty) {
                picker.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE,0,0));
                require(client.gui.screen() == home && home.target().isGlobal(), "Escape changed target");
                return;
            }
            for (int other : new int[]{InputConstants.MOUSE_BUTTON_MIDDLE, InputConstants.MOUSE_BUTTON_RIGHT}) {
                picker.mouseClicked(new MouseButtonEvent(250, 94, new MouseButtonInfo(other, 0)), false);
                require(client.gui.screen() == picker && home.target().isGlobal(), "Secondary click changed target");
            }
            picker.mouseScrolled(250, 94, 0, -4);
            require(list().scrollAmount() > 0, "Scroll failed");
            search().setValue("BRUMES");
            require(list().children().size() == 2, "Same-name filter");
        }));
        if (empty) return;
        scenes.add(new Scene("target-homonyms", () -> {
            client.getWindow().setWindowed(960,720);
            client.resizeGui();
            return picker;
        }, () -> {
            require(search().getValue().equals("BRUMES") && list().children().size() == 2, "Resize lost query");
            picker.mouseClicked(new MouseButtonEvent(125, 94, new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0)), false);
            require(client.gui.screen() == home && home.target().savePath().endsWith("cd-fixture-00"), "Primary click");
            click(home, buttons(home).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
            picker = (WorldTargetSelectScreen) client.gui.screen();
            search().setValue("cd-fixture-01");
        }));
        scenes.add(new Scene("target-folder", () -> picker, () -> {
            require(list().children().size() == 1, "Folder filter");
            picker.setFocused(search());
            require(picker.keyPressed(new KeyEvent(InputConstants.KEY_RETURN,0,0)), "Single match Enter");
            require(client.gui.screen() == home && home.target().savePath().endsWith("cd-fixture-01")
                    && new HomeScreen(title).target().equals(home.target()), "Wrong save persisted");
        }));
        scenes.add(new Scene("target-selected", () -> home, () -> {
            click(home, buttons(home).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
            picker = (WorldTargetSelectScreen) client.gui.screen();
            search().setValue("cd-fixture-13");
        }));
        scenes.add(new Scene("target-unreadable", () -> picker, () -> {
            require(list().children().size() == 1, "Unreadable fixture missing");
            search().setValue("no-match");
        }));
        scenes.add(new Scene("target-no-results", () -> picker, () -> {
            require(list().children().isEmpty(), "Filter should be empty");
            Path temp = client.gameDirectory.toPath().resolve("config/customdimensions-editor.json.tmp");
            try {
                Files.createDirectory(temp);
                try {
                    click(picker, buttons(picker).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
                    require(client.gui.screen() instanceof net.minecraft.client.gui.screens.AlertScreen
                            && home.target().savePath().endsWith("cd-fixture-01")
                            && new HomeScreen(title).target().equals(home.target()), "Failed save changed target");
                    client.gui.screen().onClose();
                    checks.add("failed-preference-write-restores-selection");
                } finally { Files.delete(temp); }
            } catch (java.io.IOException error) { throw new IllegalStateException(error); }
            click(home, buttons(home).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
            picker = (WorldTargetSelectScreen) client.gui.screen();
            click(picker, buttons(picker).getFirst(), InputConstants.MOUSE_BUTTON_LEFT);
            require(client.gui.screen() == home && home.target().isGlobal(), "Global choice");
            require(!Files.exists(client.gameDirectory.toPath().resolve("config/customdimensions-projects.json")),
                    "Browsing wrote to the library");
            home.onClose();
        }));
    }

    private void action(Minecraft client, String key) {
        Screen screen=client.gui.screen();
        var label=key.equals("guide.resume")?DimensionHelpScreen.resumeLabel().getString():
                net.minecraft.network.chat.Component.translatable("customdimensions."+key).getString();
        var button=buttons(screen).stream().filter(b -> b.visible && b.getMessage().getString().equals(label))
                .findFirst().orElseThrow(() -> new AssertionError("Missing "+key));
        require(button.active, "Disabled "+key);
        click(screen,button,InputConstants.MOUSE_BUTTON_LEFT);
    }

    private void guideChecks(Minecraft client) {
        client.options.guiScale().set(3);client.resizeGui();
        var profile=client.gameDirectory.toPath();
        scenes.add(new Scene("guide-invite",()->client.gui.screen(),()->{
            action(client,"guide.later");
            require(client.gui.screen()==title&&!Files.exists(profile.resolve("config/customdimensions-guide.json")),"Later persisted");
            client.gui.setScreen(new DimensionHelpScreen(title,true));action(client,"guide.skip");
            require(client.gui.screen()==title&&GuideSettings.next.isEmpty(),"Skip not persisted");
            client.gui.setScreen(new DimensionHelpScreen(title,true));action(client,"guide.start");
        }));
        for(int i=0;i<WorkshopGuide.STEPS.size();i++){
            int step=i;
            scenes.add(new Scene("guide-"+WorkshopGuide.STEPS.get(i),()->client.gui.screen(),()->{
                require(client.gui.screen() instanceof WorkshopGuide demo&&demo.step()==step,"Guide sequence");
                if(step==2){
                    action(client,"guide.prev");require(((WorkshopGuide)client.gui.screen()).step()==1,"Previous");
                    action(client,"guide.next");action(client,"guide.quit");require(client.gui.screen()==title,"Title return");
                    home=new HomeScreen(title,EditorTarget.GLOBAL,false);client.gui.setScreen(home);press(home,8);
                    return;
                }
                action(client,step==7?"guide.finish":"guide.next");
            }));
            if(step==2)scenes.add(new Scene("guide-resume",()->client.gui.screen(),()->{
                try{
                    var data=fr.zazac1.customdimensions.StrictJson.object(Files.readAllBytes(profile.resolve("config/customdimensions-guide.json")));
                    require(data.get("next").getAsString().equals("general"),"Unexpected checkpoint");
                }catch(java.io.IOException error){throw new IllegalStateException(error);}
                action(client,"guide.resume");
                require(((WorkshopGuide)client.gui.screen()).step()==2,"Resume failed");
                action(client,"guide.next");
            }));
        }
        scenes.add(new Scene("guide-complete",()->client.gui.screen(),()->{
            require(GuideSettings.next.isEmpty()&&!Files.exists(profile.resolve("config/customdimensions-projects.json"))
                    &&!Files.exists(profile.resolve("exports/customdimensions"))&&!Files.exists(profile.resolve("config/customdimensions-editor.json")),
                    "Guide created user data");
            client.gui.screen().onClose();
            action(client,"guide.verify");
        }));
        scenes.add(new Scene("guide-topic",()->client.gui.screen(),()->{
            client.gui.screen().onClose();
            action(client,"guide.discord");
            require(client.gui.screen() instanceof net.minecraft.client.gui.screens.ConfirmLinkScreen,"Discord lacks confirmation");
            client.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE,0,0));
            require(client.gui.screen() instanceof DimensionHelpScreen,"Link cancel");
            client.gui.screen().onClose();require(client.gui.screen()==home,"Help parent");
            press(home,9);
        }));
        scenes.add(new Scene("guide-settings",()->client.gui.screen(),()->{
            action(client,"guide.auto");require(GuideSettings.tabs,"No separate tab");
            action(client,"guide.tabs");action(client,"guide.prompt_off");
            require(!GuideSettings.tabs && GuideSettings.next.equals("fresh"),"Settings");
            action(client,"guide.prompt_on");
            client.gui.screen().onClose();press(home,3);
            var editor=(DimensionEditorScreen)client.gui.screen();
            editor.draft.name="Unsaved";
            press(editor,0);
        }));
        scenes.add(new Scene("guide-context",()->client.gui.screen(),()->{
            action(client,"guide.example_button");
            require(client.gui.screen() instanceof WorkshopGuide,"Context guide");
            client.gui.screen().onClose();
            client.gui.screen().onClose();
            require(client.gui.screen() instanceof DimensionEditorScreen editor && editor.draft.name.equals("Unsaved"),"Context help lost draft");
            client.gui.setScreen(home);press(home,8);
            client.getWindow().setWindowed(960,720);client.resizeGui();
        }));
        scenes.add(new Scene("guide-help-compact",()->client.gui.screen(),()->action(client,"guide.replay")));
        for(int i=0;i<WorkshopGuide.STEPS.size();i++){
            int index=i;
            scenes.add(new Scene(i==0?"guide-compact":"guide-compact-"+WorkshopGuide.STEPS.get(i),()->client.gui.screen(),()->{
                require(client.gui.screen().width==320 && ((WorkshopGuide)client.gui.screen()).step()==index,"Compact replay");
                if(index+1<WorkshopGuide.STEPS.size())action(client,"guide.next");
                else {
                    client.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE,0,0));
                    require(client.gui.screen() instanceof DimensionHelpScreen&&!home.workspace().dirty(),"Escape lost help or changed library");
                }
            }));
        }
    }

    private Path share;
    private void fileChecks(Minecraft client){
        client.getWindow().setWindowed(854,480);
        client.options.guiScale().set(1);client.resizeGui();
        var profile=client.gameDirectory.toPath();
        var library=profile.resolve("config/customdimensions-projects.json");
        var sample=profile.resolve("imports/customdimensions/sample.zip");
        var out=profile.resolve("exports/customdimensions");
        scenes.add(new Scene("files-empty",()->{
            home=new HomeScreen(title,EditorTarget.GLOBAL,false);
            client.gui.setScreen(home);press(home,6);
            return client.gui.screen();
        },()->{
            require(!buttons(client.gui.screen()).getFirst().active,"Empty export");
            client.gui.screen().onClose();
            press(home,3);action(client,"editor.save");client.gui.screen().onClose();
            require(home.workspace().dirty(),"No staged project");
            press(home,6);
        }));
        scenes.add(new Scene("files-formats",()->client.gui.screen(),()->{
            require(client.gui.screen().width==854,"Export resolution");
            action(client,"files.share");
        }));
        scenes.add(new Scene("files-shared",()->client.gui.screen(),()->{
            try(var files=Files.list(out)){
                share=files.filter(p->p.toString().endsWith(".json")).findFirst().orElseThrow();
                require(!Files.readString(share).contains("projectKey")&&!Files.exists(library),"Share leaked keys or saved early");
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
            client.gui.screen().onClose();
            press(home,7);client.gui.screen().onFilesDrop(List.of(share));
        }));
        scenes.add(new Scene("files-conflict",()->client.gui.screen(),()->{
            require(client.gui.screen() instanceof ProjectMessageScreen && buttons(client.gui.screen()).size()==1,"Duplicate imported");
            client.gui.screen().onClose();client.gui.screen().onClose();
            require(client.gui.screen()==home,"Wrong files parent");
            home.workspace().undo();
            require(!home.workspace().dirty(),"Undo after failed import");
            press(home,7);
        }));
        scenes.add(new Scene("files-list",()->client.gui.screen(),()->{
            client.gui.screen().onFilesDrop(List.of(share));
            client.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE,0,0));
            require(!home.workspace().dirty()&&client.gui.screen() instanceof ProjectFilesScreen,"Escape accepted import");
            checks.add("files-escape");
            client.gui.screen().onFilesDrop(List.of(share));
            click(client.gui.screen(),buttons(client.gui.screen()).get(1),InputConstants.MOUSE_BUTTON_LEFT);
            require(!home.workspace().dirty()&&client.gui.screen() instanceof ProjectFilesScreen,"Cancelled import");
            checks.add("files-cancel");
            client.gui.screen().onFilesDrop(List.of(share));
        }));
        scenes.add(new Scene("files-confirm",()->client.gui.screen(),()->{
            action(client,"files.confirm");
            require(home.workspace().dirty()&&!Files.exists(library)&&client.gui.screen() instanceof DimensionLibraryScreen,"Early persistence");
            action(client,"work.undo");require(!home.workspace().dirty(),"Cannot undo import");
            client.gui.screen().onClose();press(home,7);client.gui.screen().onFilesDrop(List.of(share));action(client,"files.confirm");
            action(client,"home.save");client.gui.screen().onClose();client.gui.screen().onClose();
            require(client.gui.screen()==home&&Files.exists(library),"Import not saved");
            client.getWindow().setWindowed(1920,1080);client.options.guiScale().set(3);client.resizeGui();
            press(home,7);
        }));
        if(Files.exists(sample)){
            scenes.add(new Scene("files-biomes",()->{
                client.gui.screen().onFilesDrop(List.of(sample));return client.gui.screen();
            },()->{
                action(client,"files.confirm");
                var names=home.workspace().index().orElseThrow().entries().keySet();
                var id=names.stream().filter(k->!k.startsWith("minecraft:")).findFirst().orElseThrow();
                try{
                    var project=home.workspace().list().getFirst();
                    project.source(fr.zazac1.customdimensions.GenerationSettings.fixed(id));
                    home.workspace().put(project);
                }catch(java.io.IOException e){throw new IllegalStateException(e);}
                press(home,1);press(client.gui.screen(),1);action(client,"work.edit");
            }));
            scenes.add(new Scene("files-indexed",()->client.gui.screen(),()->{
                require(client.gui.screen() instanceof DimensionEditorScreen,"Indexed editor missing");
                client.gui.screen().onClose();client.gui.screen().onClose();
            }));
        } else scenes.add(new Scene("files-no-index",()->client.gui.screen(),()->client.gui.screen().onClose()));
        scenes.add(new Scene("files-pack",()->{
            press(home,6);action(client,"files.pack");return client.gui.screen();
        },()->{
            try(var files=Files.list(out);var zip=new java.util.zip.ZipFile(files.filter(p->p.toString().endsWith(".zip")).findFirst().orElseThrow().toFile())){
                String report=new String(zip.getInputStream(zip.getEntry(fr.zazac1.customdimensions.DimensionPack.REPORT)).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                require(report.contains("INDEXED")==Files.exists(sample),"Missing Biomes report status");
                require(zip.stream().noneMatch(entry->entry.getName().contains("worldgen/biome/")),"Partner data copied");
                require(home.workspace().dirty()==Files.exists(sample),"Export changed working set");
            }catch(java.io.IOException e){throw new IllegalStateException(e);}
            client.gui.screen().onClose();client.getWindow().setWindowed(960,720);client.resizeGui();press(home,7);
            client.gui.screen().onFilesDrop(List.of(library));
        }));
        scenes.add(new Scene("files-invalid-compact",()->client.gui.screen(),()->{
            require(client.gui.screen().width==320 && client.gui.screen() instanceof ProjectMessageScreen
                    &&buttons(client.gui.screen()).size()==1,"Wrong compact rejection");
            client.gui.screen().onClose();client.gui.screen().onClose();
            require(client.gui.screen()==home,"Files parent lost");
        }));
    }

    private void libraryChecks(Minecraft client) {
        client.getWindow().setWindowed(1920,1080);
        client.options.guiScale().set(3);
        client.resizeGui();
        var file=client.gameDirectory.toPath().resolve("config/customdimensions-projects.json");
        scenes.add(new Scene("library-title", () -> title, () -> {
            Button entry = buttons(title).stream().filter(b -> b.getX() == title.width - 28
                    && b.getY() == EditorMenuButton.y(title.height, true)).findFirst().orElseThrow();
            click(title,entry,InputConstants.MOUSE_BUTTON_LEFT);
            home=(HomeScreen)client.gui.screen();
            click(home,buttons(home).get(1),InputConstants.MOUSE_BUTTON_LEFT);
        }));
        scenes.add(new Scene("library-empty", () -> client.gui.screen(), () -> {
            require(client.gui.screen() instanceof DimensionLibraryScreen && !Files.exists(file),"Empty library");
            action(client,"work.add");
            require(client.gui.screen() instanceof DimensionEditorScreen,"Create failed");
            action(client,"editor.save");
            require(home.workspace().dirty() && !Files.exists(file),"Draft persisted without save");
            client.gui.screen().onClose();
        }));
        scenes.add(new Scene("library-draft", () -> client.gui.screen(), () -> {
            require(client.gui.screen() instanceof DimensionLibraryScreen,"Missing library");
            var screen=client.gui.screen();
            click(screen,buttons(screen).get(1),InputConstants.MOUSE_BUTTON_LEFT);
            action(client,"work.remove");
        }));
        scenes.add(new Scene("library-delete", () -> client.gui.screen(), () -> {
            press(client.gui.screen(),0);
            require(!home.workspace().dirty() && home.workspace().canUndo(),"Delete failed");
            action(client,"work.undo");
            require(home.workspace().dirty() && !Files.exists(file),"Undo failed");
            client.gui.screen().onClose();
        }));
        scenes.add(new Scene("library-home-dirty", () -> home, () -> {
            require(buttons(home).get(5).active,"Home Save disabled");
            click(home,buttons(home).get(0),InputConstants.MOUSE_BUTTON_LEFT);
        }));
        scenes.add(new Scene("library-exit", () -> client.gui.screen(), () -> {
            require(client.gui.screen() instanceof SaveChangesScreen,"No exit guard");
            client.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE,0,0));
            require(client.gui.screen()==home && home.workspace().dirty(),"Escape discarded draft");
            checks.add("escape-kept-staged-work");
            click(home,buttons(home).get(5),InputConstants.MOUSE_BUTTON_LEFT);
        }));
        scenes.add(new Scene("library-saved", () -> client.gui.screen(), () -> {
            require(client.gui.screen() instanceof ProjectMessageScreen
                    && Files.exists(file) && !home.workspace().dirty(),"Commit failed");
            client.gui.screen().onClose();
            click(home,buttons(home).get(1),InputConstants.MOUSE_BUTTON_LEFT);
        }));
        scenes.add(new Scene("library-reopened", () -> client.gui.screen(), () -> {
            var screen=client.gui.screen();
            click(screen,buttons(screen).get(1),InputConstants.MOUSE_BUTTON_LEFT);
            action(client,"work.edit");
            require(client.gui.screen() instanceof DimensionEditorScreen,"Reopen failed");
            client.gui.screen().onClose();
            try {
                var seed=home.workspace().list().getFirst();
                var clone=seed.copy();
                clone.projectKey=java.util.UUID.randomUUID().toString();
                try { home.workspace().put(clone);throw new AssertionError("Accepted duplicate"); }
                catch(java.io.IOException expected) { require(!home.workspace().dirty(),"Invalid mutation changed state"); }
                for(int i=1;i<=12;i++) {
                    var p=seed.copy();
                    p.projectKey=java.util.UUID.randomUUID().toString();
                    p.id="example:forest_"+i;
                    p.name="Forêt des Brumes "+i;
                    home.workspace().put(p);
                }
            } catch(java.io.IOException error) { throw new IllegalStateException(error); }
            client.getWindow().setWindowed(960,720);
            client.resizeGui();
        }));
        scenes.add(new Scene("library-compact", () -> client.gui.screen(), () -> {
            var screen=client.gui.screen();
            require(screen.width==320 && screen.height==240,"Compact resize");
            Button pageDown=buttons(screen).stream().filter(b -> b.getMessage().getString().equals("▼")).findFirst().orElseThrow();
            Button pageUp=buttons(screen).stream().filter(b -> b.getMessage().getString().equals("▲")).findFirst().orElseThrow();
            require(!pageUp.active && pageDown.active,"Wrong first page");
            click(screen,pageDown,InputConstants.MOUSE_BUTTON_LEFT);
            require(pageUp.active,"Pagination did not advance");
            click(screen,pageUp,InputConstants.MOUSE_BUTTON_LEFT);
            require(!pageUp.active,"Pagination did not return");
            checks.add("pagination-next-and-back");
            require(screen.mouseScrolled(100,80,0,-1) && pageUp.active,"Wheel");
            var input=(EditBox) screen.children().stream().filter(EditBox.class::isInstance).findFirst().orElseThrow();
            input.setValue("FOREST_12");
            click(screen,buttons(screen).get(1),InputConstants.MOUSE_BUTTON_LEFT);
        }));
        scenes.add(new Scene("library-filtered", () -> client.gui.screen(), () -> {
            action(client,"work.edit");
            require(((DimensionEditorScreen)client.gui.screen()).project().id.equals("example:forest_12"),"Filter selected wrong id");
            client.gui.screen().onClose();
            var screen=client.gui.screen();
            require(((EditBox)screen.children().stream().filter(EditBox.class::isInstance).findFirst().orElseThrow())
                    .getValue().equals("FOREST_12"),"Lost search");
            try {
                byte[] original=Files.readAllBytes(file);
                Files.writeString(file," ",java.nio.file.StandardOpenOption.APPEND);
                action(client,"home.save");
                require(home.workspace().dirty() && Files.size(file)==original.length+1,"Concurrent save lost changes");
                client.gui.screen().onClose();
                require(client.gui.screen()==screen,"Failed save lost origin");
                client.gui.screen().onClose();
                home.onClose();
                action(client,"work.discard");
                require(client.gui.screen()==title && !home.workspace().dirty()
                        && DimensionProjectStore.list(EditorTarget.GLOBAL).size()==1,"Discard or persistence failed");
                checks.add("library-conflict-rejected-discard-left-original-project");
            } catch(java.io.IOException error) { throw new IllegalStateException(error); }
        }));
    }

    private void addHomeChecks(Minecraft client) {
        String locale = client.getLanguageManager().getSelected();
        require(locale.equals(System.getProperty("customdimensions.homeValidation")), "Unexpected language " + locale);
        checks.add("locale-" + locale);
        client.options.guiScale().set(3);
        client.resizeGui();
        scenes.add(new Scene("title", () -> title, () -> {
            Button entry = buttons(title).stream().filter(b -> b.getX() == title.width - 28
                    && b.getY() == EditorMenuButton.y(title.height, true)).findFirst().orElseThrow();
            for (int other : new int[]{InputConstants.MOUSE_BUTTON_RIGHT, InputConstants.MOUSE_BUTTON_MIDDLE}) {
                click(title, entry, other);
                require(client.gui.screen() == title, "Non-primary click opened editor");
            }
            click(title, entry, InputConstants.MOUSE_BUTTON_LEFT);
            home = (HomeScreen) client.gui.screen();
            require(home.target().isGlobal(), "Fresh profile should be global");
        }));
        for (int[] size : List.of(new int[]{1920,1080,3}, new int[]{1920,1080,4},
                new int[]{960,600,2}, new int[]{960,600,1}, new int[]{960,720,3})) {
            int w = size[0], h = size[1], scale = size[2];
            scenes.add(new Scene("home-" + w + "x" + h + "-s" + scale, () -> {
                client.getWindow().setWindowed(w, h);
                client.options.guiScale().set(scale);
                client.resizeGui();
                return home;
            }, () -> {
                require(client.gui.screen() == home && home.width == w / scale && home.height == h / scale,
                        "Wrong logical size " + home.width + "x" + home.height);
                require(client.options.guiScale().get() == scale, "Scale changed");
                var controls = buttons(home);
                require(controls.size() == 10, "Missing home control");
                require(controls.get(8).getY() == controls.get(9).getY()
                        && (home.height >= 274 || controls.get(8).getY() == controls.get(6).getY()), "Utility row");
                int first = home.height / 2 - (home.height < 274 ? 97 : 104);
                for (int i = 0; i < controls.size(); i++) {
                    Button a = controls.get(i);
                    if (i < 6) require(a.getX() == home.width / 2 - 130 && a.getWidth() == 260 && a.getHeight() == 28
                            && a.getY() == first + i * (home.height < 274 ? 31 : 36), "Wrong row " + i);
                    for (int j = 0; j < i; j++) {
                        Button b = controls.get(j);
                        require(a.getRight() <= b.getX() || b.getRight() <= a.getX() ||
                                a.getBottom() <= b.getY() || b.getBottom() <= a.getY(), "Overlap " + i + "/" + j);
                    }
                }
                require(controls.get(6).getX() == home.width / 2 - 104 && controls.get(7).getX() == home.width / 2 + 4
                        && controls.get(8).getX() == home.width - 52 && controls.get(9).getX() == home.width - 28,
                        "File or help alignment");
                for (int i : new int[]{5}) {
                    require(!controls.get(i).active, "Unimplemented command active");
                    click(home, controls.get(i), InputConstants.MOUSE_BUTTON_LEFT);
                    require(client.gui.screen() == home, "Disabled action navigated");
                }
            }));
        }
        scenes.add(new Scene("help-reference", () -> {
            client.getWindow().setWindowed(1920, 1080);
            client.options.guiScale().set(3);
            client.resizeGui();
            click(home, buttons(home).get(8), InputConstants.MOUSE_BUTTON_LEFT);
            return client.gui.screen();
        }, () -> {
            require(client.gui.screen().width == 640 && client.gui.screen().height == 360, "Help reference size");
            action(client,"button.back");
            require(client.gui.screen() == home, "Back from help lost parent");
        }));
        scenes.add(new Scene("help-compact", () -> {
            client.getWindow().setWindowed(960, 720);
            client.resizeGui();
            home.setFocused(buttons(home).get(8));
            require(home.keyPressed(new KeyEvent(InputConstants.KEY_RETURN, 0, 0)), "Help Enter failed");
            require(client.gui.screen() instanceof DimensionHelpScreen, "Help missing");
            return client.gui.screen();
        }, () -> {
            client.gui.screen().keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
            require(client.gui.screen() == home, "Help lost parent");
            click(home, buttons(home).get(9), InputConstants.MOUSE_BUTTON_LEFT);
            require(client.gui.screen() instanceof EditorSettingsScreen, "Settings click failed");
            client.gui.screen().onClose();
            require(client.gui.screen() == home, "Settings lost parent");
            for (int i : new int[]{1,2,3,4,0}) {
                click(home, buttons(home).get(i), InputConstants.MOUSE_BUTTON_LEFT);
                Screen child = client.gui.screen();
                require(switch (i) {
                    case 0 -> child instanceof WorldTargetSelectScreen;
                    case 1 -> child instanceof DimensionLibraryScreen;
                    case 2 -> child instanceof PartnerInfoScreen;
                    case 3 -> child instanceof DimensionEditorScreen;
                    case 4 -> child instanceof DimensionCatalogScreen;
                    default -> false;
                }, "Misrouted action " + i);
                client.gui.setScreen(home);
            }
            home.keyPressed(new KeyEvent(InputConstants.KEY_ESCAPE, 0, 0));
            require(client.gui.screen() == title, "Escape lost title");
            require(!Files.exists(client.gameDirectory.toPath().resolve("config/customdimensions-projects.json")),
                    "Browsing created a project library");
            checks.add("mouse-keyboard-navigation-no-library-write");
        }));
    }

    private static void click(Screen screen, Button button, int key) {
        var event = new MouseButtonEvent(button.getX() + 5, button.getY() + 5, new MouseButtonInfo(key, 0));
        screen.mouseClicked(event, false);
        screen.mouseReleased(event);
    }

    private void prepare(Minecraft client) throws Exception {
        Path saves = client.getLevelSource().getBaseDir();
        require(Files.isRegularFile(saves.resolve("cd-playable/level.dat")), "Run isolated Server validation first");
        for (int i = 0; i < 14; i++) {
            Path folder = saves.resolve("cd-fixture-%02d".formatted(i));
            Path marker = folder.resolve("customdimensions-fixture.txt");
            require(!Files.exists(folder) || Files.isRegularFile(marker), "Refusing to overwrite an unmarked fixture");
            Files.createDirectories(folder); Files.writeString(marker, "Metadata-only fixture; not a playable world.\n");
            var data = new CompoundTag();
            data.putString("LevelName", i < 2 ? "Forêt des Brumes" : i == 2 ? "Archipel — une sauvegarde au nom très long" : "Monde de test " + i);
            data.putLong("LastPlayed", 1796230800000L - i * 3600000L);
            data.putInt("GameType", i % 4); data.putBoolean("allowCommands", i % 2 == 0);
            var version = new CompoundTag(); version.putString("Name", "26.3"); data.put("Version", version);
            var root = new CompoundTag(); root.put("Data", data); NbtIo.writeCompressed(root, folder.resolve("level.dat"));
            if (i == 12) { NbtIo.writeCompressed(root, folder.resolve("level.dat_old")); Files.writeString(folder.resolve("level.dat"), "invalid primary"); }
            if (i == 13) Files.writeString(folder.resolve("level.dat"), "invalid metadata");
            if (i == 0) try (var icon = new NativeImage(64, 64, true)) { icon.fillRect(0, 0, 64, 64, 0xFF7044A0); icon.writeToFile(folder.resolve("icon.png")); }
            if (i == 1) Files.writeString(folder.resolve("icon.png"), "invalid thumbnail");
            try (var files = Files.list(folder)) { for (Path file : files.toList()) hashes.put(file, hash(file)); }
        }
        var catalog = LocalWorldCatalog.scan(saves);
        require(!catalog.failed() && catalog.worlds().size() == 15, "Catalog scan failed");
        require(catalog.worlds().stream().filter(world -> world.target().name().equals("Forêt des Brumes"))
                .map(world -> world.target().id()).distinct().count() == 2, "Homonymous saves conflated");
        require(catalog.worlds().stream().filter(world -> world.directory().endsWith("cd-fixture-12")).allMatch(LocalWorldCatalog.World::readable), "Backup recovery failed");
        require(catalog.worlds().stream().filter(world -> world.directory().endsWith("cd-fixture-13")).noneMatch(LocalWorldCatalog.World::readable), "Corrupt metadata not marked");
        EditorPreferences.get().select(EditorTarget.GLOBAL);
        checks.add("read-only-catalog-homonyms-backup-corrupt-metadata");
    }

    private void verifyApi(Minecraft client) {
        require(CustomDimensionsClientApiV1.protocolVersion() == 1, "API version mismatch");
        HomeScreen received = (HomeScreen) CustomDimensionsClientApiV1.createHome(home, context(EditorTarget.GLOBAL, false));
        require(received.target().isGlobal() && !received.targetLocked(), "Global context invalid");
        for (Map<String, String> invalid : List.of(Map.<String, String>of(), context(EditorTarget.GLOBAL, true),
                Map.of("version", "1", "target_kind", "world", "save_path", "relative", "display_name", "Name", "target_locked", "false"),
                Map.of("version", "1", "target_kind", "world", "save_path", client.gameDirectory.getAbsolutePath(), "display_name", "Outside saves", "target_locked", "false"),
                Map.of("version", "2", "target_kind", "global", "save_path", "", "display_name", "", "target_locked", "false"))) {
            try { CustomDimensionsClientApiV1.createHome(home, invalid); throw new AssertionError("Invalid API context accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        checks.add("API-version-target-and-lock-validation");
    }

    private void verifyClientArtifacts(Minecraft client) throws Exception {
        String mode=System.getProperty("customdimensions.clientArtifacts");
        if(mode==null)return;
        boolean both=mode.equals("both");
        var loader=FabricLoader.getInstance();
        require(loader.isModLoaded("custombiomes")==both && PartnerLink.available()==both,"Unexpected Biomes client or V1 API");
        var mods=client.gameDirectory.toPath().resolve("mods").toRealPath();
        for(String id:both?List.of("customdimensions","custombiomes"):List.of("customdimensions")){
            var paths=loader.getModContainer(id).orElseThrow().getOrigin().getPaths();
            require(paths.size()==1,"Multiple origins for "+id);
            Path jar=paths.getFirst().toRealPath();
            require(jar.getParent().equals(mods)&&jar.toString().endsWith(".jar"),"Not a profile JAR: "+jar);
            if(id.equals("customdimensions")){
                var location=HomeScreen.class.getProtectionDomain().getCodeSource().getLocation();
                require(Files.isSameFile(jar,Path.of(location.toURI())),"Dev classes shadow client JAR");
            }
            checks.add("loaded-"+jar.getFileName());
        }
    }

    private void verifyEntry(Minecraft client) {
        var own = buttons(title).stream().filter(button -> button.getX() == title.width - 28
                && button.getY() == EditorMenuButton.y(title.height, true)).toList();
        if (FabricLoader.getInstance().isModLoaded("modmenu")) {
            require(own.isEmpty(), "Fallback present with Mod Menu");
            Screen config = new ModMenuIntegration().getModConfigScreenFactory().create(title);
            require(config instanceof HomeScreen, "Mod Menu config factory failed");
        } else {
            require(own.size() == 1, "Fallback title button missing");
            press(own.getFirst()); require(client.gui.screen() instanceof HomeScreen, "Title did not open home");
            client.gui.screen().onClose(); require(client.gui.screen() == title, "Title parent lost");
        }
        var iconButtons = buttons(title).stream().filter(button -> button.getX() == title.width - 28 && button.getWidth() == 20).toList();
        require(iconButtons.stream().map(Button::getY).distinct().count() == iconButtons.size(), "Custom title buttons overlap");
    }

    private void verifyFamilyMenu(Screen screen, boolean titleScreen) {
        bounds(screen);
        boolean hidden = titleScreen && FabricLoader.getInstance().isModLoaded("modmenu");
        int base = titleScreen ? 40 : 28;
        int count = 0;
        for (String id : List.of("customrecipe", "customloottables", "custombiomes", "customdimensions")) {
            if (!FabricLoader.getInstance().isModLoaded(id)) continue;
            int y = screen.height - base - count++ * 24;
            long matches = buttons(screen).stream().filter(button -> button.getX() == screen.width - 28
                    && button.getY() == y && button.getWidth() == 20 && button.getHeight() == 20).count();
            require(matches == (hidden ? 0 : 1), "Wrong family menu slot for " + id + " at " + y + ": " + matches);
        }
        require(count == 4, "Family profile must contain the four real mods");
        String check = "four-mod-menu-" + (titleScreen ? "title" : "pause") + "-scale-" + Minecraft.getInstance().options.guiScale().get();
        if (!checks.contains(check)) checks.add(check);
    }

    private static void verifyPartnerContext(Screen screen, EditorTarget target, boolean locked) {
        try {
            require(screen.getClass().getMethod("targetLocked").invoke(screen).equals(locked), "Partner lost lock");
            Object received = screen.getClass().getMethod("target").invoke(screen);
            if (target.isGlobal()) require((boolean) received.getClass().getMethod("isGlobal").invoke(received), "Partner lost global target");
            else require(received.getClass().getMethod("savePath").invoke(received).equals(target.savePath()), "Partner lost exact save path");
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private void verifyReciprocal(Minecraft client, EditorTarget target, boolean locked) {
        try {
            Screen biomes = client.gui.screen();
            Path config = client.gameDirectory.toPath().resolve("config");
            Map<Path, String> before = new LinkedHashMap<>();
            for (String file : List.of("customdimensions-editor.json", "custombiomes-editor.json")) {
                Path path = config.resolve(file);
                before.put(path, Files.exists(path) ? java.util.HexFormat.of().formatHex(hash(path)) : "absent");
            }
            String label = net.minecraft.network.chat.Component.translatable("custombiomes.partner.dimensions").getString();
            press(buttons(biomes).stream().filter(button -> button.getMessage().getString().equals(label)).findFirst().orElseThrow());
            require(client.gui.screen() instanceof HomeScreen, "Reciprocal link did not open Dimensions");
            HomeScreen nested = (HomeScreen) client.gui.screen();
            require(nested.target().equals(target) && nested.targetLocked() == locked, "Reciprocal link lost context");
            nested.onClose(); require(client.gui.screen() == biomes, "Nested return lost exact Biomes parent");
            for (var entry : before.entrySet()) {
                String after = Files.exists(entry.getKey()) ? java.util.HexFormat.of().formatHex(hash(entry.getKey())) : "absent";
                require(after.equals(entry.getValue()), "Partner navigation changed target preferences");
            }
            checks.add("reciprocal-links-context-parent-and-preferences-unchanged-locked-" + locked);
        } catch (Exception error) { throw new IllegalStateException(error); }
    }

    private static Map<String, String> context(EditorTarget target, boolean locked) {
        return Map.of("version", "1", "target_kind", target.isGlobal() ? "global" : "world", "save_path", target.savePath(),
                "display_name", target.name(), "target_locked", Boolean.toString(locked));
    }
    private void capture(Minecraft client, String name) throws Exception {
        Path path = client.gameDirectory.toPath().resolve("screenshots/" + name + ".png");
        Files.createDirectories(path.getParent()); Files.deleteIfExists(path); requested = true;
        Screenshot.grab(client.gameDirectory, name + ".png", client.gameRenderer.mainRenderTarget(), 1, message -> captured = Files.isRegularFile(path));
    }
    private boolean ready(Screen screen) {
        if (!(screen instanceof WorldTargetSelectScreen)) return true;
        try { var field = WorldTargetSelectScreen.class.getDeclaredField("loaded"); field.setAccessible(true); return field.getBoolean(screen); }
        catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
    private AbstractSelectionList<?> list() { return picker.children().stream().filter(AbstractSelectionList.class::isInstance).map(AbstractSelectionList.class::cast).findFirst().orElseThrow(); }
    private EditBox search() { return picker.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow(); }
    private static List<Button> buttons(Screen screen) { return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList(); }
    private static void press(Screen screen, int index) { press(buttons(screen).get(index)); }
    private static void press(Button button) {
        require(button.active, "Cannot press disabled button");
        button.onPress(new InputWithModifiers() { public int input() { return 0; } public int modifiers() { return 0; } });
    }
    private static void bounds(Screen screen) {
        for (Button button : buttons(screen)) require(button.getX() >= 0 && button.getY() >= 0
                && button.getRight() <= screen.width && button.getBottom() <= screen.height, "Button outside viewport: " + screen.getClass());
    }
    private static byte[] hash(Path path) throws Exception { return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)); }
    private static void require(boolean value, String error) { if (!value) throw new AssertionError(error); }
    private void finish(Minecraft client, String error) {
        finished = true;
        try {
            var result = Map.of("status", error.isEmpty() ? "PASS" : "FAIL", "checks", checks, "error", error);
            Files.writeString(client.gameDirectory.toPath().resolve("smoke-result.json"), new GsonBuilder().setPrettyPrinting().create().toJson(result));
            System.out.println("[CUSTOM DIMENSIONS SMOKE] " + result);
        } catch (Exception failure) { throw new IllegalStateException(failure); }
        client.stop();
    }
    private record Scene(String name, Supplier<Screen> open, Runnable verify) {}
}
