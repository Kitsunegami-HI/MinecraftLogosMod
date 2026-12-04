package dev.logos.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;

/**
 * Layers a vein's look fills in any order and hands over lowest first (see VEIN_VFX.md). Without a shader pack the game
 * draws {@code out.order(n)} in order of n whenever it was submitted; with one, {@link ShaderPackOverlay} draws in the
 * order things were submitted and ignores n. A look that draws a deep blended body under each bolt or band it lays, one
 * after another, keeps them here and {@link #flush}es once at the end of its submit, so both ways look the same.
 * The pose must not change between {@link #add} and {@link #flush} (vein looks move it once, to the camera).
 */
public final class VeinLayers {
    private final List<List<Consumer<OrderedSubmitNodeCollector>>> layers = new ArrayList<>();

    /** Keeps {@code submit} for layer {@code n} (0 up), after whatever that layer already has. */
    public void add(int n, Consumer<OrderedSubmitNodeCollector> submit) {
        while (layers.size() <= n) layers.add(new ArrayList<>());
        layers.get(n).add(submit);
    }

    /** Keeps custom geometry for layer {@code n}. */
    public void add(int n, PoseStack pose, RenderType material, SubmitNodeCollector.CustomGeometryRenderer geometry) {
        add(n, o -> o.submitCustomGeometry(pose, material, geometry));
    }

    /** Hands every layer to {@code out.order(first + n)}, lowest first, and forgets them. */
    public void flush(SubmitNodeCollector out, int first) {
        for (int n = 0; n < layers.size(); n++) {
            List<Consumer<OrderedSubmitNodeCollector>> layer = layers.get(n);
            if (layer.isEmpty()) continue;
            OrderedSubmitNodeCollector o = out.order(first + n);
            for (Consumer<OrderedSubmitNodeCollector> s : layer) s.accept(o);
            layer.clear();
        }
    }
}
