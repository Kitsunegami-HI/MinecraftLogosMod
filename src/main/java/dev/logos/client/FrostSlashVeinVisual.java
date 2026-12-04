package dev.logos.client;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.LogosMod;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A frost vein passing over the ground (see VEIN_VFX.md): an icy slash skimming along it, after Piloto's
 * {@code ElementalSlash_Frost} (a deep blended wind-streaked blade under a cyan additive one, ice shards strewn along
 * its arc, blurry snowflakes and a trail of harsh mist), its swept arc turned into a crescent riding the head. The
 * crescent leans a little: a deep blue streaked veil, a starry pale-cyan body over it and a white-hot leading edge.
 * Shards of ice chip up out of the ground under it and tumble away, snow mist curls up behind and flakes drift off it.
 * The ground it crossed is left rimed ({@code core/vein_rime}): a band of frost with ragged edges that creeps out to
 * both sides and glitters, then melts away in patches, the oldest first, within about three seconds. Where the head
 * stops on something the blade shatters in a flash, flinging ice and snow, and frost blooms over the surface.
 */
final class FrostSlashVeinVisual implements VeinVisual {
    /** The blade's veil is streaked like the reference's wind-streak slash; its body sparkles. */
    private static final RenderType VEIL = VfxParts.blend("physical_ray/wind"), BODY = VfxParts.add("frost_ray/starry"),
            EDGE = VfxParts.add("frost_ray/laser");
    private static final RenderType RIME = rimeMaterial(), GLITTER = VfxParts.add("frost_ray/starry");
    private static final RenderType SHARD = VfxParts.cut("frost_vein/crystal"), MIST = VfxParts.blend("frost_ray/mist"),
            FLAKE = VfxParts.add("frost_ray/snowflake"), STAR = VfxParts.add("frost_impact/star");
    /** The frost that blooms over the surface where the blade shatters: a deep layer under a bright one. */
    private static final RenderType BLOOM_DEEP = VfxParts.blend("frost_beam/ring"), BLOOM = VfxParts.add("frost_beam/ring");
    private static final int DEEP = 0x2F74CE, CYAN = 0x8FDCFF, PALE = 0xE8F8FF;
    /** Ticks the rime takes to creep out to its full width, stays whole, and is melted by. */
    private static final float SPREAD = 7, RIME_HOLD = 30, RIME_GONE = 56;
    /** Ticks the blade takes to come up, and to break once the head has stopped. */
    private static final float SWELL = 3, BREAK = 5;
    /** How far the blade leans over to one side, in radians. */
    private static final double LEAN = .3;
    /** How far the shards are pulled down a tick each tick, and how much of their speed they keep a tick. */
    private static final double FALL = .025, DRAG = .86;
    /** The most shards one head keeps at once. */
    private static final int MAX_SHARDS = 40;
    /** Beyond this far from the camera, the small things (shards, flakes, glints) are not drawn. */
    private static final double FAR = 40;

    /**
     * A shard of ice chipped up at {@code at} off the surface facing {@code n}, thrown {@code vel} a tick, tumbling
     * about {@code spin} at {@code rate} a tick from {@code turn}; {@code size} its girth, {@code u}/{@code v} where on
     * the ice texture it is cut from.
     */
    private record Shard(Vec3 at, Vec3 vel, Vec3 n, Vec3 spin, float rate, float turn, float size, float u, float v, long born, int life) {
        Vec3 pos(double t) {
            return at.add(vel.scale((1 - Math.pow(DRAG, t)) / (1 - DRAG))).add(0, -FALL * t * t / 2, 0);
        }
    }

    private final VeinWake wake = new VeinWake((int) RIME_GONE);
    private final VeinWake.Spacer chips = new VeinWake.Spacer(3), puffs = new VeinWake.Spacer(1.4);
    private final List<Shard> shards = new ArrayList<>();
    private final VeinMotes mist = new VeinMotes(24).frames(2, 2), flakes = new VeinMotes(40), stars = new VeinMotes(16),
            blooms = new VeinMotes(1);
    private long born = -1;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born < 0) born = now;
        if (!vein.ended()) {
            wake.follow(vein, now);
            chips.each(vein, (at, dir, n, side) -> chip(vein, r, at, dir, n, side, now));
            puffs.each(vein, (at, dir, n, side) -> puff(level, vein, r, at, dir, n, side, now));
            flake(vein, r, vein.pos(), vein.dir().scale(-1), now, .02);
        } else if (vein.sinceEnd() == 1) {
            // The last stretch, up to where it stopped.
            wake.follow(vein, now);
            shatter(level, vein, r, now);
        }
        glint(vein, r, now);
        wake.prune(now);
        shards.removeIf(s -> now - s.born() >= s.life());
        mist.prune(now);
        flakes.prune(now);
        stars.prune(now);
        blooms.prune(now);
        return !vein.ended() || !wake.isEmpty() || !shards.isEmpty() || !mist.isEmpty() || !flakes.isEmpty() || !stars.isEmpty()
                || !blooms.isEmpty();
    }

    /** A shard of ice chipped up out of the surface at {@code at}, flung up and out to one side. */
    private void chip(LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        if (shards.size() >= MAX_SHARDS) return;
        int k = r.nextBoolean() ? 1 : -1;
        float w = vein.width();
        Vec3 from = at.add(side.scale(k * w * (.08 + .3 * r.nextDouble()))).add(n.scale(.04));
        Vec3 vel = n.scale(.14 + .1 * r.nextDouble()).add(side.scale(k * (.03 + .07 * r.nextDouble()))).add(dir.scale(.02 + .06 * r.nextDouble()));
        shards.add(new Shard(from, vel, n, randomUnit(r), (r.nextFloat() - .5f) * .9f, r.nextFloat() * Mth.TWO_PI,
                w * (.045f + .05f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 12 + r.nextInt(8)));
    }

    /** A puff of snow mist curling up behind the blade, as bright as the light where it is (so it is no pale disc by night). */
    private void puff(Level level, LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        float w = vein.width();
        Vec3 p = at.add(n.scale((.15 + .35 * r.nextDouble()) * vein.height())).add(side.scale(r.nextGaussian() * .22 * w));
        float light = level.getMaxLocalRawBrightness(BlockPos.containing(p)) / 15f;
        int tint = VfxParts.lerpColor(0x34507A, 0xE4F4FF, light);
        mist.add(p, now, 24 + r.nextInt(12)).vel(n.scale(.014).add(side.scale(r.nextGaussian() * .012)).subtract(dir.scale(.01)))
                .drag(.95f).size(w * .35f, w * (.85f + .25f * r.nextFloat())).roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .06f)
                .color(tint, VfxParts.lerpColor(tint, 0x6E8FB8, .3f)).alpha(.26f).fade(.2f, .4f).frame(r.nextInt(4));
    }

    /** A snowflake shed off the blade at {@code at}, drifting off along {@code away}. */
    private void flake(LiveVein vein, RandomSource r, Vec3 at, Vec3 away, long now, double speed) {
        if (flakes.full()) return;
        Vec3 n = vein.normal();
        Vec3 p = at.add(n.scale(r.nextDouble() * blade(vein) * .8)).add(randomUnit(r).scale(.2 * vein.width()));
        flakes.add(p, now, 18 + r.nextInt(14)).vel(away.scale(speed).add(n.scale(.02)).add(randomUnit(r).scale(.02)))
                .drag(.94f).accel(new Vec3(0, -.0015, 0)).size(.03f + .04f * r.nextFloat())
                .roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .2f).color(PALE, CYAN).alpha(.75f).fade(.1f, .5f);
    }

    /** Now and then a point of light glints on the rime. */
    private void glint(LiveVein vein, RandomSource r, long now) {
        if (wake.isEmpty() || stars.full() || r.nextInt(3) == 0) return;
        int pick = r.nextInt(wake.marks().size()), i = 0;
        for (VeinWake.Mark m : wake.marks()) {
            if (i++ != pick) continue;
            double age = now - m.tick();
            if (age < 2 || age > RIME_HOLD) return;
            Vec3 at = m.at().add(m.side().scale(r.nextGaussian() * .35 * m.width() * spread(age))).add(m.n().scale(.06));
            stars.add(at, now, 8 + r.nextInt(5)).size(m.width() * (.08f + .08f * r.nextFloat())).roll(r.nextFloat() * 6, 0)
                    .color(0xF4FCFF).fade(.35f, .45f);
            return;
        }
    }

    /** The head has stopped: on something, the blade shatters into ice; else it breaks up into snow. */
    private void shatter(Level level, LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), at = vein.pos();
        float w = vein.width();
        Vec3 side = vein.dir().cross(n);
        side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
        for (int k = 0; k < 3; k++) puff(level, vein, r, at, vein.dir(), n, side, now);
        for (int k = 0; k < 6; k++) flake(vein, r, at, randomUnit(r), now, .05);
        if (!vein.struck()) return;
        // A little back from what it struck, so a wall does not cut the flash and the bloom in half.
        Vec3 back = at.subtract(vein.dir().scale(.35 * w)), mid = back.add(n.scale(blade(vein) * .4));
        stars.add(mid, now, 9).size(w * 1.2f, w * 2.4f).roll(r.nextFloat() * 6, .04f).color(0xFFFFFF, CYAN).fade(0, .3f);
        Vec3 along = side.cross(n);
        if (along.lengthSqr() > 1e-6) blooms.add(back.add(n.scale(.05)), now, 16).flat(along, side).size(w * .9f, w * 1.9f)
                .roll(r.nextFloat() * 6, .008f).color(0x7CC4FF, 0x4A90E0).alpha(.95f).fade(0, .4f);
        for (int k = 0; k < 12; k++) flake(vein, r, mid, randomUnit(r), now, .09);
        for (int k = 0; k < 12 && shards.size() < MAX_SHARDS; k++) {
            Vec3 out = randomUnit(r);
            out = out.subtract(n.scale(out.dot(n))).normalize();
            Vec3 vel = n.scale(.1 + .16 * r.nextDouble()).add(out.scale(.08 + .12 * r.nextDouble()));
            shards.add(new Shard(at.add(n.scale(.3 * blade(vein) * r.nextDouble())), vel, n, randomUnit(r), (r.nextFloat() - .5f) * 1.2f,
                    r.nextFloat() * Mth.TWO_PI, w * (.05f + .06f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 14 + r.nextInt(8)));
        }
        for (int k = 0; k < 4; k++) {
            Vec3 out = randomUnit(r);
            puff(level, vein, r, at.add(out.subtract(n.scale(out.dot(n))).scale(.4 * w)), vein.dir(), n, side, now);
        }
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        Vec3 head = vein.ended() ? vein.pos() : vein.at(frozen ? 1 : partialTick);
        boolean near = camera.pos.distanceTo(head) < FAR;
        // The blended layers first, the bloom over the rime, and the glow over them all, whatever order vanilla batches
        // the materials in.
        SubmitNodeCollector under = layer(out, 1), bloom = layer(out, 2), over = layer(out, 3);
        Vec3 tip = vein.ended() ? null : head;
        float broken = vein.ended() ? (float) Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        boolean blade = broken < 1 && born >= 0;
        float swell = VfxParts.smooth(0, SWELL, (float) (now - born));
        float k = (1 - broken) * VfxParts.fade(view.cam(), head, .8, 2.2);
        double size = (.6 + .4 * swell) * (1 + .2 * broken);
        Vec3 n = vein.normal(), side = vein.dir().cross(n), f = vein.dir();
        Vec3 up = side.lengthSqr() < 1e-6 ? n : n.scale(Math.cos(LEAN)).add(side.normalize().scale(Math.sin(LEAN)));
        double high = blade(vein) * size, length = Math.max(.8, vein.width()) * 2.7 * size;
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        if (wake.marks().size() > 1) under.submitCustomGeometry(pose, RIME, (p, buf) -> rime(p, buf, now, tip, false));
        if (near && !shards.isEmpty()) under.submitCustomGeometry(pose, SHARD, (p, buf) -> {
            for (Shard s : shards) shard(p, buf, view, s, now);
        });
        if (blade) under.submitCustomGeometry(pose, VEIL, (p, buf) -> VeinWake.crescent(p, buf, head, f, up, length, high, .95f, .45f,
                VfxParts.argb(.75f * k, DEEP), VfxParts.argb(.55f * k, 0x3479E0), 0, 1.2f, (float) (-now * .05)));
        mist.submit(pose, under, MIST, view, now);
        blooms.submit(pose, bloom, BLOOM_DEEP, view, now);
        if (wake.marks().size() > 1) over.submitCustomGeometry(pose, GLITTER, (p, buf) -> rime(p, buf, now, tip, true));
        blooms.submit(pose, over, BLOOM, view, now);
        if (blade) {
            over.submitCustomGeometry(pose, BODY, (p, buf) -> VeinWake.crescent(p, buf, head, f, up, length, high, .9f, .4f,
                    VfxParts.argb(.85f * k, CYAN), VfxParts.argb(.75f * k, 0x6FC8F2), 0, 1.4f, (float) (-now * .08)));
            over.submitCustomGeometry(pose, EDGE, (p, buf) -> VeinWake.crescent(p, buf, head, f, up, length, high, .2f, .5f,
                    VfxParts.argb(.9f * k, PALE), VfxParts.argb(k, 0xFFFFFF), VfxParts.argb(.5f * k, 0xBFEFFF), 1, 0));
        }
        if (near) {
            flakes.submit(pose, over, FLAKE, view, now);
            stars.submit(pose, over, STAR, view, now);
        }
        pose.popPose();
    }

    /**
     * Layer {@code n} of {@code out}, as {@link VfxParts#layered} picks them, as a whole collector for
     * {@link VeinMotes#submit}, which takes one: under a shader pack the overlay's own collector (it draws in the order
     * things are submitted), else vanilla's batch {@code order(n)} wrapped.
     */
    private static SubmitNodeCollector layer(SubmitNodeCollector out, int n) {
        OrderedSubmitNodeCollector layer = out.order(n);
        if (layer instanceof SubmitNodeCollector whole) return whole;
        return (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                new Class<?>[] {SubmitNodeCollector.class}, (proxy, method, args) -> {
                    if (method.getName().equals("order") && args != null && args.length == 1) return out.order((int) args[0]);
                    try {
                        return method.invoke(layer, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    /**
     * The rime lying on the surface along the wake, each stretch creeping out to both sides as it ages: {@code glitter}
     * false the frost itself ({@link #rimeMaterial}), true the glitter over it. While the head crawls the newest
     * stretch ends at {@code tip}, under the blade.
     */
    private void rime(PoseStack.Pose pose, VertexConsumer buf, double now, @Nullable Vec3 tip, boolean glitter) {
        VeinWake.Mark last = wake.last(), a = null;
        Vec3 pa = null;
        float ha = 0;
        int ca = 0;
        float uPerBlock = glitter ? .45f : .22f;
        for (VeinWake.Mark b : wake.marks()) {
            double age = now - b.tick();
            int cb = glitter ? glitter(age) : frost(age);
            // A little wider or narrower mark by mark, so the frost's edge is ragged; narrow where the blade first touched down.
            float hb = b.width() * spread(age) * (glitter ? .75f : .85f + .3f * ((b.tick() * 0x9E3779B9L >>> 16 & 255) / 255f))
                    * (.3f + .7f * VfxParts.smooth(0, .8f, b.along()));
            Vec3 pb = (tip != null && b == last ? tip : b.at()).add(b.n().scale(glitter ? .03 : .02));
            // A step round a corner (floor to wall) would cut through the block.
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && pa.distanceToSqr(pb) > 1e-8) {
                Vec3 sa = a.side().scale(ha), sb = b.side().scale(hb);
                float u0 = a.along() * uPerBlock, u1 = b.along() * uPerBlock;
                VfxParts.vertex(pose, buf, pa.add(sa), u0, 0, ca);
                VfxParts.vertex(pose, buf, pa.subtract(sa), u0, 1, ca);
                VfxParts.vertex(pose, buf, pb.subtract(sb), u1, 1, cb);
                VfxParts.vertex(pose, buf, pb.add(sb), u1, 0, cb);
            }
            a = b;
            pa = pb;
            ha = hb;
            ca = cb;
        }
    }

    /** How far to each side the rime has crept {@code age} ticks after the head passed, a share of the vein's width. */
    private static float spread(double age) {
        float k = 1 - VfxParts.smooth(0, SPREAD, (float) age);
        return .4f + .6f * (1 - k * k);
    }

    /**
     * The frost {@code age} ticks after the head passed: its colour, pale as it forms and setting to icy blue, and in
     * alpha how much of it there is, forming at once and melting away at the end.
     */
    private static int frost(double age) {
        if (age < 0) return 0;
        float a = VfxParts.smooth(0, 2.5f, (float) age) * (1 - VfxParts.smooth(RIME_HOLD, RIME_GONE, (float) age));
        return VfxParts.argb(a, VfxParts.lerpColor(0x92D0FF, 0x5AA2EA, VfxParts.smooth(0, 8, (float) age)));
    }

    /**
     * The rime's material: vanilla's particle vertex stage and {@code core/vein_rime} over a tiling noise, which makes
     * the frost's edges ragged and melts it away in patches by how much of it the vertex alpha says is left. Blended, both
     * faces, writing no depth.
     */
    private static RenderType rimeMaterial() {
        var pipeline = RenderPipeline.builder(RenderPipelines.PARTICLE_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(LogosMod.MODID, "pipeline/vein_rime"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(LogosMod.MODID, "core/vein_rime")).withCull(false)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
        return RenderType.create("logos_vein_rime", RenderSetup.builder(pipeline)
                .withTexture("Sampler0", Identifier.fromNamespaceAndPath(LogosMod.MODID, "textures/vfx/frost_ray/noise.png"))
                .useLightmap().sortOnUpload().createRenderSetup());
    }

    /** The glitter's colour: brightest where the frost has just formed, gone before the frost melts. */
    private static int glitter(double age) {
        if (age < 0) return 0;
        float a = (.35f + .5f * (1 - VfxParts.smooth(0, 10, (float) age))) * VfxParts.smooth(0, 2, (float) age)
                * (1 - VfxParts.smooth(RIME_HOLD - 8, RIME_HOLD + 10, (float) age));
        return VfxParts.argb(a, VfxParts.lerpColor(PALE, CYAN, VfxParts.smooth(0, 16, (float) age)));
    }

    /** A six-sided pointed shard of ice, tumbling as it flies, shrinking away at the end or once it falls back under the surface. */
    private static void shard(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Shard s, double now) {
        double t = now - s.born();
        if (t < 0 || t >= s.life()) return;
        Vec3 c = s.pos(t);
        double under = c.subtract(s.at()).dot(s.n());
        float k = (float) (t / s.life());
        float size = s.size() * VfxParts.smooth(0, .1f, k) * (1 - VfxParts.smooth(.7f, 1, k))
                * VfxParts.smooth(-1.5f * s.size(), 0, (float) under) * VfxParts.fade(view.cam(), c, .5, 1.2);
        if (size < .004f) return;
        double angle = s.turn() + s.rate() * t;
        Vec3 base = s.spin().cross(new Vec3(0, 1, 0));
        if (base.lengthSqr() < 1e-6) base = new Vec3(1, 0, 0);
        base = base.normalize();
        Vec3 other = s.spin().cross(base);
        Vec3 d = base.scale(Math.cos(angle)).add(other.scale(Math.sin(angle))).normalize();
        Vec3 x = d.cross(s.spin());
        if (x.lengthSqr() < 1e-6) x = base;
        x = x.normalize();
        Vec3 y = d.cross(x).normalize();
        Vec3 tip = c.add(d.scale(size * 2.4)), tail = c.subtract(d.scale(size * 1.3));
        float u = s.u(), v = s.v(), du = .12f;
        for (int face = 0; face < 6; face++) {
            double a0 = face * Math.PI / 3, a1 = (face + 1) * Math.PI / 3;
            Vec3 p = c.add(x.scale(Math.cos(a0) * size)).add(y.scale(Math.sin(a0) * size));
            Vec3 q = c.add(x.scale(Math.cos(a1) * size)).add(y.scale(Math.sin(a1) * size));
            int rgb = face % 3 == 0 ? 0xF4FCFF : face % 3 == 1 ? 0x8CC4EC : 0xC4ECFF;
            int up = VfxParts.argb(.92f, rgb), down = VfxParts.argb(.92f, VfxParts.lerpColor(rgb, 0x5E9AD6, .3f));
            // Triangles, as quads with the last corner doubled.
            VfxParts.vertex(pose, buf, tip, u + du / 2, v, up);
            VfxParts.vertex(pose, buf, p, u, v + du, up);
            VfxParts.vertex(pose, buf, q, u + du, v + du, up);
            VfxParts.vertex(pose, buf, q, u + du, v + du, up);
            VfxParts.vertex(pose, buf, tail, u + du / 2, v + du * 2, down);
            VfxParts.vertex(pose, buf, q, u + du, v + du, down);
            VfxParts.vertex(pose, buf, p, u, v + du, down);
            VfxParts.vertex(pose, buf, p, u, v + du, down);
        }
    }

    /** How tall the blade stands. */
    private static double blade(LiveVein vein) {
        return Math.max(.8, vein.height()) * 1.7;
    }

    private static Vec3 randomUnit(RandomSource r) {
        Vec3 v = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
        return v.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : v.normalize();
    }
}
