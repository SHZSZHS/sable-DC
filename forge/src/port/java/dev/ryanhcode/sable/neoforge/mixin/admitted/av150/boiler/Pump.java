// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.boiler;
import dev.ryanhcode.sable.forge.av150.boiler.*;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import com.simibubi.create.content.fluids.pump.PumpBlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=PumpBlockEntity.class,remap=false)
public abstract class Pump implements Moved {
 @Shadow protected abstract Direction getFront();
 @Unique private int dcboiler$age;
 @Unique private boolean dcboiler$moved;
 @Unique private boolean dcboiler$plot;
 public void dcboiler$move(AssemblyTransform map,BlockPos pos){dcboiler$age=0;dcboiler$moved=true;}
 @Inject(method="tick",at=@At("TAIL"),remap=false)
 private void dcboiler$prime(CallbackInfo ci){
  PumpBlockEntity pump=(PumpBlockEntity)(Object)this;
  if(!(pump.getLevel() instanceof ServerLevel w))return;
  BlockPos p=pump.getBlockPos();
  int age=++dcboiler$age;
  if(age==1||age==8||age==40)dcboiler$plot=Sable.HELPER.getContaining(w,p)!=null;
  if(!dcboiler$plot&&!dcboiler$moved)return;
  boolean refresh=age==2||age==8||age==40;
  if(!refresh)return;
  Direction front=getFront();
  if(front==null)return;
  if(refresh)pump.updatePressureChange();
  if(age>=40)dcboiler$moved=false;
 }
}
