package dev.logos.client;

import java.util.ArrayList;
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
 * A lightning vein that lingers (see VEIN_VFX.md): the ground it crawled over stays charged, not spiked (the
 * maintainer's call), after Piloto's {@code EnchantedGround_Shock} (crackling flipbooks and flecks over the ground)
 * and the lightning field's thunder runes. Where the head passed a jagged crack of light is struck into the surface,
 * white-hot at first, then a saturated blue line with a white core that pulses as current runs along it, set in a
 * faint web of current, with a thunder rune glowing beside it every block and a half. Arcs keep leaping between points
 * along it and now and then one snaps up into the air, each struck afresh every few ticks and jagged anew every tick,
 * spitting sparks where it lands. At the end of its time each stretch discharges, the oldest first: it flares,
 * crackles and goes out.
 */
final class LightningLingeringVeinVisual extends LightningVeinVisual {
    private static final RenderType WEB = VfxParts.add("lightning/trail_noise"), RUNES = VfxParts.add("lightning_field/runes"),
            RUNES_BODY = VfxParts.blend("lightning_field/runes");
    /** Joints of the crack laid per block crawled, a rune by every so many, and no more joints than this for one head. */
    private static final double PER_BLOCK = 2.5;
    private static final int RUNE_EVERY = 4, MAX_NODES = 220;
    /** Ticks a fresh stretch glows white-hot, and at most this many ticks for a stretch to discharge at its end. */
    private static final float STRIKE = 6, DISCHARGE = 12;
    /** Ticks an arc along the crack stays lit after it strikes, and one snapping up into the air. */
    private static final float ARC_LIT = 4, SNAP_LIT = 2.6f;
    /** Beyond this far from the camera no arcs, runes or crackles are drawn. */
    private static final double FAR = 64;

    /**
     * A joint of the crack: {@code on} where the head passed, {@code at} where the crack runs (a little to one side), on
     * the surface facing {@code n}; {@code along} the way crawled up to it; laid at {@code laid}, gone at {@code until};
     * a rune by it unless {@code rune} is -1.
     */
    private record Node(int id, Vec3 on, Vec3 at, Vec3 n, Vec3 side, Vec3 dir, float width, float height, float along,
            long laid, long until, long seed, int rune) {
        /** 1 as it is struck, cooling to 0 over {@link #STRIKE} ticks. */
        float strike(double now) {
            return 1 - VfxParts.smooth(0, STRIKE, (float) (now - laid));
        }

        /** How far it has discharged at its end, 0 to 1. */
        float discharged(double now) {
            float dis = Math.min(DISCHARGE, (until - laid) * .35f);
            return Mth.clamp((float) (now - (until - dis)) / Math.max(dis, 1e-3f), 0, 1);
        }

        /** How much of it shows: all of it until it has partly discharged. */
        float shown(double now) {
            return 1 - VfxParts.smooth(.3f, 1, discharged(now));
        }

        /** The flare as it discharges, up and back down over its first half. */
        float flare(double now) {
            float d = discharged(now);
            return d <= 0 || d >= .5f ? 0 : Mth.sin(Mth.PI * d / .5f);
        }
    }

    private final List<Node> nodes = new ArrayList<>();
    private final VeinWake.Spacer spacer = new VeinWake.Spacer(PER_BLOCK);
    /** Where the head stood each tick, for the web; made once the linger is known. */
    private VeinWake wake;
    private int nextId;
    private float along;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            if (wake == null) wake = new VeinWake(Math.max(1, vein.linger()));
            wake.follow(vein, now);
            lay(vein, r, now);
            Vec3 head = vein.pos().add(n.scale(size(vein) * .4));
            spit(head, n, vein.dir().scale(-1), r, now, 1 + r.nextInt(2), Math.max(.6f, vein.width() * .8f));
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            struck(level, vein, r, now);
        }
        nodes.removeIf(nd -> nd.until() <= now);
        if (wake != null) wake.prune(now);
        sparks.prune(now);
        if (!nodes.isEmpty()) {
            // Sparks spat where an arc has just struck, and now and then a spark off the crack.
            arcs(now, now, null, null, r);
            if (r.nextInt(3) == 0) {
                Node nd = nodes.get(r.nextInt(nodes.size()));
                if (nd.shown(now) > .5f) spit(nd.at().add(nd.n().scale(.05)), nd.n(), Vec3.ZERO, r, now, 1, .6f);
            }
            // A spray of sparks off each joint as it starts to discharge, oldest first, a few a tick.
            int sprays = 0;
            for (Node nd : nodes) {
                float d = nd.discharged(now);
                if (d <= 0) break;
                if (d * Math.min(DISCHARGE, (nd.until() - nd.laid()) * .35f) <= 1 && sprays++ < 3)
                    spit(nd.at().add(nd.n().scale(.05)), nd.n(), Vec3.ZERO, r, now, 2, .9f);
            }
        }
        return !vein.ended() || !nodes.isEmpty() || !sparks.isEmpty() || shocking(now);
    }

    /** Lays the joints of the crack along what the head crawled since the last tick, zig-zagging across its way. */
    private void lay(LiveVein vein, RandomSource r, long now) {
        long until = now + Math.max(1, vein.linger());
        float w = vein.width();
        spacer.each(vein, (on, dir, n, side) -> {
            along += (float) (1 / PER_BLOCK);
            if (nodes.size() >= MAX_NODES) return;
            int id = nextId++;
            // Mostly to and fro, now and then twice the same way.
            float sign = (id % 2 == 0 ? 1 : -1) * (r.nextFloat() < .25f ? -1 : 1);
            Vec3 at = on.add(side.scale(sign * (.05f + .13f * r.nextFloat()) * w));
            int rune = id % RUNE_EVERY == 2 ? r.nextInt(9) : -1;
            nodes.add(new Node(id, on, at, n, side, dir, w, vein.height(), along, now, until, r.nextLong(), rune));
        });
    }

    /** The joint numbered {@code id}, if it is still there. */
    private Node node(int id) {
        if (nodes.isEmpty()) return null;
        int i = id - nodes.getFirst().id();
        return i >= 0 && i < nodes.size() ? nodes.get(i) : null;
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
        if (!nodes.isEmpty()) {
            if (wake != null && wake.marks().size() > 1) {
                int linger = Math.max(1, vein.linger());
                float jump = (float) unit(seed, 71, beat / 3) * 9;
                layers.apply(0).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> wake.ribbon(p, buf, now, .6f, .01f, 1, 0, (m, age) ->
                        VfxParts.argb(.4f * starts(m.along()) * shown(age, linger), STROKE)));
                layers.apply(1).submitCustomGeometry(pose, WEB, (p, buf) -> web(p, buf, now, linger, jump));
            }
            crack(pose, layers, view, now);
            runes(pose, layers, view, now, beat);
            List<Bolt> arcs = new ArrayList<>();
            List<Vec3> normals = new ArrayList<>();
            if (view.cam().distanceToSqr(nodes.getLast().at()) < FAR * FAR || view.cam().distanceToSqr(nodes.getFirst().at()) < FAR * FAR)
                arcs(now, beat, arcs, normals, null);
            bolts(pose, layers, view, arcs);
            contacts(pose, layers, view, arcs, normals);
            crackles(pose, layers, view, now, beat);
        }
        if (!vein.ended()) {
            Vec3 at = vein.at(frozen ? 1 : partialTick);
            float size = size(vein) * .85f;
            Node last = nodes.isEmpty() ? null : nodes.getLast();
            if (last != null && last.at().distanceToSqr(at) > .01) {
                // The bolt the head draws the crack with.
                Vec3 from = at.add(vein.normal().scale(size * .5));
                double len = from.distanceTo(last.at());
                bolts(pose, layers, view, List.of(new Bolt(bolt(seed ^ beat * 0x5851F42DL, from, last.at(), vein.normal(), .12 * len, .1 * len, 8),
                        .16f * Math.max(.6f, vein.width()), 1, false)));
            }
            head(pose, layers, view, at, vein.normal(), size, now, 1);
        }
        burst(pose, layers, view, vein, now);
        sparks.submit(pose, out, SPARK, view, now);
        pose.popPose();
    }

    // ---- the crack -----------------------------------------------------------------------------

    /** How bright joint {@code nd} is: struck white-hot, flaring as it discharges, gone after. */
    private static float bright(Node nd, double now) {
        return nd.shown(now) * (1 + .8f * nd.strike(now) + 1.2f * nd.flare(now));
    }

    /** How white joint {@code nd} burns: fresh, flaring, or where a pulse of current is running along it. */
    private static float white(Node nd, double now) {
        float pulse = (float) Math.pow(Math.max(0, Math.cos(Mth.TWO_PI * (nd.along() * .4 - now * .09))), 8);
        return Math.max(Math.max(nd.strike(now), nd.flare(now)), .7f * pulse);
    }

    /**
     * The crack lying on the surface, joint to joint (not round a corner): a saturated blue stroke, and over it a
     * thin core, pale blue with pulses of white running along it.
     */
    private void crack(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, double now) {
        Vec3 cam = view.cam();
        layers.apply(0).submitCustomGeometry(pose, LINE_BODY, (p, buf) -> segments(p, buf, cam, .012, .24f, (nd, k) ->
                VfxParts.argb(.85f * nd.shown(now) * k, VfxParts.lerpColor(STROKE, DEEP, .35f))));
        layers.apply(1).submitCustomGeometry(pose, LINE, (p, buf) -> {
            segments(p, buf, cam, .02, .48f, (nd, k) -> VfxParts.argb(.32f * Math.min(1.6f, bright(nd, now)) * k, BOLT));
            segments(p, buf, cam, .024, .1f, (nd, k) -> VfxParts.argb(Math.min(1, (.6f + .4f * white(nd, now)) * bright(nd, now)) * k,
                    VfxParts.lerpColor(BOLT, HOT, .35f + .65f * white(nd, now))));
        });
    }

    /** What colour a joint takes; {@code near} is how much of it shows so close to the camera. */
    @FunctionalInterface
    private interface Tint {
        int argb(Node nd, float near);
    }

    /**
     * Strips lying flat on the surface from joint to joint, {@code half} × the vein's width to each side of the crack,
     * {@code lift} off it, the line texture's soft profile across, each joint coloured by {@code tint}; each is broken
     * once in the middle so the crack is jagged at a finer step too.
     */
    private void segments(PoseStack.Pose pose, VertexConsumer buf, Vec3 cam, double lift, float half, Tint tint) {
        Node a = null;
        int ca = 0;
        for (Node b : nodes) {
            int cb = tint.argb(b, VfxParts.fade(cam, b.at(), .3, 1.2) * starts(b.along()));
            if (a != null && a.id() + 1 == b.id() && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0)) {
                Vec3 lifted = a.n().scale(lift);
                Vec3 mid = a.at().lerp(b.at(), .5).add(a.side().scale((unit(a.seed(), 1, 0) - .5) * .12 * a.width()));
                int cm = VfxParts.lerpColor(ca, cb, .5f) | ((ca >>> 24) + (cb >>> 24)) / 2 << 24;
                strip(pose, buf, a.at().add(lifted), mid.add(lifted), a.n(), half * a.width(), half * b.width(), ca, cm);
                strip(pose, buf, mid.add(lifted), b.at().add(lifted), a.n(), half * b.width(), half * b.width(), cm, cb);
            }
            a = b;
            ca = cb;
        }
    }

    /** A strip lying on the surface facing {@code n} from {@code a} to {@code b}, half as wide as given at each end, overlapping its neighbours a little. */
    private static void strip(PoseStack.Pose pose, VertexConsumer buf, Vec3 a, Vec3 b, Vec3 n, float wa, float wb, int ca, int cb) {
        Vec3 d = b.subtract(a);
        Vec3 x = d.cross(n);
        if (x.lengthSqr() < 1e-10) return;
        x = x.normalize();
        Vec3 ext = d.normalize().scale(Math.min(wa, wb) * .35);
        a = a.subtract(ext);
        b = b.add(ext);
        VfxParts.vertex(pose, buf, a.add(x.scale(wa)), 0, 0, ca);
        VfxParts.vertex(pose, buf, a.subtract(x.scale(wa)), 0, 1, ca);
        VfxParts.vertex(pose, buf, b.subtract(x.scale(wb)), 1, 1, cb);
        VfxParts.vertex(pose, buf, b.add(x.scale(wb)), 1, 0, cb);
    }

    /**
     * The faint web of current the crack lies in, along where the head passed, fading to both edges; it jumps every
     * three ticks, and each stretch flares and goes with the crack there.
     */
    private void web(PoseStack.Pose pose, VertexConsumer buf, double now, int linger, float shift) {
        VeinWake.Mark a = null;
        int ca = 0;
        float half = .5f;
        for (VeinWake.Mark b : wake.marks()) {
            int cb = webColor(now - b.tick(), linger);
            cb = VfxParts.argb((cb >>> 24) / 255f * starts(b.along()), cb);
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && a.at().distanceToSqr(b.at()) > 1e-8) {
                Vec3 sa = a.side().scale(a.width() * half), sb = b.side().scale(b.width() * half);
                Vec3 pa = a.at().add(a.n().scale(.016)), pb = b.at().add(b.n().scale(.016));
                float u0 = a.along() + shift, u1 = b.along() + shift;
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

    /** The web's colour where the head stood {@code age} ticks ago, with the crack's timing. */
    private static int webColor(double age, int linger) {
        float d = discharged(age, linger);
        float strike = 1 - VfxParts.smooth(0, STRIKE, (float) age), flare = d <= 0 || d >= .5f ? 0 : Mth.sin(Mth.PI * d / .5f);
        return VfxParts.argb(.4f * shown(age, linger) * (1 + strike + 1.2f * flare), VfxParts.lerpColor(BOLT, PALE, Math.max(strike, flare)));
    }

    /** How far what was laid {@code age} ticks ago has discharged, with the crack's timing, 0 to 1. */
    private static float discharged(double age, int linger) {
        float dis = Math.min(DISCHARGE, linger * .35f);
        return Mth.clamp((float) (age - (linger - dis)) / dis, 0, 1);
    }

    /** How much shows of what was laid {@code age} ticks ago. */
    private static float shown(double age, int linger) {
        return 1 - VfxParts.smooth(.3f, 1, discharged(age, linger));
    }

    // ---- runes ---------------------------------------------------------------------------------

    /**
     * The thunder runes beside the crack, on alternate sides, upright along the way: a blue stroke under a pale glow
     * that lights the surface round it, flashing white as they are struck and as they discharge, flickering a little.
     */
    private void runes(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, double now, long beat) {
        layers.apply(0).submitCustomGeometry(pose, RUNES_BODY, (p, buf) -> {
            for (Node nd : nodes) if (nd.rune() >= 0) rune(p, buf, view, nd, now, beat, true);
        });
        layers.apply(1).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            for (Node nd : nodes) {
                if (nd.rune() < 0 || view.cam().distanceToSqr(nd.on()) > FAR * FAR) continue;
                float a = nd.shown(now) * (.3f + .3f * nd.strike(now) + .4f * nd.flare(now));
                VfxParts.flat(p, buf, runeAt(nd, .012), nd.side(), nd.dir(), runeSize(nd, now) * 1.9f, 0, VfxParts.argb(a, BOLT));
            }
        });
        layers.apply(1).submitCustomGeometry(pose, RUNES, (p, buf) -> {
            for (Node nd : nodes) if (nd.rune() >= 0) rune(p, buf, view, nd, now, beat, false);
        });
    }

    /** Where the rune by joint {@code nd} lies, {@code lift} off the surface: beside the way, on alternate sides. */
    private static Vec3 runeAt(Node nd, double lift) {
        int sideOf = (nd.id() / RUNE_EVERY) % 2 == 0 ? 1 : -1;
        return nd.on().add(nd.side().scale(sideOf * .68 * nd.width())).add(nd.n().scale(lift));
    }

    /** Half the size of the rune by joint {@code nd}: a little bigger as it is struck and as it discharges. */
    private static float runeSize(Node nd, double now) {
        return Math.max(.18f, .36f * nd.width()) * (1 + .35f * nd.strike(now) + .2f * nd.flare(now));
    }

    private static void rune(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Node nd, double now, long beat, boolean body) {
        float shown = nd.shown(now);
        if (shown <= .01f || view.cam().distanceToSqr(nd.on()) > FAR * FAR) return;
        float strike = nd.strike(now), flare = nd.flare(now);
        Vec3 c = runeAt(nd, body ? .014 : .02);
        float r = runeSize(nd, now) * (body ? 1.08f : 1);
        float flicker = .82f + .18f * (float) unit(nd.seed(), 7, beat);
        int color = body ? VfxParts.argb(.9f * shown, DEEP)
                : VfxParts.argb(Math.min(1, shown * flicker * (.8f + .6f * strike + .8f * flare)), VfxParts.lerpColor(PALE, HOT, Math.max(strike, flare)));
        flatFrame(pose, buf, c, nd.side(), nd.dir(), r, 0, nd.rune(), 3, 3, color);
    }

    // ---- arcs ----------------------------------------------------------------------------------

    /**
     * The arcs alive at {@code now}, into {@code out} with the surface each stands on in {@code normals}; or, given
     * {@code sparksFrom}, only those striking this very tick, spitting sparks from both ends. A slot for about every
     * block of the crack (up to ten), each striking every 5–10 ticks between two joints 0.8–1.6 blocks apart, arching
     * off the surface; and one or two snapping up into the air every 11–16 ticks, a tall arch with a fork off its top
     * dying in the air. Each is lit for a few ticks, jagged anew every tick, blinking.
     */
    private void arcs(double now, long beat, List<Bolt> out, List<Vec3> normals, RandomSource sparksFrom) {
        boolean justStruck = sparksFrom != null;
        int first = nodes.getFirst().id(), span = nodes.getLast().id() - first;
        if (span < 2) return;
        int slots = Mth.clamp(Math.round(span / (float) (PER_BLOCK * 1.1)), 1, 10);
        for (int i = 0; i < slots + 2; i++) {
            boolean snap = i >= slots;
            if (snap && i - slots >= 1 + span / 30) break;
            float period = snap ? 11 + (i * 5) % 6 : 5 + (i * 7) % 6, lit = snap ? SNAP_LIT : ARC_LIT;
            double a = now / period + unit(seed, 81, i);
            long cycle = (long) Math.floor(a);
            float age = (float) ((a - cycle) * period);
            if (age > lit || justStruck && age >= 1) continue;
            long s = seed ^ i * 0x9E3779B97F4A7C15L ^ cycle * 0x632BE5AB5L;
            int j = first + (int) (unit(s, 1, 0) * (span + 1));
            int gap = 2 + (int) (unit(s, 2, 0) * (snap ? 2 : 3));
            Node na = node(j), nb = node(unit(s, 3, 0) < .5 ? j + gap : j - gap);
            if (na == null || nb == null || !na.n().equals(nb.n())) continue;
            float alive = Math.min(na.shown(now), nb.shown(now));
            if (alive <= .05f) continue;
            Vec3 n = na.n(), from = na.at().add(n.scale(.03)), to = nb.at().add(n.scale(.03));
            double dist = from.distanceTo(to);
            float h = Math.max(.5f, na.height());
            double bow = snap ? h * (1.1 + .5 * unit(s, 4, 0)) : Math.min(h * .9, dist * (.35 + .35 * unit(s, 4, 0)));
            float blink = unit(s, 5, beat) < .25 && age > 1 ? .4f : 1;
            float alpha = alive * blink * (1 - VfxParts.smooth(lit - 1.2f, lit, age)) * Math.min(1, .55f + age);
            if (justStruck) {
                spit(from, n, Vec3.ZERO, sparksFrom, (long) now, 1, .7f);
                spit(to, n, Vec3.ZERO, sparksFrom, (long) now, 1, .7f);
                continue;
            }
            Vec3[] pts = bolt(s ^ beat * 0x5851F42DL, from, to, n, snap ? .2 * h : .1 + .1 * dist, bow, snap ? 16 : 13);
            float width = (snap ? .22f : .18f) * Math.max(.6f, na.width());
            out.add(new Bolt(pts, width, alpha, true));
            normals.add(n);
            if (snap) {
                // A fork off its top, dying out in the air.
                int top = pts.length / 2 + (unit(s, 6, beat) < .5 ? -2 : 2);
                Vec3 side = to.subtract(from).cross(n);
                if (side.lengthSqr() > 1e-8) {
                    Vec3 tip = pts[top].add(side.normalize().scale((unit(s, 7, beat) - .5) * h)).add(n.scale(h * (.2 + .3 * unit(s, 8, beat))));
                    double len = pts[top].distanceTo(tip);
                    out.add(new Bolt(bolt(s ^ beat * 0x1B873593L, pts[top], tip, n, .15 * len, .1 * len, 7), width * .6f, alpha * .8f, false));
                    normals.add(n);
                }
            }
        }
    }

    /** Where each arc touches the crack (the forks in the air do not): a white point and a small glow on the surface. */
    private void contacts(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, List<Bolt> arcs, List<Vec3> normals) {
        if (arcs.isEmpty()) return;
        layers.apply(1).submitCustomGeometry(pose, GLOW, (p, buf) -> {
            for (int i = 0; i < arcs.size(); i++) {
                Bolt b = arcs.get(i);
                if (!b.arc()) continue;
                Vec3[] pts = b.pts(), ab = basis(normals.get(i));
                for (Vec3 end : new Vec3[] {pts[0], pts[pts.length - 1]})
                    VfxParts.flat(p, buf, end, ab[0], ab[1], b.width() * 3, 0, VfxParts.argb(b.alpha() * .55f, BOLT));
                // A soft halo round the lit arc, what still reads a few blocks away.
                VfxParts.sprite(p, buf, view, pts[pts.length / 2], (float) pts[0].distanceTo(pts[pts.length - 1]) * .55f + b.width(), 0,
                        VfxParts.argb(b.alpha() * .22f, DEEP));
            }
        });
        layers.apply(1).submitCustomGeometry(pose, FLARE, (p, buf) -> {
            for (Bolt b : arcs) {
                if (!b.arc()) continue;
                Vec3[] pts = b.pts();
                VfxParts.sprite(p, buf, view, pts[0], b.width() * 1.1f, 0, VfxParts.argb(b.alpha(), HOT));
                VfxParts.sprite(p, buf, view, pts[pts.length - 1], b.width() * 1.1f, 0, VfxParts.argb(b.alpha(), HOT));
            }
        });
    }

    /** The crackles a stretch goes out with as it discharges: a small arc lying on each joint, flickering. */
    private void crackles(PoseStack pose, IntFunction<OrderedSubmitNodeCollector> layers, VfxParts.View view, double now, long beat) {
        List<Node> dying = new ArrayList<>();
        for (Node nd : nodes) {
            float d = nd.discharged(now);
            if (d > 0 && d < .75f && view.cam().distanceToSqr(nd.at()) < FAR * FAR) dying.add(nd);
        }
        if (dying.isEmpty()) return;
        layers.apply(0).submitCustomGeometry(pose, ARCS_BODY, (p, buf) -> {
            for (Node nd : dying) crackle(p, buf, nd, now, beat, true);
        });
        layers.apply(1).submitCustomGeometry(pose, ARCS, (p, buf) -> {
            for (Node nd : dying) crackle(p, buf, nd, now, beat, false);
        });
    }

    private static void crackle(PoseStack.Pose pose, VertexConsumer buf, Node nd, double now, long beat, boolean body) {
        float a = 1 - nd.discharged(now) / .75f;
        float r = (.32f + .14f * (float) unit(nd.seed(), 9, beat)) * Math.max(.6f, nd.width()) * (body ? 1.05f : 1);
        flatFrame(pose, buf, nd.at().add(nd.n().scale(.03)), nd.side(), nd.dir(), r, (float) (unit(nd.seed(), 10, beat) * Mth.TWO_PI),
                (int) (unit(nd.seed(), 11, beat) * 4), 2, 2, VfxParts.argb(body ? .8f * a : a, body ? STROKE : PALE));
    }
}
