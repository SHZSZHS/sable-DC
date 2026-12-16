package dev.ryanhcode.sable.neoforge.mixin.compatibility.storagedrawers;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import com.mojang.logging.LogUtils;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips Storage Drawers' own left-click handler when the targeted block is on a
 * Sable sub-level.
 *
 * <p>That handler runs on the client as well and cancels the Forge event when it
 * recognises a drawer. On a sub-level it cannot resolve the plot-space block
 * entity, so it cancels the event without extracting, and the server never sees
 * the click. Sable's own handler then performs the extraction in plot space on
 * the server side.</p>
 */
@Pseudo
@Mixin(targets = "com.jaquadro.minecraft.storagedrawers.core.CommonEventBusSubscriber", remap = false)
public abstract class LeftClickEventMixin {

    @Unique
    private static final Logger SABLE$LOGGER = LogUtils.getLogger();

    @Unique
    private static int SABLE$LOGS;

    @Inject(method = "playerLeftClick", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void sable$skipSubLevelDrawer(final PlayerInteractEvent.LeftClickBlock event,
                                                 final CallbackInfo callbackInfo) {
        final Level level = event.getLevel();

        if (SABLE$LOGS++ < 8) {
            SABLE$LOGGER.info("[SD mixin] handler side={} pos={}", level.isClientSide(), event.getPos());
        }

        // Only drawers are affected; breaking/placing normal blocks must keep
        // the vanilla + Sable path.
        if (!level.getBlockState(event.getPos()).getBlock().getClass().getName()
                .startsWith("com.jaquadro.minecraft.storagedrawers.block.")) {
            return;
        }

        final SubLevel contained = Sable.HELPER.getContaining(level, event.getPos());

        if (contained != null) {
            callbackInfo.cancel();
            return;
        }

        // World-space positions do not resolve through getContaining.
        final Vec3 center = Vec3.atCenterOf(event.getPos());
        final BoundingBox3d query = new BoundingBox3d(
                center.x - 1.0D, center.y - 1.0D, center.z - 1.0D,
                center.x + 1.0D, center.y + 1.0D, center.z + 1.0D);

        for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(level, query)) {
            if (!candidate.isRemoved()) {
                callbackInfo.cancel();
                return;
            }
        }
    }
}

