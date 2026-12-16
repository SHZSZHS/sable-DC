package dev.ryanhcode.sable.neoforge.compatibility.storagedrawers;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.common.MinecraftForge;
import org.slf4j.Logger;

import java.lang.reflect.Method;

/**
 * Makes Storage Drawers' left-click extraction work on Sable sub-levels.
 *
 * <p>Storage Drawers handles left-click in a Forge event and calls
 * {@code BlockDrawers.leftAction} with the <em>world</em> block position and
 * hit vector. On a sub-level the block state's facing and the block entity live
 * in the plot frame, and the plot-frame interaction context cannot be resolved
 * from those world coordinates, so extraction silently becomes a no-op while
 * the break progress continues.</p>
 *
 * <p>This handler re-runs {@code leftAction} in the sub-level's own plot frame:
 * the position, hit vector and face are transformed back into plot space, and
 * the plot level and block entity are used. The original Storage Drawers handler
 * is skipped for sub-level blocks by {@code LeftClickEventMixin} so the two
 * handlers do not compete.</p>
 */
public final class StorageDrawersLeftClickCompat {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final Class<?> DRAWER_BLOCK_CLASS;
    private static final Method LEFT_ACTION;

    private static int DEBUG_LOGS;

    static {
        Class<?> drawerClass = null;
        Method leftAction = null;
        try {
            drawerClass = Class.forName("com.jaquadro.minecraft.storagedrawers.block.BlockDrawers");
            leftAction = drawerClass.getMethod("leftAction",
                    BlockState.class, Level.class, BlockPos.class, Player.class, BlockHitResult.class);
        } catch (final Throwable throwable) {
            drawerClass = null;
            leftAction = null;
        }

        DRAWER_BLOCK_CLASS = drawerClass;
        LEFT_ACTION = leftAction;
    }

    private StorageDrawersLeftClickCompat() {
    }

    public static void register() {
        if (!ModList.get().isLoaded("storagedrawers") || DRAWER_BLOCK_CLASS == null || LEFT_ACTION == null) {
            return;
        }

        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST,
                StorageDrawersLeftClickCompat::onLeftClick);
        LOGGER.info("Storage Drawers detected; left-click extraction now runs in sub-level plot space");
    }

    private static SubLevel sable$findNearbySubLevel(final Level level, final BlockPos pos) {
        final Vec3 center = Vec3.atCenterOf(pos);
        final BoundingBox3d query = new BoundingBox3d(
                center.x - 1.0D, center.y - 1.0D, center.z - 1.0D,
                center.x + 1.0D, center.y + 1.0D, center.z + 1.0D);

        for (final SubLevel candidate : Sable.HELPER.getAllIntersecting(level, query)) {
            if (!candidate.isRemoved()) {
                return candidate;
            }
        }

        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeftClick(final PlayerInteractEvent.LeftClickBlock event) {
        if (DEBUG_LOGS++ < 8) {
            LOGGER.info("[SD left] event side={} pos={}", event.getLevel().isClientSide(), event.getPos());
        }

        if (event.getLevel().isClientSide() || DRAWER_BLOCK_CLASS == null || LEFT_ACTION == null) {
            return;
        }

        final Level level = event.getLevel();
        final BlockPos eventPos = event.getPos();
        final Vec3 hitVec = Vec3.atCenterOf(eventPos);

        SubLevel subLevel = Sable.HELPER.getContaining(level, eventPos);
        if (subLevel == null) {
            subLevel = Sable.HELPER.getContaining(level, hitVec);
        }
        if (subLevel == null) {
            subLevel = sable$findNearbySubLevel(level, eventPos);
        }

        if (subLevel == null) {
            if (DEBUG_LOGS++ < 8) {
                LOGGER.info("[SD left] no sub-level for pos={} hit={}", eventPos, hitVec);
            }
            return;
        }

        final Level plotLevel = subLevel.getLevel();
        final Pose3dc pose = subLevel.logicalPose();

        BlockPos plotPos = BlockPos.containing(pose.transformPositionInverse(Vec3.atCenterOf(eventPos)));
        if (plotLevel.getBlockState(plotPos).isAir()) {
            // The event may already carry a plot-space position.
            plotPos = eventPos;
        }

        final BlockState plotState = plotLevel.getBlockState(plotPos);

        if (!DRAWER_BLOCK_CLASS.isInstance(plotState.getBlock())) {
            if (DEBUG_LOGS++ < 8) {
                LOGGER.info("[SD left] sub={} pos={} plotPos={} not a drawer: {}", subLevel.getUniqueId(),
                        eventPos, plotPos, plotState);
            }
            return;
        }

        final boolean alreadyPlot = plotPos.equals(eventPos);

        // Forge's LeftClickBlock event does not carry the hit vector. Re-cast
        // the player's look ray in plot space against the drawer's own shape so
        // the correct face slot (1x2, 2x2, ...) is selected instead of always
        // using the block centre.
        final Player player = event.getEntity();
        final Vec3 eyePlot = pose.transformPositionInverse(player.getEyePosition());
        Vec3 lookPlot = pose.transformNormalInverse(player.getLookAngle());
        if (lookPlot.lengthSqr() < 1.0E-6D) {
            lookPlot = new Vec3(0.0D, 0.0D, 1.0D);
        }
        final Vec3 endPlot = eyePlot.add(lookPlot.normalize().scale(6.0D));
        final BlockHitResult shapeHit = plotState.getCollisionShape(plotLevel, plotPos)
                .clip(eyePlot, endPlot, plotPos);

        final Vec3 plotHitVec = shapeHit != null ? shapeHit.getLocation() : Vec3.atCenterOf(plotPos);
        final Direction plotFace;
        if (shapeHit != null) {
            plotFace = shapeHit.getDirection();
        } else if (alreadyPlot) {
            plotFace = event.getFace();
        } else {
            final Vec3 plotNormal = pose.transformNormalInverse(Vec3.atLowerCornerOf(event.getFace().getNormal()));
            plotFace = Direction.getNearest(plotNormal.x, plotNormal.y, plotNormal.z);
        }
        final BlockHitResult plotHit = new BlockHitResult(plotHitVec, plotFace, plotPos, false);

        try {
            final InteractionResult result = (InteractionResult) LEFT_ACTION.invoke(
                    plotState.getBlock(), plotState, plotLevel, plotPos, event.getEntity(), plotHit);

            if (DEBUG_LOGS++ < 8) {
                LOGGER.info("[SD left] sub={} pos={} plotPos={} face={} result={}",
                        subLevel.getUniqueId(), eventPos, plotPos, plotFace, result);
            }

            if (result != null && result.consumesAction()) {
                event.setCanceled(true);
            }
        } catch (final Throwable throwable) {
            LOGGER.warn("Storage Drawers left-click compatibility failed", throwable);
        }
    }
}
