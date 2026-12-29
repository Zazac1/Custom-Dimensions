package fr.zazac1.customdimensions.client.integration;

import fr.zazac1.customdimensions.CustomDimensionsMod;
import fr.zazac1.customdimensions.client.HomeScreen;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Optional adapter for a proposed partner API. An installed mod alone does not imply support. */
public final class PartnerLink {
    private static Method factory() throws ReflectiveOperationException {
        Class<?> api = Class.forName("fr.zazac1.custombiomes.client.integration.CustomBiomesClientApiV1");
        Method version = api.getMethod("protocolVersion");
        if (!Modifier.isStatic(version.getModifiers()) || !Integer.valueOf(1).equals(version.invoke(null))) return null;
        Method factory = api.getMethod("createHome", Screen.class, Map.class);
        return Modifier.isStatic(factory.getModifiers()) && Screen.class.isAssignableFrom(factory.getReturnType()) ? factory : null;
    }

    public static boolean available() {
        if (!FabricLoader.getInstance().isModLoaded("custombiomes")) return false;
        try { return factory() != null; }
        catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return false; }
    }

    public static boolean open(HomeScreen parent) {
        if (!FabricLoader.getInstance().isModLoaded("custombiomes")) return false;
        try {
            Method factory = factory();
            if (factory == null) return false;
            var target = parent.target().validated(parent.targetLocked());
            var context = Map.of("version", "1", "target_kind", target.isGlobal() ? "global" : "world",
                    "save_path", target.savePath(), "display_name", target.name(),
                    "target_locked", Boolean.toString(parent.targetLocked()));
            Screen next = (Screen) factory.invoke(null, parent, context);
            if (next == null) return false;
            Minecraft.getInstance().gui.setScreen(next);
            return true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException error) {
            CustomDimensionsMod.LOGGER.warn("Cannot open optional Custom Biomes integration", error);
            return false;
        }
    }

    private PartnerLink() {}
}
