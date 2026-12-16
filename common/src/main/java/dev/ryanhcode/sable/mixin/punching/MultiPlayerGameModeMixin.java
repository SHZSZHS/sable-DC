package dev.ryanhcode.sable.mixin.punching;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.network.client.ClientSubLevelPunchHelper;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "startDestroyBlock", at = @At("HEAD"))
    private void onBlockBreakStart(final BlockPos blockPos, final Direction direction, final CallbackInfoReturnable<Boolean> cir) {
        assert this.minecraft.player != null;

        if (this.minecraft.hitResult instanceof final BlockHitResult blockHitResult) {
            ClientSubLevelPunchHelper.clientTryPunch(blockHitResult, this.minecraft.level, true);
        }
    }

    /**
     * The client hit result for a sub-level block carries a plot-space position.
     * A player action packet with a plot position is discarded by the server
     * before its Forge left-click event/block attack runs, so no mod can process
     * the click. Send the world-space position instead; Sable can still resolve
     * the block from it.
     */
    @ModifyVariable(method = "startDestroyBlock", at = @At("HEAD"), argsOnly = true, index = 1)
    private BlockPos sable$worldSpaceBlockPos(final BlockPos blockPos) {
        if (this.minecraft.level == null || blockPos == null) {
            return blockPos;
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(this.minecraft.level, blockPos);

        if (subLevel == null) {
            return blockPos;
        }

        // Only the plot-space coordinates of an actual Storage Drawers block
        // are rewritten. Normal blocks near a sub-level, and all other
        // sub-level blocks, keep their original path so breaking/placing is
        // unaffected.
        final var plotBounds = subLevel.getPlot().getBoundingBox();
        if (plotBounds == null || !plotBounds.contains(blockPos.getX(), blockPos.getY(), blockPos.getZ())) {
            return blockPos;
        }

        final var state = this.minecraft.level.getBlockState(blockPos);
        if (!state.getBlock().getClass().getName().startsWith("com.jaquadro.minecraft.storagedrawers.block.")) {
            return blockPos;
        }

        final Vec3 world = subLevel.logicalPose().transformPosition(Vec3.atCenterOf(blockPos));
        return BlockPos.containing(world);
    }

}
