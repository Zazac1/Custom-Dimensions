package fr.zazac1.customdimensions.smoke;

import com.google.gson.Gson;
import fr.zazac1.customdimensions.DimensionTransition;
import fr.zazac1.customdimensions.DimensionTransition.Bounds;
import fr.zazac1.customdimensions.DimensionTransition.Destination;
import fr.zazac1.customdimensions.DimensionTransition.Position;
import java.util.Map;
import java.util.Set;

/** Pure planning checks. No portal, world access, account or teleportation. */
public final class TransitionChecks {
    private static final String FROM = "pack:islands/high";
    private static final String TO = "minecraft:the_nether";

    private static final class TestHost implements DimensionTransition.Host {
        boolean allowed;
        boolean safe;
        Destination inspected;

        public boolean authorized(DimensionTransition link) { return allowed; }
        public boolean safe(String dimension, Position position) {
            inspected = new Destination(dimension, position);
            return safe;
        }
    }

    private static void reject(Class<? extends RuntimeException> expected, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException error) {
            if (expected.isInstance(error)) return;
            throw error;
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }

    public static void run() {
        var link = new DimensionTransition("pack:gate", FROM, TO);
        var gson = new Gson();
        if (!link.equals(gson.fromJson(gson.toJson(link), DimensionTransition.class)))
            throw new AssertionError("Transition did not round-trip");
        reject(IllegalArgumentException.class, () -> new DimensionTransition(2, link.id(), FROM, TO));
        reject(IllegalArgumentException.class, () -> new DimensionTransition("gate", FROM, TO));
        reject(IllegalArgumentException.class, () -> new DimensionTransition(link.id(), FROM, FROM));
        reject(IllegalArgumentException.class, () -> new DimensionTransition(link.id(), FROM, "pack:../bad"));
        reject(IllegalArgumentException.class, () -> link.validate(Set.of(TO)));
        reject(IllegalArgumentException.class, () -> link.validate(Set.of(FROM)));
        reject(IllegalArgumentException.class, () -> new Position(Double.NaN, 0, 0));
        reject(IllegalArgumentException.class, () -> new Bounds(0, -1, 1, 0, 64, -1, 1));
        reject(IllegalArgumentException.class, () -> new Bounds(1, -1, 1, 0, 64, -1, Double.POSITIVE_INFINITY));

        var bounds = Map.of(FROM, new Bounds(1, -1024, 1024, -64, 320, -1024, 1024),
                            TO, new Bounds(8, -16, 16, 0, 128, -16, 16));
        var origin = new Position(-80.5, 65.5, 8);
        var host = new TestHost();
        reject(SecurityException.class, () -> link.plan(FROM, origin, bounds, null));
        reject(SecurityException.class, () -> link.plan(FROM, origin, bounds, host));
        host.allowed = true;
        reject(IllegalArgumentException.class, () -> link.plan(FROM, null, bounds, host));
        reject(IllegalArgumentException.class, () -> link.plan(TO, origin, bounds, host));
        reject(IllegalArgumentException.class, () -> link.plan(FROM, origin, Map.of(FROM, bounds.get(FROM)), host));
        reject(IllegalArgumentException.class, () -> link.plan(FROM, new Position(0, 128, 0), bounds, host));
        reject(IllegalArgumentException.class, () -> link.plan(FROM, new Position(0, 64, 128), bounds, host));
        reject(IllegalArgumentException.class, () -> link.plan(FROM, new Position(-129, 64, 0), bounds, host));
        if (host.inspected != null) throw new AssertionError("Invalid request triggered a destination probe");

        reject(IllegalStateException.class, () -> link.plan(FROM, origin, bounds, host));
        host.inspected = null;
        host.safe = true;
        Destination result = link.plan(FROM, origin, bounds, host);
        if (!result.equals(new Destination(TO, new Position(-10.0625, 65.5, 1))) || !result.equals(host.inspected))
            throw new AssertionError("Wrong or unchecked projected position: " + result);
        var back = new DimensionTransition("pack:return", TO, FROM);
        if (!back.plan(TO, result.position(), bounds, host).equals(new Destination(FROM, origin)))
            throw new AssertionError("Explicit reverse link did not preserve coordinates");
        reject(IllegalArgumentException.class, () -> back.plan(TO, new Position(16, 64, 0), bounds, host));
    }

    public static void main(String[] args) {
        run();
        System.out.println("PASS TransitionChecks");
    }

    private TransitionChecks() {}
}
