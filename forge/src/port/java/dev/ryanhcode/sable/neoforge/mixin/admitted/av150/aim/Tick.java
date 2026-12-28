// Adapted from AV150 aim (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.aim;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import net.minecraft.client.Minecraft;
@Mixin(value=Minecraft.class,remap=true)
public abstract class Tick {
 @Inject(method="tick()V",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GameRenderer;pick(F)V",shift=At.Shift.AFTER),remap=true,require=0)
 private void dcaim$tick(CallbackInfo ci){dev.ryanhcode.sable.forge.av150.aim.Aim.run(true,1);}
}
