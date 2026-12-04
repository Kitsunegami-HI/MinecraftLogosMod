package dev.logos.client;

import org.jspecify.annotations.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A void vein passing over the ground (see VEIN_VFX.md): an eye of the void rolls along it and tears the ground open
 * behind it, after Piloto's {@code BlackHole_Void} (a violet swirl round a small black heart, rings and motes falling
 * into it) and {@code ElementalSlash_Void}. The eye is about a block across: a glowing violet ball with a small round
 * tear onto the stars at its heart, light bent into a bright ring round the tear, a sparkling rim, an accretion disc
 * lying in the surface's plane that passes behind the tear and in front of it, and rings closing in on it; under it a
 * swirl of violet light about two blocks across spins on the ground. Behind it the ground splits wide open, the same
 * starry slit with glowing violet lips as the lingering fissure, a veil of light pouring down into it; chunks of the
 * ground float up high over it, wisps of dark violet smoke and pale specks are drawn down into it. Within a second and
 * a half it zips shut, oldest first, the lips flaring as they meet and a torn violet shock ring running out over the
 * ground from each stretch as it seals, leaving a glowing scar that fades within three seconds. Where the head stops on
 * something the eye swells, flashes and falls in on itself, throwing a shock ring out. Every glow lies over a deeper,
 * saturated violet drawn first (blended), so it reads on pale stone at noon; by night less of it, and more light.
 */
final class VoidRiftVeinVisual extends VoidVeinVisual {
    /** Ticks the slit takes to open behind the head, stays fully open, and has sealed by; the scar is gone by {@link #KEEP}. */
    private static final float OPEN = 3, HELD = 16, SEALED = 27;
    private static final int KEEP = 60;
    /** Ticks after the head passed that a stretch throws out its shock ring as its lips meet, and ticks the ring runs out. */
    private static final int SHOCK_AT = 22, SHOCK_LIFE = 18;
    /** Ticks the eye takes to break once the head has stopped, and the flash where it struck something. */
    private static final float COLLAPSE = 8, FLASH = 9;
    /** The eye's radius and its swirl's, per block of the vein's width (taken as at least {@link #NARROW}). */
    private static final float EYE = .55f, POOL = 1.05f, NARROW = .8f;
    /**
     * The eye's layers over the light ({@code out.order(2)} to {@code (4)}): the deeper violet veiling the glow inside its
     * rim, the tear at its heart, and what lies in front of the tear (and the flash where it broke).
     */
    private static final int SHROUD = GLOWS + 1, HEART = GLOWS + 2, FRONT = GLOWS + 3;

    /** Per block crawled: chunks of the ground torn loose, wisps of smoke drawn into the slit, shock rings as it seals. */
    private static final double SHARDS_PER_BLOCK = 1.7, WISPS_PER_BLOCK = 2, SHOCKS_PER_BLOCK = .7;
    /**
     * The most one head keeps at once, enough all along the fastest vein (2 blocks a tick): chunks (each kept 24 ticks),
     * wisps of smoke (laid ahead, each kept up to 26 ticks) and the eye's, shock rings (laid 22 ticks ahead and kept 40,
     * at most .7 a block of 64 blocks).
     */
    private static final int MAX_SHARDS = 96, MAX_SMOKE = 128, MAX_SHOCKS = 64;

    /** The deep, saturated violet laid under the light so it reads by day; the smoke's violet. */
    private static final int DEEP = 0x5212B0, SMOKE_FROM = 0x7432CC, SMOKE_TO = 0x2E0A6E;
    /** A bluer violet for the broad glows, so light laid over light runs to lavender rather than pink on pale stone. */
    private static final int LIGHT = 0x7048FF;
    private static final RenderType GLOW = VfxParts.add("void/curse_glow"), GLOW_SHADE = VfxParts.blend("void/curse_glow"),
            RING_SHADE = VfxParts.blend("void_ray/ring"), SPARKLE = VfxParts.add("void_damage/ring"),
            DRAWN = VfxParts.add("void_impact/rim"), SHOCK_SHADE = VfxParts.blend("void_impact/rim"),
            VEIL_SHADE = VfxParts.blend("void_ray/dot"), FLARE = VfxParts.add("void_ray/flare"), TORN = VfxParts.add("charge/shockwave"),
            SMOKE = VfxParts.blend("void_damage/smoke"), SMOKE_GLOW = VfxParts.add("void_damage/smoke");

    private final VeinWake.Spacer loose = new VeinWake.Spacer(SHARDS_PER_BLOCK), wisping = new VeinWake.Spacer(WISPS_PER_BLOCK),
            shaking = new VeinWake.Spacer(SHOCKS_PER_BLOCK);
    /** Each wisp twice, the same: its dark body, and a faint violet glow over it. */
    private final VeinMotes smoke = new VeinMotes(MAX_SMOKE).frames(2, 2), smokeGlow = new VeinMotes(MAX_SMOKE).frames(2, 2);
    /** Each shock ring three times: a ring of light, a deeper violet under it, and a torn ring (the charge's shockwave) round it. */
    private final VeinMotes shocks = new VeinMotes(MAX_SHOCKS), shockShades = new VeinMotes(MAX_SHOCKS),
            torn = new VeinMotes(MAX_SHOCKS).frames(4, 2);
    private long struckAt = Long.MIN_VALUE;
    /** How light it is where the head is, 0 to 1. */
    private float light = 1;

    @Override
    protected int keep(LiveVein vein) { return KEEP; }

    @Override
    protected float slit() { return .38f; }

    @Override
    protected float veil(LiveVein vein) { return vein.height() * .55f; }

    @Override
    protected float lift(LiveVein vein, RandomSource r) {
        return vein.height() * (.55f + .85f * r.nextFloat());
    }

    @Override
    protected void shape(LiveVein vein, double age, float[] out) {
        float t = (float) age;
        out[0] = VfxParts.smooth(0, OPEN, t) * (1 - VfxParts.smooth(HELD, SEALED, t));
        // The lips flare as they meet.
        float zip = VfxParts.smooth(HELD, HELD + 6, t) * (1 - VfxParts.smooth(SEALED - 2, SEALED + 6, t));
        out[1] = Math.max(1 - VfxParts.smooth(0, 10, t), zip * .9f);
        out[2] = 1 - VfxParts.smooth(SEALED + 4, KEEP - 2, t);
    }

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            follow(vein, now);
            light = level.getMaxLocalRawBrightness(BlockPos.containing(vein.pos().add(n.scale(.5)))) / 15f;
            // Torn loose as the slit opens, drawn back in as it seals.
            loose.each(vein, (at, dir, nn, side) -> loosen(level, vein, r, at, nn, side, now, now + (long) SEALED - 3, MAX_SHARDS));
            wisping.each(vein, (at, dir, nn, side) -> wisp(vein, r, at, nn, side, dir, now));
            // Laid ahead of time: none while the lists are full, rather than in place of a ring playing now.
            shaking.each(vein, (at, dir, nn, side) -> {
                if (!shocks.full()) shock(at.add(nn.scale(.035)), nn, side, now + SHOCK_AT, vein.width() * 1.4f, 1);
            });
            // Drawn into where the eye will be when they reach it.
            Vec3 step = vein.pos().subtract(vein.prev());
            float eye = eyeRadius(vein);
            for (int k = 0; k < 3; k++) {
                int life = 8 + r.nextInt(6);
                Vec3 into = vein.pos().add(step.scale(life)).add(n.scale(eye * .95));
                Vec3 dir = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
                if (dir.dot(n) < 0) dir = dir.subtract(n.scale(2 * dir.dot(n)));
                Vec3 from = into.add(dir.normalize().scale(eye * (2 + 1.4 * r.nextDouble())));
                drawIn(motes, from, into, now, life).size(vein.width() * (.03f + .025f * r.nextFloat()), .01f).color(PALE, VIOLET)
                        .streak(2.2f).fade(.15f, .85f);
            }
            // Smoke curling in off the ground round the eye now and then.
            Vec3 cross = vein.dir().cross(n);
            if (r.nextInt(2) == 0 && cross.lengthSqr() > 1e-6) {
                Vec3 side = cross.normalize();
                int life = 10 + r.nextInt(6);
                double a = r.nextDouble() * Mth.TWO_PI, reach = vein.width() * 1.3;
                Vec3 into = vein.pos().add(step.scale(life)).add(n.scale(eye * .7));
                Vec3 from = vein.pos().add(side.scale(Math.cos(a) * reach)).add(vein.dir().scale(Math.sin(a) * reach)).add(n.scale(.15));
                smoke(drawIn(smoke, from, into, now, life), drawIn(smokeGlow, from, into, now, life), vein.width() * .24f, false, r);
            }
            // Into the fresh tear a little behind.
            VeinWake.Mark m = behind(now, 2 + r.nextInt(8));
            if (m != null) speck(r, vein, m.at(), m.n(), m.side(), now, vein.height() * .9, vein.width() * .4, r.nextInt(3) == 0);
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            struckAt = now;
            burst(level, vein, r, now);
            Vec3 side = vein.dir().cross(n);
            if (side.lengthSqr() > 1e-6) shock(vein.pos().add(n.scale(.04)), n, side.normalize(), now + 1, vein.width() * 2.2f, 1.2f);
        }
        smoke.prune(now);
        smokeGlow.prune(now);
        shocks.prune(now);
        shockShades.prune(now);
        torn.prune(now);
        boolean left = prune(now);
        return !vein.ended() || left || !smoke.isEmpty() || !shocks.isEmpty() || vein.sinceEnd() <= Math.max(COLLAPSE, FLASH) + 1;
    }

    /** The newest mark laid at least {@code ago} ticks ago; null if none is that old. */
    private VeinWake.@Nullable Mark behind(long now, int ago) {
        if (wake == null) return null;
        VeinWake.Mark found = null;
        for (VeinWake.Mark m : wake.marks()) {
            if (now - m.tick() < ago) break;
            found = m;
        }
        return found;
    }

    /**
     * A wisp of dark violet smoke over the slit at {@code on} while it is open, drawn down into it before it seals; laid
     * ahead of time, so none while the list is full, rather than in place of one playing or the eye's.
     */
    private void wisp(LiveVein vein, RandomSource r, Vec3 on, Vec3 n, Vec3 side, Vec3 dir, long now) {
        if (smoke.full()) return;
        float w = vein.width();
        Vec3 into = on.subtract(n.scale(.05));
        Vec3 from = on.add(n.scale(vein.height() * (.35 + .6 * r.nextDouble()))).add(side.scale(r.nextGaussian() * w * .55))
                .add(dir.scale(r.nextGaussian() * w * .25));
        int life = 13 + r.nextInt(7);
        long born = now + 2 + r.nextInt((int) SEALED - 2 - life);
        smoke(drawIn(smoke, from, into, born, life), drawIn(smokeGlow, from, into, born, life), w * (.22f + .08f * r.nextFloat()), true, r);
    }

    /**
     * Dresses a wisp of smoke {@code size} across: its body and the faint glow over it, curling and shrinking as it is
     * drawn in, or if it {@code stretches} drawn out along its way, thinner the faster it is pulled in (not for those
     * that follow the head, whose way is mostly the head's).
     */
    private static void smoke(VeinMotes.Mote body, VeinMotes.Mote glow, float size, boolean stretches, RandomSource r) {
        int frame = r.nextInt(4);
        float roll = r.nextFloat() * Mth.TWO_PI, spin = (r.nextFloat() - .5f) * .25f;
        body.frame(frame).color(SMOKE_FROM, SMOKE_TO).alpha(.5f).fade(.2f, .75f);
        glow.frame(frame).color(LIGHT).alpha(.18f).fade(.2f, .7f);
        if (stretches) {
            body.size(size, size * .5f).streak(7);
            glow.size(size * .8f, size * .4f).streak(7);
        } else {
            body.size(size, size * .2f).roll(roll, spin);
            glow.size(size * .8f, size * .15f).roll(roll, spin);
        }
    }

    /**
     * A shock ring lying on the surface at {@code at} from {@code born}, running out to {@code reach} across: a ring of
     * pale violet light over a deeper violet one, and a torn ring (the charge's shockwave, which tears open as it plays)
     * round it.
     */
    private void shock(Vec3 at, Vec3 n, Vec3 side, long born, float reach, float strength) {
        Vec3 along = n.cross(side);
        float turn = (float) (born % 7) * .9f;
        shocks.add(at.add(n.scale(.006)), born, SHOCK_LIFE).flat(side, along).roll(turn, .02f).size(reach * .15f, reach)
                .color(0xFFFFFF, LIGHT).alpha(Math.min(1, strength)).fade(0, .55f);
        shockShades.add(at, born, SHOCK_LIFE).flat(side, along).roll(turn, .02f).size(reach * .2f, reach * 1.1f).color(DEEP)
                .alpha(Math.min(1, .8f * strength)).fade(0, .5f);
        torn.add(at.add(n.scale(.01)), born - SHOCK_LIFE / 3, SHOCK_LIFE + SHOCK_LIFE / 3).flat(side, along).roll(turn + 1.3f, -.02f)
                .size(reach * 1.15f).color(LIGHT).alpha(.8f * strength).fade(.3f, .7f);
    }

    /** The eye's radius. */
    private static float eyeRadius(LiveVein vein) {
        return EYE * Math.max(NARROW, vein.width());
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        Vec3 cam = camera.pos;
        if (vein.pos().distanceTo(cam) > FAR + 32) return;
        VfxParts.View view = VfxParts.View.of(camera);
        // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
        Vec3 head = vein.ended() ? null : frozen ? vein.prev() : vein.at(partialTick);
        tear(pose, cam, vein, now, head);
        PoseStack world = world(pose, cam);
        float since = vein.ended() ? vein.sinceEnd() - 1 + (frozen ? 0 : partialTick) : 0;
        float gone = vein.ended() ? Mth.clamp(since / COLLAPSE, 0, 1) : 0;
        float flare = vein.struck() ? Mth.sin(Mth.PI * Mth.clamp(since / COLLAPSE, 0, 1)) : 0;
        boolean near = vein.pos().distanceTo(cam) < NEAR;
        shards(world, cam, now);
        if (near) {
            layers.add(BODIES, o -> smoke.submit(world, o, SMOKE, view, now));
            layers.add(BODIES, o -> shades.submit(world, o, SHADE_MOTE, view, now));
        }
        layers.add(BODIES, o -> shockShades.submit(world, o, SHOCK_SHADE, view, now));
        // Stopped on something, it breaks a little short of it rather than in it.
        Vec3 at = head != null ? head : vein.struck() ? vein.pos().subtract(vein.dir().scale(eyeRadius(vein) * 1.2)) : vein.pos();
        if (gone < 1) eyeAt(world, layers, view, vein, at, now, gone, flare, light);
        layers.add(GLOWS, o -> shocks.submit(world, o, RING, view, now));
        layers.add(GLOWS, o -> torn.submit(world, o, TORN, view, now));
        if (near) {
            layers.add(GLOWS, o -> smokeGlow.submit(world, o, SMOKE_GLOW, view, now));
            layers.add(GLOWS, o -> motes.submit(world, o, MOTE, view, now));
        }
        if (struckAt != Long.MIN_VALUE && now - struckAt < FLASH) {
            flash(world, layers, view, vein, at, (float) (now - struckAt) / FLASH);
        }
        flush(out);
    }

    /**
     * The eye of the void at {@code at}. On the surface, a swirl of violet light about two blocks across over a deep
     * violet stain. Standing on it the eye, about one across: a glowing violet ball, at its heart a small round tear onto
     * the stars with light bent into a bright ring round it, a sparkling rim, streaks of what it draws in, rings closing
     * in, and an accretion disc in the surface's plane, its far half drawn before the tear and its near half after, so
     * it runs behind the tear and in front of it. Each glow over a deeper violet (blended) so it reads by day, less of
     * it the darker it is there ({@code day}, 0 to 1), and the glow inside the rim veiled in it again so the rims stand
     * out. {@code gone} is how far it has broken (0 whole, 1 gone), {@code flare} how much it swells as it breaks on
     * something. Kept in {@code layers}; {@code pose} is moved so it takes world positions.
     */
    private static void eyeAt(PoseStack pose, VeinLayers layers, VfxParts.View view, LiveVein vein, Vec3 at, double now,
            float gone, float flare, float day) {
        Vec3 n = vein.normal(), cross = vein.dir().cross(n);
        if (cross.lengthSqr() < 1e-6) return;
        Vec3 side = cross.normalize(), f = n.cross(side);
        float k = Math.max(NARROW, vein.width());
        float swell = 1 + .45f * flare, fade = 1 - VfxParts.smooth(.5f, 1, gone);
        float r = EYE * k * swell * (1 - .8f * gone * gone), pool = POOL * k * swell * (1 - .5f * gone), core = r * .34f;
        float spin = (float) now * .3f;
        Vec3 floor = at.add(n.scale(.03)), centre = at.add(n.scale(r * .95f)), toCam = view.cam().subtract(centre);
        float a = fade * VfxParts.fade(view.cam(), centre, .6, 1.8), g = fade * VfxParts.fade(view.cam(), floor, .8, 2.4);
        if (a <= .01f && g <= .01f) return;
        int disc = VfxParts.lerpColor(LIGHT, PALE, .45f), rim = VfxParts.lerpColor(LIGHT, PALE, .6f);
        float under = .55f + .45f * day, dark = 1 - day;
        // Under the light: the ground stained deep violet, the swirl's arms, the eye's body, the disc's far half.
        layers.add(BODIES, pose, GLOW_SHADE, (p, buf) -> {
            VfxParts.flat(p, buf, floor, side, f, pool * 1.5f, 0, VfxParts.argb(.6f * under * g, DEEP));
            VfxParts.sprite(p, buf, view, centre, r * 1.8f, 0, VfxParts.argb(.85f * under * a, DEEP));
        });
        layers.add(BODIES, pose, SWIRL_SHADE, (p, buf) -> VfxParts.flat(p, buf, floor.add(n.scale(.002)), side, f, pool * 1.35f,
                -spin * .8f, VfxParts.argb(.8f * under * g, DEEP)));
        layers.add(BODIES, pose, RING_SHADE, (p, buf) -> half(p, buf, centre, side, f, toCam, false, r * 1.95f, 0,
                VfxParts.argb(.6f * under * a, DEEP)));
        layers.add(GLOWS, pose, SWIRL, (p, buf) -> {
            VfxParts.flat(p, buf, floor.add(n.scale(.004)), side, f, pool * 1.35f, -spin * .8f + .3f, VfxParts.argb(.9f * g, LIGHT));
            VfxParts.flat(p, buf, floor.add(n.scale(.008)), side, f, pool * .85f, -spin * 1.5f, VfxParts.argb(.3f * g, PALE));
        });
        layers.add(GLOWS, pose, GLOW, (p, buf) -> {
            // The light it throws on the ground, more of it by night, and its own glow.
            VfxParts.flat(p, buf, floor.add(n.scale(.006)), side, f, pool * (1.3f + .4f * dark), 0,
                    VfxParts.argb((.35f + .5f * dark) * g, LIGHT));
            VfxParts.sprite(p, buf, view, centre, r * 1.75f, 0, VfxParts.argb((.45f + .2f * dark + .4f * flare) * a, LIGHT));
        });
        // What it draws in, streaming toward its heart.
        layers.add(GLOWS, pose, DRAWN, (p, buf) -> VfxParts.sprite(p, buf, view, centre, r * 1.9f, spin * .7f,
                VfxParts.argb(.35f * a, LIGHT)));
        layers.add(GLOWS, pose, RING, (p, buf) -> half(p, buf, centre, side, f, toCam, false, r * 1.9f, spin * .4f,
                VfxParts.argb(a, disc)));
        layers.add(GLOWS, pose, SPARKLE, (p, buf) -> half(p, buf, centre, side, f, toCam, false, r * 1.7f, -spin * .6f,
                VfxParts.argb(.9f * a, rim)));
        // Deeper violet over the glow inside the rim, so the rims stand out of it, and under the disc's near half.
        layers.add(SHROUD, pose, VEIL_SHADE, (p, buf) -> VfxParts.sprite(p, buf, view, centre, r * 1.9f, 0,
                VfxParts.argb(.6f * a, DEEP)));
        layers.add(SHROUD, pose, RING_SHADE, (p, buf) -> {
            VfxParts.sprite(p, buf, view, centre, r * 1.35f, 0, VfxParts.argb(.5f * a, DEEP));
            half(p, buf, centre, side, f, toCam, true, r * 1.95f, 0, VfxParts.argb(.6f * a, DEEP));
        });
        // The tear, then everything in front of it.
        layers.add(HEART, pose, ORB, (p, buf) -> VfxParts.sprite(p, buf, view, centre, core, spin * .3f,
                VfxParts.argb(a, VIOLET)));
        layers.add(FRONT, pose, GLOW, (p, buf) -> VfxParts.sprite(p, buf, view, centre, core * 2.2f, 0,
                VfxParts.argb(.4f * a, PALE)));
        layers.add(FRONT, pose, RING, (p, buf) -> {
            // Light bent round the tear, and the eye's edge.
            VfxParts.sprite(p, buf, view, centre, core * 1.3f, -spin * .3f, VfxParts.argb(a, VfxParts.lerpColor(PALE, 0xFFFFFF, .5f)));
            VfxParts.sprite(p, buf, view, centre, r * 1.3f, 0, VfxParts.argb(.7f * a, VfxParts.lerpColor(LIGHT, PALE, .3f)));
            // Rings closing in on it.
            for (int i = 0; i < 3; i++) {
                float t = (float) ((now / 11 + i / 3.0) % 1);
                float ring = core * 1.4f + (r * 2.6f - core * 1.4f) * (1 - t) * (1 - t);
                VfxParts.sprite(p, buf, view, centre, ring, i * 1.7f, VfxParts.argb(Mth.sin(Mth.PI * t) * .7f * a,
                        VfxParts.lerpColor(LIGHT, PALE, t * .6f)));
            }
            half(p, buf, centre, side, f, toCam, true, r * 1.9f, spin * .4f, VfxParts.argb(a, disc));
        });
        layers.add(FRONT, pose, SPARKLE, (p, buf) -> {
            VfxParts.sprite(p, buf, view, centre, r * 1.4f, spin * .25f, VfxParts.argb(.75f * a, PALE));
            half(p, buf, centre, side, f, toCam, true, r * 1.7f, -spin * .6f, VfxParts.argb(.9f * a, rim));
        });
    }

    /**
     * The half of a flat quad (half size {@code r}, in the plane of the unit vectors {@code a} and {@code b} through
     * {@code c}, turned {@code turn}) on the camera's side of {@code c} if {@code near}, else the far half: a ring's far
     * half drawn before what it circles and its near half after runs behind it and in front of it.
     */
    private static void half(PoseStack.Pose pose, VertexConsumer buf, Vec3 c, Vec3 a, Vec3 b, Vec3 toCam, boolean near, float r,
            float turn, int color) {
        double ta = toCam.dot(a), tb = toCam.dot(b), length = Math.sqrt(ta * ta + tb * tb);
        if (length < 1e-6) {
            ta = 0;
            tb = 1;
            length = 1;
        }
        double s = (near ? 1 : -1) / length;
        Vec3 d = a.scale(ta * s).add(b.scale(tb * s)).scale(r), e = a.scale(-tb * s).add(b.scale(ta * s)).scale(r);
        float cos = Mth.cos(turn), sin = Mth.sin(turn);
        corner(pose, buf, c, a, b, e.scale(-1), r, cos, sin, color);
        corner(pose, buf, c, a, b, e, r, cos, sin, color);
        corner(pose, buf, c, a, b, e.add(d), r, cos, sin, color);
        corner(pose, buf, c, a, b, d.subtract(e), r, cos, sin, color);
    }

    private static void corner(PoseStack.Pose pose, VertexConsumer buf, Vec3 c, Vec3 a, Vec3 b, Vec3 off, float r, float cos, float sin,
            int color) {
        double x = off.dot(a) / (2 * r), y = off.dot(b) / (2 * r);
        VfxParts.vertex(pose, buf, c.add(off), (float) (.5 + x * cos + y * sin), (float) (.5 + y * cos - x * sin), color);
    }

    /**
     * The flash where the eye broke on something, {@code k} of the way through it: a burst of pale light and a flare,
     * kept in {@code layers} in front of everything ({@link #FRONT}).
     */
    private static void flash(PoseStack pose, VeinLayers layers, VfxParts.View view, LiveVein vein, Vec3 at, float k) {
        float r = eyeRadius(vein);
        Vec3 c = at.add(vein.normal().scale(r * .95f));
        float a = (1 - VfxParts.smooth(.15f, 1, k)) * VfxParts.fade(view.cam(), c, .6, 1.8);
        if (a <= .01f) return;
        float grow = 1 + .6f * VfxParts.smooth(0, .5f, k);
        layers.add(FRONT, pose, GLOW, (p, buf) -> {
            VfxParts.sprite(p, buf, view, c, r * grow * 1.8f, 0, VfxParts.argb(.6f * a, LIGHT));
            VfxParts.sprite(p, buf, view, c, r * grow * .8f, 0, VfxParts.argb(.7f * a, PALE));
        });
        layers.add(FRONT, pose, FLARE, (p, buf) -> VfxParts.sprite(p, buf, view, c, r * grow * 2.6f, 0,
                VfxParts.argb(.8f * a, VfxParts.lerpColor(LIGHT, PALE, .6f))));
    }
}
