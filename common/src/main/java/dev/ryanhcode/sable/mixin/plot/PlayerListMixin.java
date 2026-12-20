package dev.ryanhcode.sable.mixin.plot;

import dev.ryanhcode.sable.ActiveSableCompanion;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;
import java.util.UUID;

/**
 * Forces distance-based packet broadcasting to take into account sublevels
 */
@Mixin(PlayerList.class)
public class PlayerListMixin {

    @Shadow
    @Final
    private List<ServerPlayer> players;

    /**
     * @author RyanH
     * @reason Overwrite to make distance checks take into account sublevels
     */
    @Overwrite
    public void broadcast(@Nullable final Player player, final double x, final double y, final double z, final double maxDistance, final ResourceKey<Level> resourceKey, final Packet<?> packet) {
        final ActiveSableCompanion helper = Sable.HELPER;
        int recipients = 0;

        for (final ServerPlayer value : this.players) {
            final Level level = value.level();
            if (value != player && level.dimension() == resourceKey) {
                // Build the position here from the three coordinate getters instead of calling value.position().
                // Entity#position() just returns the cached `position` field, and getX()/getY()/getZ() return
                // this.position.x/y/z (Entity.java), so this Vec3 carries exactly the same three doubles and the
                // sub-level distance result is unchanged. What does change is the bytecode shape: the
                // getX()/getY()/getZ() call sites now live in this (overwritten) method body instead of hiding
                // inside Entity. Mods that @WrapOperation those three calls inside PlayerList#broadcast
                // (e.g. Steam 'n' Rails, which reprojects plot-space coordinates) can then find their targets again.
                final Vec3 playerPos = new Vec3(value.getX(), value.getY(), value.getZ());
                final double dist = helper.distanceSquaredWithSubLevels(level, playerPos, x, y, z);

                if (dist < maxDistance * maxDistance) {
                    value.connection.send(packet);
                    recipients++;
                }
            }
        }

        // Keep this check local to the mixin: SoundDiagnostics also exposes a client-only
        // signature, so referencing that class from a common-side mixin loads ClientLevel
        // on a dedicated server.
        if (!(Math.abs(x) > 1.0e6 || Math.abs(z) > 1.0e6)) {
            return;
        }

        if (recipients == 0) {
            this.sable$sendToTrackingPlayers(resourceKey, x, y, z, packet);
        }
    }

    /**
     * Safety net for plot space broadcasts: the vanilla distance check compares world space positions against plot
     * space ones, so a packet produced by a block or block entity on a sub-level can end up being sent to nobody even
     * though players are standing on that very sub-level. Send it to the players tracking the sub-level instead.
     */
    private void sable$sendToTrackingPlayers(final ResourceKey<Level> resourceKey, final double x, final double y, final double z, final Packet<?> packet) {
        Level level = null;

        for (final ServerPlayer serverPlayer : this.players) {
            if (serverPlayer.level().dimension() == resourceKey) {
                level = serverPlayer.level();
                break;
            }
        }

        if (level == null) {
            return;
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(level, x, z);
        if (!(subLevel instanceof final ServerSubLevel serverSubLevel)) {
            return;
        }

        for (final UUID uuid : serverSubLevel.getTrackingPlayers()) {
            final ServerPlayer trackingPlayer = ((PlayerList) (Object) this).getPlayer(uuid);
            if (trackingPlayer != null && trackingPlayer.level().dimension() == resourceKey) {
                trackingPlayer.connection.send(packet);
            }
        }
    }
}
