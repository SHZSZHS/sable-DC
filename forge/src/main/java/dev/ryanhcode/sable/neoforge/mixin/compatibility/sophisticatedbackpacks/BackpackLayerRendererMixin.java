package dev.ryanhcode.sable.neoforge.mixin.compatibility.sophisticatedbackpacks;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sophisticated Backpacks stores the {@link ItemRenderer} in a static field that
 * is only assigned by its layer constructor. If the resource-reload sequence
 * leaves that field null, rendering any visible backpack throws out of the
 * render thread (for example when Curios renders the inventory player preview).
 *
 * Re-acquire the renderer from the client before the backpack is drawn. If even
 * Minecraft has no renderer yet, skip that one frame instead of crashing.
 */
@Mixin(targets = "net.p3pp3rf1y.sophisticatedbackpacks.client.render.BackpackLayerRenderer", remap = false)
public abstract class BackpackLayerRendererMixin {
    @Shadow
    private static ItemRenderer itemRenderer;

    @Inject(method = "renderBackpack", at = @At("HEAD"), cancellable = true, remap = false)
    private static void sable$repairMissingItemRenderer(final CallbackInfo ci) {
        if (itemRenderer != null) {
            return;
        }

        final Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null) {
            ci.cancel();
            return;
        }

        itemRenderer = minecraft.getItemRenderer();
        if (itemRenderer == null) {
            ci.cancel();
        }
    }
}
