package dev.logos.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.IntFunction;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A lightning vein passing over the ground (see VEIN_VFX.md): a surge of current racing along it, after Piloto's
 * {@code ElementalSlash_Shock_Blue} (its shock-trail layers, the deep blue under the white, the crackling flipbook and
 * flecks) laid flat along the way instead of round an arc. The head is a blinding spark; from it a thick jagged bolt
 * and a wilder strand chain back over the last few blocks it crawled, hopping off the ground and striking it again
 * every block or so, taking a new shape every tick, with forks jumping off to the ground on both sides. Behind it the
 * bolt is burnt into the ground for about two seconds: a scar of forked lightning (the lightning beam's
 * {@code shock} strip laid flat) white-hot at first, cooling to blue and darkening to a deep blue scorch in a band of
 * blue light, with small arcs flickering on it ever more rarely as it dies. Where the head stops on something it goes
 * off in a shock.
 */
final class LightningSurgeVeinVisual extends LightningVeinVisual {
    private static final RenderType SCAR = VfxParts.add("lightning_beam/shock"), SCAR_BODY = VfxParts.blend("lightning_beam/shock"),
            WEB = VfxParts.add("lightning/trail_noise");
    /** Ticks the scar stays white-hot, the web of current on it lasts, and the whole streak is gone; marks are kept that long. */
    private static final float HOT_TICKS = 5, WEB_TICKS = 16, GONE = 40;
    /** How far back from the head the current chains (at width 1), the step between its joints, and how far it hops. */
    private static final double TRAIL = 3.4, STEP = .18, HOP = 1.1;
    /** Ticks the current takes to die once the head has stopped. */
    private static final float BREAK = 4;
    /** The most crackles flickering on the streak at once. */
    private static final int MAX_CRACKLES = 8;
    /** Where the streak's blue has burnt dark: still blue, not black. */
    private static final int SCORCH = 0x24429A;

    /** A crackle lying on the streak this frame. */
    private record Crackle(Vec3 at, Vec3 a, Vec3 b, float size, float turn, int frame, float alpha) {}

    private final VeinWake wake = new VeinWake((int) GONE);
    /** Where the scar's forked strip starts along the way: each vein's scar is a different stretch of it. */
    private final float scarShift = (float) unit(seed, 52, 0);

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            wake.follow(vein, now);
            Vec3 head = vein.pos().add(n.scale(size(vein) * .5));
            spit(head, n, vein.dir().scale(-1), r, now, 2 + r.nextInt(2), Math.max(.7f, vein.width()));
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            struck(level, vein, r, now);
        }
        wake.prune(now);
        sparks.prune(now);
        // Now and then a dying crackle lets off a spark.
        if (!wake.isEmpty() && r.nextInt(3) == 0) {
            int pick = r.nextInt(wake.marks().size());
            for (VeinWake.Mark m : wake.marks()) {
                if (pick-- > 0) continue;
                if (now - m.tick() < GONE * .7) {
                    Vec3 at = m.at().add(m.side().scale((r.nextDouble() - .5) * m.width() * .6)).add(m.n().scale(.05));
                    spit(at, m.n(), Vec3.ZERO, r, now, 1, .6f);
                }
                break;
            }
        }
        return !vein.ended() || !wake.isEmpty() || !sparks.isEmpty() || shocking(now);
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        long beat = (long) Math.floor(now);
        VfxParts.View view = VfxParts.View.of(camera);
        IntFunction<OrderedSubmitNodeCollector> layers = VfxParts.layered(out, out);
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        if (wake.marks().size() > 1) streak(pose, layers, now, beat);
        float broken = vein.ended() ? Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        if (broken < 1 && !wake.isEmpty()) {
            Vec3 at = vein.ended() ? vein.pos() : vein.at(frozen ? 1 : partialTick);
            List<Vec3> touches = new ArrayList<>();
            bolts(pose, layers, view, current(vein, at, beat, 1 - broken, touches));
            touches(pose, layers, vein, touches, 1 - broken);
            head(pose, layers, view, at, vein.normal(), size(vein), now, 1 - broken);
        }
        burst(pose, layers, view, vein, now);
        sparks.submit(pose, out, SPARK, view, now);
        pose.popPose();
    }

    // ---- the streak ----------------------------------------------------------------------------

    /**
     * What the head leaves on the surface: a band of blue light darkening to a scorch, the forked scar burnt into it
     * (a deep blue stroke under a glow cooling from white-hot to blue), a web of current over the fresh part that
     * jumps every other tick, and small arcs flickering on it.
     */
    private void streak(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, double now, long beat) {
        layers.apply(0).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> wake.ribbon(p, buf, now, .55f, .01f, 1, 0, (m, age) -> {
            float a = (float) age;
            return VfxParts.argb(.5f * starts(m.along()) * (1 - VfxParts.smooth(GONE * .5f, GONE, a)),
                    VfxParts.lerpColor(STROKE, SCORCH, VfxParts.smooth(0, GONE * .4f, a)));
        }));
        layers.apply(0).submitCustomGeometry(pose, SCAR_BODY, (p, buf) -> wake.ribbon(p, buf, now, .65f, .014f, .42f, scarShift, (m, age) -> {
            float a = (float) age;
            return VfxParts.argb(.95f * starts(m.along()) * (1 - VfxParts.smooth(GONE * .6f, GONE, a)),
                    VfxParts.lerpColor(DEEP, SCORCH, VfxParts.smooth(HOT_TICKS, GONE * .5f, a)));
        }));
        float jump = (float) unit(seed, 51, beat / 2) * 9;
        layers.apply(1).submitCustomGeometry(pose, WEB, (p, buf) -> band(p, buf, now, .55f, .018f, .9f, jump));
        layers.apply(1).submitCustomGeometry(pose, SCAR, (p, buf) -> wake.ribbon(p, buf, now, .65f, .02f, .42f, scarShift, (m, age) -> {
            float a = (float) age;
            return VfxParts.argb(1 - VfxParts.smooth(HOT_TICKS * .5f, GONE * .55f, a),
                    VfxParts.lerpColor(HOT, BOLT, VfxParts.smooth(0, HOT_TICKS * 2.5f, a)));
        }));
        List<Crackle> crackles = crackles(now, beat);
        if (crackles.isEmpty()) return;
        layers.apply(0).submitCustomGeometry(pose, ARCS_BODY, (p, buf) -> {
            for (Crackle c : crackles) flatFrame(p, buf, c.at(), c.a(), c.b(), c.size() * 1.05f, c.turn(), c.frame(), 2, 2, VfxParts.argb(c.alpha() * .8f, STROKE));
        });
        layers.apply(1).submitCustomGeometry(pose, ARCS, (p, buf) -> {
            for (Crackle c : crackles) flatFrame(p, buf, c.at(), c.a(), c.b(), c.size(), c.turn(), c.frame(), 2, 2, VfxParts.argb(c.alpha(), PALE));
        });
    }

    /**
     * The web of current over the fresh streak, {@code half} × the vein's width to each side: brightest down the
     * middle and fading out to both edges, and gone after {@link #WEB_TICKS}. The cell-edge noise runs along it,
     * {@code uPerBlock} a block, shifted by {@code shift}.
     */
    private void band(PoseStack.Pose pose, VertexConsumer buf, double now, float half, float lift, float uPerBlock, float shift) {
        VeinWake.Mark a = null;
        int ca = 0;
        for (VeinWake.Mark b : wake.marks()) {
            float age = (float) (now - b.tick());
            int cb = VfxParts.argb(.55f * (1 - VfxParts.smooth(WEB_TICKS * .3f, WEB_TICKS, age)), VfxParts.lerpColor(PALE, BOLT, VfxParts.smooth(0, WEB_TICKS, age)));
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && a.at().distanceToSqr(b.at()) > 1e-8) {
                Vec3 sa = a.side().scale(a.width() * half), sb = b.side().scale(b.width() * half);
                Vec3 pa = a.at().add(a.n().scale(lift)), pb = b.at().add(b.n().scale(lift));
                float u0 = a.along() * uPerBlock + shift, u1 = b.along() * uPerBlock + shift;
                for (int k = -1; k <= 1; k += 2) {
                    VfxParts.vertex(pose, buf, pa, u0, .5f, ca);
                    VfxParts.vertex(pose, buf, pa.add(sa.scale(k)), u0, .5f + .5f * k, ca & 0xFFFFFF);
                    VfxParts.vertex(pose, buf, pb.add(sb.scale(k)), u1, .5f + .5f * k, cb & 0xFFFFFF);
                    VfxParts.vertex(pose, buf, pb, u1, .5f, cb);
                }
            }
            a = b;
            ca = cb;
        }
    }

    /**
     * The small arcs flickering on the streak now: each mark may have one, lit on some pairs of ticks, more rarely the
     * older it is; the newest first, no more than {@link #MAX_CRACKLES}.
     */
    private List<Crackle> crackles(double now, long beat) {
        List<Crackle> out = new ArrayList<>(MAX_CRACKLES);
        for (Iterator<VeinWake.Mark> it = wake.marks().descendingIterator(); it.hasNext() && out.size() < MAX_CRACKLES; ) {
            VeinWake.Mark m = it.next();
            double age = now - m.tick();
            if (age < 3 || age > GONE * .85) continue;
            long cs = seed ^ m.tick() * 0x9E3779B97F4A7C15L;
            float left = 1 - (float) (age / (GONE * .85));
            if (unit(cs, 2, beat / 2) > .5 * left) continue;
            Vec3 at = m.at().add(m.side().scale((unit(cs, 3, 0) - .5) * .7 * m.width())).add(m.n().scale(.03));
            float size = (float) (.22 + .2 * unit(cs, 4, beat / 2)) * Math.max(.6f, m.width());
            out.add(new Crackle(at, m.side(), m.dir(), size, (float) (unit(cs, 5, beat / 2) * Mth.TWO_PI), (int) (unit(cs, 6, beat / 2) * 4),
                    .9f * Mth.sqrt(left)));
        }
        return out;
    }

    // ---- the current ---------------------------------------------------------------------------

    /**
     * The current chaining back from the head at {@code at} over the last few blocks it crawled, a new shape every
     * tick: a thick jagged bolt that leaves the head's heart and hops along, striking the surface every
     * {@link #HOP} blocks or so (where it does goes into {@code touches}); a wilder thin strand round it; and four
     * forks jumping off it to the surface on either side.
     */
    private List<Bolt> current(LiveVein vein, Vec3 at, long beat, float alpha, List<Vec3> touches) {
        List<Bolt> bolts = new ArrayList<>(6);
        float w = vein.width(), size = size(vein), thick = Math.max(.6f, w);
        // The way back: the head, then where it stood tick by tick, newest first, resampled every STEP.
        List<Vec3> way = new ArrayList<>(), ns = new ArrayList<>(), sides = new ArrayList<>();
        Vec3 n0 = vein.normal(), side0 = vein.dir().cross(n0);
        way.add(at);
        ns.add(n0);
        sides.add(side0.lengthSqr() < 1e-6 ? Vec3.ZERO : side0.normalize());
        double trail = TRAIL * Mth.clamp(w, .6f, 1.6f), got = 0;
        for (Iterator<VeinWake.Mark> it = wake.marks().descendingIterator(); it.hasNext() && got < trail; ) {
            VeinWake.Mark m = it.next();
            double d = way.getLast().distanceTo(m.at());
            if (d < 1e-3) continue;
            Vec3 p = m.at();
            if (got + d > trail) p = way.getLast().lerp(p, (trail - got) / d);
            got += Math.min(d, trail - got);
            way.add(p);
            ns.add(m.n());
            sides.add(m.side());
        }
        if (got < .3) return bolts;
        int k = Mth.clamp((int) Math.ceil(got / STEP), 3, 28);
        Vec3[] base = new Vec3[k + 1], bn = new Vec3[k + 1], bs = new Vec3[k + 1];
        double[] cum = new double[way.size()];
        for (int i = 1; i < way.size(); i++) cum[i] = cum[i - 1] + way.get(i - 1).distanceTo(way.get(i));
        for (int i = 0, j = 0; i <= k; i++) {
            double d = got * i / k;
            while (j < way.size() - 2 && cum[j + 1] < d) j++;
            double f = cum[j + 1] > cum[j] ? Mth.clamp((d - cum[j]) / (cum[j + 1] - cum[j]), 0, 1) : 0;
            base[i] = way.get(j).lerp(way.get(j + 1), f);
            bn[i] = ns.get(f < .5 ? j : j + 1);
            bs[i] = sides.get(f < .5 ? j : j + 1);
        }
        float h = vein.height();
        double hop = HOP * Mth.clamp(w, .7f, 1.5f), phase = unit(seed, 53, beat) * .6;
        long s1 = seed ^ beat * 0x5851F42DL, s2 = seed ^ beat * 0x2545F491L ^ 0xABCDL;
        Vec3[] main = jag(base, bn, bs, s1, .2 * w, size * .5, .32 * h, hop, phase, got);
        bolts.add(new Bolt(main, .36f * thick, alpha, false));
        bolts.add(new Bolt(jag(base, bn, bs, s2, .34 * w, size * .4, .22 * h, hop, phase + .15, got), .13f * thick, .8f * alpha, false));
        for (double d = (1 - phase) * hop; d < got - .2; d += hop) {
            int i = (int) Math.round(d / got * k);
            touches.add(base[i]);
            touches.add(bn[i]);
        }
        for (int f = 0; f < 4; f++) {
            long fs = seed ^ (beat / 2) * 0x632BE5ABL ^ f * 0x9E3779B9L;
            double s = .08 + .7 * unit(fs, 1, 0);
            int i = (int) Math.round(s * k);
            Vec3 along = base[Math.min(k, i + 1)].subtract(base[Math.max(0, i - 1)]);
            if (along.lengthSqr() < 1e-8) continue;
            Vec3 out = bs[i].scale(unit(fs, 2, 0) < .5 ? -1 : 1).scale(.85).add(along.normalize().scale(.5));
            if (out.lengthSqr() < 1e-6) continue;
            double len = w * (.55 + .75 * unit(fs, 3, 0));
            Vec3 to = base[i].add(out.normalize().scale(len)).add(bn[i].scale(.02));
            bolts.add(new Bolt(bolt(fs ^ beat * 0x1B873593L, main[i], to, bn[i], .12 * len, .14 * len, 8), .15f * thick,
                    .9f * alpha * (float) (1 - s * .7), false));
        }
        return bolts;
    }

    /**
     * A jagged line along {@code base} (joints on the surface facing {@code n}, {@code side} across): it leaves the
     * head {@code from} above the surface and hops along, up to {@code high} and down to the surface every
     * {@code hop} blocks (shifted by {@code phase} of a hop), swinging across by up to {@code amp} on a slow wander
     * plus a zig-zag, a little tighter at the head.
     */
    private static Vec3[] jag(Vec3[] base, Vec3[] n, Vec3[] side, long seed, double amp, double from, double high, double hop,
            double phase, double length) {
        int k = base.length - 1;
        Vec3[] pts = new Vec3[k + 1];
        for (int i = 0; i <= k; i++) {
            double s = (double) i / k, d = s * length;
            double grip = Math.min(1, d / .5) * (.55 + .45 * s);
            double x = (wander(seed, 1, d / 1.1) * .7 + (unit(seed, 3, i) * 2 - 1) * .5) * amp * grip;
            double y = unit(seed, 4, i) * amp * .4 * grip;
            // Down from the head's heart over the first hop, then hopping, lower toward the tail.
            double lead = from * Math.max(0, 1 - d / hop);
            double hopping = high * Math.abs(Math.sin(Math.PI * (d / hop + phase))) * Math.min(1, d / hop) * (1 - .45 * s);
            pts[i] = base[i].add(side[i].scale(x)).add(n[i].scale(.03 + Math.max(lead, hopping) + y));
        }
        return pts;
    }

    /** Where the current strikes the surface: a flash of light on it and a crackle, pairs of (point, normal) in {@code touches}. */
    private void touches(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, LiveVein vein, List<Vec3> touches, float alpha) {
        if (touches.isEmpty()) return;
        float r = .55f * Math.max(.6f, vein.width());
        layers.apply(0).submitCustomGeometry(pose, GLOW_BODY, (p, buf) -> {
            for (int i = 0; i < touches.size(); i += 2) {
                Vec3[] ab = basis(touches.get(i + 1));
                VfxParts.flat(p, buf, touches.get(i).add(touches.get(i + 1).scale(.02)), ab[0], ab[1], r * 1.2f, 0, VfxParts.argb(.35f * alpha, DEEP));
            }
        });
        layers.apply(1).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            for (int i = 0; i < touches.size(); i += 2) {
                Vec3[] ab = basis(touches.get(i + 1));
                VfxParts.flat(p, buf, touches.get(i).add(touches.get(i + 1).scale(.03)), ab[0], ab[1], r, 0, VfxParts.argb(.75f * alpha, BOLT));
            }
        });
    }
}
