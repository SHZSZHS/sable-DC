package dev.ryanhcode.sable.neoforge.mixin.compatibility.storagedrawers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps Storage Drawers' eye ray length in the same coordinate frame as the
 * player and the targeted drawer.
 *
 * <p>Storage Drawers computes the ray length before calling {@link Level#clip}.
 * A drawer on a sub-level is stored at a plot coordinate, so vanilla Euclidean
 * distance can turn a normal interaction ray into a multi-million-block ray.
 * Sable's general clip compatibility cannot repair an endpoint that was already
 * constructed from that invalid length.</p>
 *
 * <p>Sable's clip returns the hit in the sub-level's plot frame. Storage
 * Drawers compares that hit position with the world {@code BlockPos} it was
 * called with in {@code FaceSlotBlock#attack}, so the hit must be projected back
 * to world space before it is returned; otherwise right-click works (it uses the
 * client hit result) while left-click extraction silently never matches.</p>
 */
@Pseudo
@Mixin(
        targets = {
                "com.texelsaurus.minecraft.chameleon.util.WorldUtils",
                "com.jaquadro.minecraft.storagedrawers.util.WorldUtils"
        },
        remap = false
)
public abstract class WorldUtilsMixin {

    @Unique
    private static final Logger SABLE$LOGGER = LogUtils.getLogger();

    @Unique
    private static int SABLE$RAY_LOGS;

    @Unique
    private static int SABLE$HIT_LOGS;

    @WrapOperation(
            method = "rayTraceEyes",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/Vec3;distanceTo(Lnet/minecraft/world/phys/Vec3;)D",
                    remap = true
            ),
            require = 0
    )
    private static double sable$distanceWithSubLevels(final Vec3 eyePosition, final Vec3 targetPosition,
                                                       final Operation<Double> original,
                                                       @Local(argsOnly = true) final Level level) {
        final SubLevel eyeSubLevel = Sable.HELPER.getContaining(level, eyePosition);
        final SubLevel targetSubLevel = Sable.HELPER.getContaining(level, targetPosition);

        if (eyeSubLevel == null && targetSubLevel == null) {
            return original.call(eyePosition, targetPosition);
        }

        final double adjusted = Math.sqrt(Sable.HELPER.distanceSquaredWithSubLevels(level, eyePosition, targetPosition));

        if (SABLE$RAY_LOGS++ < 8) {
            SABLE$LOGGER.info("[SD ray] eye={} target={} eyeSub={} targetSub={} -> {}",
                    eyePosition, targetPosition,
                    eyeSubLevel != null, targetSubLevel != null, String.format("%.2f", adjusted));
        }

        return adjusted;
    }

    @Inject(method = "rayTraceEyes", at = @At("RETURN"), cancellable = true, require = 0)
    private static void sable$projectHitOutOfSubLevel(final Level level, final Player player, final BlockPos pos,
                                                      final CallbackInfoReturnable<BlockHitResult> cir) {
        final BlockHitResult hit = cir.getReturnValue();

        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(pos)) {
            if (SABLE$HIT_LOGS++ < 8) {
                SABLE$LOGGER.info("[SD hit] skipped: hit={} requested={} type={}",
                        hit == null ? null : hit.getBlockPos(), pos,
                        hit == null ? null : hit.getType());
            }
            return;
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(level, hit.getLocation());

        if (SABLE$HIT_LOGS++ < 8) {
            SABLE$LOGGER.info("[SD hit] hitPos={} loc={} requested={} sub={}",
                    hit.getBlockPos(), hit.getLocation(), pos, subLevel != null);
        }

        if (subLevel == null) {
            return;
        }

        final Pose3dc pose = subLevel.logicalPose();
        final Vec3 worldLocation = pose.transformPosition(hit.getLocation());
        final Vec3 worldCenter = pose.transformPosition(Vec3.atCenterOf(hit.getBlockPos()));
        final Vec3 worldNormal = pose.transformNormal(Vec3.atLowerCornerOf(hit.getDirection().getNormal()));
        final Direction worldDirection = Direction.getNearest(worldNormal.x, worldNormal.y, worldNormal.z);

        cir.setReturnValue(new BlockHitResult(worldLocation, worldDirection,
                BlockPos.containing(worldCenter), hit.isInside()));
    }
}
