package dev.logos.client;

import java.util.Optional;
import java.util.OptionalInt;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.logos.LogosConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Spell radiance alone, depth-tested against the finished world. RGB is emitted light, alpha is
 * extinction, so a black eclipse, a translucent shard and a purely additive filament can share a batch.
 * Drawing without bloom uses exactly the same premultiplied blend, directly on the main target.
 */
final class SpellBloom {
    private static final RenderPipeline DOWN = pass("spell_down").build();
    private static final RenderPipeline MIX = pass("spell_mix")
            .withSampler("NearLight").withSampler("MidLight").withSampler("FarLight")
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA),
                    ColorTargetState.WRITE_COLOR)).build();
    private static final RenderTarget[] LEVELS = new RenderTarget[5];
    private static int unused;

    private SpellBloom() {}

    private static RenderPipeline.Builder pass(String name) {
        return RenderPipeline.builder().withLocation(Identifier.fromNamespaceAndPath("logos", "pipeline/" + name))
                .withVertexShader("core/screenquad").withFragmentShader(Identifier.fromNamespaceAndPath("logos", "core/" + name))
                .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
                .withDepthStencilState(Optional.empty()).withCull(false).withSampler("Source");
    }

    static void idle() {
        if (LEVELS[0] != null && ++unused > 120) release();
    }

    static void release() {
        for (int i = 0; i < LEVELS.length; i++) {
            if (LEVELS[i] != null) LEVELS[i].destroyBuffers();
            LEVELS[i] = null;
        }
    }

    static void draw(Runnable geometry) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (!LogosConfig.FX_BLOOM.get() || RenderSystem.outputColorTextureOverride != null
                || RenderSystem.outputDepthTextureOverride != null || main.width < 2 || main.height < 2) {
            idle();
            geometry.run();
            return;
        }
        unused = 0;
        for (int i = 0; i < LEVELS.length; i++) {
            int w = Math.max(1, main.width >> i), h = Math.max(1, main.height >> i);
            if (LEVELS[i] == null) LEVELS[i] = new TextureTarget("Logos light " + i, w, h, false);
            else if (LEVELS[i].width != w || LEVELS[i].height != h) LEVELS[i].resize(w, h);
        }

        // Leave depth attached to the world. No depth copy, framebuffer readback or feedback loop.
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorTexture(LEVELS[0].getColorTexture(), 0);
        RenderSystem.outputColorTextureOverride = LEVELS[0].getColorTextureView();
        try {
            geometry.run();
        } finally {
            RenderSystem.outputColorTextureOverride = null;
        }

        var linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        for (int i = 1; i < LEVELS.length; i++) {
            try (var pass = encoder.createRenderPass(() -> "Logos diffuse", LEVELS[i].getColorTextureView(), OptionalInt.empty())) {
                pass.setPipeline(DOWN);
                pass.bindTexture("Source", LEVELS[i - 1].getColorTextureView(), linear);
                pass.draw(0, 3);
            }
        }
        try (var pass = encoder.createRenderPass(() -> "Logos light", main.getColorTextureView(), OptionalInt.empty())) {
            pass.setPipeline(MIX);
            pass.bindTexture("Source", LEVELS[0].getColorTextureView(), linear);
            pass.bindTexture("NearLight", LEVELS[2].getColorTextureView(), linear);
            pass.bindTexture("MidLight", LEVELS[3].getColorTextureView(), linear);
            pass.bindTexture("FarLight", LEVELS[4].getColorTextureView(), linear);
            pass.draw(0, 3);
        }
    }
}
