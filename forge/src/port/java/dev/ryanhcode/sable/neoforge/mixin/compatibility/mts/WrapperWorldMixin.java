package dev.ryanhcode.sable.neoforge.mixin.compatibility.mts;

import dev.ryanhcode.sable.neoforge.compatibility.mts.MtsSubLevelBlockCollision;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Makes Immersive Vehicles' own block collision queries see Sable sub-levels.
 *
 * <p>{@code WrapperWorld#updateBoundingBoxCollisions} is where MTS decides
 * whether a vehicle body or wheel is blocked by blocks. The injection appends
 * sub-level block bounds to the per-call depth result; MTS's existing movement,
 * crash damage and network synchronisation code then handles the vehicle
 * normally. {@code getBlockHardness} is taught to report the synthetic marker
 * positions as unbreakable so vehicles stop at sub-levels instead of mining
 * them.</p>
 *
 * <p>This mixin is {@link Pseudo} and only applied by Sable's mixin plugin when
 * the {@code mts} mod is loaded. It links to no MTS type at compile time, and
 * {@code require = 0} keeps a different MTS version from crashing the game when
 * either method changes shape.</p>
 */
@Pseudo
@Mixin(targets = "mcinterface1201.WrapperWorld", remap = false)
public abstract class WrapperWorldMixin {

    @Inject(method = "updateBoundingBoxCollisions", at = @At("RETURN"), remap = false, require = 0)
    private void sable$appendSubLevelCollisions(@Coerce final Object box,
                                                @Coerce final Object collisionMotion,
                                                final boolean ignoreIfGreater,
                                                final CallbackInfo callbackInfo) {
        MtsSubLevelBlockCollision.apply(this, box, collisionMotion, ignoreIfGreater);
    }

    /**
     * Ground devices probe for a free step-up position with this method. If the
     * probe does not know about sub-level blocks, every wall looks like a
     * climbable step and vehicles climb vertical sub-level surfaces. Returning
     * {@code true} for a sub-level block keeps the probe blocked, so a tall wall
     * stops the wheel instead of lifting the vehicle onto it.
     */
    @Inject(method = "checkForCollisions", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void sable$blockSubLevelClimbProbe(@Coerce final Object box,
                                               @Coerce final Object offset,
                                               final boolean clearCache,
                                               final boolean breakLeaves,
                                               final CallbackInfoReturnable<Boolean> callbackInfo) {
        if (MtsSubLevelBlockCollision.checkForCollisions(this, box, offset)) {
            callbackInfo.setReturnValue(true);
        }
    }

    @Inject(method = "getBlockHardness", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void sable$treatSubLevelCollisionAsSolid(@Coerce final Object position,
                                                     final CallbackInfoReturnable<Float> callbackInfo) {
        final double hardness = MtsSubLevelBlockCollision.markerHardness(position);
        if (!Double.isNaN(hardness)) {
            callbackInfo.setReturnValue((float) hardness);
        }
    }
}
