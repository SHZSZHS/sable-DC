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
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Velocity-level contact transfer for sub-level geometry.
 *
 * <p>Position corrections proved unstable: the vehicle kept re-penetrating and
 * bouncing. This class instead computes a target <em>velocity</em> for the
 * contact normal only. The value is applied by a mixin at the head of MTS's own
 * {@code moveVehicle}, just before integration, so MTS brakes/friction cannot
 * cancel it and no position is ever teleported.</p>
 *
 * <p>Only the normal component of the sub-level's material-point velocity is
 * transferred, and only when the block is moving into the vehicle. Tangential
 * velocity is left alone, which avoids spinning wheels up from a sideways
 * shove. The material-point velocity is derived from the sub-level pose change
 * of the last tick, so solver jitter (large instantaneous velocity, tiny
 * displacement) does not launch the vehicle.</p>
 */
public final class MtsContactVelocity {

    private static final double MARGIN = 0.15D;
    private static final double MAX_SUB_STEP = 1.5D;
    private static final double MIN_BLOCK_VELOCITY = 0.02D;
    private static final double MAX_VELOCITY = 40.0D;
    private static final double TICK_SECONDS = 0.05D;

    /** Pending target velocities (m/s), keyed by the internal MTS vehicle. */
    private static final Map<Object, Vector3d> PENDING =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private MtsContactVelocity() {
    }

    /**
     * Computes the target normal velocity for a vehicle this tick.
     *
     * @return {@code dest} in m/s, or zero when no moving sub-level touches it
     */
    public static Vector3d compute(final Level level,
                                   final List<MtsVehicleReflection.VehicleBox> bodyBoxes,
                                   final List<MtsVehicleReflection.VehicleBox> wheelBoxes,
                                   final Vector3d dest) {
        dest.zero();

        if (level == null) {
            return dest;
        }

        final double[] best = new double[3];

        for (final MtsVehicleReflection.VehicleBox box : bodyBoxes) {
            accumulate(level, box, best);
        }

        for (final MtsVehicleReflection.VehicleBox box : wheelBoxes) {
            accumulate(level, box, best);
        }

        dest.set(best[0], best[1], best[2]);

        if (dest.length() > MAX_VELOCITY) {
            dest.mul(MAX_VELOCITY / dest.length());
        }

        return dest;
    }

    /**
     * Stores the target velocity for the internal vehicle. Called after MTS has
     * ticked; consumed by the {@code moveVehicle} mixin on the next tick.
     */
    public static void submit(final Object internalVehicle, final Vector3d velocity) {
        if (internalVehicle == null) {
            return;
        }

        if (velocity == null || velocity.lengthSquared() < 1.0E-8D) {
            PENDING.remove(internalVehicle);
        } else {
            PENDING.put(internalVehicle, new Vector3d(velocity));
        }
    }

    public static void remove(final Object internalVehicle) {
        if (internalVehicle != null) {
            PENDING.remove(internalVehicle);
        }
    }

    /**
     * Applies the pending normal velocity to MTS's motion at the head of
     * {@code moveVehicle}. Existing velocity along the normal is preserved when
     * it is already moving with (or faster than) the structure.
     */
    public static void applyToMotion(final Object internalVehicle) {
        final Vector3d target = PENDING.get(internalVehicle);
        if (target == null) {
            return;
        }

        final Object motionObject = MtsVehicleReflection.getValue(internalVehicle, "motion");
        final double[] motion = MtsVehicleReflection.readPoint(motionObject);
        final double speedFactor = MtsVehicleReflection.getDouble(internalVehicle, "speedFactor");

        if (motion == null || !Double.isFinite(speedFactor) || speedFactor < 1.0E-4D) {
            return;
        }

        final double[] result = motion.clone();

        for (int axis = 0; axis < 3; axis++) {
            final double velocity = target.get(axis);
            if (Math.abs(velocity) < MIN_BLOCK_VELOCITY) {
                continue;
            }

            final double targetMotion = velocity * TICK_SECONDS / speedFactor;

            if (targetMotion > 0.0D) {
                result[axis] = Math.max(result[axis], targetMotion);
            } else {
                result[axis] = Math.min(result[axis], targetMotion);
            }
        }

        if (result[0] != motion[0] || result[1] != motion[1] || result[2] != motion[2]) {
            MtsVehicleReflection.writePoint(motionObject, result[0], result[1], result[2]);
        }
    }

    private static void accumulate(final Level level,
                                   final MtsVehicleReflection.VehicleBox box,
                                   final double[] best) {
        final double minX = box.centerX() - box.halfWidth();
        final double minY = box.centerY() - box.halfHeight();
        final double minZ = box.centerZ() - box.halfDepth();
        final double maxX = box.centerX() + box.halfWidth();
        final double maxY = box.centerY() + box.halfHeight();
        final double maxZ = box.centerZ() + box.halfDepth();

        final BoundingBox3d query = new BoundingBox3d(
                minX - MARGIN - MAX_SUB_STEP,
                minY - MARGIN - MAX_SUB_STEP,
                minZ - MARGIN - MAX_SUB_STEP,
                maxX + MARGIN + MAX_SUB_STEP,
                maxY + MARGIN + MAX_SUB_STEP,
                maxZ + MARGIN + MAX_SUB_STEP);

        for (final SubLevel subLevel : Sable.HELPER.getAllIntersecting(level, query)) {
            if (subLevel.isRemoved()) {
                continue;
            }

            final BoundingBox3dc globalBounds = subLevel.boundingBox();
            if (!intersects(globalBounds, query.minX, query.minY, query.minZ, query.maxX, query.maxY, query.maxZ)) {
                continue;
            }

            accumulateFromSubLevel(level, subLevel,
                    minX, minY, minZ, maxX, maxY, maxZ, best);
        }
    }

    private static void accumulateFromSubLevel(final Level level,
                                               final SubLevel subLevel,
                                               final double minX,
                                               final double minY,
                                               final double minZ,
                                               final double maxX,
                                               final double maxY,
                                               final double maxZ,
                                               final double[] best) {
        final BoundingBox3ic plotBounds = subLevel.getPlot().getBoundingBox();
        if (plotBounds == null) {
            return;
        }

        final Pose3dc pose = subLevel.logicalPose();
        final Pose3dc lastPose = subLevel.lastPose();

        final double stepX = clamp(pose.position().x() - lastPose.position().x(), -MAX_SUB_STEP, MAX_SUB_STEP);
        final double stepY = clamp(pose.position().y() - lastPose.position().y(), -MAX_SUB_STEP, MAX_SUB_STEP);
        final double stepZ = clamp(pose.position().z() - lastPose.position().z(), -MAX_SUB_STEP, MAX_SUB_STEP);

        if (Math.abs(stepX) + Math.abs(stepY) + Math.abs(stepZ) < 0.002D) {
            return;
        }

        final BoundingBox3d tightQuery = new BoundingBox3d(
                minX - MARGIN - Math.abs(stepX),
                minY - MARGIN - Math.abs(stepY),
                minZ - MARGIN - Math.abs(stepZ),
                maxX + MARGIN + Math.abs(stepX),
                maxY + MARGIN + Math.abs(stepY),
                maxZ + MARGIN + Math.abs(stepZ));
        final BoundingBox3d localQuery = new BoundingBox3d(tightQuery).transformInverse(pose, new Matrix4d());

        final int startX = Math.max(floor(localQuery.minX), plotBounds.minX());
        final int startY = Math.max(floor(localQuery.minY), plotBounds.minY());
        final int startZ = Math.max(floor(localQuery.minZ), plotBounds.minZ());
        final int endX = Math.min(floor(localQuery.maxX), plotBounds.maxX());
        final int endY = Math.min(floor(localQuery.maxY), plotBounds.maxY());
        final int endZ = Math.min(floor(localQuery.maxZ), plotBounds.maxZ());

        if (startX > endX || startY > endY || startZ > endZ) {
            return;
        }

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
                        final BoundingBox3d unswept = new BoundingBox3d(
                                localBox.minX + x, localBox.minY + y, localBox.minZ + z,
                                localBox.maxX + x, localBox.maxY + y, localBox.maxZ + z).transform(pose);

                        final BoundingBox3d swept = new BoundingBox3d(unswept);
                        sweep(swept, stepX, stepY, stepZ);

                        if (!overlaps(minX, minY, minZ, maxX, maxY, maxZ, swept, MARGIN)) {
                            continue;
                        }

                        // Normal classification from the UNSWEPT box, using the
                        // smallest absolute overlap. Sweeping inflates the motion
                        // axis and would otherwise turn a rising floor into a
                        // side wall (or a side wall into a forward push).
                        final double overlapX = Math.min(maxX, unswept.maxX) - Math.max(minX, unswept.minX);
                        final double overlapY = Math.min(maxY, unswept.maxY) - Math.max(minY, unswept.minY);
                        final double overlapZ = Math.min(maxZ, unswept.maxZ) - Math.max(minZ, unswept.minZ);

                        if (overlapX < -MARGIN || overlapY < -MARGIN || overlapZ < -MARGIN) {
                            continue;
                        }

                        final double absX = Math.abs(overlapX);
                        final double absY = Math.abs(overlapY);
                        final double absZ = Math.abs(overlapZ);

                        final int axis;
                        final double overlap;
                        if (absX <= absY && absX <= absZ) {
                            axis = 0;
                            overlap = overlapX;
                        } else if (absY <= absZ) {
                            axis = 1;
                            overlap = overlapY;
                        } else {
                            axis = 2;
                            overlap = overlapZ;
                        }

                        if (overlap > 0.35D) {
                            continue;
                        }

                        final double boxCenter = switch (axis) {
                            case 0 -> boxCenter(minX, maxX);
                            case 1 -> boxCenter(minY, maxY);
                            default -> boxCenter(minZ, maxZ);
                        };
                        final double blockCenter = switch (axis) {
                            case 0 -> boxCenter(unswept.minX, unswept.maxX);
                            case 1 -> boxCenter(unswept.minY, unswept.maxY);
                            default -> boxCenter(unswept.minZ, unswept.maxZ);
                        };

                        final double sign = boxCenter >= blockCenter ? 1.0D : -1.0D;

                        final Vector3d contact = new Vector3d(
                                (Math.max(minX, unswept.minX) + Math.min(maxX, unswept.maxX)) * 0.5D,
                                (Math.max(minY, unswept.minY) + Math.min(maxY, unswept.maxY)) * 0.5D,
                                (Math.max(minZ, unswept.minZ) + Math.min(maxZ, unswept.maxZ)) * 0.5D);

                        final Vector3d local = pose.transformPositionInverse(contact, new Vector3d());
                        final Vector3d now = pose.transformPosition(local, new Vector3d());
                        final Vector3d before = lastPose.transformPosition(local, new Vector3d());
                        final double velocity = (now.sub(before).get(axis) / TICK_SECONDS) * sign;

                        if (velocity < MIN_BLOCK_VELOCITY) {
                            continue;
                        }

                        final double signed = velocity * sign;
                        if (Math.abs(signed) > Math.abs(best[axis])) {
                            best[axis] = signed;
                        }
                    }
                }
            }
        }
    }

    private static void sweep(final BoundingBox3d block,
                              final double stepX,
                              final double stepY,
                              final double stepZ) {
        if (stepX > 0.0D) {
            block.maxX += stepX;
        } else {
            block.minX += stepX;
        }

        if (stepY > 0.0D) {
            block.maxY += stepY;
        } else {
            block.minY += stepY;
        }

        if (stepZ > 0.0D) {
            block.maxZ += stepZ;
        } else {
            block.minZ += stepZ;
        }
    }

    private static double boxCenter(final double min, final double max) {
        return (min + max) * 0.5D;
    }

    private static boolean overlaps(final double minX,
                                    final double minY,
                                    final double minZ,
                                    final double maxX,
                                    final double maxY,
                                    final double maxZ,
                                    final BoundingBox3d block,
                                    final double margin) {
        return Math.min(maxX, block.maxX) - Math.max(minX, block.minX) >= -margin
                && Math.min(maxY, block.maxY) - Math.max(minY, block.minY) >= -margin
                && Math.min(maxZ, block.maxZ) - Math.max(minZ, block.minZ) >= -margin;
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

    private static int floor(final double value) {
        return (int) Math.floor(value);
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }
}
