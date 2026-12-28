// Adapted from AV150 transfer (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.transfer;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;

/** Change only the relationship between attachments and their actual backing blocks.
 * Moving dependencies cannot reorder any pair of unrelated structural blocks. */
final class SupportOrder {
    static BlockPos support(BlockPos p, BlockState s) {
        if(s.getBlock() instanceof RedstoneLinkBlock)
            return p.relative(s.getValue(RedstoneLinkBlock.FACING).getOpposite());
        if(s.getBlock() instanceof DiodeBlock || s.getBlock() instanceof RedStoneWireBlock)
            return p.relative(Direction.DOWN);
        return null;
    }
    record Schedule(List<BlockPos> place,List<BlockPos> remove,int pending,int cycles) {}
    static Schedule solve(List<BlockPos> raw,Map<BlockPos,BlockPos> dependencies) {
        if(dependencies.isEmpty())return new Schedule(raw,raw,0,0);
        Map<BlockPos,Integer> index=new HashMap<>();
        for(int i=0;i<raw.size();i++) if(index.put(raw.get(i),i)!=null)
            throw new IllegalArgumentException("duplicate input in support sort");
        int pending=0;
        Map<BlockPos,BlockPos> in=new HashMap<>();
        for(var e:dependencies.entrySet()){
            if(!index.containsKey(e.getKey())||!index.containsKey(e.getValue()))pending++;
            else in.put(e.getKey(),e.getValue());
        }
        // Both orders start from the original permutation. A horizontal chain may contain a cycle.
        // Do not invent an ordering for invalid components. Unrelated trees remain protected.
        Set<BlockPos> checked=new HashSet<>(), cyclic=new HashSet<>();
        for(BlockPos p:in.keySet()){
            if(checked.contains(p))continue;
            LinkedHashSet<BlockPos> path=new LinkedHashSet<>();
            BlockPos q=p;
            while(in.containsKey(q)&&!checked.contains(q)&&path.add(q))q=in.get(q);
            if(path.contains(q)){
                BlockPos begin=q;
                do{cyclic.add(q);q=in.get(q);}while(!begin.equals(q));
            }
            checked.addAll(path);
        }
        for(BlockPos p:cyclic)in.remove(p);
        return new Schedule(ordered(raw,in,false),ordered(raw,in,true),pending,cyclic.size());
    }
    static List<BlockPos> ordered(List<BlockPos> raw,Map<BlockPos,BlockPos> support,boolean removal) {
        // Forward pass defers only unbacked devices. A reverse pass lifts devices ahead of old supports.
        List<BlockPos> out=new ArrayList<>(raw.size());
        Map<BlockPos,List<BlockPos>> waiting=new HashMap<>();
        Set<BlockPos> placed=new HashSet<>();
        Deque<BlockPos> ready=new ArrayDeque<>();
        for(int i=0;i<raw.size();i++){
            BlockPos p=raw.get(removal?raw.size()-i-1:i), parent=support.get(p);
            if(parent!=null&&!placed.contains(parent)){
                waiting.computeIfAbsent(parent,k->new ArrayList<>()).add(p);
                continue;
            }
            ready.add(p);
            while(!ready.isEmpty()){
                BlockPos q=ready.removeFirst();
                out.add(q);placed.add(q);
                var children=waiting.remove(q);
                if(children!=null)ready.addAll(children);
            }
        }
        if(out.size()!=raw.size()||!waiting.isEmpty())throw new IllegalStateException("incomplete transfer schedule");
        if(removal)Collections.reverse(out);
        return out;
    }
}
