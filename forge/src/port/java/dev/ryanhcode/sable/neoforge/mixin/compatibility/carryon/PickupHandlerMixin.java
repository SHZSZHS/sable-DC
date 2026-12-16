package dev.ryanhcode.sable.neoforge.mixin.compatibility.carryon;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Makes Carry On's pickup distance check aware of Sable sub-levels.
 *
 * <p>Carry On 1.20.1 computes {@code player.position().distanceTo(target)}.
 * A block carried by a sub-level lives at a plot coordinate, so the raw world
 * distance can be millions of blocks even when the player is standing right in
 * front of it. Sable overwrites {@code Entity.distanceToSqr} to project both
 * points out of any sub-level, so routing the check through
 * {@code ServerPlayer#distanceToSqr} fixes pickup without touching Carry On's
 * code.</p>
 *
 * <p>This mirrors the upstream 1.21 fix, which was accepted into Carry On 2.2.6;
 * the 1.20.1 2.1.2.7 build predates it.</p>
 */
@Pseudo
@Mixin(targets = "tschipp.carryon.common.carry.PickupHandler", remap = false)
public abstract class PickupHandlerMixin {

    @Unique
    private static final Logger SABLE$LOGGER = LogUtils.getLogger();

    @Unique
    private static boolean SABLE$LOGGED;

    @WrapOperation(
            method = "canCarryGeneral",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/phys/Vec3;distanceTo(Lnet/minecraft/world/phys/Vec3;)D",
                    remap = true
            ),
            require = 0
    )
    private static double sable$distanceWithSubLevels(final Vec3 receiver,
                                                      final Vec3 target,
                                                      final Operation<Double> original,
                                                      @Local(argsOnly = true) final ServerPlayer player) {
        final double adjusted = Math.sqrt(player.distanceToSqr(target.x, target.y, target.z));

        if (!SABLE$LOGGED) {
            SABLE$LOGGED = true;
            final double vanilla = original.call(receiver, target);
            if (Math.abs(adjusted - vanilla) > 0.01D) {
                SABLE$LOGGER.info("Carry On pickup distance now resolves Sable sub-level coordinates ({} -> {})",
                        String.format("%.2f", vanilla), String.format("%.2f", adjusted));
            }
        }

        return adjusted;
    }
}
