// Adapted from AV150 guard (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.guard;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo
@Mixin(targets="com.github.exopandora.shouldersurfing.client.world.phys.ObjectPicker",remap=false)
public abstract class Picker {
 @Redirect(method="pick",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/Vec3;m_82554_(Lnet/minecraft/world/phys/Vec3;)D"),require=0,remap=false)
 private double dcguard$distance(Vec3 a,Vec3 b){
  return dev.ryanhcode.sable.forge.av150.guard.WorldPoint.map(a).distanceTo(dev.ryanhcode.sable.forge.av150.guard.WorldPoint.map(b));
 }
}
