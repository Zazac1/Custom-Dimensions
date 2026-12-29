package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.CustomDimensionsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

/** Read-only scan, run off the render thread. Never locks, upgrades or opens a world. */
final class LocalWorldCatalog {
    record World(Path directory, EditorTarget target, long lastPlayed, int gameType,
                 boolean hardcore, boolean commands, String version, boolean readable) {}
    record Result(List<World> worlds, boolean failed) {}

    static Result scan(Path saves) {
        List<World> worlds = new ArrayList<>();
        if (!Files.exists(saves)) return new Result(List.of(), false);
        try (var directories = Files.list(saves)) {
            for (Path directory : directories.filter(dir -> !Files.isSymbolicLink(dir) && Files.isDirectory(dir)).toList()) {
                if (!Files.isRegularFile(directory.resolve("level.dat"))
                        && !Files.isRegularFile(directory.resolve("level.dat_old"))) continue;
                worlds.add(read(directory));
            }
        } catch (IOException | RuntimeException error) {
            CustomDimensionsMod.LOGGER.warn("Cannot list local worlds for the dimension editor", error);
            return new Result(List.copyOf(worlds), true);
        }
        worlds.sort(Comparator.comparingLong(World::lastPlayed).reversed()
                .thenComparing(world -> world.target().name(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(world -> world.directory().getFileName().toString()));
        return new Result(List.copyOf(worlds), false);
    }

    private static World read(Path directory) {
        String folder = directory.getFileName().toString();
        for (String file : List.of("level.dat", "level.dat_old")) {
            if (!Files.isRegularFile(directory.resolve(file), java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
            try {
                CompoundTag data = NbtIo.readCompressed(directory.resolve(file), NbtAccounter.create(16 * 1024 * 1024))
                        .getCompound("Data").orElseThrow(() -> new IOException("Missing level Data tag"));
                String name = data.getStringOr("LevelName", folder);
                if (name.isBlank()) name = folder;
                return new World(directory, EditorTarget.world(directory, name), data.getLongOr("LastPlayed", 0),
                        data.getIntOr("GameType", 0), data.getBooleanOr("hardcore", false),
                        data.getBooleanOr("allowCommands", false),
                        data.getCompoundOrEmpty("Version").getStringOr("Name", ""), true);
            } catch (IOException | RuntimeException ignored) {
                // A failed primary file does not prevent trying its vanilla backup.
            }
        }
        return new World(directory, EditorTarget.world(directory, folder), 0, 0, false, false, "", false);
    }

    private LocalWorldCatalog() {}
}
