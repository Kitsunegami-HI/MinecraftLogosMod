package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Light particles a vein's look keeps and draws itself (see VEIN_VFX.md): embers, sparks, mist, leaves, motes, flames
 * from a flipbook. Each is laid once with where it starts, how it moves and how it changes over its life, and drawn
 * from that alone, so it needs no ticking and stays put while the clock is stopped for a screenshot. One list draws in
 * one material; {@link #frames} makes its texture a flipbook.
 */
public final class VeinMotes {
    /**
     * One mote: from {@code at}, moving {@code vel} a tick, kept {@code drag} of its speed each tick, pulled
     * {@code accel} a tick each tick; {@code life} ticks from {@code born}. Set the rest with the chained setters.
     */
    public static final class Mote {
        final Vec3 at;
        final long born;
        final int life;
        Vec3 vel = Vec3.ZERO, accel = Vec3.ZERO;
        float drag = 1, size = .2f, endSize = -1, roll, spin, alpha = 1, fadeIn = .15f, fadeOut = .5f, streak;
        int color = 0xFFFFFF, endColor = -1, frame = -1;
        Vec3 flatA, flatB;

        Mote(Vec3 at, long born, int life) {
            this.at = at;
            this.born = born;
            this.life = Math.max(1, life);
        }

        public Mote vel(Vec3 v) { vel = v; return this; }

        public Mote accel(Vec3 a) { accel = a; return this; }

        /** The share of its speed it keeps each tick (1 none lost). */
        public Mote drag(float keep) { drag = keep; return this; }

        /** Half size at birth, and at death (it eases between). */
        public Mote size(float from, float to) { size = from; endSize = to; return this; }

        public Mote size(float s) { size = s; endSize = s; return this; }

        /** Turned {@code roll} at birth, turning {@code spin} more a tick. */
        public Mote roll(float roll, float spin) { this.roll = roll; this.spin = spin; return this; }

        /** RGB at birth and at death (it fades between). */
        public Mote color(int from, int to) { color = from; endColor = to; return this; }

        public Mote color(int rgb) { color = rgb; endColor = rgb; return this; }

        /** How opaque at its fullest. */
        public Mote alpha(float a) { alpha = a; return this; }

        /** It fades in over the first {@code in} share of its life and out from {@code out} on. */
        public Mote fade(float in, float out) { fadeIn = in; fadeOut = out; return this; }

        /** Drawn as a streak along its motion, {@code ticks} of it long, instead of a turned sprite. */
        public Mote streak(float ticks) { streak = ticks; return this; }

        /** One fixed flipbook frame, instead of playing through them over its life. */
        public Mote frame(int k) { frame = k; return this; }

        /** Lying in the plane of the unit vectors {@code a} and {@code b} (on a surface, say) instead of facing the camera. */
        public Mote flat(Vec3 a, Vec3 b) { flatA = a; flatB = b; return this; }

        /** How far through its life it is at {@code now}, 0 to 1. */
        public float k(double now) { return (float) Mth.clamp((now - born) / life, 0, 1); }

        /** Where it is at {@code now}. */
        public Vec3 pos(double now) {
            double t = Math.max(0, now - born);
            double moved = drag >= .9999f ? t : (1 - Math.pow(drag, t)) / (1 - drag);
            return at.add(vel.scale(moved)).add(accel.scale(t * t / 2));
        }

        /** Its motion a tick at {@code now}. */
        public Vec3 velocity(double now) {
            double t = Math.max(0, now - born);
            return vel.scale(drag >= .9999f ? 1 : Math.pow(drag, t)).add(accel.scale(t));
        }
    }

    private final int max;
    private final List<Mote> motes = new ArrayList<>();
    private int cols = 1, rows = 1;

    /** Keeping at most {@code max} motes at once; one laid when it is full takes the place of the one nearest its end. */
    public VeinMotes(int max) {
        this.max = max;
    }

    /** Its texture is a flipbook of {@code cols} × {@code rows} frames, left to right, top to bottom. */
    public VeinMotes frames(int cols, int rows) {
        this.cols = cols;
        this.rows = rows;
        return this;
    }

    /**
     * Lays a mote at {@code at} for {@code life} ticks from {@code now}. When the list is full it takes the place of the
     * mote furthest through its life (so a burst at the end of a long vein still shows); if none has begun yet, it is set
     * up but not kept. Check {@link #full} first for motes that may as well be skipped.
     */
    public Mote add(Vec3 at, long now, int life) {
        Mote m = new Mote(at, now, life);
        if (motes.size() < max) {
            motes.add(m);
            return m;
        }
        int oldest = -1;
        float most = 0;
        for (int i = 0; i < motes.size(); i++) {
            Mote o = motes.get(i);
            float k = (now - o.born) / (float) o.life;
            if (k > most) {
                most = k;
                oldest = i;
            }
        }
        if (oldest >= 0) motes.set(oldest, m);
        return m;
    }

    public boolean isEmpty() { return motes.isEmpty(); }

    public int size() { return motes.size(); }

    public boolean full() { return motes.size() >= max; }

    /** Drops the motes that have played out by {@code now}. */
    public void prune(long now) {
        motes.removeIf(m -> now - m.born >= m.life);
    }

    /**
     * Draws every mote in {@code material}; {@code pose} is already moved so that it takes world positions. {@code out}
     * may be a layer ({@code out.order(n)}), to keep additive motes over a blended body drawn in an earlier one.
     */
    public void submit(PoseStack pose, OrderedSubmitNodeCollector out, RenderType material, VfxParts.View view, double now) {
        if (motes.isEmpty()) return;
        out.submitCustomGeometry(pose, material, (p, buf) -> {
            for (Mote m : motes) draw(p, buf, view, m, now);
        });
    }

    private void draw(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Mote m, double now) {
        if (now < m.born) return;
        float k = m.k(now);
        if (k >= 1) return;
        Vec3 c = m.pos(now);
        float a = m.alpha * VfxParts.smooth(0, Math.max(1e-3f, m.fadeIn), k) * (1 - VfxParts.smooth(m.fadeOut, 1, k))
                * (m.flatA == null ? VfxParts.fade(view.cam(), c, .4, 1.2) : 1);
        if (a <= .003f) return;
        float size = m.endSize < 0 ? m.size : Mth.lerp(VfxParts.smooth(0, 1, k), m.size, m.endSize);
        int rgb = m.endColor < 0 ? m.color : VfxParts.lerpColor(m.color, m.endColor, k);
        int color = VfxParts.argb(a, rgb);
        int frames = cols * rows, f = m.frame >= 0 ? m.frame % frames : Math.min(frames - 1, (int) (k * frames));
        float u0 = (f % cols) / (float) cols, v0 = (f / cols) / (float) rows, u1 = u0 + 1f / cols, v1 = v0 + 1f / rows;
        float roll = m.roll + m.spin * (float) (now - m.born);
        if (m.streak > 0) {
            Vec3 v = m.velocity(now);
            VfxParts.streak(pose, buf, view, c.subtract(v.scale(m.streak)), c, size * 2, u0, v0, u1, v1, color);
        } else if (m.flatA != null) {
            float cos = Mth.cos(roll) * size, sin = Mth.sin(roll) * size;
            Vec3 a1 = m.flatA.scale(cos).add(m.flatB.scale(sin)), b1 = m.flatB.scale(cos).subtract(m.flatA.scale(sin));
            VfxParts.vertex(pose, buf, c.subtract(a1).add(b1), u0, v0, color);
            VfxParts.vertex(pose, buf, c.subtract(a1).subtract(b1), u0, v1, color);
            VfxParts.vertex(pose, buf, c.add(a1).subtract(b1), u1, v1, color);
            VfxParts.vertex(pose, buf, c.add(a1).add(b1), u1, v0, color);
        } else {
            VfxParts.sprite(pose, buf, view, c, size, size, roll, u0, v0, u1, v1, color);
        }
    }
}
