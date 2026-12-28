// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.boiler;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.simibubi.create.content.kinetics.steamEngine.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;

/** Server-side, only while Sable has just finished moving the actual block entities. */
public final class Drive {
 private record Shaft(BlockPos before, PoweredShaftBlockEntity be){}
 private final Map<BlockPos,Shaft> shafts=new HashMap<>();
 private final Map<BlockPos,List<SteamEngineBlockEntity>> engines=new HashMap<>();
 public void add(BlockPos old,BlockEntity be){
  if(be instanceof PoweredShaftBlockEntity shaft){
   shafts.put(shaft.getBlockPos(),new Shaft(old.immutable(),shaft));
  } else if(be instanceof SteamEngineBlockEntity engine && engine.getBlockState().getBlock() instanceof SteamEngineBlock){
   BlockPos dest=SteamEngineBlock.getShaftPos(engine.getBlockState(),engine.getBlockPos());
   engines.computeIfAbsent(dest,k->new ArrayList<>()).add(engine);
  }
 }
 public void finish(AssemblyTransform map){
  for(var entry:shafts.entrySet()){
   BlockPos pos=entry.getKey();
   Shaft record=entry.getValue();
   PoweredShaftBlockEntity shaft=record.be();
   if(shaft.capacityKey!=null && !(shaft.capacityKey instanceof SteamEngineBlock)) continue;
   if(!(shaft.getBlockState().getBlock() instanceof PoweredShaftBlock))continue;
   var group=engines.get(pos);
   if(group==null)continue;
   Map<BlockPos,SteamEngineBlockEntity> candidates=new LinkedHashMap<>();
   for(var e:group){
    if(SteamEngineBlock.isShaftValid(e.getBlockState(),shaft.getBlockState()))
      candidates.put(e.getBlockPos(),e);
   }
   BlockPos owner=Owner.resolve(record.before(),pos,shaft.enginePos,map::apply,candidates.keySet());
   if(owner==null)continue;
   SteamEngineBlockEntity engine=candidates.get(owner);
   // The freshly loaded NBT may still describe the former kinetic network.
   // Do not carry over cached torque. Create will calculate it on its own tick.
   shaft.clearKineticInformation();
   shaft.enginePos=pos.subtract(owner);
   shaft.engineEfficiency=0f;
   shaft.capacityKey=engine.getBlockState().getBlock();
   shaft.updateSpeed=true;
   engine.target.clear();
   engine.source.clear();
   shaft.notifyUpdate();
   engine.notifyUpdate();
  }
 }
}
