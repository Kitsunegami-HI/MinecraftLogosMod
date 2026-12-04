package dev.logos.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What both lightning vein looks (see VEIN_VFX.md) share, in the lightning family's language (the ray, the wrap, the
 * field) and its existing textures: the palette; jagged bolts that take a new shape every tick, each drawn as a
 * saturated blue stroke under a blue glow and a white-hot core, so they read against sunlit stone as well as by night;
 * the crackling spark a head rides as (short bolts lashing out of a white flare, with Piloto's electricity flipbook
 * popping round it, as on {@code EnchantedGround_Shock}); the sparks it spits; and the shock where a head stops on
 * something, a flash and the {@code AnimeShock} flipbook with bolts running out over the surface. The blended strokes
 * go into the first of {@link VfxParts#layered}'s layers and the glow into the second, so the glow is always drawn
 * over them.
 */
abstract class LightningVeinVisual implements VeinVisual {
    /** The lightning ray's and wrap's palette: the saturated stroke, the bolt's blue, the deep glow, the pale arc, the hot core. */
    static final int STROKE = 0x4A9BFF, BOLT = 0x7CC4FF, DEEP = 0x2F78FF, PALE = 0xBCEBFF, HOT = 0xE4F5FF;
    static final RenderType LINE = VfxParts.add("lightning_ray/line"), LINE_BODY = VfxParts.blend("lightning_ray/line"),
            GLOW = VfxParts.add("lightning_ray/glow"), GLOW_BODY = VfxParts.blend("lightning_ray/glow"),
            FLARE = VfxParts.add("lightning_ray/flare"), SHOCK = VfxParts.add("lightning_ray/shock"),
            ARCS = VfxParts.add("lightning_impact/arcs"), ARCS_BODY = VfxParts.blend("lightning_impact/arcs"), SPARK = VfxParts.add("lightning/spark"),
            ELECTRIC = VfxParts.add("lightning_ray/electric"), ELECTRIC_BODY = VfxParts.blend("lightning_ray/electric");
    /** Ticks the shock where a head stops on something plays. */
    private static final float BURST = 9;

    /** One bolt as drawn this frame: its joints, its widest, its alpha, and whether it thins to both ends (an arc) or toward its last joint. */
    record Bolt(Vec3[] pts, float width, float alpha, boolean arc) {}

    protected final long seed = RandomSource.create().nextLong();
    protected final VeinMotes sparks = new VeinMotes(48);
    /** The tick the head stopped on something, for the shock; -1 if it has not. */
    private long struckAt = -1;

    /** How big the head's spark is for a vein this wide and high. */
    static float size(LiveVein vein) {
        return Mth.clamp(.5f * Mth.sqrt(vein.width() * vein.height()), .22f, 1.6f);
    }

    // ---- ticking -------------------------------------------------------------------------------

    /** {@code count} sparks spat out of the surface facing {@code n} at {@code at}, thrown back along {@code back} a little. */
    protected void spit(Vec3 at, Vec3 n, Vec3 back, RandomSource r, long now, int count, float scale) {
        for (int k = 0; k < count; k++) {
            Vec3 v = n.scale(.06 + .12 * r.nextDouble()).add(back.scale(.05 * r.nextDouble()))
                    .add(r.nextGaussian() * .08, r.nextGaussian() * .08, r.nextGaussian() * .08);
            sparks.add(at, now, 6 + r.nextInt(8)).vel(v.scale(scale)).drag(.86f).accel(new Vec3(0, -.022, 0))
                    .size(.035f * scale, .012f * scale).color(HOT, STROKE).streak(1.6f).fade(0, .35f);
        }
    }

    /** The tick after the head stopped on something: the shock goes off. */
    protected void struck(Level level, LiveVein vein, RandomSource r, long now) {
        struckAt = now;
        Vec3 n = vein.normal(), at = vein.pos().add(n.scale(size(vein) * .5));
        spit(at, n, Vec3.ZERO, r, now, 14, 1.3f);
        LogosFx.accents(level, Element.LIGHTNING, at, 8, vein.width() / 2, 0.08);
    }

    /** Whether the shock is still playing. */
    protected boolean shocking(long now) {
        return struckAt >= 0 && now - struckAt < BURST;
    }

    // ---- drawing -------------------------------------------------------------------------------

    /** Bolts drawn in the layers: the blue stroke under, then the glow and the white-hot core over it. */
    static void bolts(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, List<Bolt> bolts) {
        if (bolts.isEmpty()) return;
        layers.apply(0).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> {
            for (Bolt b : bolts) ribbon(p, buf, view, b, b.width() * .7f, b.alpha() * .95f, STROKE);
        });
        layers.apply(1).submitCustomGeometry(pose, LINE, (p, buf) -> {
            for (Bolt b : bolts) {
                ribbon(p, buf, view, b, b.width(), b.alpha() * .55f, BOLT);
                ribbon(p, buf, view, b, b.width() * .3f, b.alpha(), HOT);
            }
        });
    }

    /**
     * A camera-facing strip {@code w} wide along a bolt (the line texture's soft profile across it), each joint's side
     * shared by the segments meeting there; an arc thins to both ends, a bolt thins and fades toward its last joint.
     */
    static void ribbon(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Bolt b, float w, float alpha, int rgb) {
        Vec3[] pts = b.pts();
        int n = pts.length - 1;
        if (n < 1 || alpha <= .01f) return;
        Vec3 prevL = null, prevR = null;
        int prevC = 0;
        float prevU = 0;
        for (int i = 0; i <= n; i++) {
            Vec3 at = pts[i];
            Vec3 across = pts[Math.min(n, i + 1)].subtract(pts[Math.max(0, i - 1)]).cross(view.cam().subtract(at));
            if (across.lengthSqr() < 1e-12) continue;
            float s = i / (float) n;
            float thin = b.arc() ? .4f + .6f * Mth.sin(Mth.PI * s) : 1 - .7f * s;
            across = across.normalize().scale(w * .5f * thin);
            int c = VfxParts.argb(alpha * (b.arc() ? 1 : 1 - .55f * s * s) * VfxParts.fade(view.cam(), at, .5, 1.6), rgb);
            Vec3 l = at.add(across), r = at.subtract(across);
            float u = i * .25f;
            if (prevL != null) {
                VfxParts.vertex(pose, buf, prevL, prevU, 0, prevC);
                VfxParts.vertex(pose, buf, prevR, prevU, 1, prevC);
                VfxParts.vertex(pose, buf, r, u, 1, c);
                VfxParts.vertex(pose, buf, l, u, 0, c);
            }
            prevL = l;
            prevR = r;
            prevC = c;
            prevU = u;
        }
    }

    /**
     * The spark the head rides as, at {@code at} on the surface facing {@code n}: four short bolts lashing out of a
     * white-hot flare in a deep blue halo, and small crackles popping round it, all somewhere new every tick; it lights
     * the surface under it. The sprites are drawn a little toward the camera so a wall it runs into does not cut them.
     */
    void head(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, Vec3 at, Vec3 n, float size, double now, float alpha) {
        // The sprites a little higher than the heart, so the surface does not cut the halo's lower edge.
        Vec3 heart = at.add(n.scale(size * .5)), c = toward(view, at.add(n.scale(size * .75)), size * 1.6);
        float a = alpha * VfxParts.fade(view.cam(), c, .6, 1.8);
        if (a <= .01f) return;
        long beat = (long) Math.floor(now);
        float flicker = .8f + .2f * (float) unit(seed, 41, beat);
        Vec3[] ab = basis(n);
        List<Bolt> lashes = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            Vec3 out = new Vec3(unit(seed, 60 + i, beat) * 2 - 1, unit(seed, 64 + i, beat) * 2 - 1, unit(seed, 68 + i, beat) * 2 - 1);
            if (out.lengthSqr() < 1e-4) continue;
            out = out.normalize();
            // Out of the surface, never into it.
            if (out.dot(n) < 0) out = out.subtract(n.scale(1.6 * out.dot(n))).normalize();
            double len = size * (.8 + .7 * unit(seed, 72 + i, beat));
            Vec3 up = Math.abs(out.dot(n)) < .9 ? n : ab[0];
            lashes.add(new Bolt(bolt(seed ^ beat * 0x5851F42DL ^ i * 0x9E3779B9L, heart, heart.add(out.scale(len)), up, .2 * len, .08 * len, 6),
                    .22f * size, a, false));
        }
        bolts(pose, layers, view, lashes);
        // Three small crackles popping round it, somewhere new every tick (EnchantedGround's electricity flipbook).
        Vec3[] pops = new Vec3[3];
        for (int i = 0; i < 3; i++) {
            double turn = Mth.TWO_PI * unit(seed, 44 + i, beat), out = size * (.5 + .5 * unit(seed, 47 + i, beat));
            pops[i] = c.add(ab[0].scale(Math.cos(turn) * out)).add(ab[1].scale(Math.sin(turn) * out)).add(n.scale((unit(seed, 50 + i, beat) - .4) * size));
        }
        layers.apply(0).submitCustomGeometry(pose, GLOW_BODY, (p, buf) -> {
            VfxParts.sprite(p, buf, view, c, size * 1.25f, 0, VfxParts.argb(a * .32f, DEEP));
            VfxParts.flat(p, buf, at.add(n.scale(.02)), ab[0], ab[1], size * 2.4f, 0, VfxParts.argb(a * .3f, DEEP));
        });
        layers.apply(0).submitCustomGeometry(pose, ELECTRIC_BODY, (p, buf) -> {
            for (int i = 0; i < 3; i++) electric(p, buf, view, pops[i], size * .5f, beat, i, VfxParts.argb(a * .8f, STROKE));
        });
        layers.apply(1).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            VfxParts.flat(p, buf, at.add(n.scale(.03)), ab[0], ab[1], size * 2.6f, 0, VfxParts.argb(a * .6f * flicker, BOLT));
            VfxParts.sprite(p, buf, view, c, size * 1.05f, 0, VfxParts.argb(a * .55f * flicker, BOLT));
        });
        layers.apply(1).submitCustomGeometry(pose, ELECTRIC, (p, buf) -> {
            for (int i = 0; i < 3; i++) electric(p, buf, view, pops[i], size * .48f, beat, i, VfxParts.argb(a, PALE));
        });
        layers.apply(1).submitCustomGeometry(pose, FLARE, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, size * .65f * flicker, 0, VfxParts.argb(a, HOT)));
    }

    /** One of the electricity flipbook's strong frames (the first six of its 4×2), facing the camera, picked and turned anew every tick. */
    private void electric(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Vec3 c, float r, long beat, int i, int color) {
        int f = (int) (unit(seed, 54 + i, beat) * 6);
        float u0 = (f % 4) / 4f, v0 = (f / 4) / 2f;
        VfxParts.sprite(pose, buf, view, c, r, r, (float) (unit(seed, 57 + i, beat) * Mth.TWO_PI), u0, v0, u0 + .25f, v0 + .5f, color);
    }

    /**
     * The shock where the head stopped on something, {@code BURST} ticks: a flash and the shock flipbook playing
     * through, and six bolts running out over the surface from the spot, taking a new shape every tick.
     */
    void burst(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, LiveVein vein, double now) {
        if (struckAt < 0) return;
        double age = now - struckAt;
        if (age < 0 || age >= BURST) return;
        float k = (float) (age / BURST), w = Math.max(.5f, vein.width());
        long beat = (long) Math.floor(now);
        // The sprites held up off the surface and toward the camera, so neither the surface nor a wall cuts them.
        Vec3 n = vein.normal(), at = vein.pos(), c = toward(view, at.add(n.scale(size(vein) * .5 + .35 * w)), w * 2.2);
        Vec3[] ab = basis(n);
        List<Bolt> bolts = new ArrayList<>(6);
        for (int i = 0; i < 6; i++) {
            double turn = Mth.TWO_PI * (i + .6 * unit(seed, 61, i)) / 6;
            Vec3 out = ab[0].scale(Math.cos(turn)).add(ab[1].scale(Math.sin(turn)));
            double len = w * (.9 + .9 * unit(seed, 62, i)) * (.45 + .55 * Math.min(1, age / 1.5));
            Vec3 from = at.add(n.scale(.08)), to = at.add(out.scale(len)).add(n.scale(.02));
            bolts.add(new Bolt(bolt(seed ^ beat * 0x5851F42DL ^ i, from, to, n, .1 * len, .15 * len, 9), .16f * w,
                    .95f * (1 - VfxParts.smooth(.35f, 1, k)), false));
        }
        bolts(pose, layers, view, bolts);
        float flash = 1 - VfxParts.smooth(0, .45f, k);
        int frame = Math.min(15, 2 + (int) (age * 14 / BURST));
        layers.apply(0).submitCustomGeometry(pose, GLOW_BODY, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, w * .9f * (.7f + .5f * k), 0, VfxParts.argb(.4f * (1 - k), DEEP)));
        layers.apply(1).submitCustomGeometry(pose, SHOCK, (p, buf) ->
                frame(p, buf, view, c, w * .95f, (float) (unit(seed, 63, 0) * Mth.TWO_PI), frame, VfxParts.argb(1 - VfxParts.smooth(.5f, 1, k), PALE)));
        layers.apply(1).submitCustomGeometry(pose, FLARE, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, w * .85f * (.5f + .5f * flash), 0, VfxParts.argb(flash, HOT)));
        layers.apply(1).submitCustomGeometry(pose, GLOW, (p, buf) ->
                VfxParts.flat(p, buf, at.add(n.scale(.03)), ab[0], ab[1], w * 2.4f, 0, VfxParts.argb(.7f * (1 - k), BOLT)));
    }

    /**
     * {@code c} moved {@code by} toward the camera: a camera-facing sprite there is not cut off by a wall or the
     * ground it stands against.
     */
    static Vec3 toward(VfxParts.View view, Vec3 c, double by) {
        Vec3 d = view.cam().subtract(c);
        double len = d.length();
        return len < 1e-4 ? c : c.add(d.scale(Math.min(by, len * .5) / len));
    }

    /** Frame {@code frame} of the shock's 4×4 flipbook, facing the camera. */
    static void frame(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Vec3 c, float r, float roll, int frame, int color) {
        float u0 = (frame % 4) / 4f, v0 = (frame / 4) / 4f;
        VfxParts.sprite(pose, buf, view, c, r, r, roll, u0, v0, u0 + .25f, v0 + .25f, color);
    }

    /** Frame {@code frame} of a {@code cols}×{@code rows} flipbook lying in the plane of {@code a} and {@code b}, half size {@code r}, turned by {@code turn}. */
    static void flatFrame(PoseStack.Pose pose, VertexConsumer buf, Vec3 c, Vec3 a, Vec3 b, float r, float turn, int frame, int cols, int rows, int color) {
        float cos = Mth.cos(turn) * r, sin = Mth.sin(turn) * r;
        Vec3 x = a.scale(cos).add(b.scale(sin)), y = b.scale(cos).subtract(a.scale(sin));
        float u0 = (frame % cols) / (float) cols, v0 = (frame / cols % rows) / (float) rows, u1 = u0 + 1f / cols, v1 = v0 + 1f / rows;
        VfxParts.vertex(pose, buf, c.subtract(x).add(y), u0, v0, color);
        VfxParts.vertex(pose, buf, c.subtract(x).subtract(y), u0, v1, color);
        VfxParts.vertex(pose, buf, c.add(x).subtract(y), u1, v1, color);
        VfxParts.vertex(pose, buf, c.add(x).add(y), u1, v0, color);
    }

    /**
     * How much shows of what was laid {@code along} blocks from where the head set out: it comes in over the first
     * block, so the many heads of a ring do not pile their blue up where they all start.
     */
    static float starts(float along) {
        return VfxParts.smooth(.1f, 1.1f, along);
    }

    // ---- geometry ------------------------------------------------------------------------------

    /**
     * A jagged line of {@code n} segments from {@code a} to {@code b}, pinned at both ends, bowed out along the unit
     * {@code up} by {@code bow}, each joint pushed off by up to {@code amp} on a slow wander plus a zig-zag.
     */
    static Vec3[] bolt(long seed, Vec3 a, Vec3 b, Vec3 up, double amp, double bow, int n) {
        Vec3 d = b.subtract(a), side = d.cross(up);
        side = side.lengthSqr() < 1e-10 ? Vec3.ZERO : side.normalize();
        double len = d.length();
        Vec3[] pts = new Vec3[n + 1];
        for (int i = 0; i <= n; i++) {
            double s = (double) i / n, env = Math.sin(Math.PI * s);
            double x = (wander(seed, 1, s * len / 1.2) * .6 + (unit(seed, 11, i) * 2 - 1) * .5) * amp;
            double y = (wander(seed, 2, s * len / 1.2) * .5 + (unit(seed, 12, i) * 2 - 1) * .4) * amp;
            pts[i] = a.add(d.scale(s)).add(up.scale(bow * env + y * env)).add(side.scale(x * Math.sqrt(env)));
        }
        pts[0] = a;
        pts[n] = b;
        return pts;
    }

    /** Two unit vectors lying in the surface facing {@code n}, square to each other. */
    static Vec3[] basis(Vec3 n) {
        Vec3 a = Math.abs(n.y) < .9 ? new Vec3(0, 1, 0).cross(n).normalize() : new Vec3(1, 0, 0);
        return new Vec3[] {a, n.cross(a)};
    }

    /** A hash of three numbers, in [0, 1) (as the lightning ray's). */
    static double unit(long seed, long a, long b) {
        long h = seed ^ a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return (h >>> 11) * 0x1.0p-53;
    }

    /** Smooth value noise in [-1, 1] (as the lightning ray's). */
    static double wander(long seed, long channel, double x) {
        long i = (long) Math.floor(x);
        double f = x - i, s = f * f * (3 - 2 * f);
        double a = unit(seed, channel * 1000 + 17, i), b = unit(seed, channel * 1000 + 17, i + 1);
        return (a + (b - a) * s) * 2 - 1;
    }
}
