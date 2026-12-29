// Adapted from AV150 aim (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.aim;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.*;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.LevelPoseProviderExtension;
import net.minecraft.client.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.UUID;
public final class Aim {
 private record Sample(UUID ship,Vec3 from,Vec3 to,long time){}
 private static Sample last;
 private static boolean disabled,frameLogged,tickLogged;
 private static int changes;
 private static final System.Logger log=System.getLogger("DCVehicleAim");
 public static void run(boolean tick,float pt){
  if(disabled || Boolean.getBoolean("sable.av150.disableAim"))return;
  Sample saved=last;last=null;
  try{pick(tick,pt,saved);}catch(RuntimeException|LinkageError e){
   disabled=true; log.log(System.Logger.Level.ERROR,"[DCVehicleAim] disabled",e);
  }
 }
 private static void pick(boolean tick,float pt,Sample saved){
  Minecraft mc=Minecraft.getInstance();
  var p=mc.player;var level=mc.level;
  if(p==null||level==null||mc.gameMode==null||mc.screen!=null||mc.options.getCameraType()!=CameraType.FIRST_PERSON)return;
  Camera cam=mc.gameRenderer.getMainCamera();
  if(cam.getEntity()!=p||cam.isDetached()||!(mc.hitResult instanceof BlockHitResult old))return;
  if(!(Sable.HELPER.getTrackingOrVehicleSubLevel(p) instanceof ClientSubLevel ship)||ship.isRemoved())return;
  var id=ship.getUniqueId();
  if(id==null)return;
  long now=System.nanoTime();
  double reach=mc.gameMode.getPickRange();
  Vec3 from,to;
  if(tick){
   if(saved==null||now-saved.time()>120000000L||!id.equals(saved.ship()))return;
   from=ship.logicalPose().transformPosition(saved.from());
   to=ship.logicalPose().transformPosition(saved.to());
   if(from.distanceTo(p.getEyePosition())>1.5)return;
  }else{
   from=cam.getPosition();
   to=from.add(new Vec3(cam.getLookVector()).scale(reach));
   var pose=ship.renderPose(pt);
   last=new Sample(id,pose.transformPositionInverse(from),pose.transformPositionInverse(to),now);
  }
  var ctx=(LevelPoseProviderExtension)level;
  BlockHitResult hit;
  if(!tick)ctx.sable$pushPoseSupplier(s->((ClientSubLevel)s).renderPose(pt));
  try{
   hit=level.clip(new ClipContext(from,to,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,p));
  }finally{if(!tick)ctx.sable$popPoseSupplier();}
  if(tick?!tickLogged:!frameLogged){
   if(tick)tickLogged=true;else frameLogged=true;
   log.log(System.Logger.Level.INFO,"[DCVehicleAim] "+(tick?"tick":"frame")+" active");
  }
  boolean was=old.getType()==HitResult.Type.BLOCK && Sable.HELPER.getContaining(level,old.getBlockPos())==ship;
  if(hit.getType()==HitResult.Type.BLOCK){
   if(Sable.HELPER.getContaining(level,hit.getBlockPos())!=ship)return;
   if(tick && ship.logicalPose().transformPosition(hit.getLocation()).distanceTo(p.getEyePosition())>reach+.001)return;
  }else if(!was)return;
  if((old.getType()!=hit.getType()||!old.getBlockPos().equals(hit.getBlockPos()))&&changes++<12)
   log.log(System.Logger.Level.INFO,"[DCVehicleAim] "+(tick?"tick":"frame")+" "+old.getType()+" "+old.getBlockPos()+" -> "+hit.getType()+" "+hit.getBlockPos());
  mc.hitResult=hit;
 }
}
