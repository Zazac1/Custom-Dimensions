package fr.zazac1.customdimensions.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import fr.zazac1.customdimensions.CustomDimensionsMod;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;

/** Client preferences only. No writes in saves or in another Custom mod's configuration. */
final class EditorPreferences {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("customdimensions-editor.json");
    private static EditorPreferences cached;
    String selected_world_path = "";
    String selected_world_name = "";

    static EditorPreferences get() {
        if (cached != null) return cached;
        cached = new EditorPreferences();
        if (!Files.isRegularFile(FILE)) return cached;
        try {
            if (Files.size(FILE) > 65536) throw new IOException("Preferences exceed 64 KiB");
            EditorPreferences loaded = GSON.fromJson(Files.readString(FILE), EditorPreferences.class);
            if (loaded != null && loaded.selected_world_path != null && loaded.selected_world_name != null) cached = loaded;
        } catch (IOException | RuntimeException error) {
            CustomDimensionsMod.LOGGER.warn("Cannot read Custom Dimensions preferences; keeping defaults", error);
        }
        return cached;
    }

    EditorTarget selectedTarget() {
        try {
            return new EditorTarget(selected_world_path, selected_world_name).validated(false);
        } catch (RuntimeException error) {
            return EditorTarget.GLOBAL;
        }
    }

    boolean select(EditorTarget target) {
        String oldPath = selected_world_path;
        String oldName = selected_world_name;
        selected_world_path = target.savePath();
        selected_world_name = target.name();
        if (save()) return true;
        selected_world_path = oldPath;
        selected_world_name = oldName;
        return false;
    }

    private boolean save() {
        Path temporary = FILE.resolveSibling(FILE.getFileName() + ".tmp");
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(temporary, GSON.toJson(this));
            try {
                Files.move(temporary, FILE, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException | RuntimeException error) {
            CustomDimensionsMod.LOGGER.error("Cannot save Custom Dimensions preferences", error);
            return false;
        }
    }
}
