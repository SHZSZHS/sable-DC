// Adapted from AV150 transfer (MIT). See META-INF/av150-notices.txt.
package dev.ryanhcode.sable.forge.av150.transfer;

import java.lang.ref.WeakReference;
import java.util.*;
import com.simibubi.create.content.kinetics.steamEngine.*;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.base.GeneratingKineticBlockEntity;
import com.simibubi.create.content.redstone.link.RedstoneLinkBlock;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper.AssemblyTransform;
import org.slf4j.LoggerFactory;

/** AV147, Sable 2.0.6 base. Preserves the existing bounds, move body, callbacks and cleanup.
 * No persistent identifiers, chunk tickets or global suppression of drops / kinetic breaks. */
public final class Transfer {
    private Transfer(){}
    private static final int MAX=65536;
    private static final Set<String> RELAYS=Set.of("create:simple_kinetic","create:encased_shaft",
        "create:gearbox","create:encased_cogwheel","create:encased_large_cogwheel",
        "aeronautics:envelope_encased_shaft","create_connected:brass_gearbox");
    private static final class Session {
        final Map<AssemblyTransform,Plan> active=new WeakHashMap<>();
        final Map<ServerLevel,Deque<Audit>> pending=new WeakHashMap<>();
        Plan notifying;
        int next;
    }
    private static final ThreadLocal<Session> LOCAL=ThreadLocal.withInitial(Session::new);
    static void log(String msg){ LoggerFactory.getLogger("DC-147T").info("[DC-147T] "+msg); }
    private static void error(String msg,RuntimeException e){LoggerFactory.getLogger("DC-147T").warn("[DC-147T] "+msg,e);}
    private static String at(BlockPos p){return p.getX()+","+p.getY()+","+p.getZ();}
    private static final class View {
        final Map<Long,LevelChunk> loaded=new HashMap<>();
        final ServerLevel level;
        View(ServerLevel w){level=w;}
        LevelChunk chunk(BlockPos p){
            int x=p.getX()>>4,z=p.getZ()>>4;
            long id=((long)x<<32)|(z&0xffffffffL);
            if(!loaded.containsKey(id)){
                var c=level.getChunk(x,z,ChunkStatus.FULL,false);
                loaded.put(id,c instanceof LevelChunk full&&!(full instanceof net.minecraft.world.level.chunk.EmptyLevelChunk)?full:null);
            }
            return loaded.get(id);
        }
        static BlockEntity entity(LevelChunk c,BlockPos at){return c.getBlockEntity(at,LevelChunk.EntityCreationType.CHECK);}
    }
    private record Cell(BlockPos old, Block block,boolean hasBE){}
    private record Link(CompoundTag first,CompoundTag last,boolean receiver){
        static Link from(CompoundTag tag,BlockState state){
            return new Link(tag.getCompound("FrequencyFirst").copy(),
                tag.getCompound("FrequencyLast").copy(),state.getValue(RedstoneLinkBlock.RECEIVER));
        }
    }
    private static final class Plan {
        final WeakReference<ServerLevel> source;
        final Audit audit;
        final Tanks tanks=new Tanks();
        final Map<BlockPos,BlockPos> oldToNew=new HashMap<>();
        final Set<BlockPos> motors=new HashSet<>();
        final Map<BlockPos,Block> oldDevices=new HashMap<>();
        SupportOrder.Schedule order;
        int early,refresh,delays;
        final Map<BlockPos,BlockPos> engineTargets=new HashMap<>();
        final Set<BlockPos> ambiguous=new HashSet<>();
        final Set<PoweredShaftBlockEntity> ready=Collections.newSetFromMap(new IdentityHashMap<>());
        String stage="place";
        Plan(int id,ServerLevel src){source=new WeakReference<>(src);audit=new Audit(id);}
        boolean internal(CompoundTag t){
            if(!t.contains("Source",10)||!t.contains("Network",10)||!RELAYS.contains(t.getString("id")))return false;
            if(t.contains("Sequence")||t.contains("ExtraCogwheel")||t.contains("SwivelCog")||
                t.getBoolean("ConnectedToExtraKinetics"))return false;
            var pos=t.getCompound("Source");
            if(!pos.contains("X",3)||!pos.contains("Y",3)||!pos.contains("Z",3))return false;
            return motors.contains(NbtUtils.readBlockPos(pos));
        }
        void sourceDrop(BlockPos p,Block b){
            if(oldDevices.get(p)==b && ++audit.oldDrops<=10)
                log("#"+audit.id+" "+stage+" itemAtSource="+b+" pos="+at(p));
        }
    }
    private static final class Audit {
        final int id;
        final Map<BlockPos,Cell> cells=new LinkedHashMap<>();
        final Map<BlockPos,Link> links=new LinkedHashMap<>();
        final Set<BlockPos> boilers=new LinkedHashSet<>(), originalBoilers=new HashSet<>();
        final Map<BlockPos,BlockState> geometry=new HashMap<>();
        // Only compare fixed placement attributes. Power, water, speed and signal values can change.
        static boolean changedMount(BlockState initial,BlockState now){
            if(initial==null||initial==now)return false;
            for(var prop:initial.getProperties()){
                String name=prop.getName();
                if((name.equals("facing")||name.equals("axis")||name.equals("mode"))&&
                    !initial.getValue(prop).equals(now.getValue(prop)))return true;
            }
            return false;
        }
        int age,breaks,oldDrops,newDrops;
        Audit(int id){this.id=id;}
        void item(BlockPos p,Block b,String phase){
            Cell cell=cells.get(p);
            if(cell!=null&&cell.block==b&&++newDrops<=10)
                log("#"+id+" "+phase+" itemAtDestination="+b+" old="+at(cell.old)+" new="+at(p));
        }
        void breaking(BlockPos pos,String stage,String reason,KineticBlockEntity k){
            Cell c=cells.get(pos);
            if(c!=null && ++breaks<=12)log("#"+id+" "+stage+" breakAttempt="+reason+" block="+c.block+
                " old="+at(c.old)+" new="+at(pos)+" rpm="+k.getTheoreticalSpeed());
        }
        void scan(ServerLevel dst,String stage){
            boolean before=stage.equals("before"), placed=stage.equals("placed");
            int changed=0;
            int air=0,different=0,noBE=0,unseen=0,linkMismatch=0,stressed=0,shaftCount=0,running=0;
            StringBuilder sample=new StringBuilder(),boiler=new StringBuilder();
            View view=new View(dst);
            for(var ent:cells.entrySet()){
                Cell cell=ent.getValue(); BlockPos p=before?cell.old:ent.getKey();
                LevelChunk c=view.chunk(p);
                if(c==null){unseen++;continue;}
                BlockState state=c.getBlockState(p);
                String issue=null;
                if(state.getBlock()!=cell.block){
                    if(state.isAir()){air++;issue="air";}
                    else{different++;issue="changed="+state.getBlock();}
                }else if(cell.hasBE||cell.block instanceof DiodeBlock){
                    if(placed)geometry.put(p,state);
                    else if(!before&&changedMount(geometry.get(p),state)){changed++;issue="mountChanged";}
                }
                if(state.getBlock()==cell.block&&cell.hasBE){
                    BlockEntity be=View.entity(c,p);
                    if(be==null){noBE++;issue="missingBE";}
                    else if(links.containsKey(ent.getKey())){
                        if(!links.get(ent.getKey()).equals(Link.from(be.saveWithFullMetadata(),state))){linkMismatch++;issue="frequencyOrMode";}
                    }else if((before?originalBoilers:boilers).contains(p)&&be instanceof FluidTankBlockEntity&&boiler.length()<340){
                        CompoundTag t=be.saveWithFullMetadata(),b=t.getCompound("Boiler");
                        boiler.append(" boiler@").append(at(p)).append(" size=").append(t.getInt("Size"))
                            .append("x").append(t.getInt("Height")).append(" engines=").append(b.getInt("Engines"))
                            .append(" heat=").append(b.getInt("ActiveHeat")).append(" water=").append(b.getFloat("Supply"));
                    }else if(be instanceof KineticBlockEntity k){
                        if(k instanceof com.simibubi.create.content.kinetics.steamEngine.PoweredShaftBlockEntity){
                            shaftCount++;if(k.getSpeed()!=0)running++;
                        }
                        if(k.isOverStressed()&&++stressed==1){
                            var net=k.saveWithFullMetadata().getCompound("Network");
                            boiler.append(" overload@").append(at(p)).append(" rpm=").append(k.getTheoreticalSpeed());
                            if(net.contains("Stress")&&net.contains("Capacity"))
                                boiler.append(" stress=").append(net.getFloat("Stress")).append(" capacity=").append(net.getFloat("Capacity"));
                        }
                    }
                }
                if(issue!=null&&air+different+noBE+linkMismatch+changed<=12)
                    sample.append(" [").append(cell.block).append(" ").append(at(cell.old)).append(" -> ").append(at(p)).append(" ").append(issue).append("]");
            }
            log("#"+id+" "+stage+" selected="+cells.size()+" air="+air+" different="+different+" missingBE="+noBE+
                " unchecked="+unseen+" linkMismatch="+linkMismatch+" itemsOld="+oldDrops+" itemsNew="+newDrops+
                " breakCalls="+breaks+" rotatingPoweredShafts="+running+"/"+shaftCount+" stressed="+stressed+" mountChanged="+changed+boiler+sample);
        }
    }
    static void retire(Session s,ServerLevel w,Set<BlockPos> selected){
        var q=s.pending.get(w);
        if(q!=null)q.removeIf(a->{
            if(Collections.disjoint(selected,a.cells.keySet()))return false;
            log("#"+a.id+" superseded at t+"+a.age);return true;
        });
    }
    public static Iterator<BlockPos> begin(ServerLevel src,AssemblyTransform tr,Iterable<BlockPos> blocks){
        if(!(blocks instanceof Collection<?> input)||input.size()>MAX||input.isEmpty()){
            log("untracked input; base behavior retained");return blocks.iterator();
        }
        Session s=LOCAL.get();
        try{
            Plan p=new Plan(++s.next,src);
            List<BlockPos> raw=new ArrayList<>(input.size());
            Map<BlockPos,BlockPos> deps=new HashMap<>();
            Map<BlockPos,CompoundTag> tanks=new HashMap<>();
            View view=new View(src);
            int noBacking=0, supportsFirst=0,devicesFirst=0;
            for(BlockPos mutable:blocks){
                BlockPos old=mutable.immutable(),to=tr.apply(old).immutable();
                raw.add(old);
                if(p.oldToNew.put(old,to)!=null){log("duplicate input; base order retained");return blocks.iterator();}
                LevelChunk chunk=view.chunk(old);
                if(chunk==null){log("source chunk unavailable; base behavior retained");return blocks.iterator();}
                BlockState state=chunk.getBlockState(old);
                if(state.isAir())continue;
                Block b=state.getBlock();
                if(p.audit.cells.put(to,new Cell(old,b,state.hasBlockEntity()))!=null){log("coordinate collision, bypass");return blocks.iterator();}
                BlockPos back=SupportOrder.support(old,state);
                if(back!=null){deps.put(old,back);p.oldDevices.put(old,b);}
                if(state.hasBlockEntity()){
                    var be=View.entity(chunk,old);
                    if(Profile.STEAM_SYNC && be instanceof SteamEngineBlockEntity && b instanceof SteamEngineBlock){
                        BlockPos shaft=SteamEngineBlock.getShaftPos(state,old);
                        if(p.engineTargets.put(shaft,old)!=null)p.ambiguous.add(shaft);
                    }
                    if(Profile.DRIVE&&be instanceof KineticBlockEntity)p.motors.add(old);
                    if(be instanceof FluidTankBlockEntity)tanks.put(old,be.saveWithFullMetadata());
                    if(b instanceof RedstoneLinkBlock&&be!=null)p.audit.links.put(to,Link.from(be.saveWithFullMetadata(),state));
                }
            }
            var seen=new HashSet<BlockPos>();
            for(BlockPos old:raw){
                var support=deps.get(old);
                if(support!=null){
                    var q=p.oldToNew.get(support);
                    if(q==null||!p.audit.cells.containsKey(q))noBacking++;
                    else if(seen.contains(support))supportsFirst++;else devicesFirst++;
                }
                seen.add(old);
            }
            p.order=Profile.SUPPORT?SupportOrder.solve(raw,deps):new SupportOrder.Schedule(raw,raw,0,0);
            p.tanks.prepare(tanks,tr);
            for(var group:p.tanks.groups)p.audit.boilers.add(group.root);
            for(var pair:tanks.entrySet()){
                CompoundTag t=pair.getValue(), b=t.getCompound("Boiler");
                if(!t.contains("Controller")&&(b.getInt("Engines")>0||b.getInt("SimVents")>0))
                    p.audit.originalBoilers.add(pair.getKey());
            }
            retire(s,src,p.oldToNew.keySet()); retire(s,tr.getLevel(),p.audit.cells.keySet());
            s.active.put(tr,p);
            log("#"+p.audit.id+" start profile="+Profile.MODE+" selected="+raw.size()+" attachments="+deps.size()+
                " links="+p.audit.links.size()+" supportOutside="+noBacking+" originalSupportFirst="+supportsFirst+
                " originalDeviceFirst="+devicesFirst+" cycles="+p.order.cycles()+" tanks="+tanks.size()+
                " eligibleBoilers="+p.tanks.groups.size()+" skippedBoilers="+p.tanks.skipped);
            try{p.audit.scan(src,"before");}catch(RuntimeException e){error("initial snapshot",e);}
            return p.order.place().iterator();
        }catch(RuntimeException e){s.active.remove(tr);error("order bypass",e);return blocks.iterator();}
    }
    // The old and new engine must both point at the same selected shaft. Never queue a generic
    // shaft, an external motor, a different engine type or a replacement at the same coordinate.
    private static void prepareSteam(ServerLevel dst,Plan plan){
        View view=new View(dst);
        for(var entry:plan.engineTargets.entrySet()){
            if(plan.ambiguous.contains(entry.getKey()))continue;
            BlockPos shaftPos=plan.oldToNew.get(entry.getKey()),enginePos=plan.oldToNew.get(entry.getValue());
            if(shaftPos==null||enginePos==null)continue;
            Cell oldS=plan.audit.cells.get(shaftPos),oldE=plan.audit.cells.get(enginePos);
            if(oldS==null||oldE==null||!(oldS.block instanceof PoweredShaftBlock))continue;
            LevelChunk sc=view.chunk(shaftPos),ec=view.chunk(enginePos);
            if(sc==null||ec==null)continue;
            BlockState ss=sc.getBlockState(shaftPos),es=ec.getBlockState(enginePos);
            if(ss.getBlock()!=oldS.block||es.getBlock()!=oldE.block||
               !(View.entity(ec,enginePos) instanceof SteamEngineBlockEntity)||
               !(View.entity(sc,shaftPos) instanceof PoweredShaftBlockEntity shaft))continue;
            if(shaft.capacityKey!=null&&shaft.capacityKey!=oldE.block)continue;
            if(shaftPos.equals(SteamEngineBlock.getShaftPos(es,enginePos))&&SteamEngineBlock.isShaftValid(es,ss))
                plan.ready.add(shaft);
        }
        log("#"+plan.audit.id+" steamPairs="+plan.ready.size()+" ambiguous="+plan.ambiguous.size());
    }
    public static void notifyOne(Runnable action, AssemblyTransform tr){
        Session s=LOCAL.get();Plan parent=s.notifying;
        s.notifying=Profile.STEAM_SYNC?s.active.get(tr):null;
        try{action.run();}
        finally{s.notifying=parent;}
    }
    public static boolean deferSteam(KineticBlockEntity be){
        if(!Profile.STEAM_SYNC||!(be instanceof PoweredShaftBlockEntity shaft))return false;
        Plan plan=LOCAL.get().notifying;
        if(plan==null||!plan.ready.contains(shaft))return false;
        // Create checks needsSpeedUpdate() on the next server tick. DC-Boiler also resets
        // the stale shaft network at moveBlocks RETURN. Do not copy or synthesize torque.
        shaft.updateSpeed=true;
        if(++plan.delays<=12)log("#"+plan.audit.id+" steamDeferred="+at(shaft.getBlockPos())+
           " rpm="+shaft.getTheoreticalSpeed()+" network="+shaft.network+" source="+shaft.source);
        return true;
    }
    public static Iterator<BlockPos> next(AssemblyTransform tr,Iterable<BlockPos> input,boolean remove){
        Plan p=LOCAL.get().active.get(tr);
        if(p==null)return input.iterator();
        try{
            if(!remove&&Profile.STEAM)checkBoilers(tr.getLevel(),p);
            p.audit.scan(tr.getLevel(),remove?"notified":"placed");
        }catch(RuntimeException e){error("snapshot",e);}
        if(Profile.STEAM_SYNC&&!remove)try{prepareSteam(tr.getLevel(),p);}
        catch(RuntimeException e){p.ready.clear();error("steam pairing bypass",e);}
        if(remove&&Profile.STEAM_SYNC){
            log("#"+p.audit.id+" steamDeferredCalls="+p.delays+" steamPairs="+p.ready.size());
            p.ready.clear();
        }
        p.stage=remove?"cleanup":"notify";
        return (remove?p.order.remove():p.order.place()).iterator();
    }
    public static void load(BlockEntity be,CompoundTag tag,AssemblyTransform tr){
        Plan p=LOCAL.get().active.get(tr);
        CompoundTag payload=tag; boolean passive=false;
        if(p!=null)try{
            BlockPos to=be.getBlockPos();
            Cell cell=p.audit.cells.get(to);
            if(cell!=null&&cell.block==be.getBlockState().getBlock()){
                if(Profile.STEAM&&be instanceof FluidTankBlockEntity)payload=p.tanks.moved(to,tag);
                if(Profile.DRIVE&&be instanceof KineticBlockEntity k && !(k instanceof GeneratingKineticBlockEntity)
                    && p.internal(tag)){
                    // Same Create movement flag that KineticBlock normally sets in its later shape callback.
                    // Its read() now ignores the obsolete network before afterMove can expose it.
                    k.warnOfMovement();passive=true;
                }
            }
        }catch(RuntimeException e){error("original metadata used",e);payload=tag;}
        be.load(payload);
        if(p!=null&&passive){((KineticBlockEntity)be).updateSpeed=true;p.early++;}
        if(p!=null&&payload!=tag)p.tanks.edits.get(be.getBlockPos()).done.add(be.getBlockPos().immutable());
    }
    static void checkBoilers(ServerLevel dst,Plan p){
        View view=new View(dst);
        for(var g:p.tanks.groups){
            boolean ok=g.done.size()==g.originals.size();
            for(BlockPos at:g.originals.keySet()){
                LevelChunk c=view.chunk(at);
                if(c==null||c.getBlockState(at).getBlock()!=p.audit.cells.get(at).block||
                   !(View.entity(c,at) instanceof FluidTankBlockEntity))ok=false;
            }
            if(ok)continue;
            log("#"+p.audit.id+" partial destination; vanilla Create rebuild requested at "+at(g.root));
            for(BlockPos at:g.done){
                LevelChunk c=view.chunk(at);
                if(c==null||c.getBlockState(at).getBlock()!=p.audit.cells.get(at).block||
                   !(View.entity(c,at) instanceof FluidTankBlockEntity tank))continue;
                CompoundTag t=tank.saveWithFullMetadata();
                if(!Tanks.tank(t)||!Tanks.empty(t))continue;
                t.put("LastKnownPos",NbtUtils.writeBlockPos(p.audit.cells.get(at).old));
                tank.load(t);
            }
        }
    }
    private static void schedule(ServerLevel w,Plan p){
        View view=new View(w);
        for(var pair:p.audit.links.entrySet()){
            if(pair.getValue().receiver())continue;
            BlockPos at=pair.getKey();
            LevelChunk c=view.chunk(at);
            if(c==null)continue;
            BlockState state=c.getBlockState(at);
            if(state.getBlock()!=p.audit.cells.get(at).block||state.getValue(RedstoneLinkBlock.RECEIVER))continue;
            // Re-read physical input with Create's own scheduled tick. No latched power.
            w.scheduleTick(at,state.getBlock(),2);p.refresh++;
        }
    }
    public static void abort(AssemblyTransform tr){ LOCAL.get().active.remove(tr); }
    public static void end(AssemblyTransform tr){
        Session s=LOCAL.get();Plan p=s.active.remove(tr);
        if(p==null)return;
        ServerLevel dst=tr.getLevel();
        var q=s.pending.computeIfAbsent(dst,k->new ArrayDeque<>());
        if(q.size()>=4)log("#"+q.removeFirst().id+" observation limit");
        q.addLast(p.audit);
        try{
            if(Profile.SUPPORT)schedule(dst,p);
            p.audit.scan(dst,"return resample="+p.refresh+" earlyReset="+p.early);
        }catch(RuntimeException e){error("final snapshot",e);}
    }
    public static void tick(ServerLevel level){
        Deque<Audit> q=LOCAL.get().pending.get(level);
        if(q==null||q.isEmpty())return;
        // Snapshot before callbacks so nested transfers cannot invalidate iteration.
        for(Audit a:q.toArray(Audit[]::new)){
            int age=++a.age;
            if(age>=100)q.remove(a);
            if(age==2||age==20||age==100)try{a.scan(level,"t+"+age);}catch(RuntimeException e){error("delayed snapshot",e);}
        }
    }
    public static void drop(ServerLevel w,BlockPos pos,Block b){
        if(!(b instanceof RedstoneLinkBlock||b instanceof DiodeBlock||b instanceof RedStoneWireBlock))return;
        try{
            Session s=LOCAL.get();
            for(var e:s.active.entrySet()){
                Plan p=e.getValue();
                if(p.source.get()==w)p.sourceDrop(pos,b);
                if(e.getKey().getLevel()==w)p.audit.item(pos,b,p.stage);
            }
            var q=s.pending.get(w);
            if(q!=null)for(Audit a:q)a.item(pos,b,"t+"+a.age);
        }catch(RuntimeException e){error("drop observation",e);}
    }
    public static void breakAttempt(KineticBlockEntity be,String reason){
        try{
            if(!(be.getLevel() instanceof ServerLevel w))return;
            Session s=LOCAL.get();BlockPos at=be.getBlockPos();
            for(var e:s.active.entrySet()){
                Plan p=e.getValue();
                if(e.getKey().getLevel()==w)p.audit.breaking(at,p.stage,reason,be);
                if(p.source.get()==w&&p.oldToNew.containsKey(at))p.audit.breaking(p.oldToNew.get(at),"SOURCE-"+p.stage,reason,be);
            }
            var q=s.pending.get(w);
            if(q!=null)for(Audit a:q)a.breaking(at,"t+"+a.age,reason,be);
        }catch(RuntimeException e){error("break observation",e);}
    }
}
