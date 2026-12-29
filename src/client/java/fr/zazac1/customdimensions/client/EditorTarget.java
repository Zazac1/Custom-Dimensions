package fr.zazac1.customdimensions.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import fr.zazac1.customdimensions.mixin.client.MinecraftServerAccessor;

/** A precise local destination, never a remote server or an active dimension definition. */
public record EditorTarget(String savePath, String name) {
    public static final EditorTarget GLOBAL = new EditorTarget("", "");

    public EditorTarget {
        if (savePath == null || name == null) throw new IllegalArgumentException("Null target context");
        if (savePath.isEmpty()) name = "";
        else {
            Path path = Path.of(savePath);
            if (!path.isAbsolute()) throw new IllegalArgumentException("Save path must be absolute");
            savePath = path.normalize().toString();
            if (name.isBlank()) name = path.getFileName().toString();
            if (name.length() > 512) throw new IllegalArgumentException("World name too long");
        }
    }

    public static EditorTarget world(Path directory, String name) {
        return new EditorTarget(directory.toAbsolutePath().normalize().toString(), name);
    }

    public static EditorTarget currentWorld() {
        var client = Minecraft.getInstance();
        var server = client.getSingleplayerServer();
        if (server == null) throw new IllegalStateException("No local world is loaded");
        String levelId = ((MinecraftServerAccessor) server).customdimensions$storageSource().getLevelId();
        return world(client.getLevelSource().getLevelPath(levelId), server.getWorldData().getLevelName());
    }

    /** Resolve aliases and restrict received/persisted context to this client's local saves. */
    public EditorTarget validated(boolean locked) {
        if (isGlobal()) {
            if (locked) throw new IllegalArgumentException("Global target cannot be locked");
            return GLOBAL;
        }
        try {
            Path path = Path.of(savePath).toRealPath();
            Path saves = Minecraft.getInstance().getLevelSource().getBaseDir().toRealPath();
            if (!saves.equals(path.getParent()) || (!Files.isRegularFile(path.resolve("level.dat"))
                    && !Files.isRegularFile(path.resolve("level.dat_old")))) {
                throw new IllegalArgumentException("Target is not a local save in this profile");
            }
            if (locked && !path.equals(Path.of(currentWorld().savePath()).toRealPath())) {
                throw new IllegalArgumentException("Locked target is not the current local save");
            }
            return world(path, name);
        } catch (IOException error) {
            throw new IllegalArgumentException("Local save is unavailable", error);
        }
    }

    public String id() {
        return isGlobal() ? "" : "world-" + UUID.nameUUIDFromBytes(savePath.getBytes(StandardCharsets.UTF_8));
    }

    public boolean isGlobal() { return savePath.isEmpty(); }
    /** The folder disambiguates homonyms after a selection, including across restarts. */
    public String folderName() {
        return isGlobal() ? "" : Path.of(savePath).getFileName().toString();
    }

    public Component displayName() {
        return isGlobal() ? Component.translatable("customdimensions.target.global") : Component.literal(name);
    }
}
