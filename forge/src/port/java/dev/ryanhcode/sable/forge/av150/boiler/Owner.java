// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.boiler;
import net.minecraft.core.BlockPos;
import java.util.Set;
import java.util.function.UnaryOperator;
public final class Owner {
 public static BlockPos resolve(BlockPos before,BlockPos after,BlockPos offset,UnaryOperator<BlockPos> transform,Set<BlockPos> eligible) {
  if(eligible.isEmpty())return null;
  if(offset!=null){
   BlockPos expected=transform.apply(before.subtract(offset));
   if(eligible.contains(expected))return expected;
  }
  return eligible.size()==1?eligible.iterator().next():null;
 }
}
