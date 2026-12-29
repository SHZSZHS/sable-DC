package dev.ryanhcode.sable.platform;

import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.ApiStatus;

@ApiStatus.Internal
public interface SableAssemblyPlatform {
    SableAssemblyPlatform INSTANCE = SablePlatformUtil.load(SableAssemblyPlatform.class);

    void setIgnoreOnPlace(final Level level, final boolean ignore);

    /** Per-move callbacks. Vanilla and loaders without Create retain the original sequence. */
    default MoveHooks hooks(ServerLevel source, AssemblyTransform transform, Iterable<BlockPos> blocks) {
        return MoveHooks.NONE;
    }

    interface MoveHooks extends AutoCloseable {
        MoveHooks NONE = new MoveHooks() {};
        default Iterable<BlockPos> place(Iterable<BlockPos> blocks) { return blocks; }
        default Iterable<BlockPos> notifyOrder(Iterable<BlockPos> blocks) { return blocks; }
        default Iterable<BlockPos> remove(Iterable<BlockPos> blocks) { return blocks; }
        default void load(BlockEntity entity, CompoundTag tag) { entity.load(tag); }
        default void notifyBlock(Runnable action) { action.run(); }
        default void finish() {}
        @Override default void close() {}
    }
}
