package dev.ryanhcode.sable.physics.config.block_properties;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.mixinterface.block_properties.BlockStateExtension;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;

public class PhysicsBlockPropertiesDefinitionLoader extends SimpleJsonResourceReloadListener {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String NAME = "physics_block_properties";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("sable", NAME);

    protected static final Gson GSON = new Gson();
    public static final PhysicsBlockPropertiesDefinitionLoader INSTANCE = new PhysicsBlockPropertiesDefinitionLoader();
    private final ObjectList<PhysicsBlockPropertiesDefinition> definitions = new ObjectArrayList<>();
    private final Set<ResourceLocation> definitionIds = new LinkedHashSet<>();

    private PhysicsBlockPropertiesDefinitionLoader() {
        super(GSON, NAME);
    }

    @Override
    public String getName() {
        return super.getName();
    }

    @Override
    protected void apply(final Map<ResourceLocation, JsonElement> map, final ResourceManager resourceManager, final ProfilerFiller profilerFiller) {
        this.definitions.clear();
        this.definitionIds.clear();

        for (final Map.Entry<ResourceLocation, JsonElement> entry : map.entrySet()) {
            final ResourceLocation file = entry.getKey();
            final JsonElement json = entry.getValue();

            final DataResult<Pair<PhysicsBlockPropertiesDefinition, JsonElement>> decoded = PhysicsBlockPropertiesDefinition.CODEC.decode(JsonOps.INSTANCE, json);

            decoded.result().ifPresent(pair -> {
                final PhysicsBlockPropertiesDefinition definition = pair.getFirst();
                this.definitions.add(definition);
                this.definitionIds.add(file);
            });

            decoded.error().ifPresent(error -> {
                LOGGER.error("Error while loading physics block properties entry: {}", error);
            });
        }

        // Sort by priority
        this.definitions.sort(Comparator.comparingInt(PhysicsBlockPropertiesDefinition::priority));
    }

    /**
     * Applies a singular physics definition to a block or set of blocks
     */
    public static void applyToBlocks(final PhysicsBlockPropertiesDefinition definition) {
        final ExtraCodecs.TagOrElementLocation selector = definition.selector();
        final ObjectArrayList<Block> blocks = new ObjectArrayList<>(16);

        if (selector.tag()) {
            // The selector is a tag, let's pick all blocks
            final TagKey<Block> tagKey = TagKey.create(Registries.BLOCK, selector.id());
            final Optional<HolderSet.Named<Block>> tagBlocks = BuiltInRegistries.BLOCK.getTag(tagKey);

            if (tagBlocks.isPresent()) {
                final HolderSet.Named<Block> blockHolders = tagBlocks.get();

                for (final Holder<Block> blockHolder : blockHolders) {
                    final Block block = blockHolder.value();

                    blocks.add(block);
                }
            } else {
                if (isBundledSelector(selector.id())) {
                    LOGGER.error("Failed to apply tag physics properties. Unknown tag: {}", selector.id());
                } else {
                    LOGGER.debug("Skipping physics properties of an absent optional mod tag: {}", selector.id());
                }
            }
        } else {
            if (BuiltInRegistries.BLOCK.containsKey(selector.id())) {
                // The selector is not a tag, let's just get the block
                final Block block = BuiltInRegistries.BLOCK.get(selector.id());
                blocks.add(block);
            } else if (isBundledSelector(selector.id())) {
                LOGGER.error("Failed to apply tag physics properties. Unknown block: {}", selector.id());
            } else {
                LOGGER.debug("Skipping physics properties of an absent optional mod block: {}", selector.id());
            }
        }

        for (final Block block : blocks) {
            final StateDefinition<Block, BlockState> stateDefinition = block.getStateDefinition();
            for (final BlockState state : stateDefinition.getPossibleStates()) {
                ((BlockStateExtension) state).sable$loadProperties(stateDefinition, definition);
            }
        }
    }

    /**
     * @return whether the selector belongs to a namespace Sable always ships (and therefore should be present)
     */
    private static boolean isBundledSelector(final net.minecraft.resources.ResourceLocation id) {
        final String namespace = id.getNamespace();
        return namespace.equals("minecraft") || namespace.equals("sable");
    }

    /**
     * Applies all registered physics definitions to blocks
     */
    public void applyAll() {
        for (final PhysicsBlockPropertiesDefinition definition : this.definitions) {
            applyToBlocks(definition);
        }
    }

    public Collection<PhysicsBlockPropertiesDefinition> getDefinitions() {
        return this.definitions;
    }

    public Set<ResourceLocation> getDefinitionIds() {
        return Set.copyOf(this.definitionIds);
    }
}
