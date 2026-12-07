package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * What both void vein looks share (see VEIN_VFX.md): the head tears the ground open, and the tear shows the ground to be
 * a thin crust over the void. The tear is a strip on the surface along where the head crawled, drawn by
 * {@code void_vein_rift.fsh}: through its slit the torn faces of the crust glow violet and below them lie the end
 * portal's stars and the void's nebula in parallax, the mod's open void as the void ray, field and damage show it,
 * here with depth; round it the lips glow and cracks run out into the ground. Each look says how open the slit is,
 * how fresh, and how much shows, by the age of each stretch. At the head an eye of the void spins on the surface, a
 * swirl round a small round tear onto the stars with violet rings closing in on it, after Piloto's
 * {@code BlackHole_Void} and {@code EnchantedGround_Void}. Chunks of the ground torn loose by the lips float over the
 * slit until it seals and draws them back in; pale specks are drawn down into the void, with dark ones among them so
 * it reads by day. The strip goes in before everything else ({@code order(-1)}) and the light after ({@code order(1)}),
 * so the glows always lie over the dark of the slit: every layer is kept in {@link #layers} and handed over lowest
 * first at the end of each submit ({@link #flush}), so a shader pack draws them in the same order.
 */
abstract class VoidVeinVisual implements VeinVisual {
    /** The void's violet and its pale light (VoidWrapVisual, VoidDamageVisual), a deep violet, and near-black. */
    static final int VIOLET = 0x9A28FF, PALE = 0xD5A8FF, DUSK = 0x3A1070, NIGHT = 0x0C0322;
    /** Blocks the tear's numbers are scaled by in its vertex colour ({@code void_vein_rift.fsh}'s SLIT and STRIP). */
    private static final float SLIT = 2, STRIP = 4;
    /** The strip's half width, as a share of the vein's width: the slit and the glowing ground round it. */
    private static final float STRIP_SHARE = .8f;
    /** How far the strip lies off the surface. */
    private static final double LIFT = .018;
    /** Beyond this far from the camera nothing is drawn; beyond {@link #NEAR} only the tear. */
    static final double FAR = 128, NEAR = 64;

    private static final Identifier PORTAL = Identifier.withDefaultNamespace("textures/entity/end_portal/end_portal.png");
    private static final RenderType TEAR = tear();
    /** A round tear onto the void: the void ray's ({@code void_ray_geometry.fsh}, {@code VOID_RAY_RIFT}). */
    static final RenderType ORB = orb();
    private static final RenderType SHEEN = VfxParts.add("void_ray/dot"), VEIL = VfxParts.add("void_beam/flow");
    static final RenderType SWIRL_SHADE = VfxParts.blend("void_beam/energy"), SWIRL = VfxParts.add("void_beam/energy");
    static final RenderType RING = VfxParts.add("void_ray/ring"), HALO = VfxParts.add("void_impact/glow"),
            HAZE = VfxParts.blend("void_impact/glow");
    static final RenderType MOTE = VfxParts.add("void_damage/mote"), SHADE_MOTE = VfxParts.blend("void_damage/mote");
    /** The most specks, and dark specks, one head keeps at once. */
    private static final int MAX_MOTES = 64, MAX_SHADES = 24;
    /**
     * The layers of {@link #layers}, handed over from {@code out.order(-1)} up: the tear's strip under everything
     * ({@code order(-1)}); the chunks, specks, hazes and deep shades ({@code order(0)}); the light ({@code order(1)}).
     */
    static final int UNDER = 0, BODIES = 1, GLOWS = 2;
    /** The {@code out.order(n)} layer 0 is handed over in. */
    private static final int FIRST = -1;

    /** One end of a stretch of the tear, and how open, fresh and shown it is there (0 to 1). */
    private record End(Vec3 at, Vec3 n, Vec3 dir, Vec3 side, float along, float width, float open, float fresh, float shown) {}

    /** What a stretch of the tear is drawn as. */
    private enum Layer { TEAR, SHEEN, VEIL }

    /**
     * A chunk of the ground torn loose at {@code at} by the lip (on the surface facing {@code n}), {@code size} half its
     * edge, turned {@code turn} and tumbling {@code spin} a tick round {@code axis}, wearing {@code sprite} shaded
     * {@code tint} by the light there: it floats up {@code high} from {@code born}, and from {@code until} less
     * {@link #SINK} it is drawn back down into the slit at {@code into}, gone at {@code until}.
     */
    private record Shard(Vec3 at, Vec3 into, Vec3 n, float size, Quaternionf turn, Vector3f axis, float spin, float high,
            TextureAtlasSprite sprite, int tint, long born, long until) {}

    /** Ticks a shard takes to float up, and to be drawn back in. */
    private static final float LOFT = 12, SINK = 10;

    protected @Nullable VeinWake wake;
    protected final VeinMotes motes = new VeinMotes(MAX_MOTES), shades = new VeinMotes(MAX_SHADES);
    /** What a submit draws, by layer ({@link #UNDER} up), until it is handed over at the end of it ({@link #flush}). */
    protected final VeinLayers layers = new VeinLayers();
    private final List<Shard> shards = new ArrayList<>();
    /** Where along the lips' noise this head's tear starts, so the heads of a ring are not torn alike. */
    private final float offset = (float) (Math.random() * 64);
    private final float[] look = new float[3];

    /** How many ticks each mark of the head's way is kept. */
    protected abstract int keep(LiveVein vein);

    /** How far apart (blocks) the marks of the head's way are kept at least; 0 for one a tick. */
    protected double spacing() { return 0; }

    /** The slit's half width at its widest, as a share of the vein's width. */
    protected abstract float slit();

    /** How the tear is where the head passed {@code age} ticks ago, into {@code out}: how open, how fresh, how much shows (0 to 1). */
    protected abstract void shape(LiveVein vein, double age, float[] out);

    /** How high a veil of light stands over the open slit, pouring down into it; 0 for none. */
    protected float veil(LiveVein vein) { return 0; }

    /** Each tick the head crawls: notes where it stands now. */
    protected void follow(LiveVein vein, long now) {
        if (wake == null) wake = new VeinWake(keep(vein), spacing());
        wake.follow(vein, now);
    }

    /** Drops what has played out by {@code now}; whether anything is left. */
    protected boolean prune(long now) {
        if (wake != null) wake.prune(now);
        motes.prune(now);
        shades.prune(now);
        shards.removeIf(s -> s.until() <= now);
        return wake != null && !wake.isEmpty() || !motes.isEmpty() || !shades.isEmpty() || !shards.isEmpty();
    }

    /**
     * A pose of its own that takes world positions: {@code pose} moved to the camera. {@code pose} itself is never moved,
     * so what the tear keeps in it (positions relative to the camera) is still right when the layers are handed over.
     */
    protected static PoseStack world(PoseStack pose, Vec3 cam) {
        PoseStack world = new PoseStack();
        world.last().set(pose.last());
        world.translate(-cam.x, -cam.y, -cam.z);
        return world;
    }

    /** Hands every layer kept this submit to {@code out}, lowest first; the last thing a submit does. */
    protected void flush(SubmitNodeCollector out) {
        layers.flush(out, FIRST);
    }

    // ---- shards of the ground ------------------------------------------------------------------

    /**
     * Tears a chunk of the ground loose by one lip of the slit at {@code on} (on the surface facing {@code n},
     * {@code side} across): it floats up until {@code until}, then is drawn back down into the slit. At most {@code max}.
     */
    protected void loosen(Level level, LiveVein vein, RandomSource r, Vec3 on, Vec3 n, Vec3 side, long now, long until, int max) {
        if (shards.size() >= max) return;
        Vec3 at = on.add(side.scale((r.nextBoolean() ? 1 : -1) * vein.width() * (.18 + .25 * r.nextDouble())));
        // The block the chunk is torn out of.
        Vec3 inside = at.subtract(n.scale(.1));
        TextureAtlasSprite sprite = VfxParts.blockSprite(level, inside.x, inside.y + .5, inside.z);
        if (sprite == null) return;
        Quaternionf turn = new Quaternionf().rotateXYZ(r.nextFloat() * Mth.TWO_PI, r.nextFloat() * Mth.TWO_PI, r.nextFloat() * Mth.TWO_PI);
        Vector3f axis = new Vector3f((float) r.nextGaussian(), (float) r.nextGaussian(), (float) r.nextGaussian()).normalize();
        float light = level.getMaxLocalRawBrightness(BlockPos.containing(at.add(n.scale(.5)))) / 15f;
        long born = now + r.nextInt(3);
        shards.add(new Shard(at, on, n, vein.width() * (.045f + .05f * r.nextFloat()), turn, axis, (r.nextFloat() - .5f) * .14f,
                lift(vein, r), sprite, VfxParts.lerpColor(0, 0xFFFFFF, .3f + .7f * light), born, Math.max(born + (long) LOFT, until)));
    }

    /** How high a chunk torn loose floats over the slit. */
    protected float lift(LiveVein vein, RandomSource r) {
        return vein.height() * (.15f + .5f * r.nextFloat());
    }

    /** Keeps the floating shards ({@link #BODIES}); {@code pose} is moved so it takes world positions. */
    protected void shards(PoseStack pose, Vec3 cam, double now) {
        if (shards.isEmpty()) return;
        layers.add(BODIES, pose, VfxParts.BLOCKS, (p, buf) -> {
            for (Shard s : shards) if (s.at().distanceToSqr(cam) < NEAR * NEAR) shard(p, buf, s, now);
        });
    }

    /** A shard floating up out of the surface, tumbling slowly and bobbing, then drawn back down into the slit. */
    private static void shard(PoseStack.Pose pose, VertexConsumer buf, Shard s, double now) {
        double t = now - s.born();
        if (t <= 0) return;
        float k = Mth.clamp((float) t / LOFT, 0, 1), loft = 1 - (1 - k) * (1 - k);
        float sink = 1 - Mth.clamp((float) (s.until() - now) / SINK, 0, 1);
        sink *= sink;
        double bob = Math.sin(t * .09 + s.size() * 60) * s.size() * .6 * loft;
        double high = (s.high() * loft + bob) * (1 - sink) + s.size() * (1 - 3.5 * sink);
        Vec3 c = s.at().lerp(s.into(), sink).add(s.n().scale(high));
        Quaternionf turn = new Quaternionf().rotateAxis(s.spin() * (float) t, s.axis()).mul(s.turn());
        TextureAtlasSprite sp = s.sprite();
        float du = (sp.getU1() - sp.getU0()) / 4, dv = (sp.getV1() - sp.getV0()) / 4;
        VfxParts.cube(pose, buf, c, s.size() * (1 - .5f * sink), turn, sp.getU0() + du, sp.getV0() + dv, sp.getU0() + du * 3,
                sp.getV0() + dv * 3, s.tint(), 1 - sink * sink);
    }

    // ---- the tear --------------------------------------------------------------------------------

    /**
     * Keeps the tear along the head's way, up to {@code head} while it crawls: the strip ({@link #UNDER}, so all the
     * light lies over it), a soft violet sheen over the slit and the veil if the look has one ({@link #GLOWS}).
     * {@code pose} is not moved: positions are relative to the camera.
     */
    protected void tear(PoseStack pose, Vec3 cam, LiveVein vein, double now, @Nullable Vec3 head) {
        if (wake == null || wake.isEmpty()) return;
        List<End> ends = ends(vein, now, head);
        if (ends.size() < 2) return;
        layers.add(UNDER, pose, TEAR, (p, buf) -> layer(p, buf, cam, ends, Layer.TEAR, now, 0));
        layers.add(GLOWS, pose, SHEEN, (p, buf) -> layer(p, buf, cam, ends, Layer.SHEEN, now, 0));
        float high = veil(vein);
        if (high > 0) layers.add(GLOWS, pose, VEIL, (p, buf) -> layer(p, buf, cam, ends, Layer.VEIL, now, high));
    }

    /** Every mark kept, and the head if it crawls on past the last, each as the tear is there. */
    private List<End> ends(LiveVein vein, double now, @Nullable Vec3 head) {
        List<End> ends = new ArrayList<>(wake.marks().size() + 1);
        VeinWake.Mark last = wake.last();
        for (VeinWake.Mark m : wake.marks()) {
            ends.add(end(vein, m.at(), m.n(), m.dir(), m.side(), m.along(), m.width(), now - m.tick(), last.along()));
        }
        if (head != null && head.distanceToSqr(last.at()) > 1e-6) {
            Vec3 n = vein.normal(), side = vein.dir().cross(n);
            side = side.lengthSqr() < 1e-6 ? last.side() : side.normalize();
            float along = last.along() + (float) last.at().distanceTo(head);
            ends.add(end(vein, head, n, vein.dir(), side, along, vein.width(), 0, along));
        }
        return ends;
    }

    private End end(LiveVein vein, Vec3 at, Vec3 n, Vec3 dir, Vec3 side, float along, float width, double age, float lastAlong) {
        shape(vein, Math.max(0, age), look);
        // Pinched shut where it began, and where the head stopped.
        float from = VfxParts.smooth(0, .8f, along), to = vein.ended() ? VfxParts.smooth(0, .8f, lastAlong - along) : 1;
        return new End(at, n, dir, side, along, width, look[0] * from * to, look[1], look[2] * VfxParts.smooth(0, .5f, along));
    }

    private void layer(PoseStack.Pose pose, VertexConsumer buf, Vec3 cam, List<End> ends, Layer layer, double now, float high) {
        for (int i = 1; i < ends.size(); i++) segment(pose, buf, cam, ends.get(i - 1), ends.get(i), layer, now, high);
    }

    /** The tear's {@code layer} from {@code a} to {@code b}, round the corner between their faces if they differ. */
    private void segment(PoseStack.Pose pose, VertexConsumer buf, Vec3 cam, End a, End b, Layer layer, double now, float high) {
        if (a.shown() < .004f && b.shown() < .004f || a.at().distanceToSqr(b.at()) < 1e-8) return;
        if (a.at().distanceToSqr(cam) > FAR * FAR) return;
        if (a.n().equals(b.n())) {
            piece(pose, buf, cam, a.n(), a, a.at(), a.along(), b, b.at(), b.along(), layer, now, high);
            return;
        }
        // Up a wall, over an edge: along a's heading to where it meets b's face, then on along b's face.
        double toward = b.n().dot(a.dir());
        if (Math.abs(toward) < .2) return;
        double t = (b.n().dot(b.at()) - b.n().dot(a.at())) / toward;
        if (t < 0 || t > a.at().distanceTo(b.at()) * 1.5 + .5) return;
        Vec3 corner = a.at().add(a.dir().scale(t));
        float along = a.along() + (float) t;
        piece(pose, buf, cam, a.n(), a, a.at(), a.along(), a, corner, along, layer, now, high);
        piece(pose, buf, cam, b.n(), b, corner, along, b, b.at(), b.along(), layer, now, high);
    }

    private void piece(PoseStack.Pose pose, VertexConsumer buf, Vec3 cam, Vec3 n, End a, Vec3 pa, float ua, End b, Vec3 pb, float ub,
            Layer layer, double now, float high) {
        Vec3 lift = n.scale(LIFT);
        Vec3 along = pb.subtract(pa);
        if (along.lengthSqr() < 1e-10) return;
        along = along.normalize();
        Vec3 la = pa.add(lift).subtract(cam), lb = pb.add(lift).subtract(cam);
        switch (layer) {
            case SHEEN -> {
                int ca = sheenColor(a), cb = sheenColor(b);
                if (ca >>> 24 == 0 && cb >>> 24 == 0) return;
                Vec3 wa = a.side().scale(sheenWidth(a)), wb = b.side().scale(sheenWidth(b));
                VfxParts.vertex(pose, buf, la.add(wa), .5f, 0, ca);
                VfxParts.vertex(pose, buf, la.subtract(wa), .5f, 1, ca);
                VfxParts.vertex(pose, buf, lb.subtract(wb), .5f, 1, cb);
                VfxParts.vertex(pose, buf, lb.add(wb), .5f, 0, cb);
            }
            case VEIL -> {
                float ka = a.open() * a.shown(), kb = b.open() * b.shown();
                if (ka < .01f && kb < .01f) return;
                // Flowing down into the slit: the texture slides toward the surface.
                float flow = (float) (-now * .035), u0 = (ua + offset) * .45f, u1 = (ub + offset) * .45f;
                Vec3 ta = n.scale(high * ka), tb = n.scale(high * kb);
                int ca = VfxParts.argb(ka, VIOLET), cb = VfxParts.argb(kb, VIOLET);
                VfxParts.vertex(pose, buf, la, u0, .9f + flow, ca);
                VfxParts.vertex(pose, buf, la.add(ta), u0, flow, ca & 0xFFFFFF);
                VfxParts.vertex(pose, buf, lb.add(tb), u1, flow, cb & 0xFFFFFF);
                VfxParts.vertex(pose, buf, lb, u1, .9f + flow, cb);
            }
            case TEAR -> {
                float sa = a.width() * STRIP_SHARE, sb = b.width() * STRIP_SHARE;
                int ca = tearColor(a), cb = tearColor(b);
                ua += offset;
                ub += offset;
                vertex(pose, buf, la.add(a.side().scale(sa)), n, a.side(), along, ua, sa, ca);
                vertex(pose, buf, la.subtract(a.side().scale(sa)), n, a.side(), along, ua, -sa, ca);
                vertex(pose, buf, lb.subtract(b.side().scale(sb)), n, b.side(), along, ub, -sb, cb);
                vertex(pose, buf, lb.add(b.side().scale(sb)), n, b.side(), along, ub, sb, cb);
            }
        }
    }

    /** The tear's numbers for the shader: the slit's half width, how fresh, the strip's half width, how much shows. */
    private int tearColor(End e) {
        float open = e.open() * slit() * e.width() / SLIT, strip = e.width() * STRIP_SHARE / STRIP;
        return (int) (Mth.clamp(e.shown(), 0, 1) * 255) << 24 | (int) (Mth.clamp(open, 0, 1) * 255) << 16
                | (int) (Mth.clamp(e.fresh(), 0, 1) * 255) << 8 | (int) (Mth.clamp(strip, 0, 1) * 255);
    }

    private float sheenWidth(End e) {
        return e.width() * (.1f + slit() * 1.6f * e.open());
    }

    private static int sheenColor(End e) {
        return VfxParts.argb(e.shown() * (.1f + .22f * e.open() + .3f * e.fresh()), VfxParts.lerpColor(VIOLET, PALE, e.fresh() * .5f));
    }

    /**
     * A corner of the tear at {@code v} from the camera, on the surface facing {@code n}: along and across in the UV, and
     * in the second UV how far the view goes across ({@code side}) and along for each block it goes down into the
     * surface, which is what lets the shader look down into the slit.
     */
    private static void vertex(PoseStack.Pose pose, VertexConsumer buf, Vec3 v, Vec3 n, Vec3 side, Vec3 along, float u, float x,
            int color) {
        double high = Math.max(.02, -v.dot(n));
        float across = (float) Mth.clamp(v.dot(side) / high, -64, 64), ahead = (float) Mth.clamp(v.dot(along) / high, -64, 64);
        buf.addVertex(pose, (float) v.x, (float) v.y, (float) v.z).setColor(color).setUv(u, x)
                .setUv2(Math.round(across * 250) + 16384, Math.round(ahead * 250) + 16384).setNormal(pose, (float) n.x, (float) n.y, (float) n.z);
    }

    // ---- the head and the orbs -------------------------------------------------------------------

    /**
     * The eye of the void the head tears the ground with, at {@code at}: a swirl spinning on the surface, deep violet
     * under violet light, round a small round tear onto the stars just off the surface, ringed in light, with violet
     * rings closing in on it. {@code scale} is its size, {@code gone} how far it has collapsed (0 whole, 1 gone),
     * {@code flare} how much it swells as it breaks on something. Kept in {@code layers}; {@code pose} is moved so it
     * takes world positions.
     */
    protected static void eye(PoseStack pose, VeinLayers layers, VfxParts.View view, LiveVein vein, Vec3 at, double now, float scale,
            float gone, float flare) {
        Vec3 n = vein.normal(), f = vein.dir(), cross = f.cross(n);
        if (cross.lengthSqr() < 1e-6) return;
        Vec3 side = cross.normalize();
        float fade = (1 - gone) * (1 - gone), swell = 1 + .7f * flare;
        float spin = (float) now * .3f;
        float radius = vein.width() * .9f * scale * (1 - .5f * gone) * swell, core = vein.width() * .27f * scale * (1 - .85f * gone) * swell;
        Vec3 floor = at.add(n.scale(.03)), centre = at.add(n.scale(core * .9f));
        float near = VfxParts.fade(view.cam(), centre, .4, 1.4);
        if (near <= .01f) return;
        layers.add(BODIES, pose, HAZE, (p, buf) -> VfxParts.sprite(p, buf, view, centre, core * 3, 0, VfxParts.argb(.3f * fade * near, DUSK)));
        layers.add(BODIES, pose, SWIRL_SHADE, (p, buf) -> VfxParts.flat(p, buf, floor, side, f, radius * .95f, -spin * .8f,
                VfxParts.argb(.4f * fade * near, DUSK)));
        layers.add(BODIES, pose, HALO, (p, buf) -> VfxParts.sprite(p, buf, view, centre, core * 3.6f, 0,
                VfxParts.argb((.45f + .4f * flare) * fade * near, VIOLET)));
        layers.add(GLOWS, pose, SWIRL, (p, buf) -> {
            VfxParts.flat(p, buf, floor.add(n.scale(.004)), side, f, radius, -spin + 2.1f, VfxParts.argb(.9f * fade * near, VIOLET));
            VfxParts.flat(p, buf, floor.add(n.scale(.008)), side, f, radius * .6f, -spin * 1.6f, VfxParts.argb(.6f * fade * near, PALE));
        });
        portals(pose, layers, view, List.of(new Portal(centre, core, spin * .3f, fade * near)));
        layers.add(GLOWS, pose, RING, (p, buf) -> {
            for (int i = 0; i < 2; i++) {
                double t = (now / 9 + i * .5) % 1;
                float k = (float) t, r = core * (1.3f + 2.8f * (1 - k) * (1 - k)) + .02f;
                float a = Mth.sin(Mth.PI * k) * .85f * fade * near;
                VfxParts.sprite(p, buf, view, centre, r, i * 1.7f, VfxParts.argb(a, VfxParts.lerpColor(VIOLET, PALE, k * .6f)));
            }
            // A ring of light lying in the surface's plane through it, like the disc round a black hole.
            VfxParts.flat(p, buf, centre, side, f, core * 2.3f, spin * .4f, VfxParts.argb(.8f * fade * near, VfxParts.lerpColor(VIOLET, PALE, .5f)));
        });
    }

    /** A round tear onto the void at {@code c}, {@code r} across, turned {@code roll}, {@code shown} 0 to 1. */
    protected record Portal(Vec3 c, float r, float roll, float shown) {}

    /**
     * Round tears onto the void, all in one go per material: the stars through each, a bright ring of light round it,
     * and a violet haze (blended, so it reads by day) and glow about it. Kept in {@code layers}; {@code pose} is moved so
     * it takes world positions.
     */
    protected static void portals(PoseStack pose, VeinLayers layers, VfxParts.View view, List<Portal> list) {
        if (list.isEmpty()) return;
        layers.add(BODIES, pose, HAZE, (p, buf) -> {
            for (Portal o : list) VfxParts.sprite(p, buf, view, o.c(), o.r() * 3.2f, 0, VfxParts.argb(.28f * o.shown(), DUSK));
        });
        layers.add(BODIES, pose, HALO, (p, buf) -> {
            for (Portal o : list) VfxParts.sprite(p, buf, view, o.c(), o.r() * 3.4f, 0, VfxParts.argb(.5f * o.shown(), VIOLET));
        });
        layers.add(GLOWS, pose, ORB, (p, buf) -> {
            for (Portal o : list) VfxParts.sprite(p, buf, view, o.c(), o.r(), o.roll(), VfxParts.argb(o.shown(), VIOLET));
        });
        layers.add(GLOWS, pose, RING, (p, buf) -> {
            for (Portal o : list) VfxParts.sprite(p, buf, view, o.c(), o.r() * 1.08f, -o.roll(),
                    VfxParts.argb(.9f * o.shown(), VfxParts.lerpColor(VIOLET, PALE, .45f)));
        });
    }

    // ---- specks ----------------------------------------------------------------------------------

    /** A speck from {@code from} drawn down into {@code into} over {@code life} ticks, slowly at first, then fast. */
    protected static VeinMotes.Mote drawIn(VeinMotes list, Vec3 from, Vec3 into, long now, int life) {
        Vec3 d = into.subtract(from);
        Vec3 vel = d.scale(.12 / life);
        Vec3 accel = d.subtract(vel.scale(life)).scale(2.0 / ((double) life * life));
        return list.add(from, now, life).vel(vel).accel(accel);
    }

    /**
     * A pale speck, or a dark one, drawn from somewhere above {@code into} (on the surface facing {@code n}) down into it;
     * none while the list is full, so they never take the place of a burst's.
     */
    protected void speck(RandomSource r, LiveVein vein, Vec3 into, Vec3 n, Vec3 side, long now, double rise, double spread, boolean dark) {
        if ((dark ? shades : motes).full()) return;
        Vec3 from = into.add(n.scale(rise * (.35 + .65 * r.nextDouble()))).add(side.scale(r.nextGaussian() * spread))
                .add(n.cross(side).scale(r.nextGaussian() * spread * .6));
        int life = 12 + r.nextInt(10);
        if (dark) {
            drawIn(shades, from, into, now, life).size(vein.width() * (.05f + .03f * r.nextFloat()), .01f).color(NIGHT).alpha(.75f)
                    .streak(1.2f).fade(.15f, .8f);
        } else {
            drawIn(motes, from, into, now, life).size(vein.width() * (.03f + .025f * r.nextFloat()), .01f).color(PALE, VIOLET)
                    .streak(2f).fade(.15f, .85f);
        }
    }

    /** Where it stops on something: the void's particles thrown out, and specks drawn back in from round it. */
    protected void burst(Level level, LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), at = vein.pos().add(n.scale(vein.height() * .4));
        LogosFx.accents(level, Element.VOID, at, 14, vein.width() / 2, 0.07);
        for (int k = 0; k < 12; k++) {
            Vec3 dir = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
            if (dir.dot(n) < 0) dir = dir.subtract(n.scale(2 * dir.dot(n)));
            Vec3 from = vein.pos().add(dir.normalize().scale(vein.width() * (.8 + .6 * r.nextDouble())));
            drawIn(motes, from, vein.pos().add(n.scale(vein.width() * .2)), now, 8 + r.nextInt(6)).size(vein.width() * .045f, .01f)
                    .color(PALE, VIOLET).streak(2f).fade(.1f, .85f);
        }
    }

    // ---- materials -------------------------------------------------------------------------------

    /**
     * The tear: the field-line vertex stage (handing the fragment stage the view's slope through the second UV) and
     * {@code core/void_vein_rift}, with the crack web, the end portal's stars and the void nebula. Translucent, not
     * writing depth, both faces.
     */
    private static RenderType tear() {
        var pipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(id("pipeline/void_vein_rift")).withVertexShader(id("core/field_line"))
                .withFragmentShader(id("core/void_vein_rift")).withCull(false).withSampler("StarTex").withSampler("AuraTex")
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
        return RenderType.create("logos_void_vein_rift", RenderSetup.builder(pipeline)
                .withTexture("Sampler0", id("textures/vfx/void/curse_filament.png")).withTexture("StarTex", PORTAL)
                .withTexture("AuraTex", id("textures/vfx/void_beam/aura.png")).sortOnUpload().createRenderSetup());
    }

    private static RenderType orb() {
        var pipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(id("pipeline/void_vein_orb")).withVertexShader(id("core/void_ray_geometry"))
                .withFragmentShader(id("core/void_ray_geometry")).withShaderDefine("VOID_RAY_RIFT").withCull(false).withSampler("StarTex")
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
        return RenderType.create("logos_void_vein_orb", RenderSetup.builder(pipeline)
                .withTexture("Sampler0", id("textures/vfx/void_ray/silk.png")).withTexture("StarTex", PORTAL).sortOnUpload()
                .createRenderSetup());
    }

    private static Identifier id(String path) { return Identifier.fromNamespaceAndPath("logos", path); }
}
