// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.boiler;
import dev.ryanhcode.sable.forge.av150.boiler.*;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;

import net.minecraft.nbt.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=ArmBlockEntity.class,remap=false)
public abstract class Arm implements Moved {
 @Shadow ListTag interactionPointTag;
 @Shadow boolean updateInteractionPoints;
 @Unique private boolean dcboiler$moved;
 @Unique private int dcboiler$wait;
 public void dcboiler$move(AssemblyTransform map,BlockPos old){
  if(interactionPointTag!=null){
   BlockPos anchor=map.apply(old);
   interactionPointTag=interactionPointTag.copy();
   Points.convert(interactionPointTag,d->map.apply(old.offset(d)).subtract(anchor));
   updateInteractionPoints=true;
  }
  dcboiler$moved=true;dcboiler$wait=0;
 }
 @Inject(method="read",at=@At("HEAD"),remap=false)
 private void dcboiler$decode(CompoundTag tag,boolean packet,CallbackInfo ci){
  ListTag incoming=tag.getList("InteractionPoints",10);
  Points.convert(incoming,null);
  if(packet && !incoming.equals(interactionPointTag))updateInteractionPoints=true;
 }
 @Inject(method="initInteractionPoints",at=@At("HEAD"),cancellable=true,remap=false)
 private void dcboiler$check(CallbackInfo ci){
  if(!updateInteractionPoints || interactionPointTag==null)return;
  ArmBlockEntity arm=(ArmBlockEntity)(Object)this;
  if(!(arm.getLevel() instanceof ServerLevel w))return;
  BlockPos p=arm.getBlockPos();
  for(int i=0;i<interactionPointTag.size();i++){
   BlockPos a=p.offset(NbtUtils.readBlockPos(interactionPointTag.getCompound(i).getCompound("Pos")));
   if(!w.isLoaded(a) || (dcboiler$moved && dcboiler$wait<20 && w.getBlockState(a).isAir())){
    dcboiler$wait++;ci.cancel();return;
   }
  }
  dcboiler$moved=false;
 }
}
