package dev.ryanhcode.sable.forge.platform;

import dev.ryanhcode.sable.platform.SableAssemblyPlatform;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import dev.ryanhcode.sable.forge.av150.transfer.Transfer;
import dev.ryanhcode.sable.forge.av150.boiler.AfterMove;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.Level;

/** Forge 47 implementation of the block-snapshot assembly guard. */
public final class SableAssemblyPlatformImpl implements SableAssemblyPlatform {

    @Override
    public void setIgnoreOnPlace(final Level level, final boolean ignore) {
        level.captureBlockSnapshots = ignore;
    }

    @Override
    public MoveHooks hooks(ServerLevel source, AssemblyTransform transform, Iterable<BlockPos> blocks) {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("create")) return MoveHooks.NONE;
        return new CreateMove(source, transform, blocks);
    }

    private record CreateMove(ServerLevel source, AssemblyTransform transform, Iterable<BlockPos> original)
            implements MoveHooks {
        @Override public Iterable<BlockPos> place(Iterable<BlockPos> blocks) {
            return () -> Transfer.begin(source, transform, blocks);
        }
        @Override public Iterable<BlockPos> notifyOrder(Iterable<BlockPos> blocks) {
            return () -> Transfer.next(transform, blocks, false);
        }
        @Override public Iterable<BlockPos> remove(Iterable<BlockPos> blocks) {
            return () -> Transfer.next(transform, blocks, true);
        }
        @Override public void load(BlockEntity entity, CompoundTag tag) {
            Transfer.load(entity, tag, transform);
        }
        @Override public void notifyBlock(Runnable action) {
            Transfer.notifyOne(action, transform);
        }
        @Override public void finish() {
            AfterMove.finish(transform, original);
            Transfer.end(transform);
        }
        @Override public void close() { Transfer.abort(transform); }
    }
}
