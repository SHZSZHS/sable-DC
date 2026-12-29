package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.transfer;
import dev.ryanhcode.sable.forge.av150.transfer.Transfer;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=GeneratingKineticBlockEntity.class,remap=false)
public abstract class SourceTrace {
    @Inject(method="applyNewSpeed",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;m_46961_(Lnet/minecraft/core/BlockPos;Z)Z",remap=false),remap=false,require=0)
    private void dct147$source(float oldSpeed,float newSpeed,CallbackInfo ci){
        Transfer.breakAttempt((GeneratingKineticBlockEntity)(Object)this,"generator-direction");
    }
}
