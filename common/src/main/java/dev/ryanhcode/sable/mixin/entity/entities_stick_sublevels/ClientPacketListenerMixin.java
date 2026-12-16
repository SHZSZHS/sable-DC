package dev.ryanhcode.sable.mixin.entity.entities_stick_sublevels;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.EntityStickExtension;
import dev.ryanhcode.sable.mixinterface.entity.entities_stick_sublevels.packet_mixin.PacketActuallyInSubLevelExtension;
import dev.ryanhcode.sable.sound.MovingSoundInstanceDelegate;
import dev.ryanhcode.sable.sound.SoundDiagnostics;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {

    @Shadow
    private ClientLevel level;

    @WrapOperation(method = "handleTeleportEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFIZ)V"))
    private void sable$handleTeleportEntity(final Entity instance,
                                            final double x,
                                            final double y,
                                            final double z,
                                            final float yRot,
                                            final float xRot,
                                            final int lerpSteps,
                                            final boolean teleport,
                                            final Operation<Void> original,
                                            @Local(argsOnly = true) final ClientboundTeleportEntityPacket packet) {
        this.sable$lerp(instance, x, y, z, yRot, xRot, lerpSteps, true, packet instanceof final PacketActuallyInSubLevelExtension extension && extension.sable$isActuallyInSubLevel());
    }

    @WrapOperation(method = "handleMoveEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFIZ)V", ordinal = 0))
    private void sable$handleMoveEntity(final Entity instance,
                                        final double x,
                                        final double y,
                                        final double z,
                                        final float yRot,
                                        final float xRot,
                                        final int lerpSteps,
                                        final boolean teleport,
                                        final Operation<Void> original,
                                        @Local(argsOnly = true) final ClientboundMoveEntityPacket packet) {
        this.sable$lerp(instance, x, y, z, yRot, xRot, lerpSteps, false, packet instanceof final PacketActuallyInSubLevelExtension extension && extension.sable$isActuallyInSubLevel());
    }

    @Unique
    private void sable$lerp(final Entity entity,
                            final double pX,
                            final double pY,
                            final double pZ,
                            final float pYRot,
                            final float pXRot,
                            final int pLerpSteps,
                            final boolean pTeleport,
                            final boolean actuallyInSubLevel) {
        final EntityStickExtension extension = (EntityStickExtension) entity;
        Vec3 pos = new Vec3(pX, pY, pZ);

        final SubLevelContainer container = SubLevelContainer.getContainer(this.level);
        final SubLevel subLevel = Sable.HELPER.getContaining(this.level, pos);
        final Vec3 plotPosition = extension.sable$getPlotPosition();

        if (!actuallyInSubLevel && subLevel == null && container.inBounds(BlockPos.containing(pos))) {
            return;
        }

        if (subLevel != null && !actuallyInSubLevel) {
            if (!(entity instanceof LivingEntity)) {
                pos = subLevel.logicalPose().transformPosition(pos);
                entity.lerpTo(pos.x, pos.y, pos.z, pYRot, pXRot, pLerpSteps, pTeleport);
                return;
            }

            if (plotPosition == null) {
                // just jumped on a sub-level
                extension.sable$setPlotPosition(subLevel.logicalPose().transformPositionInverse(entity.position()));
            } else {
                final SubLevel existingSubLevel = Sable.HELPER.getContaining(this.level, plotPosition);
                if (existingSubLevel != null && subLevel != existingSubLevel) {
                    final Vec3 globalPlotPos = existingSubLevel.logicalPose().transformPosition(plotPosition);
                    extension.sable$setPlotPosition(subLevel.logicalPose().transformPositionInverse(globalPlotPos));
                }
            }

            // The X/Y/Z are unused in the instance lerpTo call. This makes sure the entity rotation is lerped
            entity.lerpTo(pX, pY, pZ, pYRot, pXRot, pLerpSteps, pTeleport);

            // This does a custom position lerp
            extension.sable$plotLerpTo(pos, pLerpSteps);
        } else {
            final SubLevel existingSubLevel = Sable.HELPER.getContaining(this.level, entity.position());

            if (subLevel != null && actuallyInSubLevel && existingSubLevel != subLevel) {
                entity.setPos(subLevel.logicalPose().transformPositionInverse(entity.position()));
            } else if (existingSubLevel != null && subLevel == null) {
                entity.setPos(existingSubLevel.logicalPose().transformPosition(entity.position()));
            }

            entity.lerpTo(pX, pY, pZ, pYRot, pXRot, pLerpSteps, pTeleport);
            extension.sable$setPlotPosition(null);
        }
    }

    /**
     * Sounds that originate on a sub-level are addressed in plot space, millions of blocks away from where the
     * player is standing. Vanilla (and other mods hooking the same method) drop anything that far away before it
     * ever reaches the sound engine, so those sounds are submitted here instead, wrapped in a delegate that maps
     * their position back into world space on every tick.
     */
    @Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true)
    private void sable$handleSoundEvent(final ClientboundSoundPacket packet, final CallbackInfo ci) {
        final double x = packet.getX();
        final double y = packet.getY();
        final double z = packet.getZ();

        if (!SoundDiagnostics.looksLikePlotSpace(x, z)) {
            return;
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(this.level, x, z);

        if (subLevel == null) {
            return;
        }

        final Vec3 world = subLevel.logicalPose().transformPosition(new Vec3(x, y, z));
        final ClientLevel clientLevel = this.level;

        // Play on the client thread through the vanilla path, at the world position of the sub-level. Touching the
        // sound engine directly from the network thread while other mods (fancymenu, presencefootsteps, flerovium)
        // hold iteration over its channel maps caused a ConcurrentModificationException in SoundEngine#stopAll.
        Minecraft.getInstance().execute(() -> clientLevel.playLocalSound(world.x, world.y, world.z,
                packet.getSound().value(), packet.getSource(), packet.getVolume(), packet.getPitch(), false));
        ci.cancel();
    }

    /**
     * Breaking a block sends a level event (2001) rather than a sound packet, and the client turns that into a sound
     * instance placed at the plot coordinates of the sub-level. Those are twenty million blocks away from the camera,
     * so the break sound is attenuated into silence. Re-emit it at the world position of the sub-level.
     */
    @Inject(method = "handleLevelEvent", at = @At("HEAD"))
    private void sable$handleLevelEvent(final net.minecraft.network.protocol.game.ClientboundLevelEventPacket packet,
                                        final CallbackInfo ci) {
        if (packet.getType() != 2001) {
            return;
        }

        final BlockPos pos = packet.getPos();
        if (!SoundDiagnostics.looksLikePlotSpace(pos.getX(), pos.getZ())) {
            return;
        }

        final SubLevel subLevel = Sable.HELPER.getContaining(this.level, pos);
        if (subLevel == null) {
            return;
        }

        final net.minecraft.world.level.block.state.BlockState state =
                net.minecraft.world.level.block.Block.stateById(packet.getData());
        if (state.isAir()) {
            return;
        }

        final net.minecraft.world.level.block.SoundType soundType = state.getSoundType();
        final Vec3 world = subLevel.logicalPose().transformPosition(
                new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        Minecraft.getInstance().getSoundManager().play(new SimpleSoundInstance(
                soundType.getBreakSound(),
                net.minecraft.sounds.SoundSource.BLOCKS,
                (soundType.getVolume() + 1.0F) / 2.0F,
                soundType.getPitch() * 0.8F,
                RandomSource.create(),
                world.x, world.y, world.z));
    }
}
