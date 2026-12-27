package dev.logos.client;

import java.util.function.Consumer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.logos.LogosConfig;
import dev.logos.lang.Element;
import dev.logos.lang.Shade;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.phys.Vec3;

/**
 * World-space pen for spells. One continuous, ordered batch, including the transparent darks.
 * Subtract the camera in doubles before emitting vertices, even at the world border.
 */
final class SpellInk {
    static final double TAU = Math.PI * 2;
    static final Vec3 UP = new Vec3(0, 1, 0), X = new Vec3(1, 0, 0), Z = new Vec3(0, 0, 1);
    // Each shape owns four UV units. The vertex shader unpacks this before interpolation.
    static final int THREAD = 0, MIST = 1, STAR = 2, ECLIPSE = 3, SHARD = 4, PETAL = 5,
            FLAME = 6, SEAL = 7, EDGE = 8, PEARL = 9, LACE = 10, SMOKE = 11,
            FACE = 12, GRADIENT = 13, RIP = 14, RIBBON = 15;
    // Each group holds seven explicitly assigned material variants, independent of packet ordinals.
    static final int PANEL = 16, DISK = 24, EMBLEM = 32, FLOOR = 40, VAULT = 48;
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("logos", "core/spell_ink");
    private static final RenderType TYPE = RenderType.create("logos_spell_ink", RenderSetup.builder(
            RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("logos", "pipeline/spell_ink"))
                    .withVertexShader(SHADER).withFragmentShader(SHADER)
                    .withVertexFormat(DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS)
                    .withCull(false).withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA)).build())
            .createRenderSetup());

    record Dye(int hot, int main, int shade, int accent) {
        private static final Dye FIRE = new Dye(0xfff3b8, 0xff6718, 0xc51324, 0xffb42b);
        private static final Dye ICE = new Dye(0xf7ffff, 0x5ae7ff, 0x2552cb, 0xa4baff);
        private static final Dye STORM = new Dye(0xf3ffff, 0x528bff, 0x4b23c2, 0x62faff);
        private static final Dye VOID = new Dye(0xffd7f9, 0xb457ff, 0x250847, 0xff498f);
        private static final Dye ARCANE = new Dye(0xffedfa, 0xeb66ff, 0x7224af, 0xffc477);
        private static final Dye LIFE = new Dye(0xfff9bb, 0x64ed98, 0x00705e, 0xe0ec72);
        private static final Dye STEEL = new Dye(0xfffefa, 0xd8e4ff, 0x555c81, 0xffca87);

        static Dye of(Element element) {
            return switch (element) {
                case FIRE -> FIRE;
                case FROST -> ICE;
                case LIGHTNING -> STORM;
                case VOID -> VOID;
                case PHYSICAL -> STEEL;
                case ARCANE -> ARCANE;
                case LIFE -> LIFE;
            };
        }

        static Dye of(Element element, Shade shade) {
            return shade != null && shade.base() == element
                    ? new Dye(shade.light(), shade.main(), shade.deep(), shade.light()) : of(element);
        }
    }

    final Vec3 eye, right, up;
    private final Vec3 origin;
    private final PoseStack.Pose pose;
    private final VertexConsumer buf;

    private SpellInk(VfxParts.View view, Vec3 origin, PoseStack.Pose pose, VertexConsumer buf) {
        this.origin = origin;
        eye = view.cam();
        right = view.right();
        up = view.up();
        this.pose = pose;
        this.buf = buf;
    }

    static boolean enabled() {
        return !LogosConfig.FX_CLASSIC.get();
    }

    static void draw(CameraRenderState camera, PoseStack stack, SubmitNodeCollector out, Consumer<SpellInk> paint) {
        var view = VfxParts.View.of(camera);
        ShaderPackOverlay.light(out).submitCustomGeometry(stack, TYPE,
                (p, b) -> paint.accept(new SpellInk(view, view.cam(), p, b)));
    }

    /** Items keep their own projection and never enter the world bloom pass. */
    static void item(VfxParts.View view, PoseStack stack, SubmitNodeCollector out, Consumer<SpellInk> paint) {
        out.order(4).submitCustomGeometry(stack, TYPE, (p,b) -> paint.accept(new SpellInk(view, Vec3.ZERO, p, b)));
    }

    static double unit(double t) { return Math.clamp(t, 0, 1); }
    static double frac(double t) { return t - Math.floor(t); }
    static double ease(double t) { t = unit(t); return t * t * (3 - 2 * t); }
    static double seed(int i) {
        int n = i * 0x45d9f3b;
        n = (n ^ n >>> 16) * 0x45d9f3b;
        return ((n ^ n >>> 16) & 0xffff) / 65536.0;
    }
    static int tint(int rgb, double strength) {
        return (int)(unit(strength) * 255 + .5) << 24 | rgb & 0xffffff;
    }
    static int mix(int a, int b, double t) { return VfxParts.lerpColor(a, b, (float)unit(t)); }
    static Vec3 polar(Vec3 x, Vec3 y, double angle) { return x.scale(Math.cos(angle)).add(y.scale(Math.sin(angle))); }
    static Vec3 side(Vec3 axis) { return axis.cross(Math.abs(axis.y) > .92 ? X : UP).normalize(); }
    Vec3 cross(Vec3 point, Vec3 dir) {
        Vec3 n = dir.cross(eye.subtract(point));
        return n.lengthSqr() < 1e-10 ? side(dir) : n.normalize();
    }

    private void vertex(Vec3 p, double u, double v, int color) {
        buf.addVertex(pose, (float)(p.x - origin.x), (float)(p.y - origin.y), (float)(p.z - origin.z))
                .setColor(color).setUv((float)u, (float)v).setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
    }

    void quad(int brush, Vec3 c, Vec3 a, Vec3 b, int color) {
        if ((color >>> 24) == 0) return;
        int u = 4 * brush;
        vertex(c.subtract(a).subtract(b), u - 1, -1, color);
        vertex(c.add(a).subtract(b), u + 1, -1, color);
        vertex(c.add(a).add(b), u + 1, 1, color);
        vertex(c.subtract(a).add(b), u - 1, 1, color);
    }

    /** A material with its own clock. The clock is constant across the quad, including frozen previews. */
    void surface(int shape, Element element, Vec3 center, Vec3 x, Vec3 y, double tick, int color) {
        patch(shape, element, center.subtract(x).subtract(y), center.add(x).subtract(y),
                center.add(x).add(y), center.subtract(x).add(y), -1, -1, 1, 1, tick, color);
    }

    void patch(int shape, Element element, Vec3 a, Vec3 b, Vec3 c, Vec3 d, double u0, double v0,
               double u1, double v1, double tick, int color) {
        int channel = switch (element) {
            case PHYSICAL -> 0;
            case FIRE -> 1;
            case FROST -> 2;
            case LIGHTNING -> 3;
            case VOID -> 4;
            case ARCANE -> 5;
            case LIFE -> 6;
        };
        double u = 4 * (shape + channel), v = 4 * Math.floor(frac(tick / 480) * 1440);
        vertex(a, u + u0, v + v0, color);
        vertex(b, u + u1, v + v0, color);
        vertex(c, u + u1, v + v1, color);
        vertex(d, u + u0, v + v1, color);
    }

    /** A double-ended faceted solid. The shoulder lies at a fraction of the length. */
    void crystal(Vec3 base, Vec3 tip, double radius, double shoulder, int faces, double spin,
                 int dark, int bright, double alpha) {
        Vec3 axis = tip.subtract(base);
        if (radius < .0001 || axis.lengthSqr() < 1e-8 || alpha < .004) return;
        axis = axis.normalize();
        Vec3 x = side(axis), y = axis.cross(x), center = base.lerp(tip, shoulder);
        Vec3 prev = center.add(polar(x, y, spin).scale(radius));
        for (int j = 1; j <= faces; j++) {
            double angle = spin + TAU * j / faces;
            Vec3 next = center.add(polar(x, y, angle).scale(radius));
            double sun = .46 + .32 * Math.cos(angle + .55) + .16 * (j % 2);
            int edge = tint(mix(dark, bright, sun), alpha);
            vertex(base, 48, 0, tint(dark, alpha*.88));
            vertex(prev, 47, .5, edge);
            vertex(tip, 48, 1, tint(bright, alpha));
            vertex(next, 49, .5, tint(mix(dark, bright, sun*.61), alpha));
        }
        line(prev, tip, radius*.095, 0, tint(bright, alpha), tint(bright, alpha));
    }

    /** A quadratic stroke in 3D. Widths are half-widths in the view-facing plane. */
    void curve(Vec3 a, Vec3 control, Vec3 b, double w, double end, int ca, int cb, int steps) {
        Vec3 previous = a, edge = cross(a, control.subtract(a)).scale(w);
        int before = ca;
        for (int i = 1; i <= steps; i++) {
            double k = (double)i / steps;
            Vec3 q = a.lerp(control, k), r = control.lerp(b, k);
            Vec3 p = q.lerp(r, k);
            Vec3 n = cross(p, r.subtract(q)).scale(w + k * (end - w));
            if (n.dot(edge) < 0) n = n.scale(-1);
            int color = tint(mix(ca & 0xffffff, cb & 0xffffff, k), ((ca >>> 24)*(1-k) + (cb >>> 24)*k)/255);
            strip(THREAD, previous, p, edge, n, before, color, 0, 1);
            previous = p;
            edge = n;
            before = color;
        }
    }

    void sprite(int brush, Vec3 c, double w, double h, double roll, int color) {
        double a = Math.cos(roll), b = Math.sin(roll);
        quad(brush, c, right.scale(a * w).add(up.scale(b * w)), up.scale(a * h).subtract(right.scale(b * h)), color);
    }

    void glow(Vec3 at, double radius, int rgb, double amount) {
        sprite(MIST, at, radius, radius, 0, tint(rgb, amount));
    }

    void star(Vec3 at, double radius, double roll, int rgb, double amount) {
        sprite(STAR, at, radius, radius * .74, roll, tint(rgb, amount));
    }

    /** Shared edges across strips keep helices smooth when the camera turns. */
    void strip(int brush, Vec3 a, Vec3 b, Vec3 wa, Vec3 wb, int ca, int cb, double va, double vb) {
        int u = 4 * brush;
        vertex(a.subtract(wa), u - 1, va, ca);
        vertex(a.add(wa), u + 1, va, ca);
        vertex(b.add(wb), u + 1, vb, cb);
        vertex(b.subtract(wb), u - 1, vb, cb);
    }

    void line(Vec3 a, Vec3 b, double w, double end, int ca, int cb) {
        Vec3 n = cross(a, b.subtract(a));
        strip(THREAD, a, b, n.scale(w), n.scale(end), ca, cb, 0, 1);
    }

    /** Taper both ends of an open arc. A complete turn instead joins seamlessly. */
    void arc(Vec3 c, Vec3 x, Vec3 y, double start, double turn, double width, int color, int count) {
        boolean closed = Math.abs(turn) >= TAU - .0001;
        Vec3 arm = polar(x, y, start), p = c.add(arm);
        Vec3 w = closed ? cross(p, polar(x, y, start + Math.PI / 2)).scale(width) : Vec3.ZERO;
        for (int i = 1; i <= count; i++) {
            double k = (double)i / count, angle = start + turn * k;
            Vec3 q = c.add(polar(x, y, angle));
            Vec3 n = cross(q, polar(x, y, angle + Math.PI / 2)).scale(width * (closed ? 1 : Math.sin(Math.PI * k)));
            if (n.dot(w) < 0) n = n.scale(-1);
            strip(THREAD, p, q, w, n, color, color, 0, 1);
            w = n;
            p = q;
        }
    }
}
