package dev.logos.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A lightning vein passing over the ground (see VEIN_VFX.md): an electric slash, after Piloto's
 * {@code ElementalSlash_Shock_Blue}, riding the head the way the fire, frost and life slashes do. Its crescent is a
 * deep blue body with lighter streaks streaming back, in a soft electric glow, with a web of current crackling across
 * it, a forked bolt running along it from tip to tip and a jagged white-hot leading edge, a ball of light at its heart;
 * small jagged arcs crawl over it and snap from its tips down into the ground, each striking a flash there. Behind it
 * a thick bolt (a white core in a blue stroke and a wide blue halo, over a deep blue body) chains back over the last
 * few blocks, hopping off the ground and striking it again, with a violet strand round it and forks jumping off to the
 * surface; all of it re-forks every tick and strobes as lightning does, and spark streaks spray off the slash's foot.
 * It leaves the ground scorched for two seconds: a band of saturated blue under a web of current and a forked scar,
 * white-hot at first, cooling to blue, then violet and a deep indigo as it fades, with crackles dying on it. Where the
 * head stops on something it goes off in a shock.
 */
final class LightningSurgeVeinVisual extends LightningVeinVisual {
    private static final RenderType SCAR = VfxParts.add("lightning_beam/shock"), BLADE_BODY = VfxParts.blend("physical_ray/wind");
    /** Ticks the scorch stays white-hot, and the whole of it is gone; marks are kept that long. */
    private static final float HOT_TICKS = 6, GONE = 40;
    /** How far back from the head the bolt chains (at width 1), the step between its joints, and how far it hops. */
    private static final double TRAIL = 3.6, STEP = .16, HOP = 1.15;
    /** Ticks the slash takes to flare up, and to break once the head has stopped. */
    private static final float GROW = 2, BREAK = 4;
    /** The most crackles flickering on the scorch at once. */
    private static final int MAX_CRACKLES = 8;
    /** Beyond this far from the camera only the scorch, the slash and the bolt chaining back are drawn: no small arcs, forks, crackles or sparks. */
    private static final double DETAIL_FAR = 48;

    /** A crackle lying on the scorch this frame. */
    private record Crackle(Vec3 at, Vec3 a, Vec3 b, float size, float turn, int frame, float alpha) {}

    /** The slash as drawn this frame: where it stands on the surface facing {@code n}, leading along {@code f}, its size, how much shows. */
    private record Blade(Vec3 at, Vec3 f, Vec3 n, double length, double high, float alpha) {
        /**
         * A point of its crescent (as {@link VeinWake#crescent} lays it, {@code fullness} full): {@code t} from its
         * lower tip (0) to its upper (1), {@code v} from its leading edge (0) to its inner edge (1).
         */
        Vec3 point(double fullness, double t, double v) {
            double s = 1 - t;
            double out = s * s * -.55 + 2 * s * t * 1.1 + t * t * -.35, in = s * s * -.55 + 2 * s * t * (1.1 - fullness) + t * t * -.35;
            double y = s * s * -.12 + 2 * s * t * .46 + t * t;
            return at.add(f.scale((out + (in - out) * v) * length)).add(n.scale(y * high));
        }
    }

    private final VeinWake wake = new VeinWake((int) GONE);
    /** Where the scar's forked strip starts along the way: each vein's scar is a different stretch of it. */
    private final float scarShift = (float) unit(seed, 52, 0);
    private long born = Long.MIN_VALUE;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born == Long.MIN_VALUE) born = now;
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            wake.follow(vein, now);
            Vec3 f = vein.dir(), side = f.cross(n);
            side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
            float w = Math.max(.7f, vein.width());
            // Spark streaks sprayed off the slash's foot, forward and out to both sides.
            for (int k = 0; k < 3; k++) {
                double across = r.nextDouble() - .5;
                spit(vein.pos().add(n.scale(.08)).add(side.scale(across * w * .8)), n, f.scale(.22).add(side.scale(across * .5)), r, now, 1, w);
            }
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            struck(level, vein, r, now);
        }
        wake.prune(now);
        sparks.prune(now);
        // Now and then a dying crackle on the scorch lets off a spark.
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
        if (born == Long.MIN_VALUE) return;
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        long beat = (long) Math.floor(now);
        VfxParts.View view = VfxParts.View.of(camera);
        // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
        Vec3 head = vein.ended() ? vein.pos() : frozen && !wake.isEmpty() ? wake.last().at() : vein.at(partialTick);
        float broken = vein.ended() ? Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        boolean near = view.cam().distanceToSqr(head) < DETAIL_FAR * DETAIL_FAR;
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        if (wake.marks().size() > 1) scorch(pose, view, now, beat);
        if (broken < 1 && !wake.isEmpty()) {
            float grow = VfxParts.smooth(0, GROW, (float) (now - born)), strobe = strobe(seed, beat);
            Blade b = blade(vein, head, view, grow, broken);
            List<Bolt> bolts = new ArrayList<>(12);
            List<Flash> flashes = new ArrayList<>(8);
            current(vein, b, head, beat, (1 - broken) * strobe, near, bolts, flashes);
            if (b.alpha() > .01f) {
                if (near) arcs(vein, b, beat, b.alpha() * strobe, bolts, flashes);
                bolts.add(edge(b, beat, b.alpha() * Math.min(1, strobe), Mth.clamp(vein.width(), .7f, 1.6f)));
                slash(pose, b, view, now, beat, strobe);
            }
            flashes(pose, layers, view, flashes);
            bolts(pose, layers, view, bolts);
        }
        burst(pose, view, vein, now);
        if (near) layers.add(MOTES, o -> sparks.submit(pose, o, STREAK, view, now));
        layers.flush(out, 0);
        pose.popPose();
    }

    // ---- the slash -----------------------------------------------------------------------------

    /** The slash standing on the head at {@code at}: it flares up as the head sets off and swells and breaks once it has stopped. */
    private static Blade blade(LiveVein vein, Vec3 at, VfxParts.View view, float grow, float broken) {
        double size = (.6 + .4 * grow) * (1 + .25 * broken);
        Vec3 n = vein.normal(), f = vein.dir().subtract(n.scale(vein.dir().dot(n)));
        f = f.lengthSqr() < 1e-6 ? vein.dir() : f.normalize();
        double high = Math.max(.8, vein.height()) * 1.8 * size, length = Math.max(.8, vein.width()) * 2.1 * size;
        // Close to the camera (the caster, as it sets off) it fades out instead of filling the view.
        float alpha = grow * (1 - broken * broken) * VfxParts.fade(view.cam(), at.add(n.scale(high * .4)), 1, 2.5);
        return new Blade(at, f, n, length, high, alpha);
    }

    /**
     * The slash's crescent, after the reference's layers: blended so its colour holds at noon, a soft electric glow
     * round it, a solid deep blue body and lighter blue streaks streaming back over it; then added over them a faint
     * glow for the night, the web of current crackling across it (jumping every tick) and its white-hot leading edge;
     * and a ball of light at its heart, so it reads from behind as well.
     */
    private void slash(PoseStack pose, Blade b, VfxParts.View view, double now, long beat, float strobe) {
        float a = b.alpha(), jump = (float) unit(seed, 92, beat) * 3.7f;
        Vec3 glowAt = b.at().subtract(b.f().scale(b.length() * .08));
        Vec3 heart = b.at().add(b.n().scale(b.high() * .42)).add(b.f().scale(b.length() * .3));
        float hearted = a * VfxParts.fade(view.cam(), heart, 1, 2.5), r = (float) b.high() * .5f;
        layers.add(HALO, pose, GLOW_BODY, (p, buf) -> {
            VeinWake.crescent(p, buf, glowAt, b.f(), b.n(), b.length() * 1.22, b.high() * 1.12, 1.25f, .5f, VfxParts.argb(.4f * a, ELECTRIC),
                    VfxParts.argb(.45f * a, ELECTRIC), VfxParts.argb(.3f * a, VIOLET), 1, 0);
            VfxParts.sprite(p, buf, view, heart, r, 0, VfxParts.argb(.4f * hearted, ELECTRIC));
        });
        layers.add(AIR, pose, CLOUD_BODY, (p, buf) -> VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length(), b.high(),
                .95f, .45f, VfxParts.argb(.95f * a, DEEP), VfxParts.argb(.85f * a, 0x2436D0), VfxParts.argb(.15f * a, INDIGO), .8f, (float) (-now * .05)));
        layers.add(SHEEN, pose, BLADE_BODY, (p, buf) -> VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length(), b.high(),
                .95f, .4f, VfxParts.argb(.7f * a, ELECTRIC), VfxParts.argb(.55f * a, SKY), VfxParts.argb(0, VIOLET), 1.3f, (float) (-now * .07)));
        layers.add(LIGHT, pose, GLOW, (p, buf) -> {
            VeinWake.crescent(p, buf, glowAt, b.f(), b.n(), b.length() * 1.22, b.high() * 1.12, 1.25f, .5f, VfxParts.argb(.22f * a * strobe, ELECTRIC),
                    VfxParts.argb(.25f * a * strobe, ELECTRIC), VfxParts.argb(.2f * a, VIOLET), 1, 0);
            VfxParts.sprite(p, buf, view, heart, r * .8f, 0, VfxParts.argb(.35f * hearted * strobe, ELECTRIC));
        });
        layers.add(LIGHT, pose, FLARE, (p, buf) -> VfxParts.sprite(p, buf, view, heart, r * .32f * Math.min(1.2f, strobe), 0,
                VfxParts.argb(.9f * hearted, HOT)));
        layers.add(LIGHT, pose, WEB, (p, buf) -> {
            VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length(), b.high(), .9f, .35f, VfxParts.argb(a * strobe, SKY),
                    VfxParts.argb(a * strobe, ELECTRIC), VfxParts.argb(.5f * a, VIOLET), 1.7f, jump - (float) (now * .3));
            VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length(), b.high(), .7f, .3f, VfxParts.argb(.8f * a * strobe, PALE),
                    VfxParts.argb(.7f * a, ELECTRIC), VfxParts.argb(.3f * a, VIOLET), 1.1f, -jump + (float) (now * .2));
        });
        // A forked bolt (the lightning beam's strip) running along the blade from tip to tip, re-forked every tick.
        layers.add(LIGHT, pose, SCAR, (p, buf) -> VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length(), b.high(),
                .6f, .5f, VfxParts.argb(.8f * a * strobe, ELECTRIC), VfxParts.argb(a * strobe, HOT), VfxParts.argb(.6f * a, ELECTRIC), 1, jump * .27f));
        layers.add(LIGHT, pose, LINE, (p, buf) -> VeinWake.crescent(p, buf, b.at(), b.f(), b.n(), b.length() * 1.02,
                b.high() * 1.01, .22f, .5f, VfxParts.argb(.9f * a, ELECTRIC), VfxParts.argb(a * Math.min(1, strobe + .1f), HOT),
                VfxParts.argb(.6f * a, ELECTRIC), 1, 0));
    }

    /** A jagged bolt riding the slash's leading edge from tip to tip, a new shape every tick. */
    private Bolt edge(Blade b, long beat, float alpha, float w) {
        long s = seed ^ beat * 0x2545F491L ^ 0x77L;
        int k = 18;
        Vec3[] pts = new Vec3[k + 1];
        for (int i = 0; i <= k; i++) {
            double t = .06 + .88 * i / k, v = .02 + .14 * unit(s, 1, i);
            Vec3 jag = b.f().cross(b.n()).scale((unit(s, 2, i) - .5) * .06 * b.length());
            pts[i] = b.point(.95, t, v).add(jag);
        }
        return new Bolt(pts, .05f * w, alpha, true, ELECTRIC);
    }

    /**
     * The small arcs on the slash this tick: three crawling over its face between points of it, and two snapping from
     * near its tips down into the surface round the head, each with a flash where it strikes.
     */
    private void arcs(LiveVein vein, Blade b, long beat, float alpha, List<Bolt> bolts, List<Flash> flashes) {
        float w = Math.max(.7f, vein.width());
        for (int i = 0; i < 3; i++) {
            long s = seed ^ beat * 0x632BE5ABL ^ i * 0x9E3779B9L;
            double t0 = .12 + .66 * unit(s, 1, 0), t1 = Math.min(.96, t0 + .14 + .2 * unit(s, 2, 0));
            Vec3 from = b.point(.95, t0, .05 + .35 * unit(s, 3, 0)), to = b.point(.95, t1, .05 + .35 * unit(s, 4, 0));
            double d = from.distanceTo(to);
            bolts.add(new Bolt(bolt(s, from, to, b.f(), .16 * d, .1 * d, 7), .028f * w, alpha * .9f, true, i == 1 ? VIOLET : ELECTRIC));
        }
        Vec3 side = b.f().cross(b.n());
        if (side.lengthSqr() < 1e-6) return;
        side = side.normalize();
        for (int i = 0; i < 2; i++) {
            long s = seed ^ beat * 0x1B873593L ^ i * 0x2545F491L;
            if (unit(s, 1, 0) < .25) continue;
            // One off the upper tip, one off the low leading curve; to either side of the way.
            Vec3 from = i == 0 ? b.point(.95, .84 + .1 * unit(s, 2, 0), .1) : b.point(.95, .18 + .15 * unit(s, 2, 0), 0);
            double across = (unit(s, 3, 0) < .5 ? -1 : 1) * (.45 + .6 * unit(s, 4, 0)) * w;
            Vec3 to = b.at().add(b.f().scale((i == 0 ? -.4 : .25) * b.length() * unit(s, 5, 0))).add(side.scale(across)).add(b.n().scale(.02));
            double d = from.distanceTo(to);
            bolts.add(new Bolt(bolt(s, from, to, side.scale(across > 0 ? 1 : -1), .14 * d, .12 * d, 9), .035f * w, alpha, false, ELECTRIC));
            flashes.add(new Flash(to, b.n(), .38f * w, alpha * .9f, false));
        }
    }

    // ---- the scorch ----------------------------------------------------------------------------

    /**
     * What the slash leaves on the surface: a band of saturated blue (blended, its cloudy texture breaking it up) that
     * darkens to indigo and fades; over it a web of current, white-hot, cooling to blue and violet, that jumps every
     * other tick; the forked scar burnt down its middle; and small arcs flickering on it, ever more rarely.
     */
    private void scorch(PoseStack pose, VfxParts.View view, double now, long beat) {
        float jump = (float) unit(seed, 51, beat / 2) * 7, end = wake.last().along();
        List<Crackle> crackles = crackles(view, now, beat);
        layers.add(GROUND, pose, CLOUD_BODY, (p, buf) -> band(p, buf, wake.marks(), now, .58f, .45f, .012f, .35f,
                scarShift * 5, .5f, .5f, (m, age) -> {
                    float a = (float) age;
                    return VfxParts.argb(.88f * ends(m, end) * (1 - VfxParts.smooth(GONE * .45f, GONE, a)),
                            VfxParts.lerpColor(DEEP, INDIGO, VfxParts.smooth(HOT_TICKS, GONE * .6f, a)));
                }));
        if (!crackles.isEmpty()) layers.add(GROUND, pose, ARCS_BODY, (p, buf) -> {
            for (Crackle c : crackles) flatFrame(p, buf, c.at(), c.a(), c.b(), c.size() * 1.05f, c.turn(), c.frame(), 2, 2, VfxParts.argb(c.alpha() * .8f, DEEP));
        });
        layers.add(LIGHT, pose, WEB, (p, buf) -> band(p, buf, wake.marks(), now, .52f, .3f, .02f, .8f, jump,
                .5f, .8f, (m, age) -> {
                    float a = (float) age;
                    int c = a < HOT_TICKS ? VfxParts.lerpColor(HOT, SKY, a / HOT_TICKS) : VfxParts.lerpColor(ELECTRIC, VIOLET, VfxParts.smooth(HOT_TICKS, GONE * .7f, a));
                    return VfxParts.argb(ends(m, end) * (1 - VfxParts.smooth(GONE * .3f, GONE * .85f, a)), c);
                }));
        layers.add(LIGHT, pose, SCAR, (p, buf) -> wake.ribbon(p, buf, now, .5f, .024f, .42f, scarShift, (m, age) -> {
            float a = (float) age;
            return VfxParts.argb(ends(m, end) * (1 - VfxParts.smooth(HOT_TICKS * .5f, GONE * .6f, a)),
                    VfxParts.lerpColor(HOT, SKY, VfxParts.smooth(0, HOT_TICKS * 2.5f, a)));
        }));
        if (!crackles.isEmpty()) layers.add(LIGHT, pose, ARCS, (p, buf) -> {
            for (Crackle c : crackles) flatFrame(p, buf, c.at(), c.a(), c.b(), c.size(), c.turn(), c.frame(), 2, 2, VfxParts.argb(c.alpha(), PALE));
        });
    }

    /** How much of the scorch shows where mark {@code m} lies: drawn in at where the head set out and where it is now ({@code end}). */
    private static float ends(VeinWake.Mark m, float end) {
        return starts(m.along()) * VfxParts.smooth(0, .6f * Math.max(.6f, m.width()), end - m.along());
    }

    /**
     * The small arcs flickering on the scorch now: each mark may have one, lit on some pairs of ticks, more rarely the
     * older it is; the newest first, no more than {@link #MAX_CRACKLES}, none beyond {@link #DETAIL_FAR}.
     */
    private List<Crackle> crackles(VfxParts.View view, double now, long beat) {
        List<Crackle> out = new ArrayList<>(MAX_CRACKLES);
        for (Iterator<VeinWake.Mark> it = wake.marks().descendingIterator(); it.hasNext() && out.size() < MAX_CRACKLES; ) {
            VeinWake.Mark m = it.next();
            double age = now - m.tick();
            if (age < 3 || age > GONE * .85 || view.cam().distanceToSqr(m.at()) > DETAIL_FAR * DETAIL_FAR) continue;
            long cs = seed ^ m.tick() * 0x9E3779B97F4A7C15L;
            float left = 1 - (float) (age / (GONE * .85));
            if (unit(cs, 2, beat / 2) > .55 * left) continue;
            Vec3 at = m.at().add(m.side().scale((unit(cs, 3, 0) - .5) * .7 * m.width())).add(m.n().scale(.03));
            float size = (float) (.25 + .2 * unit(cs, 4, beat / 2)) * Math.max(.6f, m.width());
            out.add(new Crackle(at, m.side(), m.dir(), size, (float) (unit(cs, 5, beat / 2) * Mth.TWO_PI), (int) (unit(cs, 6, beat / 2) * 4),
                    .95f * Mth.sqrt(left)));
        }
        return out;
    }

    // ---- the bolt ------------------------------------------------------------------------------

    /**
     * The bolt chaining back from the slash at {@code at} over the last few blocks the head crawled, a new shape every
     * tick: a thick jagged bolt that leaves the slash's heart and hops along, striking the surface every {@link #HOP}
     * blocks or so (a flash where it does); a wilder violet strand round it; and two to four forks jumping off it to the
     * surface on either side, each striking a flash (only if {@code forked}).
     */
    private void current(LiveVein vein, Blade blade, Vec3 at, long beat, float alpha, boolean forked, List<Bolt> bolts, List<Flash> flashes) {
        float w = vein.width(), thick = Mth.clamp(w, .7f, 1.6f);
        // The way back: the head, then where it stood tick by tick, newest first, resampled every STEP.
        List<Vec3> way = new ArrayList<>(), ns = new ArrayList<>(), sides = new ArrayList<>();
        Vec3 n0 = vein.normal(), side0 = vein.dir().cross(n0);
        way.add(at);
        ns.add(n0);
        sides.add(side0.lengthSqr() < 1e-6 ? Vec3.ZERO : side0.normalize());
        double trail = TRAIL * Mth.clamp(w, .7f, 1.6f), got = 0;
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
        if (got < .3) return;
        int k = Mth.clamp((int) Math.ceil(got / STEP), 3, 30);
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
        double hop = HOP * Mth.clamp(w, .7f, 1.5f), phase = unit(seed, 53, beat) * .6, from = blade.high() * .42;
        long s1 = seed ^ beat * 0x5851F42DL, s2 = seed ^ beat * 0x2545F491L ^ 0xABCDL;
        Vec3[] main = jag(base, bn, bs, s1, .22 * w, from, .34 * h, hop, phase, got);
        bolts.add(new Bolt(main, .12f * thick, alpha, false, ELECTRIC));
        bolts.add(new Bolt(jag(base, bn, bs, s2, .36 * w, from * .8, .24 * h, hop, phase + .15, got), .04f * thick, .85f * alpha, false, VIOLET));
        float r = .5f * Math.max(.7f, w);
        for (double d = (1 - phase) * hop; d < got - .2; d += hop) {
            int i = (int) Math.round(d / got * k);
            flashes.add(new Flash(base[i], bn[i], r, alpha * (1 - (float) (d / got) * .5f), false));
        }
        int forks = forked ? 2 + (int) (unit(seed, 54, beat) * 3) : 0;
        for (int f = 0; f < forks; f++) {
            long fs = seed ^ beat * 0x632BE5ABL ^ f * 0x9E3779B9L;
            double s = .1 + .7 * unit(fs, 1, 0);
            int i = (int) Math.round(s * k);
            Vec3 along = base[Math.min(k, i + 1)].subtract(base[Math.max(0, i - 1)]);
            if (along.lengthSqr() < 1e-8) continue;
            Vec3 out = bs[i].scale(unit(fs, 2, 0) < .5 ? -1 : 1).scale(.85).add(along.normalize().scale(.5));
            if (out.lengthSqr() < 1e-6) continue;
            double len = w * (.6 + .8 * unit(fs, 3, 0));
            Vec3 to = base[i].add(out.normalize().scale(len)).add(bn[i].scale(.02));
            float a = .9f * alpha * (float) (1 - s * .6);
            bolts.add(new Bolt(bolt(fs, main[i], to, bn[i], .12 * len, .14 * len, 8), .045f * thick, a, false, f % 2 == 0 ? ELECTRIC : VIOLET));
            flashes.add(new Flash(to, bn[i], r * .75f, a, false));
        }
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
            // Down from the slash's heart over the first hop, then hopping, lower toward the tail.
            double lead = from * Math.max(0, 1 - d / hop);
            double hopping = high * Math.abs(Math.sin(Math.PI * (d / hop + phase))) * Math.min(1, d / hop) * (1 - .45 * s);
            pts[i] = base[i].add(side[i].scale(x)).add(n[i].scale(.03 + Math.max(lead, hopping) + y));
        }
        return pts;
    }
}
