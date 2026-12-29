package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.DimensionCatalog;
import fr.zazac1.customdimensions.DimensionLibrary;
import fr.zazac1.customdimensions.DimensionPack;
import fr.zazac1.customdimensions.DimensionProject;
import fr.zazac1.customdimensions.DimensionValidation;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/** Client target selection only. Common code owns staging, validation and local persistence. */
final class DimensionProjectStore {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("customdimensions-projects.json");

    static DimensionLibrary.Stage stage(EditorTarget target) throws IOException {
        var library = new DimensionLibrary(FILE, (key, projects) -> DimensionValidation.audit(
                DimensionCatalog.forWorld(target.isGlobal() ? null : Path.of(target.savePath())), projects));
        return library.stage(target.isGlobal() ? "global" : target.id());
    }

    static List<DimensionProject> list(EditorTarget target) throws IOException {
        return stage(target).list();
    }

    static Path export(EditorTarget target, Path folder, List<DimensionProject> projects,
                       java.util.Optional<fr.zazac1.customdimensions.BiomeExportIndex> index) throws IOException {
        var current = DimensionCatalog.forWorld(target.isGlobal() ? null : Path.of(target.savePath()));
        return current.world() == null ? DimensionPack.exportOffline(folder, projects, index)
                : DimensionPack.export(folder, projects, current, index);
    }

    static void save(EditorTarget target, DimensionProject project) throws IOException {
        var stage = stage(target);
        stage.save(project);
        stage.commit();
    }

    static void delete(EditorTarget target, DimensionProject expected) throws IOException {
        var stage = stage(target);
        stage.delete(expected);
        stage.commit();
    }

    private DimensionProjectStore() {}
}
