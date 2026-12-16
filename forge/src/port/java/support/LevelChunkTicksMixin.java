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

/** Exact 1.20.1 field-level equivalent of the upstream tick-container copy hook. */
@Mixin(LevelChunkTicks.class)
public abstract class LevelChunkTicksMixin<T> implements LevelChunkTicksExtension<T> {
    @Shadow
    private @Nullable List<SavedTick<T>> pendingTicks;

    @Shadow
    @Final
    private Set<ScheduledTick<?>> ticksPerPosition;

    @SuppressWarnings("unchecked")
    @Override
    public void sable$copy(final LevelChunkTicks<T> ticks) {
        this.pendingTicks = ((LevelChunkTicksMixin<T>) (Object) ticks).pendingTicks;
        if (this.pendingTicks == null) {
            return;
        }

        // Chunk tick scheduler replacements (radium/lithium style optimisations) can leave the per-position set
        // unallocated on a scheduler that never received a tick and allocate it on first use. Touching it here threw a
        // NullPointerException while a plot chunk was loaded, which killed the server thread. The pending ticks are
        // still handed to the chunk below, so they register themselves once the scheduler drains them.
        if (this.ticksPerPosition == null) {
            return;
        }

        for (final SavedTick<T> savedTick : this.pendingTicks) {
            this.ticksPerPosition.add(ScheduledTick.probe(savedTick.type(), savedTick.pos()));
        }
    }
}
