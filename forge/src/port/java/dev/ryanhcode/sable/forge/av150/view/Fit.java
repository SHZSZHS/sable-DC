// Adapted from AV150 view (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.view;
import org.joml.Vector3d;
public final class Fit {
 public static double distance(Vector3d[] pts,int n,Vector3d center,Vector3d front,Vector3d up,Vector3d left,double px,double py){
  double d=5;
  Vector3d delta=new Vector3d();
  for(int i=0;i<n;i++){
   pts[i].sub(center,delta);
   double lateral=Math.max(Math.abs(delta.dot(left)*px),Math.abs(delta.dot(up)*py));
   d=Math.max(d,Math.max(1,lateral*1.14)-delta.dot(front));
  }
  return Math.min(180,d);
 }
}
