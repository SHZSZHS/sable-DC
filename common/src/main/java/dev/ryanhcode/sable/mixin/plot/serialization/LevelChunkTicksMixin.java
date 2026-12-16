package dev.ryanhcode.sable.mixin.plot.serialization;

import dev.ryanhcode.sable.mixinterface.plot.serialization.LevelChunkTicksExtension;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.Set;

@Mixin(LevelChunkTicks.class)
public class LevelChunkTicksMixin<T> implements LevelChunkTicksExtension<T> {

    @Shadow
    private @Nullable List<SavedTick<T>> pendingTicks;

    @Shadow
    @Final
    private Set<ScheduledTick<?>> ticksPerPosition;

    @SuppressWarnings("unchecked")
    @Override
    public void sable$copy(final LevelChunkTicks<T> ticks) {
        final LevelChunkTicksMixin<T> source = (LevelChunkTicksMixin<T>) (Object) ticks;
        this.pendingTicks = source.pendingTicks;

        if (this.pendingTicks == null) {
            return;
        }

        if (this.ticksPerPosition == null) {
            // Chunk tick scheduler replacements (radium/lithium style optimisations) can leave the per-position set
            // unallocated on an empty scheduler and allocate it on first use. Writing into it directly here threw a
            // NullPointerException while a plot chunk was being loaded. The pending ticks below are still handed to
            // the chunk, so they get registered when the scheduler drains them.
            return;
        }

        for (final SavedTick<T> savedTick : this.pendingTicks) {
            this.ticksPerPosition.add(ScheduledTick.probe(savedTick.type(), savedTick.pos()));
        }
    }
}
