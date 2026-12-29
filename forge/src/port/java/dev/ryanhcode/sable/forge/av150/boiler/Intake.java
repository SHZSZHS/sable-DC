// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.boiler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import com.simibubi.create.foundation.mixin.accessor.FlowingFluidAccessor;
import dev.ryanhcode.sable.Sable;
public final class Intake {
 private static final Direction[] SIDES={Direction.NORTH,Direction.SOUTH,Direction.EAST,Direction.WEST};
 // Only repair a missing or flowing local intake, never replace a container or a waterlogged block.
 public static boolean renew(ServerLevel w,BlockPos pipe,Direction face){
  if(!(Fluids.FLOWING_WATER instanceof FlowingFluidAccessor access))return false;
  return renew(w,pipe,face,x->Sable.HELPER.getContaining(w,x),access);
 }
 static boolean renew(ServerLevel w,BlockPos pipe,Direction face,java.util.function.Function<BlockPos,Object> plot, FlowingFluidAccessor access){
  BlockPos p=pipe.relative(face);
  if(!w.isLoaded(p))return false;
  BlockState state=w.getBlockState(p);
  if(!state.isAir() && (!(state.getBlock() instanceof LiquidBlock) ||
    state.getFluidState().getType()!=Fluids.FLOWING_WATER))return false;
  Object ship=plot.apply(pipe);
  if(ship==null || plot.apply(p)!=ship)return false;
  int sources=0;
  for(Direction side:SIDES){
   BlockPos neighbor=p.relative(side);
   if(!w.isLoaded(neighbor)||plot.apply(neighbor)!=ship)return false;
   FluidState nearby=w.getBlockState(neighbor).getFluidState();
   if(nearby.isSource() && nearby.getType()==Fluids.WATER)sources++;
  }
  if(sources<2)return false;
  // Use the same drained state and actual vanilla/Forge regeneration test as Create.
  BlockState drained=Fluids.WATER.defaultFluidState().createLegacyBlock().setValue(LiquidBlock.LEVEL,14);
  FluidState next=access.create$getNewLiquid(w,p,drained);
  return next.isSource() && next.getType()==Fluids.WATER && w.getBlockState(p)==state && w.setBlock(p,next.createLegacyBlock(),3);
 }
}
