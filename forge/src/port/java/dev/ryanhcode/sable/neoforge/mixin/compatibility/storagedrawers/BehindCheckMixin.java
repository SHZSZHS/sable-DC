package dev.ryanhcode.sable.neoforge.mixin.compatibility.storagedrawers;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Makes Storage Drawers' "player behind the drawer" cull sub-level aware.
 *
 * <p>{@code playerBehindBlock} compares {@code player.blockPosition()} with the
 * drawer's block position. On a sub-level the drawer position is a plot
 * coordinate, so the comparison is between world and plot coordinates; it
 * consistently reports "behind" for two of the four facings (the pair depends
 * on the plot offset), and those drawers skip their whole block-entity render
 * even when the player is standing right in front of them.</p>
 */
@Pseudo
@Mixin(targets = "com.jaquadro.minecraft.storagedrawers.client.renderer.BlockEntityDrawersRenderer", remap = false)
public abstract class BehindCheckMixin {

    @WrapOperation(
            method = "playerBehindBlock",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Player;m_20183_()Lnet/minecraft/core/BlockPos;"
            ),
            remap = false,
            require = 0
    )
    private static BlockPos sable$playerPlotBlockPos(final Player player,
                                                      final Operation<BlockPos> original,
                                                      @Local(argsOnly = true) final BlockPos drawerPos) {
        final SubLevel subLevel = Sable.HELPER.getContaining(player.level(), drawerPos);

        if (subLevel == null) {
            return original.call(player);
        }

        final Vec3 plotPosition = subLevel.logicalPose().transformPositionInverse(player.position());
        return BlockPos.containing(plotPosition);
    }
}
