package dev.ryanhcode.sable.mixin.clip_overwrite;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.entity.EntitySubLevelUtil;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Changes the block picking distance check to take into account sublevels
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {

    @Unique
    private static final Logger SABLE$PICK_LOG = LogUtils.getLogger();

    @Unique
    private static int SABLE$PICK_LOG_COUNT;

    @Shadow
    @Final
    private Minecraft minecraft;

    @Redirect(method = "pick(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
    private double sable$distanceToSqr(final Vec3 instance, final Vec3 other) {
        return Sable.HELPER.distanceSquaredWithSubLevels(this.minecraft.level, instance, other);
    }

    @Redirect(method = "pick(F)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyePosition(F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 sable$getEyePosition(final Entity instance, final float partialTicks) {
        return Sable.HELPER.getEyePositionInterpolated(instance, partialTicks);
    }

    @WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;pick(F)V"))
    private void sable$renderLevel(final GameRenderer instance, final float f, final Operation<Void> original) {
        final LevelPoseProviderExtension extension = ((LevelPoseProviderExtension) this.minecraft.level);

        extension.sable$pushPoseSupplier((subLevel) -> ((ClientSubLevel) subLevel).renderPose(f));
        original.call(instance, f);
        extension.sable$popPoseSupplier();

        if (SABLE$PICK_LOG_COUNT++ < 40 && this.minecraft.hitResult instanceof final BlockHitResult hit) {
            SubLevel subLevel = Sable.HELPER.getContaining(this.minecraft.level, hit.getBlockPos());
            if (subLevel == null) {
                subLevel = Sable.HELPER.getContaining(this.minecraft.level, hit.getLocation());
            }
            if (subLevel == null) {
                final Vec3 center = hit.getLocation();
                final BoundingBox3d query = new BoundingBox3d(
                        center.x - 1.0D, center.y - 1.0D, center.z - 1.0D,
                        center.x + 1.0D, center.y + 1.0D, center.z + 1.0D);
                for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(this.minecraft.level, query)) {
                    if (!candidate.isRemoved()) {
                        subLevel = candidate;
                        break;
                    }
                }
            }

            if (subLevel != null) {
                SABLE$PICK_LOG.info("[pick] f={} frame={} hitPos={} hitLoc={} render={} renderF={} logical={}",
                        f, this.minecraft.getFrameTime(), hit.getBlockPos(), hit.getLocation(),
                        ((ClientSubLevel) subLevel).renderPose().position(),
                        ((ClientSubLevel) subLevel).renderPose(f).position(),
                        subLevel.logicalPose().position());
            }
        }
    }

}
