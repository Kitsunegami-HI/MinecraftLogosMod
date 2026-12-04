package dev.logos.client;

import java.util.ArrayDeque;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.world.phys.Vec3;

/**
 * Where a head of a vein has been, tick by tick: the shared part of the passing looks (see VEIN_VFX.md), for what a
 * passing head leaves behind it for a moment. {@link #follow} records where the head stands each tick it crawls;
 * {@link #ribbon} lays a strip on the surface along the way, each stretch fading by its own age; {@link Spacer} spaces
 * things out evenly along what the head crawled; {@link #crescent} is the standing crescent a slash rides the head as.
 */
public final class VeinWake {
    /**
     * Where the head stood at tick {@code tick}: on the surface facing {@code n} (unit), heading {@code dir} (unit,
     * along the surface), {@code side} square to both; {@code width}/{@code height} the vein's; {@code along} how far
     * the head had crawled by then.
     */
    public record Mark(Vec3 at, Vec3 n, Vec3 dir, Vec3 side, float width, float height, long tick, float along) {}

    /** What colour (ARGB) the strip is where {@code m} lies, {@code age} ticks after the head stood there; 0 alpha leaves it out. */
    @FunctionalInterface
    public interface Shade {
        int argb(Mark m, double age);
    }

    /** One spot laid along the way: on the surface at {@code at} facing {@code n}, heading {@code dir}, {@code side} across. */
    @FunctionalInterface
    public interface Spot {
        void at(Vec3 at, Vec3 dir, Vec3 n, Vec3 side);
    }

    /** The fewest marks kept; a wake kept longer than this many ticks keeps one a tick for as long as it is kept. */
    private static final int MIN_CAP = 400;

    private final int keep, cap;
    private final double spacing;
    private final ArrayDeque<Mark> marks = new ArrayDeque<>();
    private float along;

    /** Keeping each mark {@code keep} ticks, one a tick. */
    public VeinWake(int keep) {
        this(keep, 0);
    }

    /**
     * Keeping each mark {@code keep} ticks, at least {@code spacing} blocks apart: the newest mark moves on with the head
     * until it is that far from the one before. A lingering look that keeps its wake for many seconds takes this, so a
     * slow vein lays a few marks a block instead of ten.
     */
    public VeinWake(int keep, double spacing) {
        this.keep = keep;
        this.spacing = spacing;
        this.cap = Math.max(MIN_CAP, keep + 2);
    }

    /** Each tick the head crawls: records where it stands now (and where it came from, the first time). */
    public void follow(LiveVein vein, long now) {
        Vec3 n = vein.normal(), dir = vein.dir();
        Vec3 side = dir.cross(n);
        side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
        if (marks.isEmpty()) marks.addLast(new Mark(vein.prev(), n, dir, side, vein.width(), vein.height(), now, 0));
        along += (float) vein.prev().distanceTo(vein.pos());
        if (spacing > 0 && marks.size() >= 2) {
            Mark newest = marks.removeLast(), before = marks.peekLast();
            // The newest mark has not got far enough from the one before (on the same face) yet: it moves on with the head.
            if (!(newest.n().equals(n) && before.n().equals(n) && before.at().distanceToSqr(newest.at()) < spacing * spacing))
                marks.addLast(newest);
        }
        if (marks.size() >= cap) marks.removeFirst();
        marks.addLast(new Mark(vein.pos(), n, dir, side, vein.width(), vein.height(), now, along));
    }

    /** Drops the marks older than it keeps them. */
    public void prune(long now) {
        while (!marks.isEmpty() && now - marks.peekFirst().tick() >= keep) marks.removeFirst();
    }

    /** Every mark kept, oldest first. */
    public ArrayDeque<Mark> marks() { return marks; }

    public boolean isEmpty() { return marks.isEmpty(); }

    /** The newest mark; null if none. */
    public Mark last() { return marks.peekLast(); }

    /**
     * A strip lying on the surface along the marks, {@code half} × the vein's width to each side, {@code lift} off the
     * surface: the texture's V runs across it (0 at the {@code side} edge, 1 at the other), its U along it,
     * {@code uPerBlock} repeats a block, shifted by {@code uShift}. Each mark is coloured by {@code shade}; a stretch
     * whose ends are both transparent, or that turns a corner (floor to wall), is left out.
     */
    public void ribbon(PoseStack.Pose pose, VertexConsumer buf, double now, float half, float lift, float uPerBlock, float uShift, Shade shade) {
        Mark a = null;
        int ca = 0;
        for (Mark b : marks) {
            int cb = shade.argb(b, now - b.tick());
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && a.at().distanceToSqr(b.at()) > 1e-8) {
                Vec3 sa = a.side().scale(a.width() * half), sb = b.side().scale(b.width() * half);
                Vec3 pa = a.at().add(a.n().scale(lift)), pb = b.at().add(b.n().scale(lift));
                float u0 = a.along() * uPerBlock + uShift, u1 = b.along() * uPerBlock + uShift;
                VfxParts.vertex(pose, buf, pa.add(sa), u0, 0, ca);
                VfxParts.vertex(pose, buf, pa.subtract(sa), u0, 1, ca);
                VfxParts.vertex(pose, buf, pb.subtract(sb), u1, 1, cb);
                VfxParts.vertex(pose, buf, pb.add(sb), u1, 0, cb);
            }
            a = b;
            ca = cb;
        }
    }

    /**
     * Spaces things out along what a head crawls: {@link #each} calls back at points {@code 1 / perBlock} blocks apart
     * along the stretch crawled since the last tick, carrying the remainder over to the next tick, so the spacing is
     * even however fast the head goes.
     */
    public static final class Spacer {
        private final double every;
        private double carried;

        public Spacer(double perBlock) {
            this.every = 1 / perBlock;
        }

        public void each(LiveVein vein, Spot spot) {
            Vec3 from = vein.prev(), to = vein.pos(), n = vein.normal();
            double length = from.distanceTo(to);
            Vec3 dir = length > 1e-6 ? to.subtract(from).scale(1 / length) : vein.dir();
            Vec3 side = dir.cross(n);
            side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
            for (double s = every - carried; s <= length; s += every) spot.at(from.lerp(to, length < 1e-9 ? 1 : s / length), dir, n, side);
            carried = (carried + length) % every;
        }
    }

    /**
     * A crescent standing at {@code at} on the surface facing {@code n}, its convex edge leading along {@code f} and
     * both tips trailing back, the lower one sunk into the surface: {@code length} long and {@code high} tall. It is a
     * strip from the leading edge (V 0) to the inner edge (V 1): {@code lead} at the leading edge, {@code mid} at
     * {@code at} of the way in, {@code inner} at the inner edge (all ARGB), thinning out toward both tips; U runs from
     * tip to tip, {@code uScale} times over, shifted by {@code uShift}. {@code fullness} is how far in the inner edge
     * bulges (0 a thin sliver along the leading edge, 1 a full half moon).
     */
    public static void crescent(PoseStack.Pose pose, VertexConsumer buf, Vec3 at, Vec3 f, Vec3 n, double length, double high,
            float fullness, float midAt, int lead, int mid, int inner, float uScale, float uShift) {
        f = f.subtract(n.scale(f.dot(n)));
        if (f.lengthSqr() < 1e-6) return;
        f = f.normalize();
        // Bottom tip, the bulge's control points (leading edge, inner edge) and top tip, in (along, up).
        double[] bottom = {-.55, -.12}, top = {-.35, 1}, outer = {1.1, .46}, innerAt = {1.1 - fullness, .46};
        Vec3 lastO = null, lastM = null, lastI = null;
        float lastU = 0, lastK = 0;
        int arc = 16;
        for (int i = 0; i <= arc; i++) {
            double t = i / (double) arc;
            Vec3 o = curve(at, f, n, length, high, bottom, outer, top, t), in = curve(at, f, n, length, high, bottom, innerAt, top, t);
            Vec3 m = o.lerp(in, midAt);
            float k = (float) Math.pow(Math.sin(Math.PI * t), .6);
            float u = (float) t * uScale + uShift;
            if (lastO != null) {
                VfxParts.vertex(pose, buf, lastO, lastU, 0, scale(lead, lastK));
                VfxParts.vertex(pose, buf, lastM, lastU, midAt, scale(mid, lastK));
                VfxParts.vertex(pose, buf, m, u, midAt, scale(mid, k));
                VfxParts.vertex(pose, buf, o, u, 0, scale(lead, k));
                VfxParts.vertex(pose, buf, lastM, lastU, midAt, scale(mid, lastK));
                VfxParts.vertex(pose, buf, lastI, lastU, 1, scale(inner, lastK));
                VfxParts.vertex(pose, buf, in, u, 1, scale(inner, k));
                VfxParts.vertex(pose, buf, m, u, midAt, scale(mid, k));
            }
            lastO = o;
            lastM = m;
            lastI = in;
            lastU = u;
            lastK = k;
        }
    }

    private static Vec3 curve(Vec3 at, Vec3 f, Vec3 n, double length, double high, double[] a, double[] b, double[] c, double t) {
        double s = 1 - t;
        double x = s * s * a[0] + 2 * s * t * b[0] + t * t * c[0], y = s * s * a[1] + 2 * s * t * b[1] + t * t * c[1];
        return at.add(f.scale(x * length)).add(n.scale(y * high));
    }

    /** {@code argb} with its alpha times {@code k}. */
    private static int scale(int argb, float k) {
        return VfxParts.argb((argb >>> 24) / 255f * k, argb);
    }
}
