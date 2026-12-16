package dev.ryanhcode.sable.neoforge.mixin.compatibility.mts;

import dev.ryanhcode.sable.neoforge.compatibility.mts.MtsContactVelocity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies the pending sub-level contact velocity at the head of MTS's own
 * {@code moveVehicle}, immediately before it integrates motion into position.
 *
 * <p>Applying the velocity here means MTS's force calculation, brakes and
 * friction have already run, so they cannot cancel the carry. It also avoids
 * writing the vehicle position, which was the source of the re-penetration and
 * bounce loop.</p>
 */
@Pseudo
@Mixin(targets = "minecrafttransportsimulator.entities.instances.AEntityVehicleD_Moving", remap = false)
public abstract class MoveVehicleMixin {

    @Inject(method = "moveVehicle", at = @At("HEAD"), remap = false, require = 0)
    private void sable$applySubLevelContactVelocity(final CallbackInfo callbackInfo) {
        MtsContactVelocity.applyToMotion(this);
    }
}
