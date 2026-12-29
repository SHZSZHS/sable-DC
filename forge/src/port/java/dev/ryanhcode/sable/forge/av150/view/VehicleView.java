// Adapted from AV150 view (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.view;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelHelper;
import dev.ryanhcode.sable.sublevel.*;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.*;
import net.minecraft.client.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import org.joml.Vector3d;
import dev.ryanhcode.sable.neoforge.mixin.admitted.av150.view.CameraAccess;
public final class VehicleView {
 private static boolean failed,started;
 private static Vector3d[] pts=new Vector3d[0];
 private static final System.Logger log=System.getLogger("DCVehicleView");
 public static void update(Camera c,float pt){
  if(failed || Boolean.getBoolean("sable.av150.disableView"))return;
  try{frame(c,pt);}catch(RuntimeException|LinkageError ex){
   failed=true;
   log.log(System.Logger.Level.ERROR,"[DCVehicleView] Disabled after camera failure",ex);
  }
 }
 private static void frame(Camera c,float pt){
  Minecraft mc=Minecraft.getInstance();
  Entity p=mc.player;
  if(p==null||mc.level==null||c.getEntity()!=p||!p.isPassenger())return;
  CameraType type=mc.options.getCameraType();
  if(type==CameraType.FIRST_PERSON||type==CameraType.THIRD_PERSON_FRONT||!c.isDetached())return;
  if(type!=CameraType.THIRD_PERSON_BACK&&!type.name().contains("SHOULDER")&&!type.name().startsWith("SUB_LEVEL_VIEW"))return;
  SubLevel root=null;
  Entity e=p.getVehicle();
  for(int i=0;i<8 && e!=null && root==null;i++,e=e.getVehicle()){
   root=Sable.HELPER.getContaining(e);
   if(root==null)root=Sable.HELPER.getTrackingSubLevel(e);
  }
  if(root==null)root=Sable.HELPER.getTrackingSubLevel(p);
  if(!(root instanceof ClientSubLevel)||root.isRemoved())return;
  var chain=SubLevelHelper.getConnectedChain(root);
  if(chain.isEmpty()||chain.size()>512)return;
  if(pts.length<chain.size()*8){
   pts=new Vector3d[chain.size()*8];
   for(int i=0;i<pts.length;i++)pts[i]=new Vector3d();
  }
  int n=0;
  var min=new Vector3d(Double.POSITIVE_INFINITY);
  var max=new Vector3d(Double.NEGATIVE_INFINITY);
  for(var level:chain){
   if(!(level instanceof ClientSubLevel sub)||sub.isRemoved())continue;
   var b=sub.getPlot().getBoundingBox();
   if(b==null||b.maxX()<b.minX()||b.maxY()<b.minY()||b.maxZ()<b.minZ())continue;
   var pose=sub.renderPose(pt);
   for(int i=0;i<8;i++){
    var v=pts[n++].set((i&1)==0?b.minX():b.maxX()+1.,(i&2)==0?b.minY():b.maxY()+1.,(i&4)==0?b.minZ():b.maxZ()+1.);
    pose.transformPosition(v);
    min.min(v);max.max(v);
   }
  }
  if(n==0||!min.isFinite()||!max.isFinite()||min.distance(max)>512)return;
  var center=min.add(max).mul(.5);
  var front=new Vector3d(c.getLookVector()).normalize();
  var proj=RenderSystem.getProjectionMatrix();
  if(!(proj.m00()>0&&proj.m11()>0))return;
  double dist=Fit.distance(pts,n,center,front,new Vector3d(c.getUpVector()),new Vector3d(c.getLeftVector()),proj.m00(),proj.m11());
  var from=new Vec3(center.x,center.y,center.z);
  var to=new Vec3(center.x-front.x*dist,center.y-front.y*dist,center.z-front.z*dist);
  var clip=new ClipContext(from,to,ClipContext.Block.VISUAL,ClipContext.Fluid.NONE,p);
  ((ClipContextExtension)clip).sable$setSubLevelIgnoring(chain::contains);
  var ctx=(LevelPoseProviderExtension)mc.level;
  ctx.sable$pushPoseSupplier(s->((ClientSubLevel)s).renderPose(pt));
  try{
   var hit=mc.level.clip(clip);
   if(hit.getType()!=HitResult.Type.MISS){
    double h=Math.sqrt(Sable.HELPER.distanceSquaredWithSubLevels(mc.level,from,hit.getLocation()));
    if(h<1)return;
    dist=Math.min(dist,h-.25);
   }
  }finally{ctx.sable$popPoseSupplier();}
  var target=center.fma(-dist,front);
  if(!target.isFinite())return;
  ((CameraAccess)c).dcview$position(target.x,target.y,target.z);
  if(!started){started=true;log.log(System.Logger.Level.INFO,"[DCVehicleView] active mode="+type+" parts="+(n/8)+" distance="+dist);}
 }
}
