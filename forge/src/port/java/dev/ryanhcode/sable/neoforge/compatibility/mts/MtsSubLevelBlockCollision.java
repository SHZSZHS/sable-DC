package dev.ryanhcode.sable.neoforge.compatibility.mts;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Injects Sable sub-level blocks into MTS's own block collision queries.
 *
 * <p>MTS decides whether a vehicle body or wheel is blocked by walking the real
 * world's blocks around a {@code BoundingBox}. Sub-levels live in Sable's plot
 * chunk storage and are invisible to that walk. This helper appends the
 * collision bounds of sub-level blocks to MTS's per-call collision depth using
 * exactly MTS's own per-axis depth rules, so the existing movement, crash damage
 * and network synchronisation code keeps working untouched.</p>
 *
 * <p>Two refinements make the interaction stable for moving sub-levels:</p>
 * <ul>
 *     <li>The block bounds are swept by the sub-level's per-tick displacement, so
 *     a platform moving faster than one block per tick cannot pass through a
 *     vehicle between ticks.</li>
 *     <li>Depth is computed with the vehicle's motion <em>relative</em> to the
 *     sub-level, so a rising floor lifts the vehicle and a moving wall carries
 *     it instead of letting it tunnel.</li>
 * </ul>
 *
 * <p>MTS then treats the sub-level as a real block. A synthetic marker position
 * (far below the world) is appended to {@code collidingBlockPositions} so MTS's
 * "did we hit a block" checks fire, and {@code getBlockHardness} reports that
 * marker as unbreakable so vehicles stop instead of trying to mine the
 * sub-level.</p>
 */
public final class MtsSubLevelBlockCollision {

    private static final Logger LOGGER = LoggerFactory.getLogger("Sable/MTS");

    /**
     * Marker Y used to identify synthetic sub-level block collisions inside
     * MTS's per-call block position list. Below any valid build height.
     */
    public static final double MARKER_Y = -30_000_000.0D;

    /** Seconds per game tick, for converting Sable velocities (m/s) to blocks/tick. */
    private static final double TICK_SECONDS = 1.0D / 20.0D;

    /** Largest sub-level sweep considered for a single call, in blocks. */
    private static final double MAX_SWEEP = 1.0D;

    /**
     * Sub-level velocities above this are treated as teleport/solver spikes and
     * ignored. A real 20 m/s platform is still swept.
     */
    private static final double MAX_SWEEP_VELOCITY = 40.0D;

    private static final double MARKER_EPSILON = 1.0E-4D;
    private static final double EXPANSION = 0.05D;

    /** Per-call collision depth cap, so a deep overlap cannot launch a vehicle. */
    private static final double MAX_DEPTH = 0.5D;

    private static final AtomicBoolean FIRST_HIT_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean FIRST_SWEEP_LOGGED = new AtomicBoolean();

    private MtsSubLevelBlockCollision() {
    }

    /**
     * Appends sub-level collisions to MTS's {@code updateBoundingBoxCollisions}
     * result.
     *
     * @param wrapperWorld     the MTS world wrapper ({@code mcinterface1201.WrapperWorld})
     * @param box              the MTS {@code BoundingBox} being tested
     * @param collisionMotion  the MTS {@code Point3D} motion used for depth direction
     * @param ignoreIfGreater  whether MTS clamps the depth to the motion vector
     */
    public static void apply(final Object wrapperWorld,
                             final Object box,
                             final Object collisionMotion,
                             final boolean ignoreIfGreater) {
        if (wrapperWorld == null || box == null || collisionMotion == null) {
            return;
        }

        final Object worldObject = MtsVehicleReflection.getValue(wrapperWorld, "world");
        if (!(worldObject instanceof final Level level)) {
            return;
        }

        final Object centerObject = MtsVehicleReflection.getValue(box, "globalCenter");
        final double[] center = MtsVehicleReflection.readPoint(centerObject);
        final double[] motion = MtsVehicleReflection.readPoint(collisionMotion);

        if (center == null || motion == null) {
            return;
        }

        final double halfWidth = MtsVehicleReflection.getDouble(box, "widthRadius");
        final double halfHeight = MtsVehicleReflection.getDouble(box, "heightRadius");
        final double halfDepth = MtsVehicleReflection.getDouble(box, "depthRadius");

        if (!Double.isFinite(halfWidth) || !Double.isFinite(halfHeight) || !Double.isFinite(halfDepth)) {
            return;
        }

        final double minX = center[0] - halfWidth;
        final double minY = center[1] - halfHeight;
        final double minZ = center[2] - halfDepth;
        final double maxX = center[0] + halfWidth;
        final double maxY = center[1] + halfHeight;
        final double maxZ = center[2] + halfDepth;

        final BoundingBox3d tightQuery = new BoundingBox3d(
                minX - EXPANSION, minY - EXPANSION, minZ - EXPANSION,
                maxX + EXPANSION, maxY + EXPANSION, maxZ + EXPANSION);

        // Look a little further than the contact box so a fast-moving sub-level
        // that will reach the vehicle this tick is still considered.
        final BoundingBox3d candidateQuery = new BoundingBox3d(tightQuery);
        candidateQuery.expand(MAX_SWEEP);

        final double[] depth = new double[3];
        final double[] dominantMotion = motion.clone();
        double dominantScore = 0.0D;
        boolean collided = false;

        for (final SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, candidateQuery)) {
            if (subLevel.isRemoved()) {
                continue;
            }

            // Use the specific sub-level's own point velocity. Asking for the
            // velocity at the box centre can resolve to a different plot.
            final double[] subLevelDelta = subLevelDelta(level, subLevel, center);
            final double sweep = Math.abs(subLevelDelta[0])
                    + Math.abs(subLevelDelta[1])
                    + Math.abs(subLevelDelta[2]);

            if (sweep > 0.25D && FIRST_SWEEP_LOGGED.compareAndSet(false, true)) {
                LOGGER.info("Swept sub-level collision active (sub-level moved {} blocks in the current tick)",
                        String.format(java.util.Locale.ROOT, "%.3f", sweep));
            }

            final BoundingBox3d query = new BoundingBox3d(tightQuery);
            query.expand(Math.abs(subLevelDelta[0]), Math.abs(subLevelDelta[1]), Math.abs(subLevelDelta[2]));

            final BoundingBox3dc globalBounds = subLevel.boundingBox();
            if (!intersects(globalBounds, query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ)) {
                continue;
            }

            final double[] relativeMotion = new double[]{
                    clamp(motion[0] - subLevelDelta[0], -MAX_SWEEP, MAX_SWEEP),
                    clamp(motion[1] - subLevelDelta[1], -MAX_SWEEP, MAX_SWEEP),
                    clamp(motion[2] - subLevelDelta[2], -MAX_SWEEP, MAX_SWEEP)
            };

            if (collectSubLevel(level, subLevel, query,
                    minX, minY, minZ, maxX, maxY, maxZ,
                    relativeMotion, subLevelDelta, depth, false)) {
                collided = true;

                final double score = Math.abs(relativeMotion[0])
                        + Math.abs(relativeMotion[1])
                        + Math.abs(relativeMotion[2]);
                if (score > dominantScore) {
                    dominantScore = score;
                    System.arraycopy(relativeMotion, 0, dominantMotion, 0, 3);
                }
            }
        }

        if (!collided) {
            return;
        }

        if (ignoreIfGreater) {
            clampToMotion(depth, dominantMotion);
        }

        for (int axis = 0; axis < 3; axis++) {
            depth[axis] = clamp(depth[axis], -MAX_DEPTH, MAX_DEPTH);
        }

        if (depth[0] == 0.0D && depth[1] == 0.0D && depth[2] == 0.0D) {
            return;
        }

        if (FIRST_HIT_LOGGED.compareAndSet(false, true)) {
            LOGGER.info("MTS vehicle collision queries now include Sable sub-level blocks");
        }

        final Object depthObject = MtsVehicleReflection.getValue(box, "currentCollisionDepth");
        final double[] existingDepth = MtsVehicleReflection.readPoint(depthObject);
        if (existingDepth == null) {
            return;
        }

        final double mergedX = mergeDepth(existingDepth[0], depth[0], dominantMotion[0]);
        final double mergedY = mergeDepth(existingDepth[1], depth[1], dominantMotion[1]);
        final double mergedZ = mergeDepth(existingDepth[2], depth[2], dominantMotion[2]);

        MtsVehicleReflection.writePoint(depthObject, mergedX, mergedY, mergedZ);

        final Object positionsObject = MtsVehicleReflection.getValue(box, "collidingBlockPositions");
        if (positionsObject instanceof final List<?> positions) {
            @SuppressWarnings("unchecked")
            final List<Object> mutablePositions = (List<Object>) positions;

            for (final Object position : mutablePositions) {
                if (isMarker(position)) {
                    return;
                }
            }

            final Object marker = MtsVehicleReflection.newPoint(0.0D, MARKER_Y, 0.0D);
            if (marker != null) {
                mutablePositions.add(marker);
            } else {
                LOGGER.debug("MTS Point3D is unavailable; sub-level collision markers are disabled");
            }
        }
    }

    /**
     * Answers MTS's {@code checkForCollisions}, which is used by ground devices
     * to search for a free step-up position. Teaching it about sub-level blocks
     * stops wheels from climbing tall sub-level walls: every offset inside the
     * wall stays blocked instead of appearing as free air.
     *
     * @param wrapperWorld the MTS world wrapper
     * @param box          the MTS {@code BoundingBox} being tested
     * @param offset       the MTS {@code Point3D} offset applied to the box
     * @return whether the offset box intersects a sub-level block
     */
    public static boolean checkForCollisions(final Object wrapperWorld, final Object box, final Object offset) {
        if (wrapperWorld == null || box == null || offset == null) {
            return false;
        }

        final Object worldObject = MtsVehicleReflection.getValue(wrapperWorld, "world");
        if (!(worldObject instanceof final Level level)) {
            return false;
        }

        final Object centerObject = MtsVehicleReflection.getValue(box, "globalCenter");
        final double[] center = MtsVehicleReflection.readPoint(centerObject);
        final double[] offsetPoint = MtsVehicleReflection.readPoint(offset);

        if (center == null || offsetPoint == null) {
            return false;
        }

        final double halfWidth = MtsVehicleReflection.getDouble(box, "widthRadius");
        final double halfHeight = MtsVehicleReflection.getDouble(box, "heightRadius");
        final double halfDepth = MtsVehicleReflection.getDouble(box, "depthRadius");

        if (!Double.isFinite(halfWidth) || !Double.isFinite(halfHeight) || !Double.isFinite(halfDepth)) {
            return false;
        }

        final double minX = center[0] + offsetPoint[0] - halfWidth;
        final double minY = center[1] + offsetPoint[1] - halfHeight;
        final double minZ = center[2] + offsetPoint[2] - halfDepth;
        final double maxX = center[0] + offsetPoint[0] + halfWidth;
        final double maxY = center[1] + offsetPoint[1] + halfHeight;
        final double maxZ = center[2] + offsetPoint[2] + halfDepth;

        final BoundingBox3d query = new BoundingBox3d(minX, minY, minZ, maxX, maxY, maxZ);
        query.expand(EXPANSION);

        for (final SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, query)) {
            if (subLevel.isRemoved()) {
                continue;
            }

            final BoundingBox3dc globalBounds = subLevel.boundingBox();
            if (!intersects(globalBounds, query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ)) {
                continue;
            }

            if (collectSubLevel(level, subLevel, query,
                    minX, minY, minZ, maxX, maxY, maxZ,
                    new double[3], new double[3], new double[3], true)) {
                return true;
            }
        }

        return false;
    }

    /**
     * @return whether the point is the synthetic sub-level collision marker
     */
    public static boolean isMarker(final Object position) {
        if (!MtsVehicleReflection.isPoint(position)) {
            return false;
        }

        final double[] point = MtsVehicleReflection.readPoint(position);
        return point != null && Math.abs(point[1] - MARKER_Y) < MARKER_EPSILON;
    }

    private static boolean collectSubLevel(final Level level,
                                           final SubLevel subLevel,
                                           final BoundingBox3d query,
                                           final double minX,
                                           final double minY,
                                           final double minZ,
                                           final double maxX,
                                           final double maxY,
                                           final double maxZ,
                                           final double[] relativeMotion,
                                           final double[] subLevelDelta,
                                           final double[] depth,
                                           final boolean anyOnly) {
        final BoundingBox3ic plotBounds = subLevel.getPlot().getBoundingBox();
        if (plotBounds == null) {
            return false;
        }

        final Pose3dc pose = subLevel.logicalPose();
        final BoundingBox3d localQuery = new BoundingBox3d(query).transformInverse(pose, new Matrix4d());

        final int startX = Math.max(floor(localQuery.minX), plotBounds.minX());
        final int startY = Math.max(floor(localQuery.minY), plotBounds.minY());
        final int startZ = Math.max(floor(localQuery.minZ), plotBounds.minZ());
        final int endX = Math.min(floor(localQuery.maxX), plotBounds.maxX());
        final int endY = Math.min(floor(localQuery.maxY), plotBounds.maxY());
        final int endZ = Math.min(floor(localQuery.maxZ), plotBounds.maxZ());

        if (startX > endX || startY > endY || startZ > endZ) {
            return false;
        }

        boolean collided = false;
        final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int x = startX; x <= endX; x++) {
            for (int y = startY; y <= endY; y++) {
                for (int z = startZ; z <= endZ; z++) {
                    pos.set(x, y, z);

                    final BlockState state = level.getBlockState(pos);
                    if (state.isAir()) {
                        continue;
                    }

                    final VoxelShape shape = state.getCollisionShape(level, pos);
                    if (shape.isEmpty()) {
                        continue;
                    }

                    for (final AABB localBox : shape.toAabbs()) {
                        final BoundingBox3d worldBox = new BoundingBox3d(
                                localBox.minX + x, localBox.minY + y, localBox.minZ + z,
                                localBox.maxX + x, localBox.maxY + y, localBox.maxZ + z).transform(pose);

                        // Sweep the block by the sub-level's own movement. The
                        // vehicle's movement is already included by MTS in the
                        // box position it passes in.
                        sweep(worldBox, subLevelDelta);

                        if (!intersects(worldBox, minX, minY, minZ, maxX, maxY, maxZ)) {
                            continue;
                        }

                        if (anyOnly) {
                            return true;
                        }

                        mergeBlockDepth(depth, relativeMotion,
                                minX, minY, minZ, maxX, maxY, maxZ,
                                worldBox.minX, worldBox.minY, worldBox.minZ,
                                worldBox.maxX, worldBox.maxY, worldBox.maxZ);
                        collided = true;
                    }
                }
            }
        }

        return collided;
    }

    private static double[] subLevelDelta(final Level level, final SubLevel subLevel, final double[] center) {
        // Use the sub-level's actual pose change over the last tick instead of
        // its instantaneous rigid-body velocity. Solver jitter produces large
        // instantaneous velocities with almost no displacement; feeding those
        // into the collision depth flings vehicles off a lightly shaking deck.
        final Pose3dc current = subLevel.logicalPose();
        final Pose3dc last = subLevel.lastPose();

        final double[] delta = new double[]{
                clamp(current.position().x() - last.position().x(), -MAX_SWEEP, MAX_SWEEP),
                clamp(current.position().y() - last.position().y(), -MAX_SWEEP, MAX_SWEEP),
                clamp(current.position().z() - last.position().z(), -MAX_SWEEP, MAX_SWEEP)
        };

        // More than one saturated axis is a teleport/spike signature rather than
        // directed motion; fall back to the current block positions.
        final double sum = Math.abs(delta[0]) + Math.abs(delta[1]) + Math.abs(delta[2]);
        if (sum > MAX_SWEEP * 1.5D || sum < 1.0E-4D) {
            return new double[3];
        }

        return delta;
    }

    /**
     * Expands a block box by the block's own sweep, so a sub-level moving more
     * than one block per tick still contacts the vehicle.
     */
    private static void sweep(final BoundingBox3d box, final double[] subLevelDelta) {
        if (subLevelDelta[0] > 0.0D) {
            box.maxX += subLevelDelta[0];
        } else {
            box.minX += subLevelDelta[0];
        }

        if (subLevelDelta[1] > 0.0D) {
            box.maxY += subLevelDelta[1];
        } else {
            box.minY += subLevelDelta[1];
        }

        if (subLevelDelta[2] > 0.0D) {
            box.maxZ += subLevelDelta[2];
        } else {
            box.minZ += subLevelDelta[2];
        }
    }

    /**
     * Replicates MTS's exact per-axis collision depth computation for a single
     * colliding block AABB.
     */
    private static void mergeBlockDepth(final double[] depth,
                                        final double[] motion,
                                        final double boxMinX,
                                        final double boxMinY,
                                        final double boxMinZ,
                                        final double boxMaxX,
                                        final double boxMaxY,
                                        final double boxMaxZ,
                                        final double blockMinX,
                                        final double blockMinY,
                                        final double blockMinZ,
                                        final double blockMaxX,
                                        final double blockMaxY,
                                        final double blockMaxZ) {
        if (motion[0] > 0.0D) {
            depth[0] = Math.max(depth[0], boxMaxX - blockMinX);
        } else if (motion[0] < 0.0D) {
            depth[0] = Math.min(depth[0], -(blockMaxX - boxMinX));
        }

        if (motion[1] > 0.0D) {
            depth[1] = Math.max(depth[1], boxMaxY - blockMinY);
        } else if (motion[1] < 0.0D) {
            depth[1] = Math.min(depth[1], -(blockMaxY - boxMinY));
        }

        if (motion[2] > 0.0D) {
            depth[2] = Math.max(depth[2], boxMaxZ - blockMinZ);
        } else if (motion[2] < 0.0D) {
            depth[2] = Math.min(depth[2], -(blockMaxZ - boxMinZ));
        }
    }

    private static void clampToMotion(final double[] depth, final double[] motion) {
        for (int axis = 0; axis < 3; axis++) {
            if (motion[axis] > 0.0D && depth[axis] > motion[axis]) {
                depth[axis] = motion[axis];
            } else if (motion[axis] < 0.0D && depth[axis] < motion[axis]) {
                depth[axis] = motion[axis];
            }
        }
    }

    private static double mergeDepth(final double existing, final double added, final double motion) {
        if (motion > 0.0D) {
            return Math.max(existing, added);
        }
        if (motion < 0.0D) {
            return Math.min(existing, added);
        }
        return existing;
    }

    private static boolean intersects(final BoundingBox3dc bounds,
                                      final double minX,
                                      final double minY,
                                      final double minZ,
                                      final double maxX,
                                      final double maxY,
                                      final double maxZ) {
        return bounds.maxX() > minX && bounds.minX() < maxX
                && bounds.maxY() > minY && bounds.minY() < maxY
                && bounds.maxZ() > minZ && bounds.minZ() < maxZ;
    }

    private static boolean intersects(final BoundingBox3d bounds,
                                      final double minX,
                                      final double minY,
                                      final double minZ,
                                      final double maxX,
                                      final double maxY,
                                      final double maxZ) {
        return bounds.maxX > minX && bounds.minX < maxX
                && bounds.maxY > minY && bounds.minY < maxY
                && bounds.maxZ > minZ && bounds.minZ < maxZ;
    }

    private static int floor(final double value) {
        return (int) Math.floor(value);
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * @return the hardness that MTS should report for a synthetic sub-level
     * collision position, or {@link Double#NaN} when the position is real
     */
    public static double markerHardness(final Object position) {
        return isMarker(position) ? (double) Float.MAX_VALUE : Double.NaN;
    }
}
