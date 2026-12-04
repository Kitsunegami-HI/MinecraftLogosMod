package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A lightning vein that lingers (see VEIN_VFX.md): the ground it crawled over stays charged and crackling, not spiked
 * (the maintainer's call), after Piloto's {@code EnchantedGround_Shock} (electric noise over the ground, crackles,
 * flecks, a flash of light). Where the head passed lies a wide charged strip casting blue light round it: a deep blue
 * body (so it reads on sunlit stone) under a web of current and a wavy stream of light running along it, a jagged
 * white crack down its middle with pulses of current racing along it. Over it arcs keep leaping, about one a block at
 * any moment, low ones and ones bridging two or three blocks, each a white core in a blue or violet glow with a flash
 * where it touches down, jagged anew every tick; every few ticks somewhere a tall bolt snaps two or three blocks up out
 * of it with a flash and a pool of light on the ground; tiny arcs twitch all over it, crackles pop flat on it and
 * sparks spit off it. At the end of its time each stretch discharges, the oldest first: it flares, crackles and goes
 * out.
 */
final class LightningLingeringVeinVisual extends LightningVeinVisual {
    private static final RenderType CURRENT = VfxParts.add("charge_aura/uvs_lightning014_d");
    /** Joints of the crack laid per block crawled, and no more joints than this for one head. */
    private static final double PER_BLOCK = 2.5;
    private static final int MAX_NODES = 220;
    /** Ticks a fresh stretch glows white-hot, and at most this many ticks for a stretch to discharge at its end. */
    private static final float STRIKE = 6, DISCHARGE = 12;
    /** Arc slots per block of the strip (each lit most of the time, so about one arc a block), and at most this many. */
    private static final float ARCS_PER_BLOCK = 1.6f;
    private static final int MAX_ARCS = 18, MAX_SNAPS = 3, MAX_POPS = 8, MAX_TWITCHES = 14;
    /** Ticks a tall bolt snapping up stays lit. */
    private static final float SNAP_LIT = 4.5f;
    /** Beyond this far from the camera no arcs or crackles are drawn, and beyond this no tiny twitches. */
    private static final double FAR = 64, TWITCH_FAR = 32;
    /** The least distance between the strip's marks, in blocks: a slow vein lays a few a block, not ten. */
    private static final double WAKE_SPACING = .3;

    /**
     * A joint of the crack: {@code on} where the head passed, {@code at} where the crack runs (a little to one side), on
     * the surface facing {@code n}; {@code along} the way crawled up to it; laid at {@code laid}, gone at {@code until};
     * {@code joined} unless joints were skipped (at {@link #MAX_NODES}) between it and the one before.
     */
    private record Node(int id, Vec3 on, Vec3 at, Vec3 n, Vec3 side, Vec3 dir, float width, float height, float along,
            long laid, long until, long seed, boolean joined) {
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
    /** Where the head stood, for the strip, a mark every {@link #WAKE_SPACING} blocks or so; made once the linger is known. */
    private VeinWake wake;
    private int nextId;
    private float along;
    /** Whether joints were skipped (at {@link #MAX_NODES}) since the last one laid: the crack is broken there. */
    private boolean skipped;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            if (wake == null) wake = new VeinWake(Math.max(1, vein.linger()), WAKE_SPACING);
            wake.follow(vein, now);
            lay(vein, r, now);
            Vec3 head = vein.pos().add(n.scale(size(vein) * .4));
            spit(head, n, vein.dir().scale(.2), r, now, 1 + r.nextInt(2), Math.max(.6f, vein.width() * .8f));
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            struck(level, vein, r, now);
        }
        nodes.removeIf(nd -> nd.until() <= now);
        if (wake != null) wake.prune(now);
        sparks.prune(now);
        if (!nodes.isEmpty()) {
            // Sparks spat where an arc or a tall bolt has just struck, and now and then one off the strip.
            arcs(now, now, null, null, r);
            if (r.nextInt(2) == 0) {
                Node nd = nodes.get(r.nextInt(nodes.size()));
                if (nd.shown(now) > .5f) spit(nd.at().add(nd.n().scale(.05)), nd.n(), Vec3.ZERO, r, now, 1, .7f);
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
            if (nodes.size() >= MAX_NODES) {
                skipped = true;
                return;
            }
            int id = nextId++;
            // Mostly to and fro, now and then twice the same way.
            float sign = (id % 2 == 0 ? 1 : -1) * (r.nextFloat() < .25f ? -1 : 1);
            Vec3 at = on.add(side.scale(sign * (.05f + .13f * r.nextFloat()) * w));
            nodes.add(new Node(id, on, at, n, side, dir, w, vein.height(), along, now, until, r.nextLong(), !skipped));
            skipped = false;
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
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        if (!nodes.isEmpty()) {
            if (wake != null && wake.marks().size() > 1) strip(pose, now, beat, Math.max(1, vein.linger()));
            crack(pose, view, now);
            double close = nearest(view.cam());
            if (close < FAR * FAR) {
                crackles(pose, now, beat);
                List<Bolt> arcs = new ArrayList<>(MAX_ARCS + MAX_SNAPS * 3 + MAX_TWITCHES);
                List<Flash> flashes = new ArrayList<>(MAX_ARCS * 2 + MAX_SNAPS * 2);
                // The tiny twitches only near enough to be made out.
                if (close < TWITCH_FAR * TWITCH_FAR) twitches(now, beat, arcs);
                arcs(now, beat, arcs, flashes, null);
                flashes(pose, layers, view, flashes);
                bolts(pose, layers, view, arcs);
            }
        }
        if (!vein.ended()) {
            // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
            Vec3 at = frozen && wake != null && !wake.isEmpty() ? wake.last().at() : vein.at(partialTick);
            float size = size(vein) * 1.25f;
            Node last = nodes.isEmpty() ? null : nodes.getLast();
            // Not across a stretch skipped at MAX_NODES: the crack is broken there.
            if (last != null && !skipped && last.at().distanceToSqr(at) > .01) {
                // The bolt the head draws the crack with.
                Vec3 from = at.add(vein.normal().scale(size * .5));
                double len = from.distanceTo(last.at());
                bolts(pose, layers, view, List.of(new Bolt(bolt(seed ^ beat * 0x5851F42DL, from, last.at(), vein.normal(), .12 * len, .1 * len, 8),
                        .05f * Math.max(.7f, vein.width()), strobe(seed, beat), false, ELECTRIC)));
            }
            head(pose, view, at, vein.normal(), size, now, 1);
        }
        burst(pose, view, vein, now);
        layers.add(MOTES, o -> sparks.submit(pose, o, STREAK, view, now));
        layers.flush(out, 0);
        pose.popPose();
    }

    /**
     * The squared distance from the camera at {@code cam} to the nearest joint of the crack, or to the first found
     * within {@link #TWITCH_FAR} (near enough for every detail).
     */
    private double nearest(Vec3 cam) {
        double close = Double.MAX_VALUE;
        for (Node nd : nodes) {
            close = Math.min(close, cam.distanceToSqr(nd.at()));
            if (close < TWITCH_FAR * TWITCH_FAR) break;
        }
        return close;
    }

    // ---- the strip -----------------------------------------------------------------------------

    /**
     * The charged strip along where the head passed, each stretch timed as the crack there: a deep blue body
     * (blended, its cloudy texture breaking it up); over it a web of current crawling along, a fainter violet one
     * crawling back, and a wavy stream of light racing along its middle; all flaring white as it is struck and as it
     * discharges.
     */
    private void strip(PoseStack pose, double now, long beat, int linger) {
        float jump = (float) unit(seed, 71, beat / 3) * .4f, end = wake.last().along();
        // The light it casts on the surface round it, across it the middle column of the glow texture: blended, so it
        // tints sunlit stone blue, and a little added light for the night.
        layers.add(SHINE, pose, GLOW_BODY, (p, buf) -> band(p, buf, wake.marks(), now, 1.2f, .1f, .006f, 0, .5f, .5f, 1,
                (m, age) -> VfxParts.argb(.42f * ends(m, end) * shown(age, linger) * (1 + .5f * hot(age, linger)), ELECTRIC)));
        layers.add(LIGHT, pose, GLOW, (p, buf) -> band(p, buf, wake.marks(), now, 1.1f, .1f, .03f, 0, .5f, .5f, 1,
                (m, age) -> VfxParts.argb(.15f * ends(m, end) * shown(age, linger) * (1 + hot(age, linger)), ELECTRIC)));
        layers.add(GROUND, pose, CLOUD_BODY, (p, buf) -> band(p, buf, wake.marks(), now, .5f, .5f, .012f, .3f,
                (float) unit(seed, 72, 0) * 5, .5f, .6f, (m, age) -> VfxParts.argb(.88f * ends(m, end) * shown(age, linger), DEEP)));
        layers.add(LIGHT, pose, WEB, (p, buf) -> {
            band(p, buf, wake.marks(), now, .47f, .35f, .02f, .55f, jump - (float) (now * .05), .5f, .8f, (m, age) -> {
                float hot = hot(age, linger);
                return VfxParts.argb(.85f * ends(m, end) * shown(age, linger) * (1 + hot), VfxParts.lerpColor(ELECTRIC, PALE, hot));
            });
            band(p, buf, wake.marks(), now, .42f, .3f, .022f, .38f, (float) (now * .03) - jump, .3f, .6f, (m, age) ->
                    VfxParts.argb(.6f * ends(m, end) * shown(age, linger), VIOLET));
        });
        layers.add(LIGHT, pose, CURRENT, (p, buf) -> band(p, buf, wake.marks(), now, .36f, .4f, .025f, .45f,
                (float) (-now * .14), .5f, 1, (m, age) -> {
                    float hot = hot(age, linger);
                    return VfxParts.argb(.6f * ends(m, end) * shown(age, linger) * (1 + hot), VfxParts.lerpColor(ELECTRIC, HOT, hot));
                }));
    }

    /** How much of the strip shows where mark {@code m} lies: drawn in at where the head set out and where it is or stopped ({@code end}). */
    private static float ends(VeinWake.Mark m, float end) {
        return starts(m.along()) * VfxParts.smooth(0, .4f * Math.max(.6f, m.width()), end - m.along());
    }

    /** How white-hot what was laid {@code age} ticks ago burns: fresh, or flaring as it discharges. */
    private static float hot(double age, int linger) {
        float d = discharged(age, linger);
        return Math.max(1 - VfxParts.smooth(0, STRIKE, (float) age), d <= 0 || d >= .5f ? 0 : Mth.sin(Mth.PI * d / .5f));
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

    // ---- the crack -----------------------------------------------------------------------------

    /** How bright joint {@code nd} is: struck white-hot, flaring as it discharges, gone after. */
    private static float bright(Node nd, double now) {
        return nd.shown(now) * (1 + .8f * nd.strike(now) + 1.2f * nd.flare(now));
    }

    /** How white joint {@code nd} burns: fresh, flaring, or where a pulse of current is running along it. */
    private static float white(Node nd, double now) {
        float pulse = (float) Math.pow(Math.max(0, Math.cos(Mth.TWO_PI * (nd.along() * .4 - now * .09))), 8);
        return Math.max(Math.max(nd.strike(now), nd.flare(now)), pulse);
    }

    /**
     * The crack down the strip's middle, joint to joint (not round a corner): a deep blue stroke, and over it a blue
     * glow and a white core, pulses of white light running along it.
     */
    private void crack(PoseStack pose, VfxParts.View view, double now) {
        Vec3 cam = view.cam();
        layers.add(GROUND, pose, LINE_BODY, (p, buf) -> segments(p, buf, cam, .016, .28f, (nd, k) ->
                VfxParts.argb(.9f * nd.shown(now) * k, DEEP)));
        layers.add(LIGHT, pose, LINE, (p, buf) -> {
            segments(p, buf, cam, .028, .42f, (nd, k) -> VfxParts.argb(.5f * Math.min(1.6f, bright(nd, now)) * k, ELECTRIC));
            segments(p, buf, cam, .03, .16f, (nd, k) -> VfxParts.argb(.85f * Math.min(1.3f, bright(nd, now)) * k, ELECTRIC));
            segments(p, buf, cam, .032, .07f, (nd, k) -> VfxParts.argb(Math.min(1, (.55f + .45f * white(nd, now)) * bright(nd, now)) * k,
                    VfxParts.lerpColor(PALE, HOT, white(nd, now))));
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
            if (a != null && a.id() + 1 == b.id() && b.joined() && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0)) {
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

    // ---- crackling current ---------------------------------------------------------------------

    /**
     * Twitches of current low over the strip, about one and a half a block, each a tiny arc a quarter to two thirds of
     * a block long hopping between two points of it, somewhere new every tick: under the leaping arcs they keep the
     * whole strip crackling, and give it body when it is seen low from the side.
     */
    private void twitches(double now, long beat, List<Bolt> bolts) {
        int first = nodes.getFirst().id(), span = nodes.getLast().id() - first;
        if (span < 1) return;
        int count = Mth.clamp(Math.round((float) (span / PER_BLOCK) * 1.5f), 1, MAX_TWITCHES);
        for (int i = 0; i < count; i++) {
            long s = seed ^ i * 0x632BE5ABL ^ beat * 0x9E3779B97F4A7C15L;
            Node nd = node(first + (int) (unit(s, 1, 0) * (span + 1)));
            if (nd == null) continue;
            float shown = nd.shown(now) * starts(nd.along());
            if (shown < .1f) continue;
            float h = Mth.clamp(nd.height(), .6f, 1.6f), w = Math.max(.7f, nd.width());
            double turn = Mth.TWO_PI * unit(s, 2, 0), len = (.25 + .4 * unit(s, 3, 0)) * w;
            Vec3 across = nd.side().scale(Math.cos(turn)).add(nd.dir().scale(Math.sin(turn)));
            Vec3 mid = nd.on().add(nd.side().scale((unit(s, 4, 0) - .5) * .6 * w)).add(nd.n().scale(.03));
            Vec3 from = mid.subtract(across.scale(len * .5)), to = mid.add(across.scale(len * .5));
            bolts.add(new Bolt(bolt(s, from, to, nd.n(), .18 * len, (.15 + .25 * unit(s, 5, 0)) * h * len, 7), .022f * w,
                    shown * (1 + .5f * Math.max(nd.strike(now), nd.flare(now))), true, i % 3 == 0 ? VIOLET : ELECTRIC));
        }
    }

    // ---- arcs ----------------------------------------------------------------------------------

    /**
     * The arcs and bolts alive at {@code now}, into {@code bolts} with the flashes where they touch the surface in
     * {@code flashes}; or, given {@code sparksFrom}, only those striking this very tick, spitting sparks where they
     * touch. About {@link #ARCS_PER_BLOCK} arc slots a block of the strip, each striking every 6–10 ticks somewhere
     * new and lit for most of that: from half a block to three apart, a third of a block to a block high. And one to
     * three tall bolts snapping two or three blocks up out of it every 9–14 ticks, forking at the top, with a flash and
     * a pool of light at the foot. Each is jagged anew every tick and flickers.
     */
    private void arcs(double now, long beat, List<Bolt> bolts, List<Flash> flashes, RandomSource sparksFrom) {
        boolean justStruck = sparksFrom != null;
        int first = nodes.getFirst().id(), span = nodes.getLast().id() - first;
        if (span < 2) return;
        float blocks = (float) (span / PER_BLOCK);
        int slots = Mth.clamp(Math.round(blocks * ARCS_PER_BLOCK), 1, MAX_ARCS), snaps = Mth.clamp(1 + (int) (blocks / 4), 1, MAX_SNAPS);
        for (int i = 0; i < slots + snaps; i++) {
            boolean snap = i >= slots;
            float period = snap ? 9 + (i * 7) % 6 : 6 + (i * 3) % 5, lit = snap ? SNAP_LIT : period * .8f;
            double a = now / period + unit(seed, 81, i);
            long cycle = (long) Math.floor(a);
            float age = (float) ((a - cycle) * period);
            if (age > lit || justStruck && age >= 1) continue;
            long s = seed ^ i * 0x9E3779B97F4A7C15L ^ cycle * 0x632BE5AB5L;
            Node na = node(first + (int) (unit(s, 1, 0) * (span + 1)));
            if (na == null) continue;
            float alive = na.shown(now);
            if (alive <= .05f) continue;
            float w = Mth.clamp(na.width(), .7f, 1.6f), h = Mth.clamp(na.height(), .6f, 1.6f);
            Vec3 n = na.n(), from = na.at().add(n.scale(.03));
            // Bright the tick it strikes, then flickering, then gone.
            float flick = unit(s, 5, beat) < .2 && age > 1 ? .45f : 1;
            float alpha = alive * flick * (age < 1 ? 1.25f : .9f) * (1 - VfxParts.smooth(lit - 1.5f, lit, age));
            if (snap) {
                if (justStruck) {
                    spit(from, n, Vec3.ZERO, sparksFrom, (long) now, 5, 1.1f);
                    continue;
                }
                snap(s, beat, na, from, w, h, age, alpha, bolts, flashes);
                continue;
            }
            // Mostly short hops, now and then one bridging two or three blocks.
            double reach = .5 + 2.4 * Math.pow(unit(s, 2, 0), 2.2);
            int gap = Math.max(1, (int) Math.round(reach * PER_BLOCK));
            Node nb = partner(na, unit(s, 3, 0) < .5 ? gap : -gap);
            if (nb == null) nb = partner(na, unit(s, 3, 0) < .5 ? -gap : gap);
            if (nb == null || !na.n().equals(nb.n())) continue;
            alpha *= Math.min(1, nb.shown(now) / Math.max(.05f, alive));
            Vec3 to = nb.at().add(n.scale(.03));
            if (justStruck) {
                spit(from, n, Vec3.ZERO, sparksFrom, (long) now, 1, .7f);
                spit(to, n, Vec3.ZERO, sparksFrom, (long) now, 1, .7f);
                continue;
            }
            double dist = from.distanceTo(to);
            double bow = Mth.clamp(dist * (.35 + .4 * unit(s, 4, 0)), .3, 1.2) * h;
            Vec3[] pts = bolt(s ^ beat * 0x5851F42DL, from, to, n, .1 + .12 * dist, bow, Mth.clamp((int) (dist * 5) + 6, 8, 16));
            float width = (.038f + .018f * (float) unit(s, 6, 0)) * w * (age < 1 ? 1.35f : 1);
            bolts.add(new Bolt(pts, width, alpha, true, unit(s, 7, 0) < .3 ? VIOLET : ELECTRIC));
            flashes.add(new Flash(from, n, .26f * w, alpha * .8f, false));
            flashes.add(new Flash(to, n, .26f * w, alpha * .8f, false));
        }
    }

    /**
     * The joint {@code by} ids from {@code na} for an arc to leap to, if it is still there and the way between them is
     * about as long as the ids say: joints skipped at {@link #MAX_NODES} keep the ids running on over a far longer way.
     */
    private Node partner(Node na, int by) {
        Node nb = node(na.id() + by);
        return nb != null && Math.abs(nb.along() - na.along()) <= Math.abs(by) / PER_BLOCK * 1.5 ? nb : null;
    }

    /** A tall bolt snapping up out of the strip at {@code from}, forking at the top, with a flash and a pool of light at its foot. */
    private void snap(long s, long beat, Node na, Vec3 from, float w, float h, float age, float alpha, List<Bolt> bolts, List<Flash> flashes) {
        Vec3 n = na.n();
        double tall = (2 + unit(s, 8, 0)) * h;
        Vec3 top = from.add(n.scale(tall)).add(na.side().scale((unit(s, 9, 0) - .5) * tall * .5)).add(na.dir().scale((unit(s, 10, 0) - .5) * tall * .4));
        Vec3[] pts = bolt(s ^ beat * 0x2545F491L, from, top, na.side(), .14 * tall, .12 * tall, 16);
        bolts.add(new Bolt(pts, .075f * w * (age < 1 ? 1.3f : 1), alpha, false, ELECTRIC));
        // Two forks off its upper half, dying out in the air.
        for (int f = 0; f < 2; f++) {
            Vec3 joint = pts[8 + f * 3 + (int) (unit(s, 11 + f, beat) * 2)];
            Vec3 out = na.side().scale(unit(s, 13 + f, 0) < .5 ? -1 : 1).add(n.scale(.6)).add(na.dir().scale(unit(s, 15 + f, beat) - .5));
            double len = tall * (.25 + .2 * unit(s, 17 + f, beat));
            Vec3 tip = joint.add(out.normalize().scale(len));
            bolts.add(new Bolt(bolt(s ^ beat * 0x1B873593L ^ f, joint, tip, n, .15 * len, .1 * len, 7), .035f * w, alpha * .85f, false, VIOLET));
        }
        flashes.add(new Flash(na.at(), n, .85f * w, alpha, true));
        flashes.add(new Flash(na.at(), n, 1.7f * w, alpha * .45f, false));
    }

    /**
     * Crackles on the strip: small arcs lying flat on it, popping up somewhere new every few ticks for a couple of ticks
     * each; and as each stretch discharges, one on every joint of it, flickering.
     */
    private void crackles(PoseStack pose, double now, long beat) {
        record Pop(Vec3 at, Vec3 a, Vec3 b, float r, float turn, int frame, float alpha, int rgb) {}
        List<Pop> pops = new ArrayList<>(MAX_POPS + 16);
        int first = nodes.getFirst().id(), span = nodes.getLast().id() - first;
        int count = Mth.clamp(Math.round((float) (span / PER_BLOCK) * .8f), 1, MAX_POPS);
        for (int i = 0; i < count; i++) {
            float period = 3 + i % 3;
            double a = now / period + unit(seed, 95, i);
            long cycle = (long) Math.floor(a);
            if ((a - cycle) * period > 2) continue;
            long s = seed ^ i * 0x2545F491L ^ cycle * 0x9E3779B97F4A7C15L;
            Node nd = node(first + (int) (unit(s, 1, 0) * (span + 1)));
            if (nd == null || nd.shown(now) < .1f) continue;
            Vec3 at = nd.on().add(nd.side().scale((unit(s, 2, 0) - .5) * .7 * nd.width())).add(nd.n().scale(.035));
            pops.add(new Pop(at, nd.side(), nd.dir(), (.26f + .16f * (float) unit(s, 3, 0)) * Math.max(.7f, nd.width()),
                    (float) (unit(s, 4, beat) * Mth.TWO_PI), (int) (unit(s, 5, beat) * 4), nd.shown(now), i % 3 == 0 ? VIOLET : PALE));
        }
        for (Node nd : nodes) {
            float d = nd.discharged(now);
            if (d <= 0 || d >= .75f || pops.size() >= MAX_POPS + 16) continue;
            pops.add(new Pop(nd.at().add(nd.n().scale(.035)), nd.side(), nd.dir(), (.32f + .14f * (float) unit(nd.seed(), 9, beat)) * Math.max(.6f, nd.width()),
                    (float) (unit(nd.seed(), 10, beat) * Mth.TWO_PI), (int) (unit(nd.seed(), 11, beat) * 4), 1 - d / .75f, HOT));
        }
        if (pops.isEmpty()) return;
        layers.add(GROUND, pose, ARCS_BODY, (p, buf) -> {
            for (Pop c : pops) flatFrame(p, buf, c.at(), c.a(), c.b(), c.r() * 1.08f, c.turn(), c.frame(), 2, 2, VfxParts.argb(.85f * c.alpha(), DEEP));
        });
        layers.add(LIGHT, pose, ARCS, (p, buf) -> {
            for (Pop c : pops) flatFrame(p, buf, c.at(), c.a(), c.b(), c.r(), c.turn(), c.frame(), 2, 2, VfxParts.argb(c.alpha(), c.rgb()));
        });
    }
}
