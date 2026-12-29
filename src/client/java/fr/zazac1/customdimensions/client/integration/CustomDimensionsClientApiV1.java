package fr.zazac1.customdimensions.client.integration;

import fr.zazac1.customdimensions.client.EditorTarget;
import fr.zazac1.customdimensions.client.HomeScreen;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Proposed client contract. Uses only JDK/Minecraft types; no partner classes are linked. */
public final class CustomDimensionsClientApiV1 {
    public static int protocolVersion() { return 1; }

    /** Construct only; the caller sets the screen on the client thread. Does not persist the target. */
    public static Screen createHome(Screen parent, Map<String, String> context) {
        if (!Minecraft.getInstance().isSameThread()) throw new IllegalStateException("Client thread required");
        context = Map.copyOf(context);
        if (!"1".equals(context.get("version"))) throw new IllegalArgumentException("Unsupported context version");
        String kind = context.get("target_kind");
        String path = context.get("save_path");
        String name = context.get("display_name");
        String lock = context.get("target_locked");
        if (!("true".equals(lock) || "false".equals(lock))) throw new IllegalArgumentException("Invalid lock flag");
        boolean locked = Boolean.parseBoolean(lock);
        EditorTarget target;
        if ("global".equals(kind) && "".equals(path) && "".equals(name)) target = EditorTarget.GLOBAL;
        else if ("world".equals(kind) && path != null && !path.isBlank() && name != null) target = new EditorTarget(path, name);
        else throw new IllegalArgumentException("Invalid target context");
        return new HomeScreen(parent, target, locked);
    }

    private CustomDimensionsClientApiV1() {}
}
