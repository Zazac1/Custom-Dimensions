package fr.zazac1.customdimensions.client;

import fr.zazac1.customdimensions.DimensionLibrary;
import fr.zazac1.customdimensions.DimensionProject;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.nio.file.Path;
import fr.zazac1.customdimensions.BiomeExportIndex;

/** One Home, one target. Only explicit commit can persist the working set. */
final class ProjectWorkspace {
    private final EditorTarget target;
    private Optional<BiomeExportIndex> index=Optional.empty();

    Optional<BiomeExportIndex> index() {return index;}
    void index(BiomeExportIndex value) {index=Optional.ofNullable(value);}
    Path share(Path folder) throws IOException {return current().share(folder);}
    record Addition(DimensionLibrary.Stage source, DimensionLibrary.Stage next) {}
    Addition preview(Path file) throws IOException {return new Addition(current(),current().previewImport(file));}
    void merge(Addition addition) throws IOException {
        if(addition.source()!=working)throw new IOException("Workspace changed");
        accept(addition.next());
    }

    private DimensionLibrary.Stage base, working, previous;

    ProjectWorkspace(EditorTarget target) { this.target = target; }

    private DimensionLibrary.Stage current() throws IOException {
        if (working == null) base = working = DimensionProjectStore.stage(target);
        return working;
    }

    List<DimensionProject> list() throws IOException { return current().list(); }
    String newId(fr.zazac1.customdimensions.DimensionCatalog.Snapshot catalog) {
        String baseId = "customdimensions:my_dimension";
        var taken = new java.util.HashSet<>(catalog.dimensions().keySet());
        try { for(var p:list()) taken.add(p.id); }
        catch (IOException | RuntimeException unreadable) { return baseId; }
        String id = baseId;
        for(int i=2;taken.contains(id);i++) id = baseId+"_"+i;
        return id;
    }

    boolean dirty() { return working != null && !working.sameProjects(base); }
    boolean changed(DimensionProject p) { return base == null || !base.containsUnchanged(p); }
    boolean canUndo() { return previous != null; }

    void put(DimensionProject project) throws IOException {
        var next = current().fork();
        next.save(project);
        accept(next);
    }

    void delete(DimensionProject project) throws IOException {
        var next = current().fork();
        next.delete(project);
        accept(next);
    }

    private void accept(DimensionLibrary.Stage next) {
        if (next.sameProjects(working)) return;
        previous = working;
        working = next;
    }

    void undo() {
        if (previous != null) {
            working = previous;
            previous = null;
        }
    }

    void discard() { base = working = previous = null; }

    void commit() throws IOException {
        if (!dirty()) return;
        working.commit();
        discard();
    }
}
