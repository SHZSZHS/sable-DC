package dev.ryanhcode.sable.forge.av150.boiler;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;

/** Restore fluid ticks, interaction points and steam linkage after the notification pass. */
public final class AfterMove {
 public static void finish(AssemblyTransform map, Iterable<BlockPos> blocks) {ServerLevel dst=map.getLevel();
  dev.ryanhcode.sable.forge.av150.boiler.Drive drive=new dev.ryanhcode.sable.forge.av150.boiler.Drive();
  for(BlockPos old:blocks){
   BlockPos p=map.apply(old);
   var fluid=dst.getBlockState(p).getFluidState();
   if(!fluid.isEmpty() && dev.ryanhcode.sable.Sable.HELPER.getContaining(dst,p)==null) dst.scheduleTick(p,fluid.getType(),1);
   if(dst.getBlockState(p).hasBlockEntity()){
    var be=dst.getBlockEntity(p);
    if(be instanceof Moved target)target.dcboiler$move(map,old);
    drive.add(old,be);
   }
  }
  drive.finish(map);
 }
}
