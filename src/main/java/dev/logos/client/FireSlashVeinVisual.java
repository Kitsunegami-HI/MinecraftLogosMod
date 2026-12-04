package dev.logos.client;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.LogosMod;
import dev.logos.lang.Element;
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
 * A fire vein passing over the ground (see VEIN_VFX.md): a flaming blade slashing along it, after the reference the
 * maintainer picked (Piloto's {@code ElementalSlash_Fire}), its arc straightened out to ride the head. A crescent of
 * rolling flame (the fire beam's flame materials) stands on the head, its leading edge white-hot, a ball of light at
 * its heart so it reads from behind too, and the ground glowing under it; sparks fly off its foot. Behind it flames
 * lick up all along the way and die down within a second, throwing their light on the ground by night, while embers
 * drift up and a little smoke rises. The ground it swept is left seared, split by molten seams
 * ({@code core/fire_vein_scorch}) that cool from white-gold to a deep red and close up, the oldest first, all gone
 * within three seconds. Where the head stops on something the blade bursts against it in a flash and a splash of
 * flame.
 */
final class FireSlashVeinVisual implements VeinVisual {
    /** The fire flames' gradient (FireRayVisual): yellow-gold, orange, a deep red; white-hot for the blade's edge. */
    private static final int GOLD = 0xFFD27A, AMBER = 0xFFA338, ORANGE = 0xFF6A14, RED = 0xC82A06, HOT = 0xFFF1D2;
    /** The flame body drawn translucent under the glow, so it reads on pale stone at noon. */
    private static final int BODY = 0xD8400F;
    /** The surface aura's flame flipbook: 4 × 16 frames of flame lying sideways, stood up here along each flame's rise. */
    private static final RenderType FLAMES = VfxParts.add("surface/fire_gray"), FLAMES_BODY = VfxParts.blend("surface/fire_gray"),
            SMOKE = VfxParts.blend("fire_beam/smoke_harsh"), EMBER = VfxParts.add("fire_impact/ember"),
            SPARK = VfxParts.add("fire_impact/spark"), GLOW = VfxParts.add("fire_impact/glow"), HALO = VfxParts.add("fire_ray/glow"),
            FLASH = VfxParts.add("fire_impact/flash");
    private static final RenderType SEAR = scorch(false), SEAMS = scorch(true);
    private static final Vec3 UP = new Vec3(0, 1, 0);

    /** Ticks the scorch takes to cool out, the oldest of it first; the flames' light on the ground dies sooner. */
    private static final int KEEP = 60, LIGHT_TICKS = 24;
    /** Ticks the blade takes to flare up, and to break once the head has stopped; ticks the burst plays. */
    private static final float GROW = 2.5f, BREAK = 5, BURST = 9;
    /** Flames, smoke puffs and embers laid per block crawled. */
    private static final double FLAMES_PER_BLOCK = 3.5, SMOKE_PER_BLOCK = .8, EMBERS_PER_BLOCK = 1.6;
    /** The small motes are not drawn once the camera is this far from the head and from every mark of its wake, where they were laid. */
    private static final double FAR = 40;
    /**
     * Under a ceiling world-up would carry embers and smoke back into the block: they drift away from it at this share
     * of that pace instead.
     */
    private static final double CEILING_DRIFT = .5;

    private final VeinWake wake = new VeinWake(KEEP);
    private final VeinWake.Spacer flameSpacer = new VeinWake.Spacer(FLAMES_PER_BLOCK), smokeSpacer = new VeinWake.Spacer(SMOKE_PER_BLOCK),
            emberSpacer = new VeinWake.Spacer(EMBERS_PER_BLOCK);
    // The most kept at once, sized for the fastest vein (2 blocks a tick) so it keeps its whole trail: a flame lives up
    // to 16 ticks (about 100 alive), a puff up to 44 with its delay (at most 71), an ember up to 43 (about 105), a spark
    // thrown at the foot up to 10 (at most 20); each with room left for the struck burst.
    /** Each flame twice, the same: its glow, and the darker body under it. */
    private final VeinMotes flames = new VeinMotes(128).frames(4, 16), bodies = new VeinMotes(128).frames(4, 16);
    private final VeinMotes smoke = new VeinMotes(72).frames(2, 2), embers = new VeinMotes(128), sparks = new VeinMotes(32);
    private long born = Long.MIN_VALUE, burstAt = Long.MIN_VALUE;
    private float seed, light = 1;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born == Long.MIN_VALUE) {
            born = now;
            seed = r.nextFloat() * 40;
        }
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            wake.follow(vein, now);
            light = level.getMaxLocalRawBrightness(BlockPos.containing(vein.pos().add(n.scale(.5)))) / 15f;
            flameSpacer.each(vein, (at, dir, normal, side) -> flame(vein, at, dir, normal, side, r, now));
            // Smoke and embers along the way may as well be left out when their lists are full; the struck burst may not.
            smokeSpacer.each(vein, (at, dir, normal, side) -> {
                if (!smoke.full()) puff(vein, at, normal, side, r, now);
            });
            emberSpacer.each(vein, (at, dir, normal, side) -> {
                if (!embers.full()) ember(vein, at.add(side.scale((r.nextDouble() - .5) * vein.width() * .8)), normal, r, now, 1);
            });
            kick(vein, r, now);
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            burst(level, vein, r, now);
        }
        wake.prune(now);
        flames.prune(now);
        bodies.prune(now);
        smoke.prune(now);
        embers.prune(now);
        sparks.prune(now);
        return !vein.ended() || !wake.isEmpty() || !flames.isEmpty() || !smoke.isEmpty() || !embers.isEmpty() || !sparks.isEmpty();
    }

    /** A flame licking up where the blade just passed, and dying down within a second. */
    private void flame(LiveVein vein, Vec3 on, Vec3 dir, Vec3 n, Vec3 side, RandomSource r, long now) {
        float w = vein.width(), h = vein.height();
        Vec3 base = on.add(side.scale((r.nextDouble() - .5) * w * .5)).subtract(n.scale(.05));
        Vec3 vel = n.scale(.022 + .015 * r.nextDouble()).add(dir.scale((r.nextDouble() - .4) * .012)).add(side.scale(r.nextGaussian() * .004));
        float tall = h * (.55f + .55f * r.nextFloat() * r.nextFloat());
        lay(base, vel, tall, h * (.27f + .1f * r.nextFloat()), 8 + r.nextInt(9), r, now);
        // Now and then one torn off the blade a little higher, which burns out sooner (left out when the list is full).
        if (r.nextInt(3) == 0 && !flames.full()) {
            Vec3 high = base.add(n.scale((.12 + .2 * r.nextDouble()) * bladeHigh(vein))).add(dir.scale(-.3 * r.nextDouble() * w));
            lay(high, vel.scale(1.4), tall * .6f, h * .2f, 5 + r.nextInt(4), r, now);
        }
    }

    /**
     * Lays one flame rising from {@code base} at {@code vel} a tick, {@code tall} long and {@code half} half as wide: a
     * frame of the flipbook stood up along its rise, its glow and the darker body under it.
     */
    private void lay(Vec3 base, Vec3 vel, float tall, float half, int life, RandomSource r, long now) {
        // Heat bends them upward; under a ceiling they hang down from it instead of folding back into it.
        Vec3 accel = vel.y < -.01 ? vel.normalize().scale(.0015) : UP.scale(.0015);
        float streak = tall / (float) Math.max(.01, vel.length());
        Vec3 tip = base.add(vel.scale(streak));
        int frame = r.nextInt(64);
        flames.add(tip, now, life).vel(vel).drag(.96f).accel(accel).size(half * .8f, half).streak(streak).frame(frame)
                .color(AMBER, ORANGE).alpha(.95f).fade(.1f, .4f);
        bodies.add(tip, now, life).vel(vel).drag(.96f).accel(accel).size(half * .8f, half).streak(streak).frame(frame)
                .color(BODY, 0x6A1A08).alpha(.7f).fade(.1f, .45f);
    }

    /** A wisp of smoke, a little after the flames, rising and spreading out; lit by the world. */
    private void puff(LiveVein vein, Vec3 on, Vec3 n, Vec3 side, RandomSource r, long now) {
        float w = vein.width(), h = vein.height();
        Vec3 at = on.add(side.scale((r.nextDouble() - .5) * w * .6)).add(n.scale(h * (.35 + .3 * r.nextDouble())));
        Vec3 vel = n.scale(.012 + .01 * r.nextDouble()).add(rise(n, .012));
        int lit = VfxParts.lerpColor(0, 0xFFFFFF, .3f + .7f * light);
        int from = mul(0x5A3A2C, lit), to = mul(0x7A746F, lit);
        smoke.add(at, now + 2 + r.nextInt(4), 26 + r.nextInt(14)).vel(vel).drag(.96f).accel(rise(n, .0008))
                .size(w * (.22f + .08f * r.nextFloat()), w * (.6f + .2f * r.nextFloat())).roll(r.nextFloat() * Mth.TWO_PI, (r.nextFloat() - .5f) * .05f)
                .frame(r.nextInt(4)).color(from, to).alpha(.32f).fade(.15f, .35f);
    }

    /** An ember drifting up off the scorch, {@code scale} its usual pace. */
    private void ember(LiveVein vein, Vec3 at, Vec3 n, RandomSource r, long now, float scale) {
        Vec3 jitter = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).scale(.025 * scale);
        Vec3 vel = n.scale((.04 + .05 * r.nextDouble()) * scale).add(jitter);
        embers.add(at.add(n.scale(.08)), now + r.nextInt(3), 22 + r.nextInt(20)).vel(vel).drag(.94f).accel(rise(vein.normal(), .0022))
                .size(.03f + .025f * r.nextFloat() * vein.height(), .015f).color(GOLD, RED).fade(.05f, .55f);
    }

    /**
     * World-up drift of {@code amount} a tick, as far as the surface facing {@code n} lets it: kept whole on the floor and
     * up a wall (where it runs along the surface); under a ceiling, where it would carry a mote back into the block, it
     * turns into a gentler drift away from the surface ({@link #CEILING_DRIFT}).
     */
    private static Vec3 rise(Vec3 n, double amount) {
        double into = UP.dot(n);
        if (into >= 0) return UP.scale(amount);
        // What lies along the surface is kept; what points back into it becomes a push away from it.
        return UP.subtract(n.scale(into)).add(n.scale(-into * CEILING_DRIFT)).scale(amount);
    }

    /** At the blade's foot each tick: sparks thrown up ahead of it. */
    private void kick(LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), dir = vein.dir(), at = vein.pos();
        Vec3 side = dir.cross(n);
        side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
        for (int k = r.nextInt(2); k < 2; k++) {
            Vec3 p = at.add(n.scale(.1)).add(side.scale((r.nextDouble() - .5) * vein.width() * .6));
            Vec3 v = dir.scale(.12 + .14 * r.nextDouble()).add(n.scale(.12 + .14 * r.nextDouble())).add(side.scale(r.nextGaussian() * .07));
            sparks.add(p, now, 6 + r.nextInt(5)).vel(v).drag(.9f).accel(UP.scale(-.03)).size(.022f + .012f * r.nextFloat())
                    .streak(1.6f).color(HOT, ORANGE).fade(0, .5f);
        }
    }

    /** The blade bursts against what it struck: a flash, flames splashing up and out across it, sparks flying back. */
    private void burst(Level level, LiveVein vein, RandomSource r, long now) {
        burstAt = now;
        Vec3 n = vein.normal(), dir = vein.dir();
        Vec3 side = dir.cross(n);
        side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
        float h = vein.height(), w = vein.width();
        Vec3 at = vein.pos().add(n.scale(h * .5));
        for (int k = 0; k < 14; k++) {
            double across = r.nextGaussian();
            Vec3 v = dir.scale(-.01 - .03 * r.nextDouble()).add(n.scale(.05 + .06 * r.nextDouble())).add(side.scale(across * .05));
            Vec3 p = vein.pos().add(side.scale(across * .3 * w)).add(n.scale(h * .5 * r.nextDouble()));
            lay(p, v, h * (.8f + .6f * r.nextFloat()), h * (.24f + .1f * r.nextFloat()), 11 + r.nextInt(9), r, now);
        }
        for (int k = 0; k < 12; k++) {
            Vec3 v = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize().scale(.18 + .16 * r.nextDouble())
                    .add(dir.scale(-.12)).add(n.scale(.06));
            sparks.add(at, now, 7 + r.nextInt(6)).vel(v).drag(.88f).accel(UP.scale(-.025)).size(.025f + .015f * r.nextFloat())
                    .streak(1.8f).color(HOT, ORANGE).fade(0, .5f);
        }
        for (int k = 0; k < 6; k++) ember(vein, at, dir.scale(-1).add(n).normalize(), r, now, 1.6f);
        LogosFx.accents(level, Element.FIRE, at, 10, w / 2, .06);
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        if (born == Long.MIN_VALUE) return;
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
        Vec3 head = vein.ended() ? vein.pos() : frozen && !wake.isEmpty() ? wake.last().at() : vein.at(partialTick);
        boolean near = near(view.cam(), head), trail = wake.marks().size() > 1;
        float grow = VfxParts.smooth(0, GROW, (float) (now - born));
        float broken = vein.ended() ? (float) Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        // Each layer its own batch, so the dark translucent ones always lie under the glow (see VfxParts.layered).
        if (trail) out.order(1).submitCustomGeometry(pose, SEAR, (p, buf) -> scorch(p, buf, vein, now));
        if (near) smoke.submit(pose, out.order(2), SMOKE, view, now);
        bodies.submit(pose, out.order(3), FLAMES_BODY, view, now);
        if (broken < 1) out.order(4).submitCustomGeometry(pose, FireBeamCore.FLAME_BODY, (p, buf) -> blade(p, buf, vein, head, view, now, grow, broken, 0));
        OrderedSubmitNodeCollector glows = out.order(5);
        if (trail) glows.submitCustomGeometry(pose, SEAMS, (p, buf) -> scorch(p, buf, vein, now));
        glows.submitCustomGeometry(pose, HALO, (p, buf) -> {
            if (trail) firelight(p, buf, now);
            if (broken >= 1) return;
            blade(p, buf, vein, head, view, now, grow, broken, 3);
            heart(p, buf, vein, view, head, now, grow * (1 - broken));
        });
        if (broken < 1) {
            glows.submitCustomGeometry(pose, GLOW, (p, buf) -> glow(p, buf, vein, head, now, grow * (1 - broken)));
            glows.submitCustomGeometry(pose, FireBeamCore.FLAME, (p, buf) -> blade(p, buf, vein, head, view, now, grow, broken, 1));
            glows.submitCustomGeometry(pose, FireBeamCore.CORE, (p, buf) -> blade(p, buf, vein, head, view, now, grow, broken, 2));
        }
        flames.submit(pose, glows, FLAMES, view, now);
        if (near) {
            embers.submit(pose, glows, EMBER, view, now);
            sparks.submit(pose, glows, SPARK, view, now);
        }
        if (burstAt != Long.MIN_VALUE && now - burstAt < BURST) glows.submitCustomGeometry(pose, FLASH, (p, buf) -> flash(p, buf, vein, view, now));
        pose.popPose();
    }

    /** Whether {@code cam} is within {@link #FAR} of the head or of any mark of the wake, all along which the small motes lie. */
    private boolean near(Vec3 cam, Vec3 head) {
        double far = FAR * FAR;
        if (cam.distanceToSqr(head) < far) return true;
        for (VeinWake.Mark m : wake.marks()) if (cam.distanceToSqr(m.at()) < far) return true;
        return false;
    }

    /** How tall the blade stands. */
    private static float bladeHigh(LiveVein vein) {
        return Math.max(.8f, vein.height()) * 2.1f;
    }

    /**
     * The crescent blade of flame standing on the head, in the fire beam's flame materials: {@code layer} 0 its deep
     * orange body (translucent), 1 the rolling flame over it, 2 the white-hot leading edge, 3 a soft glow round it.
     * The flame flows round it from the lower tip to the upper; it flares up as the head sets off and, once the head
     * has stopped, swells and burns away. Close to the camera (the caster, as it sets off) it fades out.
     */
    private void blade(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, Vec3 at, VfxParts.View view, double now, float grow,
            float broken, int layer) {
        float flicker = 1 + .05f * Mth.sin((float) (now * .9 + seed));
        float size = (.6f + .4f * grow) * (1 + .3f * broken) * flicker;
        double high = bladeHigh(vein) * size, length = Math.max(.8, vein.width()) * 2.1 * size;
        float fade = grow * (1 - broken * broken) * VfxParts.fade(view.cam(), at.add(vein.normal().scale(high * .4)), 1, 2.5);
        float shift = seed + (float) (now * .02);
        switch (layer) {
            case 0 -> VeinWake.crescent(pose, buf, at, vein.dir(), vein.normal(), length, high, 1.05f, .4f,
                    tint(.9f * fade, 0xFF7A48), tint(.95f * fade, 0xFF7A48), tint(.4f * fade, 0xFF6030), 1.1f, shift);
            case 1 -> VeinWake.crescent(pose, buf, at, vein.dir(), vein.normal(), length, high, 1.05f, .4f,
                    tint(.85f * fade, 0xFFFFFF), tint(.9f * fade, 0xFFF0E0), tint(.3f * fade, 0xFFD0B0), 1.1f, shift + 3.7f);
            case 2 -> VeinWake.crescent(pose, buf, at, vein.dir(), vein.normal(), length * 1.02, high * 1.01, .22f, .5f,
                    tint(.8f * fade, 0xFFFFFF), tint(fade, 0xFFFFFF), tint(.7f * fade, 0xFFFFFF), 1.1f, shift);
            // A soft glow round it, one blob of the glow texture spread over the whole crescent.
            default -> VeinWake.crescent(pose, buf, at.subtract(vein.dir().scale(length * .08)), vein.dir(), vein.normal(),
                    length * 1.2, high * 1.12, 1.25f, .5f, tint(.55f * fade, ORANGE), tint(.6f * fade, ORANGE), tint(.4f * fade, ORANGE), 1, 0);
        }
    }

    /** The heart of the blade, a ball of flame light facing the camera, so it reads from behind as well. */
    private void heart(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, VfxParts.View view, Vec3 at, double now, float amount) {
        if (amount <= .01f) return;
        Vec3 c = at.add(vein.normal().scale(bladeHigh(vein) * .4)).add(vein.dir().scale(Math.max(.8, vein.width()) * .35));
        float a = amount * VfxParts.fade(view.cam(), c, 1, 2.5) * (.85f + .15f * Mth.sin((float) (now * 1.7 + seed)));
        float r = Math.max(.8f, vein.height()) * 1.1f;
        VfxParts.sprite(pose, buf, view, c, r, 0, VfxParts.argb(.55f * a, ORANGE));
        VfxParts.sprite(pose, buf, view, c, r * .45f, 0, VfxParts.argb(.45f * a, AMBER));
    }

    /** {@code rgb} at alpha {@code a}; the flame materials read the alpha as how much of the flame there is. */
    private static int tint(float a, int rgb) {
        return VfxParts.argb(a, rgb);
    }

    /** The ground glowing under the blade, lying on the surface, flickering. */
    private void glow(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, Vec3 at, double now, float amount) {
        if (amount <= .01f) return;
        Vec3 n = vein.normal(), f = vein.dir();
        Vec3 side = f.cross(n);
        if (side.lengthSqr() < 1e-6) return;
        side = side.normalize();
        f = n.cross(side);
        Vec3 c = at.add(n.scale(.03)).add(f.scale(.2 * vein.width()));
        float flicker = .85f + .15f * Mth.sin((float) (now * 1.3 + seed * 3));
        float r = Math.max(.6f, vein.width()) * 1.5f;
        VfxParts.flat(pose, buf, c, side, f, r, 0, VfxParts.argb(.6f * amount * flicker, ORANGE));
        VfxParts.flat(pose, buf, c, side, f, r * .45f, 0, VfxParts.argb(.5f * amount * flicker, AMBER));
    }

    /**
     * The seared ground along the way: its translucent under-layer or its glowing seams (the material says which),
     * each mark as hot as its age leaves it.
     */
    private void scorch(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, double now) {
        float uPer = 1 / Math.max(.5f, vein.width()), end = wake.last().along();
        // Both ends drawn in rather than cut square.
        wake.ribbon(pose, buf, now, .42f, .02f, uPer, seed, (m, age) -> VfxParts.argb(heat(age)
                * VfxParts.smooth(0, .9f * m.width(), m.along()) * (.35f + .65f * VfxParts.smooth(0, .6f * m.width(), end - m.along())), 0xFFFFFF));
    }

    /**
     * The firelight the flames throw on the ground along the way, soft and wide, dying with them: strong in the dark,
     * faint in daylight, where it would only wash the ground out. Across it, the middle column of the glow texture.
     */
    private void firelight(PoseStack.Pose pose, VertexConsumer buf, double now) {
        float strength = .9f * (1 - .8f * light);
        wake.ribbon(pose, buf, now, 1.3f, .025f, 0, .5f, (m, age) -> VfxParts.argb(strength * (1 - VfxParts.smooth(0, LIGHT_TICKS, (float) age))
                * VfxParts.smooth(0, 1.5f * m.width(), m.along()), ORANGE));
    }

    /** How hot the scorch still is {@code age} ticks after the blade swept it: 1 fresh, cooling out by {@link #KEEP}. */
    private static float heat(double age) {
        if (age < 0) return 1;
        float k = (float) Mth.clamp(age / KEEP, 0, 1);
        return (1 - k) * (1 - k);
    }

    /** The flash where the blade burst, facing the camera. */
    private void flash(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, VfxParts.View view, double now) {
        float k = (float) Mth.clamp((now - burstAt) / BURST, 0, 1);
        Vec3 at = vein.pos().add(vein.normal().scale(vein.height() * .5)).subtract(vein.dir().scale(.15));
        float a = (1 - VfxParts.smooth(.1f, 1, k)) * VfxParts.fade(view.cam(), at, .6, 1.6);
        float r = Math.max(.8f, vein.height()) * (1.3f + 1.1f * VfxParts.smooth(0, .4f, k));
        VfxParts.sprite(pose, buf, view, at, r, seed, VfxParts.argb(.9f * a, AMBER));
        VfxParts.sprite(pose, buf, view, at, r * .45f, seed * 2, VfxParts.argb(a, HOT));
    }

    /** {@code a} times {@code b}, channel by channel. */
    private static int mul(int a, int b) {
        int r = (a >> 16 & 255) * (b >> 16 & 255) / 255, g = (a >> 8 & 255) * (b >> 8 & 255) / 255, bl = (a & 255) * (b & 255) / 255;
        return r << 16 | g << 8 | bl;
    }

    /**
     * The scorch's material ({@code core/fire_vein_scorch}): the seams cut from {@code pillar_burst/veins}, its edge
     * and flicker from the fire ray's noise. {@code glow} the additive seams, otherwise the translucent seared ground.
     */
    private static RenderType scorch(boolean glow) {
        String name = glow ? "seams" : "sear";
        var pipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(id("pipeline/fire_vein_" + name)).withFragmentShader(id("core/fire_vein_scorch"))
                .withSampler("NoiseTex").withCull(false)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(glow ? BlendFunction.LIGHTNING : BlendFunction.TRANSLUCENT));
        if (glow) pipeline.withShaderDefine("SCORCH_GLOW");
        return RenderType.create("logos_fire_vein_" + name, RenderSetup.builder(pipeline.build())
                .withTexture("Sampler0", id("textures/vfx/pillar_burst/veins.png"))
                .withTexture("NoiseTex", id("textures/vfx/fire_ray/noise.png")).sortOnUpload().createRenderSetup());
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(LogosMod.MODID, path);
    }
}
