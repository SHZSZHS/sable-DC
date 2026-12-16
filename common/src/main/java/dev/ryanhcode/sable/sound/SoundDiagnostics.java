package dev.ryanhcode.sable.sound;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves the sub-level a client sound belongs to.
 *
 * <p>Bodies and block entities that live on a sub-level address themselves in plot space, several million
 * blocks away from the world-space position the player actually hears from, so sounds produced there have
 * to be mapped through the sub-level pose before they reach OpenAL.</p>
 */
public final class SoundDiagnostics {

    private SoundDiagnostics() {
    }

    /**
     * Resolves the sub-level a sound belongs to.
     *
     * <p>Falls back to the sub-level the local camera entity is tracked on when the plot grid lookup fails, which
     * happens when the client container has not registered the plot yet (or at all) even though the sub-level is
     * being rendered.</p>
     */
    public static @Nullable SubLevel resolve(final ClientLevel level, final SoundInstance instance) {
        final SubLevel containing = Sable.HELPER.getContaining(level, instance.getX(), instance.getZ());
        if (containing != null) {
            return containing;
        }

        final Entity camera = Minecraft.getInstance().getCameraEntity();
        if (camera == null) {
            return null;
        }

        final SubLevel tracking = Sable.HELPER.getTrackingSubLevel(camera);
        if (tracking == null || tracking.isRemoved()) {
            return null;
        }

        final LevelPlot plot = tracking.getPlot();
        if (plot == null) {
            return null;
        }

        final ChunkPos chunk = new ChunkPos(Mth.floor(instance.getX()) >> SectionPos.SECTION_BITS, Mth.floor(instance.getZ()) >> SectionPos.SECTION_BITS);
        return plot.contains(chunk) ? tracking : null;
    }

    /**
     * {@return whether a coordinate is far enough away from the world origin to be a plot space position}
     */
    public static boolean looksLikePlotSpace(final double x, final double z) {
        return Math.abs(x) > 1.0e6 || Math.abs(z) > 1.0e6;
    }
}
