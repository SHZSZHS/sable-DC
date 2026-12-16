package dev.ryanhcode.sable.mixin.clip_overwrite;

import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.mixinhelper.clip_overwrite.ClipContextUtil;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.Predicate;

/**
 * Overwrites raycasts to take sublevels into account
 *
 * TODO: The priority is currently higher simply to take priority over lithium, but usage of Lithium's raycast replacement alongside our sub-level stuff would be far nicer.
 */
@Mixin(value = BlockGetter.class, priority = 1100)
public interface BlockGetterMixin {

    @Shadow
    BlockState getBlockState(BlockPos blockPos);

    /**
     * @author RyanH
     * @reason Overwrites raycasts to take sublevels into account
     */
    @Overwrite
    default BlockHitResult clip(ClipContext clipContext) {
        final BlockGetter self = (BlockGetter) this;

        if (!(this instanceof final Level level) || (clipContext instanceof final ClipContextExtension extension && extension.sable$doNotProject())) {
            // If the level cannot have sublevels, use the original method
            return ClipContextUtil.originalClip(self, clipContext);
        }

        final SubLevel ignoredSubLevel = clipContext instanceof final ClipContextExtension extension ?
                extension.sable$getIgnoredSubLevel() : null;

        final Predicate<SubLevel> subLevelIgnoring = clipContext instanceof final ClipContextExtension extension ?
                extension.sable$getSubLevelIgnoring() : null;

        final ActiveSableCompanion helper = Sable.HELPER;

        // if the context is already within a sub-level, project outward
        final SubLevel fromSubLevel = helper.getContaining(level, clipContext.getFrom());
        if (fromSubLevel != null) {
            Pose3dc pose = fromSubLevel.logicalPose();

            if (level instanceof final LevelPoseProviderExtension extension) {
                pose = extension.sable$getPose(fromSubLevel);
            }

            final Vector3dc from = pose.transformPosition(JOMLConversion.toJOML(clipContext.getFrom()));
            clipContext = ClipContextUtil.copy(clipContext, JOMLConversion.toMojang(from), clipContext.getTo());
        }

        final SubLevel toSubLevel = helper.getContaining(level, clipContext.getTo());
        if (toSubLevel != null) {
            Pose3dc pose = toSubLevel.logicalPose();

            if (level instanceof final LevelPoseProviderExtension extension) {
                pose = extension.sable$getPose(toSubLevel);
            }

            final Vector3dc to = pose.transformPosition(JOMLConversion.toJOML(clipContext.getTo()));
            clipContext = ClipContextUtil.copy(clipContext, clipContext.getFrom(), JOMLConversion.toMojang(to));
        }

        BlockHitResult minResult;
        double minDistance = Double.MAX_VALUE;

        if (clipContext instanceof final ClipContextExtension extension && extension.sable$isIgnoreMainLevel()) {
            final Vec3 diff = clipContext.getFrom().subtract(clipContext.getTo());
            minResult = BlockHitResult.miss(clipContext.getTo(), Direction.getNearest(diff.x, diff.y, diff.z), BlockPos.containing(clipContext.getTo()));
        } else {
            minResult = ClipContextUtil.originalClip(self, clipContext);
            minDistance = minResult.getLocation().distanceTo(clipContext.getFrom());
        }


        final BoundingBox3d bounds = new BoundingBox3d(clipContext.getFrom(), clipContext.getTo());
        final Iterable<SubLevel> subLevels = helper.getAllIntersecting(level, bounds);

        for (final SubLevel subLevel : subLevels) {
            if (subLevel == ignoredSubLevel || (subLevelIgnoring != null && subLevelIgnoring.test(subLevel))) {
                continue; // skip the data we are ignoring
            }

            // Do the raycast within the data
            Pose3dc pose = subLevel.logicalPose();

            if (level instanceof final LevelPoseProviderExtension extension) {
                pose = extension.sable$getPose(subLevel);
            }

            final Vector3dc from = pose.transformPositionInverse(JOMLConversion.toJOML(clipContext.getFrom()));
            final Vector3dc to = pose.transformPositionInverse(JOMLConversion.toJOML(clipContext.getTo()));

            if (helper.getContaining(level, from) != subLevel)
                continue; // we projected the ray inward, but the start is not in the plot. something is weird.


            final ClipContext subClipContext = ClipContextUtil.copy(clipContext, JOMLConversion.toMojang(from), JOMLConversion.toMojang(to));
            final BlockHitResult subResult = ClipContextUtil.originalClip(subLevel.getLevel(), subClipContext);
            final double distance = subResult.getLocation().distanceTo(subClipContext.getFrom());

            if ((distance < minDistance || minResult.getType() == HitResult.Type.MISS) && subResult.getType() != HitResult.Type.MISS) {
                minResult = subResult;
                minDistance = distance;
            }
        }

        return minResult;
    }

    /**
     * Mods that select a sub-shape of a block from the player's eye position (wrench-style
     * connection selection, for example) build their ray in world space while the block
     * position is a plot-space coordinate. Clipping that world-space ray against the
     * plot-space shape never produces a hit, so those mods fall back to their "no side
     * selected" behavior and can no longer toggle or disconnect anything.
     * <p>
     * Project the ray into the block's frame before clipping and return the hit in the
     * caller's frame, keeping the distances callers compute against their own ray valid.
     * Sable's own sub-level traversal already passes plot-space rays, so it is left alone.
     *
     * @author RyanH; Forge 1.20.1 port compatibility
     * @reason Projects per-block shape raycasts into the containing sub-level's plot frame
     */
    @Overwrite
    default BlockHitResult clipWithInteractionOverride(final Vec3 startVec, final Vec3 endVec, final BlockPos pos, final VoxelShape shape, final BlockState state) {
        final BlockGetter self = (BlockGetter) this;

        if (!(self instanceof final Level level)) {
            return ClipContextUtil.originalClipWithInteractionOverride(self, startVec, endVec, pos, shape, state);
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(level, pos);

        // Detect whether the ray is already in the plot frame instead of whether the world-ray
        // start happens to be inside the block bounds. Sable's own sub-level traversal builds
        // plot-space rays (inverse-transformed eye position), whose start is normally well
        // outside the (often single-block) plot bounds; those must not be projected a second time.
        // A world-space ray starts in ordinary world chunks, which map to no plot at all.
        if (subLevel == null || Sable.HELPER.getContaining(level, BlockPos.containing(startVec)) == subLevel) {
            return ClipContextUtil.originalClipWithInteractionOverride(self, startVec, endVec, pos, shape, state);
        }

        Pose3dc pose = subLevel.logicalPose();

        if (level instanceof final LevelPoseProviderExtension extension) {
            pose = extension.sable$getPose(subLevel);
        }

        final BlockHitResult localHit = ClipContextUtil.originalClipWithInteractionOverride(self,
                pose.transformPositionInverse(startVec), pose.transformPositionInverse(endVec), pos, shape, state);

        if (localHit == null) {
            return null;
        }

        return new BlockHitResult(pose.transformPosition(localHit.getLocation()),
                localHit.getDirection(), localHit.getBlockPos(), localHit.isInside());
    }

}
