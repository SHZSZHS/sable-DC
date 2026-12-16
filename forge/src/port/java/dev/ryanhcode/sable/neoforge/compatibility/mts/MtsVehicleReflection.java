package dev.ryanhcode.sable.neoforge.compatibility.mts;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only reflective view of an Immersive Vehicles (MTS) vehicle entity.
 *
 * <p>MTS does not publish a stable API for third-party mods, and Sable deliberately
 * keeps no compile-time dependency on it. Every access is therefore resolved by
 * name and every failure degrades to "no vehicle boxes" instead of aborting the
 * game. The layout mirrored here is the one used by MTS 1.20.1
 * ({@code mcinterface1201.BuilderEntityExisting}):</p>
 *
 * <ul>
 *     <li>{@code BuilderEntityExisting.entity} - the internal MTS entity</li>
 *     <li>{@code BuilderEntityExisting.collisionBoxes} - a
 *     {@code WrapperAABBCollective} whose {@code getBoxes()} returns the real,
 *     multi-part {@code BoundingBox}es that collide with entities</li>
 *     <li>{@code BoundingBox.globalCenter} plus {@code widthRadius},
 *     {@code heightRadius} and {@code depthRadius}</li>
 * </ul>
 *
 * <p>The Minecraft entity's own {@code getBoundingBox()} is <strong>not</strong>
 * used: MTS spawns its builder with a tiny 0.05-0.5 block hitbox and keeps the
 * actual vehicle shape in the multipart boxes above.</p>
 */
public final class MtsVehicleReflection {

    private static final Logger LOGGER = LoggerFactory.getLogger("Sable/MTS");

    /**
     * The Minecraft entity class MTS uses to wrap its internal vehicle entity.
     */
    public static final String BUILDER_CLASS = "mcinterface1201.BuilderEntityExisting";

    /**
     * The internal MTS vehicle entity. Only vehicles are mirrored into Sable's
     * physics scene; placed parts and other multipart entities are ignored.
     */
    private static final String VEHICLE_CLASS =
            "minecrafttransportsimulator.entities.instances.EntityVehicleF_Physics";

    /**
     * MTS's mutable point class, used for collision box centres and motion.
     */
    private static final String POINT_CLASS = "minecrafttransportsimulator.baseclasses.Point3D";

    /**
     * Boxes thinner than 1/16 block are interaction / control hitboxes, not
     * structural vehicle geometry. Skipping them keeps the physics scene small.
     */
    private static final double MIN_HALF_EXTENT = 0.0625;

    /**
     * Upper bound on bodies created for a single vehicle. Some packs define
     * dozens of small collision groups; a large ship does not need all of them.
     */
    private static final int MAX_BOXES_PER_VEHICLE = 16;

    /**
     * How many of the largest body boxes are promoted to block colliders for
     * packs without a block collision group. Keeping this small avoids running
     * MTS's per-box block collision pass tens of times per tick.
     */
    private static final int MAX_PROMOTED_BLOCK_BOXES = 8;

    /**
     * MTS's collision-group enum, used to promote entity-only body boxes to
     * block colliders for packs that do not define a block collision group.
     */
    private static final String COLLISION_TYPE_CLASS =
            "minecrafttransportsimulator.jsondefs.JSONCollisionGroup$CollisionType";

    private static final Map<Class<?>, Map<String, Optional<Field>>> FIELDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Map<String, Optional<Method>>> METHODS = new ConcurrentHashMap<>();
    private static volatile @Nullable Constructor<?> pointConstructor;
    private static volatile @Nullable Object blockCollisionType;
    private static volatile boolean blockCollisionTypeResolved;
    private static final java.util.concurrent.atomic.AtomicBoolean BODY_PROMOTION_LOGGED =
            new java.util.concurrent.atomic.AtomicBoolean();

    private MtsVehicleReflection() {
    }

    /**
     * A real world-space collision box of an MTS vehicle. MTS keeps these boxes
     * axis-aligned in world space; the centre rotates with the vehicle but the
     * box itself does not.
     */
    public record VehicleBox(double centerX, double centerY, double centerZ,
                             double halfWidth, double halfHeight, double halfDepth) {

        public double volume() {
            return 8.0D * this.halfWidth * this.halfHeight * this.halfDepth;
        }
    }

    /**
     * Immutable view of a vehicle's real collision shape.
     *
     * @param boxes the entity-collision boxes, largest first
     * @param mass  the vehicle's current mass in kilograms, or 0 if unknown
     */
    public record VehicleSnapshot(List<VehicleBox> boxes, double mass) {
    }

    /**
     * @return whether the object is an MTS builder entity
     */
    public static boolean isBuilder(final Object object) {
        return object != null && isInstanceOf(object.getClass(), BUILDER_CLASS);
    }

    /**
     * @return whether the object is an MTS builder wrapping a drivable vehicle
     */
    public static boolean isVehicleBuilder(final Object object) {
        if (!isBuilder(object)) {
            return false;
        }

        final Object internal = read(object, "entity");
        return internal != null && isInstanceOf(internal.getClass(), VEHICLE_CLASS);
    }

    /**
     * @return whether the vehicle has no driver and no passenger. Unmanned
     * vehicles may be attached to a moving sub-level instead of simulated.
     */
    public static boolean isUnmanned(final Object builder) {
        final Object internal = read(builder, "entity");
        if (internal == null) {
            return false;
        }

        try {
            final Object controller = invoke(internal, "getController");
            if (controller != null) {
                return false;
            }

            if (read(internal, "rider") != null) {
                return false;
            }

            final Object parts = read(internal, "allParts");
            if (parts instanceof final List<?> list) {
                for (final Object part : list) {
                    if (part != null && read(part, "rider") != null) {
                        return false;
                    }
                }
            }
        } catch (final Throwable throwable) {
            LOGGER.debug("Could not query MTS occupants; treating vehicle as manned", throwable);
            return false;
        }

        return true;
    }

    /**
     * Reads the world-space bounding boxes of the vehicle's ground devices
     * (wheels, skids, treads). These are the boxes the attachment test uses.
     *
     * @param builder the MTS builder entity
     * @return the wheel boxes, or an empty list when MTS exposes none
     */
    public static List<VehicleBox> wheelBoxes(final Object builder) {
        final Object internal = read(builder, "entity");
        if (internal == null) {
            return List.of();
        }

        final Object collective = read(internal, "groundDeviceCollective");
        if (collective == null) {
            return List.of();
        }

        final Object bounds = invoke(collective, "getGroundBounds");
        if (!(bounds instanceof final List<?> list)) {
            return List.of();
        }

        final List<VehicleBox> wheels = new ArrayList<>(list.size());

        for (final Object box : list) {
            if (box == null) {
                continue;
            }

            final VehicleBox wheel = readBox(box, false);
            if (wheel != null) {
                wheels.add(wheel);
            }
        }

        return wheels;
    }

    /**
     * Reads the current real collision shape of an MTS vehicle.
     *
     * @param builder the {@code BuilderEntityExisting} instance
     * @return the vehicle snapshot, or {@code null} when the object is not a
     * vehicle or MTS did not expose a usable collision box list
     */
    public static @Nullable VehicleSnapshot snapshot(final Object builder) {
        if (!isVehicleBuilder(builder)) {
            return null;
        }

        final Object internal = read(builder, "entity");
        final double mass = readDouble(internal, "currentMass");
        final Object collective = read(builder, "collisionBoxes");

        if (collective == null) {
            return new VehicleSnapshot(List.of(), mass);
        }

        final Object rawBoxes = invoke(collective, "getBoxes");
        if (!(rawBoxes instanceof final Set<?> set)) {
            return null;
        }

        // Packs that only define entity collision groups (including the official
        // V29 Quad) would otherwise have no body-vs-block collision at all, and
        // their wheels would climb every sub-level wall. Promote the largest
        // real body boxes to block colliders in that case.
        final boolean promoteBodyBoxes = readBlockCollisionBoxCount(internal) == 0;
        final List<Candidate> candidates = new ArrayList<>(set.size());

        for (final Object box : set) {
            if (box == null) {
                continue;
            }

            final VehicleBox vehicleBox = readBox(box);
            if (vehicleBox != null) {
                candidates.add(new Candidate(vehicleBox, box));
            }
        }

        candidates.sort(Comparator.comparingDouble((Candidate candidate) -> candidate.box().volume()).reversed()
                .thenComparingDouble(candidate -> candidate.box().centerX())
                .thenComparingDouble(candidate -> candidate.box().centerY())
                .thenComparingDouble(candidate -> candidate.box().centerZ()));

        if (candidates.size() > MAX_BOXES_PER_VEHICLE) {
            candidates.subList(MAX_BOXES_PER_VEHICLE, candidates.size()).clear();
        }

        final int promoted = promoteBodyBoxes
                ? Math.min(MAX_PROMOTED_BLOCK_BOXES, candidates.size())
                : 0;

        for (int index = 0; index < promoted; index++) {
            enableBlockCollision(candidates.get(index).source());
        }

        if (promoted > 0 && BODY_PROMOTION_LOGGED.compareAndSet(false, true)) {
            LOGGER.info("MTS vehicle has no block collision group; promoting {} body boxes to block colliders",
                    promoted);
        }

        final List<VehicleBox> boxes = new ArrayList<>(candidates.size());
        for (final Candidate candidate : candidates) {
            boxes.add(candidate.box());
        }

        return new VehicleSnapshot(List.copyOf(boxes), mass);
    }

    private record Candidate(VehicleBox box, Object source) {
    }

    /**
     * Adds a world-space displacement to the internal vehicle's motion, scaled
     * by MTS's per-vehicle speed factor so the next {@code moveVehicle} call
     * integrates exactly that displacement.
     *
     * @return whether the motion was applied
     */
    public static boolean addVehicleMotion(final Object builder, final double dx, final double dy, final double dz) {
        final Object internal = read(builder, "entity");
        if (internal == null || !isInstanceOf(internal.getClass(), VEHICLE_CLASS)) {
            return false;
        }

        final double speedFactor = readDouble(internal, "speedFactor");
        if (!Double.isFinite(speedFactor) || speedFactor < 1.0E-4D) {
            return false;
        }

        final Object motion = read(internal, "motion");
        if (motion == null) {
            return false;
        }

        final double[] current = readPoint(motion);
        if (current == null) {
            return false;
        }

        return writePoint(motion,
                current[0] + dx / speedFactor,
                current[1] + dy / speedFactor,
                current[2] + dz / speedFactor);
    }

    /**
     * Reads an MTS {@code Point3D}.
     *
     * @return {@code [x, y, z]} or {@code null} if the object is not a point
     */
    public static double @Nullable [] readPoint(final Object point) {
        if (point == null) {
            return null;
        }

        final double x = readDouble(point, "x");
        final double y = readDouble(point, "y");
        final double z = readDouble(point, "z");

        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            return null;
        }

        return new double[]{x, y, z};
    }

    /**
     * Writes an MTS {@code Point3D} in place.
     */
    public static boolean writePoint(final Object point, final double x, final double y, final double z) {
        if (point == null) {
            return false;
        }

        final Field xField = field(point.getClass(), "x");
        final Field yField = field(point.getClass(), "y");
        final Field zField = field(point.getClass(), "z");

        if (xField == null || yField == null || zField == null) {
            return false;
        }

        try {
            xField.setDouble(point, x);
            yField.setDouble(point, y);
            zField.setDouble(point, z);
            return true;
        } catch (final IllegalAccessException | IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Creates a new MTS {@code Point3D} for marking synthetic collision
     * positions inside MTS's own collision pipeline.
     */
    public static @Nullable Object newPoint(final double x, final double y, final double z) {
        try {
            final Constructor<?> constructor = pointConstructor();
            return constructor == null ? null : constructor.newInstance(x, y, z);
        } catch (final ReflectiveOperationException | IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * @return whether the given object looks like an MTS {@code Point3D}
     */
    public static boolean isPoint(final Object object) {
        return object != null && isInstanceOf(object.getClass(), POINT_CLASS);
    }

    /**
     * @return the object's runtime class name, for diagnostics
     */
    public static String describe(final Object object) {
        return object == null ? "null" : object.getClass().getName();
    }

    /**
     * Reads a field by name, walking superclasses. Public because the block
     * collision bridge also needs MTS's {@code Point3D} and {@code BoundingBox}
     * members.
     */
    public static @Nullable Object getValue(final Object target, final String name) {
        return read(target, name);
    }

    /**
     * Reads a numeric field by name.
     *
     * @return the value, or {@link Double#NaN} when absent
     */
    public static double getDouble(final Object target, final String name) {
        return readDouble(target, name);
    }

    /**
     * @return how many block-collision boxes MTS currently has, or 0 when the
     * pack defines none (or the list is not available yet)
     */
    private static int readBlockCollisionBoxCount(final Object internalEntity) {
        final Object boxes = read(internalEntity, "allBlockCollisionBoxes");
        return boxes instanceof final List<?> list ? list.size() : 0;
    }

    /**
     * Adds {@code CollisionType.BLOCK} to a body box so MTS's own
     * {@code correctCollidingMovement} stops the vehicle body at walls instead
     * of only relying on the wheels.
     */
    @SuppressWarnings("unchecked")
    private static void enableBlockCollision(final Object box) {
        final Object blockType = blockCollisionType();
        if (blockType == null) {
            return;
        }

        final Object types = read(box, "collisionTypes");
        if (!(types instanceof final Set<?> set)) {
            return;
        }

        try {
            ((Set<Object>) set).add(blockType);
        } catch (final UnsupportedOperationException ignored) {
            // An immutable group definition; leave the vehicle as it was.
        }
    }

    private static @Nullable Object blockCollisionType() {
        if (blockCollisionTypeResolved) {
            return blockCollisionType;
        }

        synchronized (MtsVehicleReflection.class) {
            if (blockCollisionTypeResolved) {
                return blockCollisionType;
            }

            blockCollisionTypeResolved = true;
            try {
                final Class<?> type = Class.forName(COLLISION_TYPE_CLASS);
                if (!type.isEnum()) {
                    LOGGER.debug("MTS collision type {} is not an enum", COLLISION_TYPE_CLASS);
                    return null;
                }
                @SuppressWarnings({"unchecked", "rawtypes"})
                final Object value = Enum.valueOf((Class) type, "BLOCK");
                blockCollisionType = value;
            } catch (final ClassNotFoundException | LinkageError | IllegalArgumentException exception) {
                LOGGER.debug("MTS CollisionType.BLOCK is unavailable; body block collision promotion is disabled",
                        exception);
            }

            return blockCollisionType;
        }
    }

    private static @Nullable VehicleBox readBox(final Object box) {
        return readBox(box, true);
    }

    private static @Nullable VehicleBox readBox(final Object box, final boolean requireDefinition) {
        // Part-slot hitboxes and other synthetic interaction boxes have no JSON
        // definition. They are not part of the vehicle's structural geometry.
        if (requireDefinition && read(box, "definition") == null) {
            return null;
        }

        final Object center = read(box, "globalCenter");
        if (center == null) {
            return null;
        }

        final double[] point = readPoint(center);
        if (point == null) {
            return null;
        }

        final double halfWidth = readDouble(box, "widthRadius");
        final double halfHeight = readDouble(box, "heightRadius");
        final double halfDepth = readDouble(box, "depthRadius");

        if (!Double.isFinite(halfWidth) || !Double.isFinite(halfHeight) || !Double.isFinite(halfDepth)
                || halfWidth < MIN_HALF_EXTENT
                || halfHeight < MIN_HALF_EXTENT
                || halfDepth < MIN_HALF_EXTENT) {
            return null;
        }

        return new VehicleBox(point[0], point[1], point[2], halfWidth, halfHeight, halfDepth);
    }

    private static @Nullable Constructor<?> pointConstructor() {
        Constructor<?> constructor = pointConstructor;
        if (constructor != null) {
            return constructor;
        }

        try {
            constructor = Class.forName(POINT_CLASS).getConstructor(double.class, double.class, double.class);
            pointConstructor = constructor;
            return constructor;
        } catch (final ClassNotFoundException | NoSuchMethodException | LinkageError exception) {
            LOGGER.debug("MTS Point3D is unavailable; vehicle collision markers are disabled", exception);
            return null;
        }
    }

    private static boolean isInstanceOf(final Class<?> type, final String className) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals(className)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable Object read(final Object target, final String name) {
        if (target == null) {
            return null;
        }

        final Field field = field(target.getClass(), name);
        if (field == null) {
            return null;
        }

        try {
            return field.get(target);
        } catch (final IllegalAccessException | IllegalArgumentException exception) {
            return null;
        }
    }

    private static double readDouble(final Object target, final String name) {
        final Object value = read(target, name);
        return value instanceof final Number number ? number.doubleValue() : Double.NaN;
    }

    private static @Nullable Object invoke(final Object target, final String name) {
        if (target == null) {
            return null;
        }

        final Method method = method(target.getClass(), name);
        if (method == null) {
            return null;
        }

        try {
            return method.invoke(target);
        } catch (final IllegalAccessException | InvocationTargetException | IllegalArgumentException exception) {
            return null;
        }
    }

    private static @Nullable Field field(final Class<?> type, final String name) {
        final Map<String, Optional<Field>> cache = FIELDS.computeIfAbsent(type, key -> new ConcurrentHashMap<>());
        return cache.computeIfAbsent(name, key -> {
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                try {
                    final Field field = current.getDeclaredField(key);
                    try {
                        field.setAccessible(true);
                    } catch (final RuntimeException ignored) {
                        // fall through: the field may still be public
                    }
                    return Optional.of(field);
                } catch (final NoSuchFieldException ignored) {
                    // keep walking the hierarchy
                }
            }
            return Optional.empty();
        }).orElse(null);
    }

    private static @Nullable Method method(final Class<?> type, final String name) {
        final Map<String, Optional<Method>> cache = METHODS.computeIfAbsent(type, key -> new ConcurrentHashMap<>());
        return cache.computeIfAbsent(name, key -> {
            for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
                try {
                    final Method method = current.getDeclaredMethod(key);
                    try {
                        method.setAccessible(true);
                    } catch (final RuntimeException ignored) {
                        // fall through: the method may still be public
                    }
                    return Optional.of(method);
                } catch (final NoSuchMethodException ignored) {
                    // keep walking the hierarchy
                }
            }
            return Optional.empty();
        }).orElse(null);
    }
}
