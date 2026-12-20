package dev.ryanhcode.sable;

import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.util.SableDistUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Holds the client-only lookups used by {@link ActiveSableCompanion} in a separate class.
 * <p>
 * On 1.20.1 Forge, {@code RuntimeDistCleaner} rejects loading client-only Minecraft classes
 * on a dedicated server while the JVM verifies a class. Keeping these methods out of
 * {@link ActiveSableCompanion} means common/server calls only need to load the companion
 * class itself, and this class is resolved lazily on the physical client when a client
 * lookup is actually requested.
 */
final class ActiveSableCompanionClientAccess {
    private ActiveSableCompanionClientAccess() {
    }

    static Level getClientLevel() {
        return SableDistUtil.getClientLevel();
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final int chunkX, final int chunkZ) {
        return (ClientSubLevel) companion.getContaining(SableDistUtil.getClientLevel(), chunkX, chunkZ);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final ChunkPos chunkPos) {
        return getContainingClient(companion, chunkPos.x, chunkPos.z);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final Position pos) {
        return getContainingClient(companion, Mth.floor(pos.x()) >> SectionPos.SECTION_BITS, Mth.floor(pos.z()) >> SectionPos.SECTION_BITS);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final Vector3dc pos) {
        return getContainingClient(companion, Mth.floor(pos.x()) >> SectionPos.SECTION_BITS, Mth.floor(pos.z()) >> SectionPos.SECTION_BITS);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final SectionPos pos) {
        return getContainingClient(companion, pos.x(), pos.z());
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final Vec3i pos) {
        return getContainingClient(companion, pos.getX() >> SectionPos.SECTION_BITS, pos.getZ() >> SectionPos.SECTION_BITS);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final double blockX, final double blockZ) {
        return getContainingClient(companion, Mth.floor(blockX) >> SectionPos.SECTION_BITS, Mth.floor(blockZ) >> SectionPos.SECTION_BITS);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final Entity entity) {
        final ChunkPos chunkPos = entity.chunkPosition();
        return getContainingClient(companion, chunkPos.x, chunkPos.z);
    }

    static @Nullable ClientSubLevel getContainingClient(final ActiveSableCompanion companion, final BlockEntity blockEntity) {
        final BlockPos pos = blockEntity.getBlockPos();
        return getContainingClient(companion, pos.getX() >> SectionPos.SECTION_BITS, pos.getZ() >> SectionPos.SECTION_BITS);
    }

    static @NotNull Vec3 getEyePositionInterpolated(final ActiveSableCompanion companion, final Entity entity, final float partialTicks) {
        final var trackingSubLevel = companion.getTrackingOrVehicleSubLevel(entity);

        if (trackingSubLevel instanceof final ClientSubLevel clientSubLevel) {
            final Vector3d startPos = new Vector3d(entity.xo, entity.yo + entity.getEyeHeight(), entity.zo);
            final Vector3d endPos = new Vector3d(entity.getX(), entity.getY() + entity.getEyeHeight(), entity.getZ());

            final var renderPose = clientSubLevel.renderPose(partialTicks);
            clientSubLevel.lastPose().transformPositionInverse(startPos);
            clientSubLevel.logicalPose().transformPositionInverse(endPos);

            startPos.lerp(endPos, partialTicks);
            renderPose.transformPosition(startPos);

            return new Vec3(startPos.x, startPos.y, startPos.z);
        } else {
            return entity.getEyePosition(partialTicks);
        }
    }
}
