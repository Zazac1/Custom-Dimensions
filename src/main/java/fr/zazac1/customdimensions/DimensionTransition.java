package fr.zazac1.customdimensions;

import java.util.Map;
import java.util.Set;

/** A directed project link. Only this record is persisted, never runtime permissions or coordinates. */
public record DimensionTransition(int version, String id, String source, String destination) {
    public static final int VERSION = 1;

    public DimensionTransition(String id, String source, String destination) {
        this(VERSION, id, source, destination);
    }

    public DimensionTransition {
        if (version != VERSION) throw new IllegalArgumentException("Unsupported transition version: " + version);
        if (!DimensionProject.validId(id)) throw new IllegalArgumentException("Invalid transition ID: " + id);
        if (!DimensionProject.validId(source) || !DimensionProject.validId(destination) || source.equals(destination))
            throw new IllegalArgumentException("Invalid endpoints of " + id + ": " + source + " -> " + destination);
    }

    public void validate(Set<String> dimensions) {
        if (!dimensions.contains(source)) throw new IllegalArgumentException(id + ": unknown source " + source);
        if (!dimensions.contains(destination)) throw new IllegalArgumentException(id + ": unknown destination " + destination);
    }

    public record Position(double x, double y, double z) {
        public Position {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Non-finite transition position");
        }
    }

    /** Host-provided intersection of the current border and safe travel limits, maxima exclusive. */
    public record Bounds(double coordinateScale, double minX, double maxX, int minY, int maxY,
                         double minZ, double maxZ) {
        public Bounds {
            // Same coordinate_scale interval as the 26.3 DimensionType codec.
            if (!(coordinateScale >= 1.0E-5F && coordinateScale <= 30_000_000))
                throw new IllegalArgumentException("Invalid coordinate_scale: " + coordinateScale);
            if (!validExtent(minX, maxX) || !validExtent(minZ, maxZ) || minY >= maxY)
                throw new IllegalArgumentException("Invalid transition bounds");
        }

        private static boolean validExtent(double min, double max) {
            return -30_000_000 <= min && min < max && max <= 30_000_000;
        }

        boolean contains(Position p) {
            return minX <= p.x && p.x < maxX && minY <= p.y && p.y < maxY && minZ <= p.z && p.z < maxZ;
        }
    }

    /** Both decisions belong to the authoritative host for the current player and request. */
    public interface Host {
        boolean authorized(DimensionTransition link);
        boolean safe(String dimension, Position position);
    }

    public record Destination(String dimension, Position position) {}

    /** Calculate only. The caller must take all runtime inputs from the server and recheck before use. */
    public Destination plan(String currentDimension, Position origin, Map<String, Bounds> dimensions, Host host) {
        if (!source.equals(currentDimension)) throw new IllegalArgumentException(id + ": wrong source " + currentDimension);
        if (host == null || !host.authorized(this)) throw new SecurityException(id + ": transition denied");
        if (dimensions == null) throw new IllegalArgumentException(id + ": no travel bounds");
        validate(dimensions.keySet());
        Bounds from = dimensions.get(source);
        Bounds to = dimensions.get(destination);
        if (from == null || to == null) throw new IllegalArgumentException(id + ": incomplete travel bounds");
        if (origin == null || !from.contains(origin)) throw new IllegalArgumentException(id + ": origin outside travel bounds");
        double scale = from.coordinateScale / to.coordinateScale;
        Position target = new Position(origin.x * scale, origin.y, origin.z * scale);
        if (!to.contains(target)) throw new IllegalArgumentException(id + ": destination outside travel bounds");
        if (!host.safe(destination, target)) throw new IllegalStateException(id + ": unsafe destination");
        return new Destination(destination, target);
    }
}
