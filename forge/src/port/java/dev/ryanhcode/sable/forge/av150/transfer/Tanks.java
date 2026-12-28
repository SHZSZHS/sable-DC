// Adapted from AV150 transfer (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.transfer;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;

/** Only a fully selected, previously assembled, empty Create steam boiler can be carried.
 * Keys of 'source' are OLD positions. Keys of 'edits' are immutable NEW positions.
 * Never copy an entire controller over a different block entity. */
final class Tanks {
    private static final String[] ROOT = {"Size", "Height", "Window", "TankContent"};
    final Map<BlockPos, Group> edits = new HashMap<>();
    final List<Group> groups = new ArrayList<>();
    int skipped;

    static final class Group {
        final BlockPos root;
        final CompoundTag settings;
        final Map<BlockPos,CompoundTag> originals = new LinkedHashMap<>();
        final Set<BlockPos> done = new HashSet<>();
        Group(BlockPos p,CompoundTag tag){root=p;settings=tag;}
    }
    static boolean tank(CompoundTag t){return "create:fluid_tank".equals(t.getString("id"));}
    static boolean empty(CompoundTag t) {
        if (!t.contains("TankContent")) return true;
        if (!t.contains("TankContent",10)) return false;
        CompoundTag c=t.getCompound("TankContent");
        return c.isEmpty() || (c.getInt("Amount")==0 &&
            "minecraft:empty".equals(c.getString("FluidName")));
    }
    static boolean pos(CompoundTag tag, String key, BlockPos p){
        if (!tag.contains(key,10)) return false;
        CompoundTag a=tag.getCompound(key);
        return a.contains("X",3)&&a.contains("Y",3)&&a.contains("Z",3)
            && p.equals(NbtUtils.readBlockPos(a));
    }
    void prepare(Map<BlockPos,CompoundTag> source, AssemblyTransform tr) {
        for (var entry:source.entrySet()) {
            CompoundTag t=entry.getValue(), b=t.getCompound("Boiler");
            if (!tank(t) || t.contains("Controller") ||
                (b.getInt("Engines")<=0 && b.getInt("SimVents")<=0)) continue;
            Group g=group(entry.getKey(),t,source,tr);
            if(g==null){skipped++;continue;}
            groups.add(g);
            for(BlockPos p:g.originals.keySet()) edits.put(p,g);
        }
    }
    private Group group(BlockPos from,CompoundTag t,Map<BlockPos,CompoundTag> source,AssemblyTransform tr) {
        int w=t.getInt("Size"), h=t.getInt("Height");
        if (w<1||w>3||h<1||h>32||w*w*h>source.size()||!t.contains("TankContent",10)) return null;
        int x=Integer.MAX_VALUE, y=x, z=x;
        Map<BlockPos,CompoundTag> candidates=new LinkedHashMap<>();
        for(int i=0;i<w;i++) for(int j=0;j<h;j++) for(int k=0;k<w;k++){
            BlockPos p=new BlockPos(from.getX()+i,from.getY()+j,from.getZ()+k);
            CompoundTag q=source.get(p);
            if(q==null||!tank(q)||!empty(q)||q.contains("Uninitialized")
               ||(q.contains("LastKnownPos")&&!pos(q,"LastKnownPos",p)))return null;
            if(!p.equals(from) && (!pos(q,"Controller",from)||q.contains("Size")||q.contains("Height")))return null;
            BlockPos to=tr.apply(p).immutable();
            if(edits.containsKey(to)||candidates.put(to,q)!=null)return null;
            x=Math.min(x,to.getX());y=Math.min(y,to.getY());z=Math.min(z,to.getZ());
        }
        for(BlockPos p:candidates.keySet())
            if((long)p.getX()-x>=w || (long)p.getY()-y>=h || (long)p.getZ()-z>=w)return null;
        Group g=new Group(new BlockPos(x,y,z),t);
        g.originals.putAll(candidates);
        return g;
    }
    CompoundTag moved(BlockPos dest, CompoundTag live) {
        Group g=edits.get(dest);
        if(g==null || !tank(live) || !empty(live))return live;
        CompoundTag t=live.copy();
        t.put("LastKnownPos",NbtUtils.writeBlockPos(dest));
        if(dest.equals(g.root)){
            t.remove("Controller");
            t.putInt("Size",g.settings.getInt("Size"));
            t.putInt("Height",g.settings.getInt("Height"));
            t.putBoolean("Window",g.settings.getBoolean("Window"));
            t.put("TankContent",g.settings.getCompound("TankContent").copy());
            CompoundTag b=g.settings.getCompound("Boiler").copy();
            b.putBoolean("Update",true); // rescan heat; no extra fuel, supply or power
            t.put("Boiler",b);
        }else{
            if(!g.originals.get(dest).contains("Controller"))t.put("Boiler",new CompoundTag());
            for(String key:ROOT)t.remove(key);
            t.put("Controller",NbtUtils.writeBlockPos(g.root));
        }
        return t;
    }
}
