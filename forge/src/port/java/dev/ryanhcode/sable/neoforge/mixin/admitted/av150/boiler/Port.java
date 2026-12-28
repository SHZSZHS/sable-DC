// Adapted from AV150 boiler (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.neoforge.mixin.admitted.av150.boiler;
import dev.ryanhcode.sable.forge.av150.boiler.Intake;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import com.simibubi.create.content.fluids.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(value=PipeConnection.class,remap=false)
public abstract class Port {
 @Shadow Optional<FlowSource> source;
 @Shadow public Direction side;
 @Shadow public abstract float comparePressure();
 @Inject(method="manageSource",at=@At("RETURN"),remap=false)
 private void dcboiler$checkSource(Level level,BlockPos p,CallbackInfo ci){
  if(!Boolean.getBoolean("sable.av150.disableIntake") && level instanceof ServerLevel w && source.orElse(null) instanceof OpenEndedPipe
      && comparePressure()<0 && (w.getGameTime()+p.getX()+p.getZ())%5==0)
   Intake.renew(w,p,side);
 }
}
