package dev.ryanhcode.sable.forge.av150.transfer;

import dev.ryanhcode.sable.forge.av150.boiler.Owner;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TransferOrderTest {
    @Test void attachmentChainsSurviveShuffledTransfers() {
        Random random = new Random(150);
        for (int trial = 0; trial < 500; trial++) {
            var blocks = new ArrayList<BlockPos>();
            var parents = new HashMap<BlockPos, BlockPos>();
            for (int i = 0; i < 40; i++) {
                BlockPos pos = new BlockPos(i, 64, 0);
                blocks.add(pos);
                if (i > 0 && random.nextBoolean()) parents.put(pos, blocks.get(random.nextInt(i)));
            }
            Collections.shuffle(blocks, random);
            var order = SupportOrder.solve(blocks, parents);
            for (var pass : List.of(order.place(), order.remove())) {
                assertEquals(blocks.size(), pass.size());
                assertEquals(new HashSet<>(blocks), new HashSet<>(pass));
                assertEquals(blocks.stream().filter(p -> !parents.containsKey(p)).toList(),
                        pass.stream().filter(p -> !parents.containsKey(p)).toList());
            }
            parents.forEach((device, base) -> {
                assertTrue(order.place().indexOf(base) < order.place().indexOf(device));
                assertTrue(order.remove().indexOf(device) < order.remove().indexOf(base));
            });
        }
    }

    @Test void invalidInputsDoNotInventSupports() {
        var a = BlockPos.ZERO;
        var b = a.above();
        var blocks = List.of(a, b);
        assertEquals(2, SupportOrder.solve(blocks, Map.of(a,b,b,a)).cycles());
        assertEquals(1, SupportOrder.solve(blocks, Map.of(a,b.above())).pending());
    }

    @Test void rotatedShaftPrefersOriginalEngineAndRejectsAmbiguity() {
        var shaft = new BlockPos(2, 4, 0);
        var newShaft = new BlockPos(10, 4, 12);
        var engine = new BlockPos(10, 4, 10);
        var candidates = Set.of(engine, engine.east(2));
        assertEquals(engine, Owner.resolve(shaft, newShaft, new BlockPos(2, 0, 0),
                p -> new BlockPos(10 - p.getZ(), p.getY(), 10 + p.getX()), candidates));
        assertNull(Owner.resolve(shaft, newShaft, null, p -> p, candidates));
        assertEquals(engine, Owner.resolve(shaft, newShaft, null, p -> p, Set.of(engine)));
    }
}
