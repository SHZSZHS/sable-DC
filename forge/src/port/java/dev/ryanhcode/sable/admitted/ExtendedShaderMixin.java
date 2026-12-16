package dev.ryanhcode.sable.mixin.compatibility.iris;

import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.shaders.Uniform;
import dev.ryanhcode.sable.compatibility.SableIrisProgramRecovery;
import dev.ryanhcode.sable.mixinterface.compatibility.iris.ExtendedShaderExtension;
import net.minecraft.client.renderer.ShaderInstance;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20C;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target-version adapter for the upstream Iris matrix bridge.
 *
 * <p>The string target keeps Oculus optional. 1.20.1 Oculus ships its
 * {@code ShaderInstance.apply()} override under the production SRG name, so
 * the cache-coherence injection deliberately targets that name without
 * remapping.</p>
 *
 * <p>Only the two {@link Uniform} handles are shadowed. The four scratch
 * buffers ({@code tempMatrix4f}, {@code tempMatrix3f}, {@code tempFloats},
 * {@code tempFloats2}) are <em>not</em> part of the contract: Oculus 1.8.0
 * happens to keep them, but the Emberlens 1.8.12 fork used by current packs
 * dropped them in favour of static caches. Shadowing them aborts the whole
 * mixin ("field tempMatrix4f was not located in the target class") and takes
 * the game down during shader initialisation, so this adapter owns its
 * scratch buffers via {@link #sable$ensureScratchBuffers()} instead.</p>
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ExtendedShader", remap = false)
public class ExtendedShaderMixin implements ExtendedShaderExtension {
    @Shadow
    @Final
    private Uniform modelViewInverse;

    @Shadow
    @Final
    private Uniform normalMatrix;

    @Unique
    private Matrix4f sable$tempMatrix4f;

    @Unique
    private Matrix3f sable$tempMatrix3f;

    @Unique
    private float[] sable$tempFloats;

    @Unique
    private float[] sable$tempFloats2;

    @Unique
    private void sable$ensureScratchBuffers() {
        if (this.sable$tempMatrix4f == null) {
            this.sable$tempMatrix4f = new Matrix4f();
            this.sable$tempMatrix3f = new Matrix3f();
            this.sable$tempFloats = new float[16];
            this.sable$tempFloats2 = new float[9];
        }
    }

    // require = 0: if a future Oculus/fork renames apply(), degrade to "no
    // extra cache-coherence" instead of failing mixin application and
    // crashing the game. The 1.8.0 and Emberlens 1.8.12 jars both have it.
    @Inject(method = "m_173363_", at = @At("HEAD"), remap = false, require = 0)
    private void sable$restoreProgramCacheCoherence(final CallbackInfo ci) {
        if (!SableIrisProgramRecovery.isEnabled()) {
            return;
        }

        final ShaderInstance shader = (ShaderInstance) (Object) this;
        final int expectedProgram = shader.getId();
        final int activeProgram = GL20C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        if (activeProgram == expectedProgram) {
            return;
        }

        // ExtendedShader and Oculus' GlStateManager mixin both cache program
        // state. A renderer that calls native glUseProgram directly can change
        // the real context without updating either cache. Use the canonical
        // path first so a non-stale Oculus cache is updated normally.
        ProgramManager.glUseProgram(expectedProgram);

        // Oculus 1.8.0 can cancel a canonical bind when its cached value
        // already equals the request. If the real state remains mismatched
        // after the canonical attempt, bypass the cached path once.
        if (GL20C.glGetInteger(GL20C.GL_CURRENT_PROGRAM) != expectedProgram) {
            GL20C.glUseProgram(expectedProgram);
        }
    }

    @Unique
    @Override
    public void sable$refreshModelMatrices() {
        final var modelView = ((ShaderInstance) (Object) this).MODEL_VIEW_MATRIX;

        if (modelView != null) {
            this.sable$ensureScratchBuffers();

            if (this.modelViewInverse != null) {
                this.modelViewInverse.set(this.sable$tempMatrix4f.set(modelView.getFloatBuffer()).invert().get(this.sable$tempFloats));
                this.modelViewInverse.upload();
            }

            if (this.normalMatrix != null) {
                this.normalMatrix.set(this.sable$tempMatrix3f.set(this.sable$tempMatrix4f.set(modelView.getFloatBuffer())).invert().transpose().get(this.sable$tempFloats2));
                this.normalMatrix.upload();
            }
        }
    }
}
