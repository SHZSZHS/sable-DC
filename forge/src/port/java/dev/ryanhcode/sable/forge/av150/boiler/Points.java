// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.boiler;
import net.minecraft.nbt.*;
import net.minecraft.core.BlockPos;
import java.util.function.*;
public final class Points {
 public static void convert(ListTag list,UnaryOperator<BlockPos> op) {
  for(int i=0;i<list.size();i++){
   CompoundTag point=list.getCompound(i);
   BlockPos delta;
   if(point.contains("Pos",11)){
    int[] coords=point.getIntArray("Pos");
    if(coords.length!=3)continue;
    delta=new BlockPos(coords[0],coords[1],coords[2]);
   } else if(op!=null && point.contains("Pos",10)){
    delta=NbtUtils.readBlockPos(point.getCompound("Pos"));
   } else continue;
   point.put("Pos",NbtUtils.writeBlockPos(op==null?delta:op.apply(delta)));
  }
 }
}
