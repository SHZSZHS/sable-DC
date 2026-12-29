// Adapted from AV150 view (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.view;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
import net.minecraft.client.Camera;
@Mixin(value=Camera.class,remap=true)
public interface CameraAccess {
 @Invoker(value="setPosition", remap=true)
 void dcview$position(double x,double y,double z);
}
