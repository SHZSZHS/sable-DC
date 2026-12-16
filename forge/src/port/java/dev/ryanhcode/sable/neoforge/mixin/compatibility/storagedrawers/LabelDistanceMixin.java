package dev.ryanhcode.sable.neoforge.mixin.compatibility.storagedrawers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Makes Storage Drawers' label/item render-distance cull sub-level aware.
 *
 * <p>{@code BlockEntityDrawersRenderer.render} computes
 * {@code blockPos.distToCenterSqr(player.position())} and returns early when it
 * exceeds the configured label render distance. On a sub-level the block
 * position is a plot coordinate (millions of blocks away from the player), so
 * every drawer is culled and its items, fill bars and labels disappear, while
 * the block model itself still renders in the chunk pass.</p>
 */
@Pseudo
@Mixin(targets = "com.jaquadro.minecraft.storagedrawers.client.renderer.BlockEntityDrawersRenderer", remap = false)
public abstract class LabelDistanceMixin {

    @WrapOperation(
            method = "render",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/BlockPos;m_203193_(Lnet/minecraft/core/Position;)D"
            ),
            remap = false,
            require = 0
    )
    private static double sable$labelDistanceWithSubLevels(final BlockPos blockPos,
                                                            final Position playerPosition,
                                                            final Operation<Double> original) {
        final Level level = Minecraft.getInstance().level;

        if (level == null) {
            return original.call(blockPos, playerPosition);
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(level, blockPos);

        if (subLevel == null) {
            return original.call(blockPos, playerPosition);
        }

        return Sable.HELPER.distanceSquaredWithSubLevels(level,
                Vec3.atCenterOf(blockPos),
                new Vec3(playerPosition.x(), playerPosition.y(), playerPosition.z()));
    }
}
