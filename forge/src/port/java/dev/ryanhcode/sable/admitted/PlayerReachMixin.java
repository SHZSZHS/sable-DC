package dev.ryanhcode.sable.mixin.admitted;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.extensions.IForgePlayer;
import org.spongepowered.asm.mixin.Mixin;

/** Forge 1.20.1 equivalent of upstream PlayerMixin's interaction-distance hooks. */
@Mixin(Player.class)
public abstract class PlayerReachMixin extends LivingEntity {
    protected PlayerReachMixin(final EntityType<? extends LivingEntity> type, final Level level) {
        super(type, level);
    }

    private static SubLevel sable$findSubLevel(final Level level, final BlockPos pos) {
        final SubLevel contained = Sable.HELPER.getContaining(level, pos);

        if (contained != null) {
            return contained;
        }

        // A world-space position is not a plot chunk coordinate, so
        // getContaining cannot see it. The physics bodies still expose the
        // sub-level's world bounds.
        final Vec3 center = Vec3.atCenterOf(pos);
        final BoundingBox3d query = new BoundingBox3d(
                center.x - 1.0D, center.y - 1.0D, center.z - 1.0D,
                center.x + 1.0D, center.y + 1.0D, center.z + 1.0D);

        for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(level, query)) {
            if (candidate.isRemoved()) {
                continue;
            }

            // A world block that merely sits near the structure must not be
            // mistaken for a sub-level block. Only accept the candidate when
            // the inverse position holds an actual plot block.
            final Vec3 plotCenter = candidate.logicalPose().transformPositionInverse(center);
            final BlockPos plotPos = BlockPos.containing(plotCenter);

            if (!candidate.getLevel().getBlockState(plotPos).isAir()) {
                return candidate;
            }
        }

        return null;
    }

    public boolean canReach(final BlockPos pos, final double slop) {
        final IForgePlayer forgePlayer = (IForgePlayer) this;
        final double range = forgePlayer.getBlockReach() + slop;
        final SubLevel subLevel = sable$findSubLevel(this.level(), pos);
        if (subLevel != null) {
            final Vec3 eye = subLevel.logicalPose().transformPositionInverse(this.getEyePosition());
            if (new AABB(pos).distanceToSqr(eye) < range * range) {
                return true;
            }
        }
        return this.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) < range * range;
    }

    /**
     * Forge's server block-break path checks both {@code canReach} and
     * {@code canReachRaw}; the latter is a separate interface default and would
     * otherwise still reject a plot-space position as "too far".
     */
    public boolean canReachRaw(final BlockPos pos, final double slop) {
        final IForgePlayer forgePlayer = (IForgePlayer) this;
        final double range = forgePlayer.getBlockReach() + slop;
        final SubLevel subLevel = sable$findSubLevel(this.level(), pos);
        if (subLevel != null) {
            final Vec3 eye = subLevel.logicalPose().transformPositionInverse(this.getEyePosition());
            return new AABB(pos).distanceToSqr(eye) < range * range;
        }
        return this.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) < range * range;
    }

    public boolean canReach(final Entity entity, final double slop) {
        final IForgePlayer forgePlayer = (IForgePlayer) this;
        final double range = forgePlayer.getEntityReach() + slop;
        final SubLevel subLevel = Sable.HELPER.getContaining(this.level(), entity.position());
        if (subLevel != null) {
            final Vec3 eye = subLevel.logicalPose().transformPositionInverse(this.getEyePosition());
            if (entity.getBoundingBox().distanceToSqr(eye) < range * range) {
                return true;
            }
        }
        return forgePlayer.isCloseEnough(entity, range);
    }
}
