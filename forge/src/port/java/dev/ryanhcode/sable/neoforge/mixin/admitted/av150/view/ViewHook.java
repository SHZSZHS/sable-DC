// Adapted from AV150 view (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.view;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
@Mixin(value=GameRenderer.class,remap=true)
public abstract class ViewHook {
 @Inject(method="renderLevel(FJLcom/mojang/blaze3d/vertex/PoseStack;)V",at=@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setup(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/world/entity/Entity;ZZF)V",shift=At.Shift.AFTER),remap=true,require=0)
 private void dcview$after(float pt,long time,PoseStack stack,CallbackInfo ci){
  dev.ryanhcode.sable.forge.av150.view.VehicleView.update(((GameRenderer)(Object)this).getMainCamera(),pt);
 }
}
