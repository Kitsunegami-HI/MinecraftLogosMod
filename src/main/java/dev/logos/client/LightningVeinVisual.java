package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What both lightning vein looks (see VEIN_VFX.md) share, in the lightning family's language (the ray, the wrap, the
 * field) and its existing textures. The palette is a saturated electric blue with violet in the outer glow and white-hot
 * cores, never a washed-out cyan: every bright thing has a deep blue blended body drawn under it (an earlier
 * {@code out.order(n)}) so it reads on sunlit stone, and the additive light over it carries it by night. Shared parts:
 * thick jagged bolts that take a new shape every tick (a deep blue body, a wide blue or violet halo, a blue stroke, a
 * white core), strobing like real lightning; flashes of light where they strike the surface; bands of light laid
 * along where a head crawled; the crackling spark a head rides as (after Piloto's {@code EnchantedGround_Shock}); the
 * spark streaks it sprays; and the shock where a head stops on something, after Piloto's {@code Impact_Shock}.
 */
abstract class LightningVeinVisual implements VeinVisual {
    /**
     * The palette: the deep blue drawn blended under everything, the electric blue of the glow, the sky blue of the
     * strokes, the violet accents, a pale blue, the white-hot cores, and the indigo a burnt streak cools to.
     */
    static final int DEEP = 0x1C46E0, ELECTRIC = 0x2F7BFF, SKY = 0x4AA8FF, VIOLET = 0x8A6CFF, PALE = 0xBCE0FF, HOT = 0xF4F9FF,
            INDIGO = 0x3326B0;
    static final RenderType LINE = VfxParts.add("lightning_ray/line"), LINE_BODY = VfxParts.blend("lightning_ray/line"),
            GLOW = VfxParts.add("lightning_impact/glow"), GLOW_BODY = VfxParts.blend("lightning_impact/glow"),
            FLARE = VfxParts.add("lightning_ray/flare"), SHOCK = VfxParts.add("lightning_ray/shock"),
            SHOCK_BODY = VfxParts.blend("lightning_ray/shock"), RAYS = VfxParts.add("lightning_beam/rays"),
            ARCS = VfxParts.add("lightning_impact/arcs"), ARCS_BODY = VfxParts.blend("lightning_impact/arcs"),
            STREAK = VfxParts.add("lightning_impact/spark"), POPS = VfxParts.add("lightning_ray/electric"),
            POPS_BODY = VfxParts.blend("lightning_ray/electric"), WEB = VfxParts.add("arcane_ray/electric"),
            CLOUD_BODY = VfxParts.blend("charge_aura/noise_cloudy");
    /**
     * The {@code out.order(n)} batches, drawn one after the other (why, see {@link VfxParts#layered}; within one batch
     * the blended materials draw in no set order, so each that must lie over another takes a later one): the light
     * cast on the surface (blended), the bodies lying on it, the glows standing off it, the bodies standing off it, the
     * streaks over those, the added light, and the sparks.
     */
    static final int SHINE = 1, GROUND = 2, HALO = 3, AIR = 4, SHEEN = 5, LIGHT = 6, MOTES = 7;
    /** Ticks the shock where a head stops on something plays. */
    private static final float BURST = 10;

    /**
     * One bolt as drawn this frame: its joints, its core's width, its alpha, whether it thins to both ends (an arc) or
     * toward its last joint, and its halo's colour.
     */
    record Bolt(Vec3[] pts, float width, float alpha, boolean arc, int halo) {}

    /** A flash of light where a bolt strikes the surface facing {@code n}: {@code r} across, with light rays if {@code rays}. */
    record Flash(Vec3 at, Vec3 n, float r, float alpha, boolean rays) {}

    protected final long seed = RandomSource.create().nextLong();
    protected final VeinMotes sparks = new VeinMotes(64);
    /** The tick the head stopped on something, for the shock; -1 if it has not. */
    private long struckAt = -1;

    /** How big the head's spark is for a vein this wide and high. */
    static float size(LiveVein vein) {
        return Mth.clamp(.55f * Mth.sqrt(vein.width() * vein.height()), .25f, 1.7f);
    }

    /**
     * How bright the lightning is on tick {@code beat}: it never burns steadily but flickers from tick to tick, and
     * now and then flares up.
     */
    static float strobe(long seed, long beat) {
        return unit(seed, 90, beat) < .2 ? 1.3f : .7f + .3f * (float) unit(seed, 91, beat);
    }

    // ---- ticking -------------------------------------------------------------------------------

    /** {@code count} spark streaks spat out of the surface facing {@code n} at {@code at}, thrown along {@code push} a little. */
    protected void spit(Vec3 at, Vec3 n, Vec3 push, RandomSource r, long now, int count, float scale) {
        for (int k = 0; k < count; k++) {
            Vec3 v = n.scale(.08 + .14 * r.nextDouble()).add(push.scale(.4 + .6 * r.nextDouble()))
                    .add(r.nextGaussian() * .1, r.nextGaussian() * .1, r.nextGaussian() * .1);
            sparks.add(at, now, 5 + r.nextInt(7)).vel(v.scale(scale)).drag(.84f).accel(new Vec3(0, -.03, 0))
                    .size(.05f * scale, .02f * scale).color(HOT, SKY).streak(1.7f).fade(0, .35f);
        }
    }

    /** The tick after the head stopped on something: the shock goes off. */
    protected void struck(Level level, LiveVein vein, RandomSource r, long now) {
        struckAt = now;
        Vec3 n = vein.normal(), at = vein.pos().add(n.scale(size(vein) * .5));
        spit(at, n, Vec3.ZERO, r, now, 18, 1.4f);
        LogosFx.accents(level, Element.LIGHTNING, at, 8, vein.width() / 2, 0.08);
    }

    /** Whether the shock is still playing. */
    protected boolean shocking(long now) {
        return struckAt >= 0 && now - struckAt < BURST;
    }

    // ---- drawing -------------------------------------------------------------------------------

    /**
     * Bolts. First, blended, a wide glow in the bolt's own colour and a deep blue body inside it: they carry its
     * colour against sunlit stone and a pale sky, where added light alone washes out to white. Then, added over them, a
     * faint halo for the night, a blue stroke and a white-hot core.
     */
    static void bolts(PoseStack pose, SubmitNodeCollector out, VfxParts.View view, List<Bolt> bolts) {
        if (bolts.isEmpty()) return;
        out.order(HALO).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> {
            for (Bolt b : bolts) ribbon(p, buf, view, b, b.width() * 9, b.alpha() * .42f, b.halo());
        });
        out.order(AIR).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> {
            for (Bolt b : bolts) ribbon(p, buf, view, b, b.width() * 4, b.alpha() * .95f, DEEP);
        });
        out.order(LIGHT).submitCustomGeometry(pose, LINE, (p, buf) -> {
            for (Bolt b : bolts) {
                ribbon(p, buf, view, b, b.width() * 9, b.alpha() * .2f, b.halo());
                ribbon(p, buf, view, b, b.width() * 3, b.alpha() * .8f, ELECTRIC);
                ribbon(p, buf, view, b, b.width() * 1.7f, b.alpha(), HOT);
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
            float thin = b.arc() ? .45f + .55f * Mth.sin(Mth.PI * s) : 1 - .6f * s;
            across = across.normalize().scale(w * .5f * thin);
            int c = VfxParts.argb(alpha * (b.arc() ? 1 : 1 - .5f * s * s) * VfxParts.fade(view.cam(), at, .5, 1.6), rgb);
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
     * Flashes of light lying on the surface where bolts strike it: a pool of electric blue round a deep blue heart
     * (blended, so the colour holds at noon), a blue glow and a white-hot point over it, and for the big ones light
     * rays and a flare standing up off it.
     */
    static void flashes(PoseStack pose, SubmitNodeCollector out, VfxParts.View view, List<Flash> flashes) {
        if (flashes.isEmpty()) return;
        out.order(SHINE).submitCustomGeometry(pose, GLOW_BODY, (p, buf) -> {
            for (Flash f : flashes) {
                Vec3[] ab = basis(f.n());
                VfxParts.flat(p, buf, f.at().add(f.n().scale(.012)), ab[0], ab[1], f.r() * 1.3f, 0, VfxParts.argb(.5f * f.alpha(), ELECTRIC));
            }
        });
        out.order(GROUND).submitCustomGeometry(pose, GLOW_BODY, (p, buf) -> {
            for (Flash f : flashes) {
                Vec3[] ab = basis(f.n());
                VfxParts.flat(p, buf, f.at().add(f.n().scale(.015)), ab[0], ab[1], f.r() * .75f, 0, VfxParts.argb(.6f * f.alpha(), DEEP));
            }
        });
        out.order(LIGHT).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            for (Flash f : flashes) {
                Vec3[] ab = basis(f.n());
                Vec3 c = f.at().add(f.n().scale(.03));
                VfxParts.flat(p, buf, c, ab[0], ab[1], f.r(), 0, VfxParts.argb(.45f * f.alpha(), ELECTRIC));
                VfxParts.flat(p, buf, c, ab[0], ab[1], f.r() * .35f, 0, VfxParts.argb(.85f * f.alpha(), HOT));
            }
        });
        boolean any = false;
        for (Flash f : flashes) any |= f.rays();
        if (!any) return;
        out.order(LIGHT).submitCustomGeometry(pose, RAYS, (p, buf) -> {
            for (Flash f : flashes) {
                if (!f.rays()) continue;
                Vec3 c = toward(view, f.at().add(f.n().scale(f.r() * .3)), f.r() * .6);
                VfxParts.sprite(p, buf, view, c, f.r() * 1.1f, (float) (unit(Double.doubleToLongBits(f.at().x), 1, 0) * Mth.TWO_PI),
                        VfxParts.argb(.75f * f.alpha(), ELECTRIC));
            }
        });
        out.order(LIGHT).submitCustomGeometry(pose, FLARE, (p, buf) -> {
            for (Flash f : flashes) {
                if (!f.rays()) continue;
                Vec3 c = toward(view, f.at().add(f.n().scale(f.r() * .3)), f.r() * .6);
                VfxParts.sprite(p, buf, view, c, f.r() * .4f, 0, VfxParts.argb(f.alpha(), HOT));
            }
        });
    }

    /**
     * A band lying on the surface along {@code marks}, {@code half} × the vein's width to each side, {@code lift} off
     * it: solid across the middle {@code plateau} of it and fading out to both edges. U runs along it,
     * {@code uPerBlock} a block from {@code uShift}; V across it spans {@code vSpan} round {@code vMid}. Each mark is
     * coloured by {@code shade}; a stretch turning a corner, or transparent at both ends, is left out.
     */
    static void band(PoseStack.Pose pose, VertexConsumer buf, Iterable<VeinWake.Mark> marks, double now, float half, float plateau,
            float lift, float uPerBlock, float uShift, float vMid, float vSpan, VeinWake.Shade shade) {
        VeinWake.Mark a = null;
        int ca = 0;
        float[] across = {-1, -plateau, plateau, 1};
        for (VeinWake.Mark b : marks) {
            int cb = shade.argb(b, now - b.tick());
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && a.at().distanceToSqr(b.at()) > 1e-8) {
                Vec3 sa = a.side().scale(a.width() * half), sb = b.side().scale(b.width() * half);
                Vec3 pa = a.at().add(a.n().scale(lift)), pb = b.at().add(b.n().scale(lift));
                float u0 = a.along() * uPerBlock + uShift, u1 = b.along() * uPerBlock + uShift;
                for (int k = 0; k < 3; k++) {
                    float x0 = across[k], x1 = across[k + 1];
                    int a0 = k == 0 ? ca & 0xFFFFFF : ca, a1 = k == 2 ? ca & 0xFFFFFF : ca;
                    int b0 = k == 0 ? cb & 0xFFFFFF : cb, b1 = k == 2 ? cb & 0xFFFFFF : cb;
                    float v0 = vMid + x0 * vSpan * .5f, v1 = vMid + x1 * vSpan * .5f;
                    VfxParts.vertex(pose, buf, pa.add(sa.scale(x0)), u0, v0, a0);
                    VfxParts.vertex(pose, buf, pa.add(sa.scale(x1)), u0, v1, a1);
                    VfxParts.vertex(pose, buf, pb.add(sb.scale(x1)), u1, v1, b1);
                    VfxParts.vertex(pose, buf, pb.add(sb.scale(x0)), u1, v0, b0);
                }
            }
            a = b;
            ca = cb;
        }
    }

    /**
     * The spark a head rides as, at {@code at} on the surface facing {@code n}: four bolts lashing out of a white-hot
     * flare in a deep blue halo, crackles popping round it, all somewhere new every tick, and the surface lit under
     * it. The sprites are drawn a little toward the camera so a wall it runs into does not cut them.
     */
    void head(PoseStack pose, SubmitNodeCollector out, VfxParts.View view, Vec3 at, Vec3 n, float size, double now, float alpha) {
        // The sprites a little higher than the heart, so the surface does not cut the halo's lower edge.
        Vec3 heart = at.add(n.scale(size * .5)), c = toward(view, at.add(n.scale(size * .75)), size * 1.6);
        float a = alpha * VfxParts.fade(view.cam(), c, .6, 1.8);
        if (a <= .01f) return;
        long beat = (long) Math.floor(now);
        float flicker = strobe(seed, beat);
        Vec3[] ab = basis(n);
        List<Bolt> lashes = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            Vec3 out2 = new Vec3(unit(seed, 60 + i, beat) * 2 - 1, unit(seed, 64 + i, beat) * 2 - 1, unit(seed, 68 + i, beat) * 2 - 1);
            if (out2.lengthSqr() < 1e-4) continue;
            out2 = out2.normalize();
            // Out of the surface, never into it.
            if (out2.dot(n) < 0) out2 = out2.subtract(n.scale(1.6 * out2.dot(n))).normalize();
            double len = size * (.9 + .8 * unit(seed, 72 + i, beat));
            Vec3 up = Math.abs(out2.dot(n)) < .9 ? n : ab[0];
            lashes.add(new Bolt(bolt(seed ^ beat * 0x5851F42DL ^ i * 0x9E3779B9L, heart, heart.add(out2.scale(len)), up, .2 * len, .08 * len, 6),
                    .05f * size, a * flicker, false, i % 2 == 0 ? ELECTRIC : VIOLET));
        }
        // Three crackles popping round it, somewhere new every tick (EnchantedGround's electricity flipbook).
        Vec3[] pops = new Vec3[3];
        for (int i = 0; i < 3; i++) {
            double turn = Mth.TWO_PI * unit(seed, 44 + i, beat), dist = size * (.5 + .5 * unit(seed, 47 + i, beat));
            pops[i] = c.add(ab[0].scale(Math.cos(turn) * dist)).add(ab[1].scale(Math.sin(turn) * dist)).add(n.scale((unit(seed, 50 + i, beat) - .4) * size));
        }
        out.order(GROUND).submitCustomGeometry(pose, GLOW_BODY, (p, buf) ->
                VfxParts.flat(p, buf, at.add(n.scale(.02)), ab[0], ab[1], size * 2.6f, 0, VfxParts.argb(a * .55f, DEEP)));
        out.order(AIR).submitCustomGeometry(pose, GLOW_BODY, (p, buf) -> VfxParts.sprite(p, buf, view, c, size * 1.3f, 0, VfxParts.argb(a * .45f, DEEP)));
        out.order(AIR).submitCustomGeometry(pose, POPS_BODY, (p, buf) -> {
            for (int i = 0; i < 3; i++) electric(p, buf, view, pops[i], size * .55f, beat, i, VfxParts.argb(a * .85f, DEEP));
        });
        bolts(pose, out, view, lashes);
        out.order(LIGHT).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            VfxParts.flat(p, buf, at.add(n.scale(.03)), ab[0], ab[1], size * 2.8f, 0, VfxParts.argb(a * .7f * flicker, ELECTRIC));
            VfxParts.sprite(p, buf, view, c, size * 1.2f, 0, VfxParts.argb(a * .6f * flicker, ELECTRIC));
        });
        out.order(LIGHT).submitCustomGeometry(pose, POPS, (p, buf) -> {
            for (int i = 0; i < 3; i++) electric(p, buf, view, pops[i], size * .5f, beat, i, VfxParts.argb(a, i == 1 ? VIOLET : PALE));
        });
        out.order(LIGHT).submitCustomGeometry(pose, FLARE, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, size * .7f * flicker, 0, VfxParts.argb(a, HOT)));
    }

    /** One of the electricity flipbook's strong frames (the first six of its 4×2), facing the camera, picked and turned anew every tick. */
    void electric(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Vec3 c, float r, long beat, int i, int color) {
        int f = (int) (unit(seed, 54 + i, beat) * 6);
        float u0 = (f % 4) / 4f, v0 = (f / 4) / 2f;
        VfxParts.sprite(pose, buf, view, c, r, r, (float) (unit(seed, 57 + i, beat) * Mth.TWO_PI), u0, v0, u0 + .25f, v0 + .5f, color);
    }

    /**
     * The shock where the head stopped on something, {@code BURST} ticks: a flash with light rays, the shock flipbook
     * playing through, and seven bolts running out over the surface from the spot, taking a new shape every tick.
     */
    void burst(PoseStack pose, SubmitNodeCollector out, VfxParts.View view, LiveVein vein, double now) {
        if (struckAt < 0) return;
        double age = now - struckAt;
        if (age < 0 || age >= BURST) return;
        float k = (float) (age / BURST), w = Math.max(.6f, vein.width());
        long beat = (long) Math.floor(now);
        // The sprites held up off the surface and toward the camera, so neither the surface nor a wall cuts them.
        Vec3 n = vein.normal(), at = vein.pos(), c = toward(view, at.add(n.scale(size(vein) * .5 + .35 * w)), w * 2.2);
        Vec3[] ab = basis(n);
        List<Bolt> bolts = new ArrayList<>(7);
        float strobe = strobe(seed, beat);
        for (int i = 0; i < 7; i++) {
            double turn = Mth.TWO_PI * (i + .6 * unit(seed, 61, i)) / 7;
            Vec3 dir = ab[0].scale(Math.cos(turn)).add(ab[1].scale(Math.sin(turn)));
            double len = w * (1.1 + 1.1 * unit(seed, 62, i)) * (.45 + .55 * Math.min(1, age / 1.5));
            Vec3 from = at.add(n.scale(.1)), to = at.add(dir.scale(len)).add(n.scale(.02));
            bolts.add(new Bolt(bolt(seed ^ beat * 0x5851F42DL ^ i, from, to, n, .1 * len, .15 * len, 9), .05f * w,
                    strobe * (1 - VfxParts.smooth(.35f, 1, k)), false, i % 2 == 0 ? ELECTRIC : VIOLET));
        }
        float flash = 1 - VfxParts.smooth(0, .45f, k), roll = (float) (unit(seed, 63, 0) * Mth.TWO_PI), shock = 1 - VfxParts.smooth(.5f, 1, k);
        int frame = Math.min(15, 2 + (int) (age * 14 / BURST));
        out.order(SHINE).submitCustomGeometry(pose, GLOW_BODY, (p, buf) ->
                VfxParts.flat(p, buf, at.add(n.scale(.012)), ab[0], ab[1], w * 2.4f, 0, VfxParts.argb(.55f * (1 - k), ELECTRIC)));
        out.order(GROUND).submitCustomGeometry(pose, GLOW_BODY, (p, buf) ->
                VfxParts.flat(p, buf, at.add(n.scale(.015)), ab[0], ab[1], w * 1.3f, 0, VfxParts.argb(.7f * (1 - k), DEEP)));
        // The shock's colour held blended under its light: a blue glow, and its flipbook in deep blue a little wider.
        out.order(HALO).submitCustomGeometry(pose, GLOW_BODY, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, w * (1.1f + .5f * k), 0, VfxParts.argb(.5f * (1 - k), ELECTRIC)));
        out.order(AIR).submitCustomGeometry(pose, SHOCK_BODY, (p, buf) ->
                frame(p, buf, view, c, w * 1.15f, roll, frame, VfxParts.argb(.9f * shock, DEEP)));
        bolts(pose, out, view, bolts);
        out.order(LIGHT).submitCustomGeometry(pose, SHOCK, (p, buf) ->
                frame(p, buf, view, c, w * 1.05f, roll, frame, VfxParts.argb(shock, PALE)));
        out.order(LIGHT).submitCustomGeometry(pose, RAYS, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, w * 1.6f * (.6f + .4f * k), (float) (unit(seed, 64, 0) * Mth.TWO_PI), VfxParts.argb(.8f * flash, ELECTRIC)));
        out.order(LIGHT).submitCustomGeometry(pose, FLARE, (p, buf) ->
                VfxParts.sprite(p, buf, view, c, w * .9f * (.5f + .5f * flash), 0, VfxParts.argb(flash, HOT)));
        out.order(LIGHT).submitCustomGeometry(pose, GLOW, (p, buf) ->
                VfxParts.flat(p, buf, at.add(n.scale(.03)), ab[0], ab[1], w * 2.4f, 0, VfxParts.argb(.5f * (1 - k), ELECTRIC)));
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
