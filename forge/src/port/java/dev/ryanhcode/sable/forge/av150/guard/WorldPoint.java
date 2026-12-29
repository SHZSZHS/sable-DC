// Adapted from AV150 guard (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.guard;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
public final class WorldPoint {
 public static Vec3 map(Vec3 pos){
  Minecraft mc=Minecraft.getInstance();
  if(mc.level!=null && Sable.HELPER.getContaining(mc.level,pos) instanceof ClientSubLevel ship && !ship.isRemoved())
   return ship.renderPose(mc.getFrameTime()).transformPosition(pos);
  return pos;
 }
}
