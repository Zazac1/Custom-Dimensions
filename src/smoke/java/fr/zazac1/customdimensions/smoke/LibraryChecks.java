package fr.zazac1.customdimensions.smoke;

import com.google.gson.*;
import fr.zazac1.customdimensions.DimensionLibrary;
import fr.zazac1.customdimensions.DimensionProject;
import fr.zazac1.customdimensions.DimensionTransition;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Exercises the actual common persistence API without a Minecraft client or world. */
public final class LibraryChecks {
    private static final String GLOBAL = "global";
    private static final String WORLD = "world-0a02118d-13b6-4be0-ae80-7342186424c6";

    public static void main(String[] args) throws Exception {
        run(Files.createTempDirectory(Path.of("."), "run-smoke-workspace-"), legacy());
        System.out.println("PASS library stages, undo branches, conflicts, rollback, V1 and invalid inputs");
    }

    public static void run(Path directory, DimensionProject valid) throws Exception {
        Files.createDirectories(directory);
        Path folder = Files.createTempDirectory(directory, "library-");
        Path file = folder.resolve("customdimensions-projects.json");
        Path previous = folder.resolve("customdimensions-projects.json.previous");
        var library = new DimensionLibrary(file);
        var project = valid.copy();
        if (project.transitions.isEmpty())
            project.transitions = List.of(new DimensionTransition("fixture:exit", project.id, "fixture:to"));
        var stage = library.stage(GLOBAL);
        stage.save(project);
        project.baseData.remove("generator");
        stage.list().getFirst().baseData.remove("type");
        require(stage.list().getFirst().dimensionJson().equals(valid.dimensionJson()), "stage shares mutable JSON");
        require(!Files.exists(file) && library.list(GLOBAL).isEmpty(), "stage was published early");
        stage.commit();
        reject(stage::commit, "reuse of committed stage");
        reject(stage::fork, "branch from a committed revision");
        var baseStage=library.stage(GLOBAL);
        var portable=baseStage.share(folder.resolve("exports"));
        var content=Files.readString(portable);
        require(!content.contains("projectKey")&&!content.contains("targets")&&!content.contains(project.projectKey),"Private context in share");
        var recipient=library.stage(WORLD);
        var merge=recipient.previewImport(portable);
        var added=merge.list().getFirst();
        require(!added.projectKey.equals(project.projectKey)&&added.dimensionJson().equals(valid.dimensionJson())
                &&added.transitions.equals(project.transitions),"Share lost data");
        reject(()->merge.previewImport(portable),"Duplicate share merged");
        require(recipient.list().isEmpty() && library.stage(WORLD).list().isEmpty(),"Premature import");
        Files.writeString(portable,content.replace("26.3","26.4"));
        reject(()->recipient.previewImport(portable),"Future share accepted");
        Files.writeString(portable,"{\"bad\":2,\"bad\":1}");
        reject(()->recipient.previewImport(portable),"Malformed share accepted");
        var branch=baseStage.fork();
        require(branch.sameProjects(baseStage),"copy differs from original");
        var candidate=branch.list().getFirst();
        require(baseStage.containsUnchanged(candidate),"wrong initial state");
        candidate.name="Branch only";
        branch.save(candidate);
        require(!branch.sameProjects(baseStage) && !baseStage.containsUnchanged(candidate)
                && branch.containsUnchanged(candidate),"branch overwrote undo point");
        branch.delete(candidate);
        require(baseStage.list().size()==1 && branch.list().isEmpty(),"deletion leaked across branches");
        byte[] first = Files.readAllBytes(file);
        var saved = library.list(GLOBAL).getFirst();
        require(saved.dimensionJson().equals(valid.dimensionJson()), "native JSON differs after load");
        require(saved.transitions.equals(project.transitions), "transition lost at reload");

        var world = library.stage(WORLD);
        require(world.list().isEmpty(), "global projects leaked into world");
        world.save(saved);
        var stale = new DimensionLibrary(file).stage(GLOBAL);
        world.commit();
        require(Arrays.equals(first, Files.readAllBytes(previous)), "previous revision differs");
        reject(stale::commit, "stale write after independent commit");
        library.stageRollback(GLOBAL).commit();
        require(Arrays.equals(first, Files.readAllBytes(previous)), "no-op lost other target rollback");

        var deep = saved.copy();
        var nested = new JsonArray();
        deep.baseData.add("deep_extension", nested);
        for (int i = 0; i < 254; i++) {
            var child = new JsonArray();
            nested.add(child);
            nested = child;
        }
        var deepStage = library.stage(GLOBAL);
        reject(() -> { deepStage.save(deep); deepStage.commit(); }, "unreadable deeply nested library written");

        var edit = library.stage(GLOBAL);
        var changed = saved.copy();
        changed.name = "Edited";
        edit.save(changed);
        reject(() -> edit.delete(saved), "delete with stale confirmation");
        var duplicate = changed.copy();
        duplicate.projectKey = UUID.randomUUID().toString();
        reject(() -> edit.save(duplicate), "duplicate dimension");
        var other = legacy();
        other.transitions.add(new DimensionTransition(saved.transitions.getFirst().id(), other.id, "fixture:to"));
        reject(() -> edit.save(other), "duplicate transition");
        require(edit.list().size() == 1, "failed stage mutated rows");
        edit.commit();
        require(library.list(WORLD).getFirst().name.equals(saved.name), "unrelated target changed");
        require(library.list(GLOBAL).getFirst().name.equals("Edited"), "edit not committed");
        byte[] before = Files.readAllBytes(file);
        var rollback = library.stageRollback(GLOBAL);
        require(rollback.list().getFirst().name.equals(saved.name), "wrong rollback preview");
        require(Arrays.equals(before, Files.readAllBytes(file)), "rollback committed without confirmation");
        byte[] older = Files.readAllBytes(previous);
        Files.writeString(previous, "{}");
        reject(rollback::commit, "rollback despite backup changing");
        Files.write(previous, older);
        rollback.commit();
        require(Arrays.equals(before, Files.readAllBytes(previous)), "rollback did not retain replaced revision");
        require(library.list(GLOBAL).getFirst().name.equals(saved.name), "rollback failed");
        require(library.list(WORLD).size() == 1, "rollback affected another target");

        var strict = new DimensionLibrary(file, (target, projects) -> {
            require(GLOBAL.equals(target), "wrong catalog target");
            if (projects.isEmpty()) throw new IOException("fixture requires a project");
            projects.getFirst().baseData.remove("generator");
        });
        var deletion = strict.stage(GLOBAL);
        deletion.delete(saved);
        reject(deletion::commit, "reference validator ignored on commit");
        var invalid = new DimensionLibrary(file, (target, projects) -> { throw new IOException("fixture missing"); });
        reject(() -> invalid.list(WORLD), "reference validator ignored on load");
        Path temp = folder.resolve("customdimensions-projects.json.tmp");
        Files.writeString(temp, "busy");
        var retry = library.stage(GLOBAL);
        retry.delete(saved);
        reject(retry::commit, "occupied staging file overwritten");
        require(Files.readString(temp).equals("busy") && library.list(GLOBAL).size() == 1, "I/O failure lost data");
        Files.delete(temp);
        retry.commit();
        require(library.list(GLOBAL).isEmpty() && library.list(WORLD).size() == 1, "delete leaked across targets");

        var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var legacy = new Gson().toJsonTree(legacy()).getAsJsonObject();
        legacy.remove("transitions"); // original V1
        legacy.addProperty("future_field", "keep");
        root.add("future_meta", JsonNull.INSTANCE);
        var targets = root.getAsJsonObject("targets");
        targets.getAsJsonArray(GLOBAL).add(legacy);
        var route = targets.getAsJsonArray(WORLD).get(0).getAsJsonObject().getAsJsonArray("transitions").get(0).getAsJsonObject();
        route.addProperty("future_route", true);
        String originalV1 = root.toString();
        Files.writeString(file, originalV1);
        var old = library.stage(GLOBAL);
        require(old.list().getFirst().transitions.isEmpty() && Files.readString(file).equals(originalV1),
                "implicit migration on read");
        var rename = old.list().getFirst();
        rename.name = "Edited legacy";
        old.save(rename);
        old.commit();
        var refresh = library.stage(WORLD);
        refresh.save(refresh.list().getFirst());
        refresh.commit();
        var roundTrip = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        var after = roundTrip.getAsJsonObject("targets");
        require(roundTrip.get("future_meta").isJsonNull() && after.getAsJsonArray(GLOBAL).get(0).getAsJsonObject()
                .get("future_field").getAsString().equals("keep"), "unknown metadata lost");
        require(after.getAsJsonArray(WORLD).get(0).getAsJsonObject().getAsJsonArray("transitions")
                .get(0).getAsJsonObject().get("future_route").getAsBoolean(), "unknown transition metadata lost");

        for (String bad : List.of("{}", "{invalid", originalV1 + "{}", "{\"targets\":{}," + originalV1.substring(1),
                originalV1.replace("\"format_version\":1", "\"format_version\":2"),
                originalV1.replace("\"minecraft_version\":\"26.3\"", "\"minecraft_version\":26.3"),
                originalV1.replace("\"version\":1", "\"version\":\"1\""),
                originalV1.replace("\"projectKey\":", "\"missing\":"),
                originalV1.replace("\"replaceExisting\":false", "\"replaceExisting\":\"false\""))) {
            require(!bad.equals(originalV1), "unchanged malformed fixture");
            Files.writeString(file, bad);
            reject(() -> library.stage(GLOBAL), "corrupted or unsupported V1 library accepted");
            require(Files.readString(file).equals(bad), "bad file overwritten");
        }
        Files.writeString(file, originalV1);
    }

    private static DimensionProject legacy() {
        var p = new DimensionProject();
        p.name = "Legacy";
        p.id = "fixture:legacy";
        p.useTemplate("minecraft:overworld", """
                {"type":"minecraft:overworld","generator":{"type":"minecraft:noise","settings":"minecraft:overworld",
                "biome_source":{"type":"minecraft:fixed","biome":"minecraft:forest"}}}
                """, Map.of());
        return p;
    }

    private interface Operation { void run() throws IOException; }
    private static void reject(Operation operation, String failure) {
        try { operation.run(); } catch (IOException expected) { return; }
        throw new AssertionError(failure);
    }
    private static void require(boolean passed, String failure) {
        if (!passed) throw new AssertionError(failure);
    }

    private LibraryChecks() {}
}
