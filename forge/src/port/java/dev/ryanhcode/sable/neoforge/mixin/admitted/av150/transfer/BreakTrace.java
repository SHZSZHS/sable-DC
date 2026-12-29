package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.transfer;
import dev.ryanhcode.sable.forge.av150.transfer.Transfer;
import com.simibubi.create.content.kinetics.RotationPropagator;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
// D postpones propagation only during the scoped Sable notification. Destruction sites below are observers.
@Mixin(value=RotationPropagator.class,remap=false)
public abstract class BreakTrace {
    @Inject(method="propagateNewSource",at=@At("HEAD"),cancellable=true,remap=false,require=1,allow=1)
    private static void dct147$deferSteam(KineticBlockEntity be,CallbackInfo ci){
        if(Transfer.deferSteam(be))ci.cancel();
    }
    @Inject(method="propagateNewSource",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z",ordinal=0,remap=false),remap=false,require=0)
    private static void dct147$trace0(KineticBlockEntity be,CallbackInfo ci){Transfer.breakAttempt(be,"speed-limit-or-flicker");}
    @Inject(method="propagateNewSource",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z",ordinal=1,remap=false),remap=false,require=0)
    private static void dct147$trace1(KineticBlockEntity be,CallbackInfo ci){Transfer.breakAttempt(be,"opposite-direction");}
    @Inject(method="propagateNewSource",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z",ordinal=2,remap=false),remap=false,require=0)
    private static void dct147$trace2(KineticBlockEntity be,CallbackInfo ci){Transfer.breakAttempt(be,"same-network-ratio");}
}
