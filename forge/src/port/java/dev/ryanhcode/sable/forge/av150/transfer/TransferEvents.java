package dev.ryanhcode.sable.forge.av150.transfer;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;


@Mod.EventBusSubscriber(modid="sable")
public final class TransferEvents {
    private static final boolean ENABLED = net.minecraftforge.fml.ModList.get().isLoaded("create");
    @SubscribeEvent
    public static void tick(TickEvent.LevelTickEvent e){
        if(ENABLED && e.phase==TickEvent.Phase.END && e.level instanceof ServerLevel level)Transfer.tick(level);
    }
    @SubscribeEvent
    public static void item(EntityJoinLevelEvent e){
        if(ENABLED && e.getLevel() instanceof ServerLevel level && e.getEntity() instanceof ItemEntity entity
          && entity.getItem().getItem() instanceof BlockItem item)
            Transfer.drop(level,entity.blockPosition(),item.getBlock());
    }
}
