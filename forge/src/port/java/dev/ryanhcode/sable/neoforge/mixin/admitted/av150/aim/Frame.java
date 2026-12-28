// Adapted from AV150 aim (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.aim;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
@Mixin(value=GameRenderer.class,remap=true,priority=900)
public abstract class Frame {
 @Inject(method="renderLevel(FJLcom/mojang/blaze3d/vertex/PoseStack;)V",at=@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V",shift=At.Shift.AFTER),remap=true,require=0)
 private void dcaim$frame(float pt,long time,PoseStack stack,CallbackInfo ci){
  dev.ryanhcode.sable.forge.av150.aim.Aim.run(false,pt);
 }
}
