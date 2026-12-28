// Adapted from AV150 guard (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.guard;
import net.minecraft.world.phys.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo
@Mixin(targets="com.github.exopandora.shouldersurfing.client.renderer.CrosshairRenderer",remap=false)
public abstract class Crosshair {
 @Redirect(method="computeCrosshairOffset",at=@At(value="INVOKE",target="Lnet/minecraft/world/phys/HitResult;m_82450_()Lnet/minecraft/world/phys/Vec3;"),require=0,remap=false)
 private static Vec3 dcguard$world(HitResult hit){
  return dev.ryanhcode.sable.forge.av150.guard.WorldPoint.map(hit.getLocation());
 }
}
