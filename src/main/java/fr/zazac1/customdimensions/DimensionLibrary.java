package fr.zazac1.customdimensions;

import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Local V1 blueprints only. The caller supplies a config file, never a world directory.
 * Stages are single-owner, in-memory edits. Discarding a stage writes nothing.
 */
public final class DimensionLibrary {
    private static final int LIMIT = 16 * 1024 * 1024;
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().serializeNulls()
            .setStrictness(Strictness.STRICT).create();
    private final Path file;
    private final Path previous;
    private final Validator validator;

    @FunctionalInterface
    public interface Validator {
        /** Receives detached projects on load and before commit. Throw to reject the whole revision. */
        void validate(String target, List<DimensionProject> projects) throws IOException;
    }

    public DimensionLibrary(Path file) {
        this(file, (target, projects) -> {});
    }

    public DimensionLibrary(Path file, Validator validator) {
        this.file = file.toAbsolutePath().normalize();
        this.previous = this.file.resolveSibling(this.file.getFileName() + ".previous");
        this.validator = Objects.requireNonNull(validator);
    }

    public List<DimensionProject> list(String target) throws IOException {
        return stage(target).list();
    }

    public Stage stage(String target) throws IOException {
        return new Stage(target, false);
    }

    /** Preview just this target from the previous complete file. Never auto-recover damaged data. */
    public Stage stageRollback(String target) throws IOException {
        return new Stage(target, true);
    }

    public final class Stage {
        private final String target;
        private final byte[] revision;
        private final byte[] rollbackSource;
        private final JsonObject root;
        private final JsonObject targets;
        private boolean committed;

        private Stage(String target, boolean rollback) throws IOException {
            if (target == null || target.isBlank()) throw new IOException("Missing library target");
            this.target = target;
            revision = read(file);
            root = parse(revision);
            targets = root.getAsJsonObject("targets");
            rollbackSource = rollback ? read(previous) : null;
            if (rollback) {
                if (revision == null || rollbackSource == null) throw new IOException("No previous library revision");
                var older = parse(rollbackSource).getAsJsonObject("targets");
                if (older.has(target)) targets.add(target, older.get(target));
                else targets.remove(target);
            }
            validator.validate(target, list());
        }

        // Retain the original on-disk revision while branching a local edit for undo.
        private Stage(Stage source) {
            target = source.target;
            revision = source.revision;
            rollbackSource = source.rollbackSource;
            root = source.root.deepCopy();
            targets = root.getAsJsonObject("targets");
        }

        public Stage fork() throws IOException {
            checkOpen();
            return new Stage(this);
        }

        public boolean sameProjects(Stage other) {
            return target.equals(other.target) && rows().equals(other.rows());
        }

        public boolean containsUnchanged(DimensionProject project) {
            for (var entry : rows()) {
                var old = entry.getAsJsonObject();
                if (old.get("projectKey").getAsString().equals(project.projectKey))
                    return JSON.toJsonTree(JSON.fromJson(old, DimensionProject.class)).equals(JSON.toJsonTree(project));
            }
            return false;
        }

        private JsonArray rows() {
            return targets.has(target) ? targets.getAsJsonArray(target) : new JsonArray();
        }

        public List<DimensionProject> list() throws IOException {
            return decode(rows());
        }

        /** Portable V1 copy of this target alone. Local identities are never shared. */
        public Path share(Path directory) throws IOException {
            checkOpen();
            JsonArray projects=rows().deepCopy();
            if(projects.isEmpty() || projects.size()>256)throw new IOException("Expected 1..256 projects");
            for(var p:projects)p.getAsJsonObject().remove("projectKey");
            var document=new JsonObject();
            document.addProperty("format","customdimensions:projects");
            document.addProperty("format_version",1);
            document.addProperty("minecraft_version","26.3");
            document.add("projects",projects);
            byte[] data=JSON.toJson(document).getBytes(StandardCharsets.UTF_8);
            if(data.length>LIMIT)throw new IOException("Share exceeds size limit");
            Files.createDirectories(directory);
            Path out=directory.resolve("customdimensions-"+UUID.randomUUID()+".json");
            Path temp=Files.createTempFile(directory,".customdimensions-",".tmp");
            try {
                Files.write(temp,data);
                return Files.move(temp,out);
            } finally {Files.deleteIfExists(temp);}
        }

        /** Detached all-or-nothing addition. Never allow an imported key to update an existing project. */
        public Stage previewImport(Path file) throws IOException {
            checkOpen();
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing share");
            try {
                var document=StrictJson.object(read(file));
                if(!new JsonPrimitive("customdimensions:projects").equals(document.get("format"))
                        || !"1".equals(String.valueOf(document.get("format_version")))
                        || !new JsonPrimitive("26.3").equals(document.get("minecraft_version")))
                    throw new IOException("Unsupported share");
                var projects=document.getAsJsonArray("projects");
                if(projects.isEmpty() || projects.size()>256)throw new IOException("Expected 1..256 projects");
                var next=fork();
                var combined=next.rows();
                for(var entry:projects){
                    var row=entry.getAsJsonObject();
                    row.addProperty("projectKey",UUID.randomUUID().toString());
                    combined.add(row);
                }
                next.targets.add(target,combined);
                validator.validate(target,next.list());
                if(JSON.toJson(next.root).getBytes(StandardCharsets.UTF_8).length>LIMIT)
                    throw new IOException("Library size limit exceeded");
                return next;
            } catch(RuntimeException malformed){throw new IOException("Invalid project share",malformed);}
        }

        public void save(DimensionProject project) throws IOException {
            checkOpen();
            checkProject(project);
            var proposed = new JsonArray();
            JsonObject updated = JSON.toJsonTree(project).getAsJsonObject();
            // Keep the V1 convention of omitting unset top-level optional fields.
            updated.entrySet().removeIf(entry -> entry.getValue().isJsonNull());
            boolean replaced = false;
            for (var entry : rows()) {
                var old = entry.getAsJsonObject();
                if (old.get("projectKey").getAsString().equals(project.projectKey)) {
                    preserveExtensions(old, updated);
                    proposed.add(updated);
                    replaced = true;
                } else proposed.add(entry);
            }
            if (!replaced) proposed.add(updated);
            decode(proposed);
            targets.add(target, proposed);
        }

        /** Delete only the confirmed project revision, preserving later edits. */
        public void delete(DimensionProject expected) throws IOException {
            checkOpen();
            checkProject(expected);
            var stored = list();
            for (int i = 0; i < stored.size(); i++) {
                if (stored.get(i).projectKey.equals(expected.projectKey)) {
                    if (!JSON.toJson(stored.get(i)).equals(JSON.toJson(expected)))
                        throw new IOException("Project changed since confirmation");
                    rows().remove(i);
                    return;
                }
            }
            throw new IOException("Project no longer exists");
        }

        public void commit() throws IOException {
            checkOpen();
            validator.validate(target, list());
            String json = JSON.toJson(root);
            if (!StandardCharsets.UTF_8.newEncoder().canEncode(json))
                throw new IOException("Malformed Unicode in project library");
            byte[] data = json.getBytes(StandardCharsets.UTF_8);
            if (data.length > LIMIT) throw new IOException("Project library exceeds size limit");
            // The library wrappers add nesting to author-supplied native data. The file must reopen.
            StrictJson.object(data);
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            // CREATE_NEW excludes overlapping commits even across processes. Never clean up a foreign file.
            boolean owned = false;
            try {
                try (var stream = Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW)) {
                    owned = true;
                    stream.write(data);
                }
                if (!Arrays.equals(revision, read(file)) ||
                        (rollbackSource != null && !Arrays.equals(rollbackSource, read(previous))))
                    throw new IOException("Library changed since staging");
                if (Arrays.equals(revision, data)) {
                    committed = true;
                    return; // A no-op on one target must not consume another target's rollback.
                }
                byte[] displaced = rollbackSource;
                if (revision != null) {
                    if (displaced == null) displaced = read(previous);
                    backup(revision);
                }
                try {
                    replace(temporary, file);
                } catch (IOException failure) {
                    // A locked primary file must not erase an earlier rollback point.
                    if (displaced != null) {
                        try {
                            if (Arrays.equals(read(file), revision)) backup(displaced);
                        } catch (IOException restoreFailure) {
                            failure.addSuppressed(restoreFailure);
                        }
                    }
                    throw failure;
                }
                owned = false;
                committed = true;
            } finally {
                if (owned) Files.deleteIfExists(temporary);
            }
        }

        private void checkOpen() throws IOException {
            if (committed) throw new IOException("Stage already committed");
        }
    }

    private void backup(byte[] revision) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".previous.tmp");
        try {
            Files.write(pending, revision);
            replace(pending, previous);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static void replace(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unavailable) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static byte[] read(Path path) throws IOException {
        try (var input = Files.newInputStream(path)) {
            byte[] data = input.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IOException("Project library exceeds size limit");
            return data;
        } catch (NoSuchFileException absent) {
            return null;
        }
    }

    private static JsonObject parse(byte[] data) throws IOException {
        if (data == null) {
            var empty = new JsonObject();
            empty.addProperty("format_version", 1);
            empty.addProperty("minecraft_version", "26.3");
            empty.add("targets", new JsonObject());
            return empty;
        }
        try {
            JsonObject root = StrictJson.object(data);
            if (!"1".equals(root.get("format_version").toString())
                    || !new JsonPrimitive("26.3").equals(root.get("minecraft_version")))
                throw new IOException("Unsupported project library format or Minecraft version");
            for (var entry : root.getAsJsonObject("targets").entrySet()) {
                if (entry.getKey().isBlank()) throw new IOException("Missing library target");
                decode(entry.getValue().getAsJsonArray());
            }
            return root;
        } catch (RuntimeException error) {
            throw new IOException("Invalid project library; original file preserved", error);
        }
    }

    private static List<DimensionProject> decode(JsonArray rows) throws IOException {
        var projects = new ArrayList<DimensionProject>();
        var keys = new HashSet<String>();
        var ids = new HashSet<String>();
        var routes = new HashSet<String>();
        try {
            for (var value : rows) {
                var row = value.getAsJsonObject();
                checkShape(row);
                var project = JSON.fromJson(row.deepCopy(), DimensionProject.class);
                checkProject(project);
                if (!keys.add(project.projectKey) || !ids.add(project.id))
                    throw new IOException("Duplicate project or dimension identifier " + project.id);
                for (var route : project.transitions) {
                    if (!routes.add(route.id())) throw new IOException("Duplicate transition " + route.id());
                }
                projects.add(project);
            }
            return List.copyOf(projects);
        } catch (RuntimeException error) {
            throw new IOException("Cannot read dimension projects", error);
        }
    }

    // Gson accepts e.g. quoted numbers and substitutes defaults for missing fields.
    private static void checkShape(JsonObject row) throws IOException {
        for (String key : List.of("projectKey", "name", "id", "baseId", "dimensionType", "seaLevel")) {
            if (!row.getAsJsonPrimitive(key).isString()) throw new IOException("Invalid project field " + key);
        }
        if (!row.getAsJsonPrimitive("replaceExisting").isBoolean() || !row.get("baseData").isJsonObject())
            throw new IOException("Invalid dimension project data");
        for (String key : List.of("customType", "customNoise")) {
            if (!row.has(key) || row.get(key).isJsonNull()) continue;
            var resource = row.getAsJsonObject(key);
            if (!resource.getAsJsonPrimitive("id").isString() || !resource.get("data").isJsonObject())
                throw new IOException("Invalid project resource " + key);
        }
        if (row.has("transitions")) {
            for (var entry : row.getAsJsonArray("transitions")) {
                var route = entry.getAsJsonObject();
                if (!Integer.toString(DimensionTransition.VERSION).equals(route.get("version").toString()))
                    throw new IOException("Unsupported transition version");
                for (String key : List.of("id", "source", "destination")) {
                    if (!route.getAsJsonPrimitive(key).isString()) throw new IOException("Invalid transition field " + key);
                }
            }
        }
    }

    private static void checkProject(DimensionProject project) throws IOException {
        String problem = project == null ? "missing" : project.problem();
        if (problem != null) throw new IOException("Invalid dimension project: " + problem);
        project.dimensionJson();
    }

    /** Preserve V1 extension keys not represented by the Java model, including attached routes. */
    private static void preserveExtensions(JsonObject old, JsonObject updated) {
        var known = JSON.toJsonTree(JSON.fromJson(old, DimensionProject.class)).getAsJsonObject();
        old.entrySet().forEach(entry -> {
            if (!known.has(entry.getKey())) updated.add(entry.getKey(), entry.getValue());
        });
        for (String key : List.of("customType", "customNoise")) {
            if (!updated.has(key) || !old.has(key) || old.get(key).isJsonNull()) continue;
            var before = old.getAsJsonObject(key);
            var resource = updated.getAsJsonObject(key);
            if (resource.get("id").equals(before.get("id"))) copyExtra(before, resource);
        }
        if (!old.has("transitions") || !updated.has("transitions")) return;
        var byId = new HashMap<String, JsonObject>();
        for (var value : old.getAsJsonArray("transitions")) {
            var route = value.getAsJsonObject();
            byId.put(route.get("id").getAsString(), route);
        }
        for (var value : updated.getAsJsonArray("transitions")) {
            var route = value.getAsJsonObject();
            var before = byId.get(route.get("id").getAsString());
            if (before != null) copyExtra(before, route);
        }
    }

    private static void copyExtra(JsonObject before, JsonObject updated) {
        before.entrySet().forEach(entry -> {
            if (!updated.has(entry.getKey())) updated.add(entry.getKey(), entry.getValue());
        });
    }
}
