package fr.zazac1.customdimensions;

import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CustomDimensionsMod implements ModInitializer {
    public static final String MOD_ID = "customdimensions";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        DimensionCatalog.initialize();
        LOGGER.info("Custom Dimensions initialized (native dimension projects; no automatic world generation changes).");
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
