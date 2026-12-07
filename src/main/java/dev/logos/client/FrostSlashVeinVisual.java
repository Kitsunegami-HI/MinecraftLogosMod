package dev.logos.client;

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
 * {@code ElementalSlash_Frost} (a deep blended blade under a cyan additive one, ice shards strewn along its arc, snow
 * and a trail of mist) and, for the ground, its {@code FrozenField} (ground cracks, ice spikes, glints). A full
 * crescent of ice rides the head: a deep blue body of ice with cracks of light in it, a sparkling cyan glow over it, a
 * white-hot leading edge set with teeth of ice that leaves glints hanging in the air, and a soft glow round it. Cold
 * mist pours off its back, snow mist billows up and rolls out over the ground behind it, and shards of ice chip up
 * under it and tumble away. Behind it the ground frosts over: small clear crystals sprout from the path, frost flowers
 * open on it, and a thin film of rime ({@code core/frost_vein_rime}) spreads to both sides, cracked like ice, feathers
 * of frost growing out of its ragged, glittering edges, the stone showing through it. Within about two seconds the
 * crystals crack and melt and the rime melts away in patches, the oldest first. Where the head stops on something the
 * blade breaks against it in a flash of ice and a cluster of crystals bursts up. Where the heads of a ring crowd
 * together near its centre each draws its glow, its frost's edges and its shards and mist fainter, so the ring does not
 * burn white.
 */
final class FrostSlashVeinVisual implements VeinVisual {
    /** The blade: its deep body of ice (blended), cracks of light in it, its sparkling glow, edge and halo. */
    private static final RenderType BODY = VfxParts.blend("frost_vein/crystal"), CRACKS = VfxParts.add("pillar_burst/veins"),
            GLOW = VfxParts.add("frost_ray/starry"), EDGE = VfxParts.add("frost_ray/laser"), HALO = VfxParts.add("frost_ray/glow");
    /** Solid ice: the teeth on the blade's edge and the shards it throws. */
    private static final RenderType ICE = VfxParts.cut("frost_vein/crystal");
    private static final RenderType RIME_TINT = rime(false), RIME_GLOW = rime(true);
    /** Frost flowers lying on the ground: a deep blended one under a bright one. */
    private static final RenderType FLOWER_DEEP = VfxParts.blend("frost_field/runes"), FLOWER = VfxParts.add("frost_field/runes");
    private static final RenderType PATCH = VfxParts.blend("frost_impact/glow"), MIST = VfxParts.blend("frost/winter_mist"),
            FLAKE = VfxParts.add("frost_ray/snowflake"), STAR = VfxParts.add("frost_impact/star"), FLASH = VfxParts.add("frost_impact/flare");
    private static final RenderType BLOOM_DEEP = VfxParts.blend("frost_beam/ring"), BLOOM = VfxParts.add("frost_beam/ring");
    /** Mist by night: a faint glow of cold vapour, where pale mist blended over the dark would read as smoke. */
    private static final RenderType MIST_GLOW = VfxParts.add("frost/winter_mist");
    /** The crystals that sprout from the path, after the lingering look's spikes but clearer. */
    private static final VeinCrystals.Style SPROUT = VeinCrystals.Style.of("frost_vein/crystal", 0xA8ECFF).withTint(0xB2E0FF).withClear(.4f)
            .withFlow(1.1f, 0, -.03f).withShape(5, .5f, .2f, 28);

    private static final int DEEP = 0x1A63C8, TEAL = 0x1E86D8, CYAN = 0x8FDCFF, ICY = 0xBFEFFF, PALE = 0xE8F8FF;

    /** How tall and long the blade stands, times the vein's height and width. */
    private static final double HIGH = 2.45, LONG = 2.6;
    /** The blade's crescent: how far its leading edge bulges ahead, and how far in its inner edge bulges from there. */
    private static final double LEAD = 1.15, FULL = 1.2;
    /** How far the blade leans over to one side, in radians. */
    private static final double LEAN = .22;
    /** Ticks the blade takes to come up, and to break once the head has stopped; ticks the flash plays. */
    private static final float SWELL = 3, BREAK = 5, FLASH_TICKS = 8;
    /** Ticks the rime takes to creep out to its full width, stays whole, and is melted by. */
    private static final float SPREAD = 7, RIME_HOLD = 24, RIME_GONE = 54;
    /** Crystals, frost flowers, shards and mist puffs laid per block crawled. */
    private static final double CRYSTALS_PER_BLOCK = 2.6, FLOWERS_PER_BLOCK = 1.7, CHIPS_PER_BLOCK = 4, PUFFS_PER_BLOCK = 1.1;
    /** How far the shards are pulled down a tick each tick, and how much of their speed they keep a tick. */
    private static final double FALL = .025, DRAG = .86;
    /** The most shards and crystals one head keeps at once. */
    private static final int MAX_SHARDS = 64, MAX_CRYSTALS = 60;
    /** About how many ticks a crystal sprouted from the path is kept, from when it is laid until it has melted. */
    private static final double SPROUT_TICKS = 36;
    /** The teeth of ice along the blade's edge. */
    private static final int TEETH = 6;
    /** While the head is beyond this far from the camera, none of the small things (shards, flakes, glints) are drawn. */
    private static final double FAR = 40;
    /** Darker than this where the head is, mist glows faintly instead of lying pale over the dark. */
    private static final float NIGHT = .45f;
    /** How many segments the blade's arc is drawn in. */
    private static final int ARC = 20;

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

    /** A tooth of ice on the blade's edge: at {@code t} along the arc, {@code len} of the blade's height long, tilted. */
    private record Tooth(float t, float len, float tilt, float yaw, float roll, float u, float v) {}

    /**
     * The blade as it stands: at {@code at} on the surface, its convex edge leading along {@code f}, standing up
     * {@code up} (the surface's normal leaned over), {@code length} long and {@code high} tall.
     */
    private record Blade(Vec3 at, Vec3 f, Vec3 up, double length, double high) {
        /** The point {@code t} along the arc (0 the lower tip, 1 the upper) and {@code across} in (0 the leading edge, 1 the inner; less is outside it). */
        Vec3 point(double t, double across) {
            double s = 1 - t;
            double outer = s * s * -.55 + 2 * s * t * LEAD + t * t * -.35, inner = s * s * -.55 + 2 * s * t * (LEAD - FULL) + t * t * -.35;
            double y = s * s * -.12 + 2 * s * t * .46 + t * t;
            return at.add(f.scale((outer + (inner - outer) * across) * length)).add(up.scale(y * high));
        }

        /** Out of the leading edge at {@code t}, in the blade's plane: square to the arc, away from the inner edge. */
        Vec3 outward(double t) {
            double dx = 2 * (1 - t) * (LEAD + .55) + 2 * t * (-.35 - LEAD), dy = 2 * (1 - t) * .58 + 2 * t * .54;
            Vec3 out = f.scale(dy * high).subtract(up.scale(dx * length));
            return out.lengthSqr() < 1e-9 ? up : out.normalize();
        }

        /** Square to the blade's plane. */
        Vec3 across() {
            Vec3 a = f.cross(up);
            return a.lengthSqr() < 1e-9 ? Vec3.ZERO : a.normalize();
        }
    }

    private final VeinWake wake = new VeinWake((int) RIME_GONE);
    private final VeinWake.Spacer chips = new VeinWake.Spacer(CHIPS_PER_BLOCK), puffs = new VeinWake.Spacer(PUFFS_PER_BLOCK),
            sprouts = new VeinWake.Spacer(CRYSTALS_PER_BLOCK), flowerSpacer = new VeinWake.Spacer(FLOWERS_PER_BLOCK);
    private final List<Shard> shards = new ArrayList<>();
    private final List<Tooth> teeth = new ArrayList<>();
    private final VeinCrystals crystals = new VeinCrystals(SPROUT);
    private final VeinMotes mist = new VeinMotes(56).frames(5, 5), flakes = new VeinMotes(48), stars = new VeinMotes(32),
            patches = new VeinMotes(MAX_CRYSTALS), blooms = new VeinMotes(2), flashes = new VeinMotes(2);
    /** Each frost flower twice, the same: the bright one, and the deep one under it. */
    private final VeinMotes flowers = new VeinMotes(44).frames(3, 3), flowerBeds = new VeinMotes(44).frames(3, 3);
    /** What submit lays, kept by layer and handed over lowest first (see VEIN_VFX.md). */
    private final VeinLayers layers = new VeinLayers();
    private long born = -1;
    private float seed, light = 1;
    /** How many heads the vein has (a ring's crowd together near its centre), and where they set off. */
    private int heads = 1;
    private @Nullable Vec3 start;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born < 0) {
            born = now;
            seed = r.nextFloat() * 40;
            start = vein.prev();
            for (int k = 0; k < TEETH; k++) teeth.add(new Tooth((.26f + .64f * (k + .2f + .6f * r.nextFloat()) / TEETH), .1f + .09f * r.nextFloat(),
                    (r.nextFloat() - .3f) * .9f, (r.nextFloat() - .5f) * .5f, r.nextFloat() * Mth.TWO_PI, r.nextFloat(), r.nextFloat()));
        }
        // What has played out goes first, so it holds no place the trail or the burst where the head stops needs.
        wake.prune(now);
        crystals.prune(now);
        shards.removeIf(s -> now - s.born() >= s.life());
        for (VeinMotes m : List.of(mist, flakes, stars, patches, blooms, flashes, flowers, flowerBeds)) m.prune(now);
        if (!vein.ended()) {
            heads = Math.max(heads, VeinVisuals.crawling(vein.id()).size());
            light = level.getMaxLocalRawBrightness(BlockPos.containing(vein.pos().add(vein.normal().scale(.5)))) / 15f;
            wake.follow(vein, now);
            lay(vein, r, now);
            Blade b = blade(vein, vein.pos(), now, 0);
            pour(vein, b, r, now);
            if (r.nextInt(2) == 0) fling(vein, b, r, now);
            // Glints left glittering in the air where the leading edge swept by.
            if (r.nextInt(2) == 0 && !stars.full()) stars.add(b.point(.2 + .7 * r.nextDouble(), -.01), now, 6 + r.nextInt(5))
                    .size(.12f + .1f * r.nextFloat()).roll(r.nextFloat() * 6, .05f).color(0xFFFFFF, CYAN).fade(.1f, .4f);
            if (!flakes.full()) flake(vein, r, b.point(.3 + .6 * r.nextDouble(), .3 + .5 * r.nextDouble()), b.f().scale(-1), now, .03);
        } else if (vein.sinceEnd() == 1) {
            // The last stretch, up to where it stopped.
            wake.follow(vein, now);
            lay(vein, r, now);
            shatter(vein, r, now);
        }
        crack(r, now);
        glint(r, now);
        return !vein.ended() || !wake.isEmpty() || !crystals.isEmpty() || !shards.isEmpty() || !mist.isEmpty() || !flakes.isEmpty()
                || !stars.isEmpty() || !flowers.isEmpty() || !blooms.isEmpty() || !flashes.isEmpty();
    }

    /** Along what the head crawled since the last tick: crystals, frost flowers, shards and mist. */
    private void lay(LiveVein vein, RandomSource r, long now) {
        // A fast head would lay more crystals than it keeps before the first have melted: thinned out evenly instead, so
        // they sprout along the whole way rather than stopping once it has laid as many as it keeps.
        double crawled = vein.prev().distanceTo(vein.pos());
        float keep = (float) Math.min(1, MAX_CRYSTALS / Math.max(1e-6, CRYSTALS_PER_BLOCK * crawled * SPROUT_TICKS));
        sprouts.each(vein, (at, dir, n, side) -> {
            // Thinned out where the heads of a ring crowd together, so the crystals stand as thick there as anywhere.
            if (r.nextFloat() * crowd(vein.width(), at) <= keep) sprout(vein, r, at, dir, n, side, now, false);
        });
        flowerSpacer.each(vein, (at, dir, n, side) -> {
            if (!flowers.full() && !flowerBeds.full() && r.nextFloat() * crowd(vein.width(), at) <= 1) flower(vein, r, at, dir, n, side, now);
        });
        chips.each(vein, (at, dir, n, side) -> {
            if (r.nextFloat() * crowd(vein.width(), at) <= 1) chip(vein, r, at, dir, n, side, now);
        });
        puffs.each(vein, (at, dir, n, side) -> {
            if (!mist.full() && r.nextFloat() * crowd(vein.width(), at) <= 1) puff(vein, r, at, dir, n, side, now);
        });
    }

    /**
     * How many bands of the vein lie over one another at {@code at}: 1 for a single head, more near the centre of a
     * ring, where its heads all set off from one point.
     */
    private float crowd(float width, Vec3 at) {
        if (heads <= 1 || start == null) return 1;
        return Math.max(1, heads * width * 1.7f / (Mth.TWO_PI * Math.max(.3f, (float) at.distanceTo(start))));
    }

    /**
     * A crystal of ice sprouting from the path a moment after the blade passed over {@code at}, and cracking and
     * melting away within about two seconds; {@code burst}, a bigger one where the blade shattered. A deep patch of
     * frost lies under it.
     */
    private void sprout(LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now, boolean burst) {
        if (crystals.crystals().size() >= MAX_CRYSTALS) {
            // The burst must show: it takes the place of the oldest crystal, melting away by now.
            if (!burst) return;
            crystals.crystals().pollFirst();
        }
        float w = vein.width(), scale = Mth.clamp((float) Math.sqrt(vein.height()), .6f, 1.6f);
        float across = burst ? (float) (r.nextGaussian() * .3) : Mth.clamp((float) r.nextGaussian() * .32f, -.6f, .6f);
        float tall = scale * (burst ? .35f + .4f * r.nextFloat() : .2f + .3f * r.nextFloat() * r.nextFloat() + .08f * r.nextFloat());
        float radius = tall * (.2f + .08f * r.nextFloat());
        Vec3 foot = at.add(side.scale(across * w));
        // Leaning off the surface any way round, a little more outward the farther it stands from the line.
        double lean = Math.toRadians(burst ? 38 : 26) * Math.sqrt(r.nextDouble()), turn = r.nextDouble() * Math.PI * 2;
        Vec3 off = dir.scale(Math.cos(turn)).add(side.scale(Math.sin(turn) + across * (burst ? 3 : 1.2)));
        off = off.lengthSqr() < 1e-6 ? side : off.normalize();
        Vec3 axis = n.scale(Math.cos(lean)).add(off.scale(Math.sin(lean))).normalize();
        Vec3 x = perpendicular(axis);
        double twist = r.nextDouble() * Math.PI * 2;
        x = x.scale(Math.cos(twist)).add(axis.cross(x).scale(Math.sin(twist))).normalize();
        long laid = now + (burst ? r.nextInt(2) : 2 + r.nextInt(3));
        long until = laid + (burst ? 38 + r.nextInt(12) : 26 + r.nextInt(14));
        crystals.crystals().addLast(new VeinCrystals.Crystal(foot.subtract(axis.scale(tall * .15f)), axis, x, axis.cross(x), radius, tall,
                r.nextFloat(), laid, until, burst || tall > .4f));
        patches.add(foot.add(n.scale(.015)), laid, (int) (until - now)).flat(dir, side).size(tall * .55f, tall * .8f)
                .roll(r.nextFloat() * Mth.TWO_PI, 0).color(TEAL).alpha(.42f).fade(.1f, .7f);
    }

    /** A frost flower opening flat on the path just behind the blade: a deep one under a bright one. */
    private void flower(LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        float w = vein.width();
        Vec3 p = at.add(side.scale(Mth.clamp((float) r.nextGaussian() * .36f, -.7f, .7f) * w)).add(n.scale(.03));
        float size = w * (.24f + .16f * r.nextFloat());
        int frame = r.nextInt(9), life = 30 + r.nextInt(14);
        long when = now + 1 + r.nextInt(3);
        float roll = r.nextFloat() * Mth.TWO_PI, cap = 1 / crowd(w, p);
        flowerBeds.add(p.subtract(n.scale(.006)), when, life).flat(dir, side).size(size * .6f, size * 1.12f).roll(roll, 0).frame(frame)
                .color(TEAL, DEEP).alpha(.5f).fade(.06f, .55f);
        flowers.add(p, when, life).flat(dir, side).size(size * .55f, size).roll(roll, 0).frame(frame).color(PALE, CYAN)
                .alpha(.8f * (float) Math.sqrt(cap)).fade(.06f, .5f);
    }

    /** A shard of ice chipped up out of the surface at {@code at}, flung up and out to one side. */
    private void chip(LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        if (shards.size() >= MAX_SHARDS) return;
        int k = r.nextBoolean() ? 1 : -1;
        float w = vein.width();
        Vec3 from = at.add(side.scale(k * w * (.08 + .3 * r.nextDouble()))).add(n.scale(.05));
        Vec3 vel = n.scale(.16 + .13 * r.nextDouble()).add(side.scale(k * (.04 + .07 * r.nextDouble()))).add(dir.scale(.03 + .07 * r.nextDouble()));
        shards.add(new Shard(from, vel, n, randomUnit(r), (r.nextFloat() - .5f) * .9f, r.nextFloat() * Mth.TWO_PI,
                w * (.07f + .08f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 14 + r.nextInt(10)));
    }

    /** Now and then a shard of ice breaks off the blade's upper edge and is flung off ahead and up. */
    private void fling(LiveVein vein, Blade b, RandomSource r, long now) {
        if (shards.size() >= MAX_SHARDS) return;
        double t = .45 + .5 * r.nextDouble();
        Vec3 vel = b.outward(t).scale(.1 + .08 * r.nextDouble()).add(b.f().scale(.05)).add(b.across().scale(r.nextGaussian() * .05));
        shards.add(new Shard(b.point(t, .02), vel, vein.normal(), randomUnit(r), (r.nextFloat() - .5f) * 1.1f, r.nextFloat() * Mth.TWO_PI,
                vein.width() * (.06f + .06f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 12 + r.nextInt(8)));
    }

    /**
     * Snow mist behind the blade, lit by the world where it is: a puff billowing up, growing as it rises so the ground
     * never cuts it off, and a sheet of mist rolling out over the ground to one side, lying flat on it.
     */
    private void puff(LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        float w = vein.width();
        int tint = lit(0xE4F2FF), cold = VfxParts.lerpColor(tint, 0x8FB4E0, .35f);
        Vec3 p = at.add(n.scale((.35 + .25 * r.nextDouble()) * vein.height())).add(side.scale(r.nextGaussian() * .25 * w));
        mist.add(p, now + 1 + r.nextInt(3), 30 + r.nextInt(14)).vel(n.scale(.03).add(side.scale(r.nextGaussian() * .015)).subtract(dir.scale(.01)))
                .drag(.95f).size(w * .5f, w * (1.4f + .3f * r.nextFloat())).roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .03f)
                .color(tint, cold).alpha(.75f * dim()).fade(.1f, .5f);
        Vec3 low = at.add(n.scale(.05)).add(side.scale((r.nextBoolean() ? 1 : -1) * (.45 + .4 * r.nextDouble()) * w));
        mist.add(low, now + 2 + r.nextInt(3), 32 + r.nextInt(12)).flat(dir, side).size(w * .6f, w * (1.3f + .4f * r.nextFloat()))
                .roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .02f).color(tint, cold).alpha(.5f * dim()).fade(.1f, .5f);
    }

    /** Cold mist pouring off the blade's back and drifting down behind it. */
    private void pour(LiveVein vein, Blade b, RandomSource r, long now) {
        float w = vein.width();
        if (mist.full() || r.nextFloat() * crowd(w, b.at()) > 1) return;
        Vec3 p = b.point(.4 + .5 * r.nextDouble(), .5 + .45 * r.nextDouble());
        int tint = lit(0xD8EEFF);
        mist.add(p, now, 18 + r.nextInt(10)).vel(b.f().scale(-.06).subtract(vein.normal().scale(.008)).add(b.across().scale(r.nextGaussian() * .02)))
                .drag(.92f).size(w * .45f, w * (1.15f + .3f * r.nextFloat())).roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .05f)
                .color(tint, VfxParts.lerpColor(tint, 0x86ACDC, .4f)).alpha(.65f * dim()).fade(.1f, .5f);
    }

    /** {@code rgb} as lit by the world where the head was: a cold blue by night, never dark (dark mist reads as smoke). */
    private int lit(int rgb) {
        return VfxParts.lerpColor(VfxParts.lerpColor(rgb, 0x5A8CDC, .65f), rgb, light);
    }

    /** How strongly mist is drawn: thinner by night, where it would glow. */
    private float dim() {
        return .15f + .85f * light;
    }

    /** A snowflake shed off the blade at {@code at}, drifting off along {@code away}. */
    private void flake(LiveVein vein, RandomSource r, Vec3 at, Vec3 away, long now, double speed) {
        Vec3 p = at.add(randomUnit(r).scale(.15 * vein.width()));
        flakes.add(p, now, 18 + r.nextInt(14)).vel(away.scale(speed).add(vein.normal().scale(.015)).add(randomUnit(r).scale(.02)))
                .drag(.94f).accel(new Vec3(0, -.0015, 0)).size(.035f + .045f * r.nextFloat())
                .roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .2f).color(PALE, CYAN).alpha(.8f).fade(.1f, .5f);
    }

    /** A crystal that has begun to melt cracks: a glint at its point and a chip or two of ice popping off it. */
    private void crack(RandomSource r, long now) {
        for (VeinCrystals.Crystal c : crystals.crystals()) {
            long sink = (long) Math.min(12, (c.until() - c.laid()) * .3);
            if (c.until() - now != sink) continue;
            Vec3 top = c.base().add(c.axis().scale(c.length() * .8));
            if (!stars.full()) stars.add(top, now, 7).size(c.length() * .35f).roll(r.nextFloat() * 6, .1f).color(0xF4FCFF).fade(0, .4f);
            for (int k = r.nextInt(2); k < 2 && shards.size() < MAX_SHARDS; k++) {
                Vec3 vel = c.axis().scale(.05 + .05 * r.nextDouble()).add(randomUnit(r).scale(.04));
                shards.add(new Shard(top, vel, c.axis(), randomUnit(r), (r.nextFloat() - .5f) * 1.2f, r.nextFloat() * Mth.TWO_PI,
                        c.radius() * (.5f + .4f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 9 + r.nextInt(5)));
            }
        }
    }

    /** Now and then a point of light glints on the rime or on a crystal. */
    private void glint(RandomSource r, long now) {
        if (stars.full()) return;
        if (!wake.isEmpty() && r.nextInt(3) != 0) {
            int pick = r.nextInt(wake.marks().size()), i = 0;
            for (VeinWake.Mark m : wake.marks()) {
                if (i++ != pick) continue;
                double age = now - m.tick();
                if (age < 2 || age > RIME_HOLD) break;
                Vec3 at = m.at().add(m.side().scale(r.nextGaussian() * .4 * m.width())).add(m.n().scale(.06));
                stars.add(at, now, 8 + r.nextInt(5)).size(m.width() * (.07f + .08f * r.nextFloat())).roll(r.nextFloat() * 6, 0)
                        .color(0xF4FCFF).fade(.35f, .45f);
                break;
            }
        }
        if (!crystals.isEmpty() && r.nextInt(2) == 0) {
            int pick = r.nextInt(crystals.crystals().size()), i = 0;
            for (VeinCrystals.Crystal c : crystals.crystals()) {
                if (i++ != pick) continue;
                if (c.out(now) < .9f || c.dissolved(now) > 0) break;
                Vec3 at = c.base().add(c.axis().scale(c.length() * (.5 + .4 * r.nextDouble()))).add(c.x().scale(c.radius() * .8));
                stars.add(at, now, 7 + r.nextInt(5)).size(.09f + .07f * r.nextFloat()).roll(r.nextFloat() * 6, 0).color(0xF8FDFF).fade(.3f, .45f);
                break;
            }
        }
    }

    /** The head has stopped: on something, the blade shatters into ice and crystals burst up; else it breaks up into snow. */
    private void shatter(LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), at = vein.pos(), dir = vein.dir();
        float w = vein.width();
        Vec3 side = dir.cross(n);
        side = side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
        Blade b = blade(vein, at, now, 0);
        for (int k = 0; k < 3; k++) puff(vein, r, at, dir, n, side, now);
        for (int k = 0; k < 8; k++) flake(vein, r, b.point(r.nextDouble(), r.nextDouble()), randomUnit(r), now, .05);
        // The teeth break off the blade.
        for (Tooth t : teeth) {
            Vec3 vel = b.outward(t.t()).scale(.08 + .08 * r.nextDouble()).add(randomUnit(r).scale(.04));
            burst(new Shard(b.point(t.t(), 0), vel, n, randomUnit(r), (r.nextFloat() - .5f) * 1.2f, r.nextFloat() * Mth.TWO_PI,
                    w * (.06f + .04f * r.nextFloat()), t.u(), t.v(), now, 14 + r.nextInt(8)), now);
        }
        if (!vein.struck()) return;
        // A little back from what it struck, so a wall does not cut the bloom in half; the flash lies flat against it, so
        // a wall does not cut it either.
        Vec3 back = at.subtract(dir.scale(.35 * w)), mid = back.add(n.scale(b.high() * .35));
        if (side.lengthSqr() > 1e-6) flashes.add(at.subtract(dir.scale(.12)).add(n.scale(.9 * w)), now, (int) FLASH_TICKS).flat(side, n)
                .size(w * .7f, w * 1.7f).roll(r.nextFloat() * 6, .03f).color(0xFFFFFF, CYAN).fade(0, .3f);
        stars.add(at.subtract(dir.scale(.5 * w)).add(n.scale(.9 * w)), now, 9).size(w * .8f, w * 1.6f).roll(r.nextFloat() * 6, .04f)
                .color(0xFFFFFF, CYAN).fade(0, .3f);
        Vec3 along = side.cross(n);
        if (along.lengthSqr() > 1e-6) blooms.add(back.add(n.scale(.05)), now, 16).flat(along, side).size(w * .9f, w * 2.1f)
                .roll(r.nextFloat() * 6, .008f).color(0x7CC4FF, 0x4A90E0).alpha(.95f).fade(0, .4f);
        for (int k = 0; k < 7; k++) {
            Vec3 out = side.scale(r.nextGaussian()).add(dir.scale(-Math.abs(r.nextGaussian())));
            sprout(vein, r, back.add(out.scale(.3 * w)), dir, n, side, now, true);
        }
        for (int k = 0; k < 14; k++) flake(vein, r, mid, randomUnit(r), now, .1);
        for (int k = 0; k < 16; k++) {
            Vec3 out = randomUnit(r);
            out = out.subtract(n.scale(out.dot(n))).normalize();
            Vec3 vel = n.scale(.12 + .16 * r.nextDouble()).add(out.scale(.08 + .12 * r.nextDouble()));
            burst(new Shard(at.add(n.scale(.3 * b.high() * r.nextDouble())), vel, n, randomUnit(r), (r.nextFloat() - .5f) * 1.2f,
                    r.nextFloat() * Mth.TWO_PI, w * (.06f + .07f * r.nextFloat()), r.nextFloat(), r.nextFloat(), now, 14 + r.nextInt(10)), now);
        }
        for (int k = 0; k < 4; k++) {
            Vec3 out = randomUnit(r);
            puff(vein, r, at.add(out.subtract(n.scale(out.dot(n))).scale(.4 * w)), dir, n, side, now);
        }
    }

    /**
     * Keeps a shard of the burst where the head stopped: when there are as many as one keeps, it takes the place of the
     * one furthest through its life, so the burst shows however much the trail has strewn.
     */
    private void burst(Shard s, long now) {
        if (shards.size() < MAX_SHARDS) {
            shards.add(s);
            return;
        }
        int oldest = -1;
        float most = 0;
        for (int i = 0; i < shards.size(); i++) {
            Shard o = shards.get(i);
            float k = (now - o.born()) / (float) o.life();
            if (k > most) {
                most = k;
                oldest = i;
            }
        }
        if (oldest >= 0) shards.set(oldest, s);
    }

    /** The blade standing at {@code at}: it swells as the head sets off and, {@code broken} of the way, once it has stopped. */
    private Blade blade(LiveVein vein, Vec3 at, double now, float broken) {
        float swell = VfxParts.smooth(0, SWELL, (float) (now - born));
        double size = (.55 + .45 * swell) * (1 + .25 * broken);
        Vec3 n = vein.normal(), f = vein.dir(), side = f.cross(n);
        Vec3 up = side.lengthSqr() < 1e-6 ? n : n.scale(Math.cos(LEAN)).add(side.normalize().scale(Math.sin(LEAN)));
        return new Blade(at, f, up, LONG * Math.max(.8, vein.width()) * size, HIGH * Math.max(.8, vein.height()) * size);
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        if (born < 0) return;
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
        Vec3 head = vein.ended() ? vein.pos() : frozen && !wake.isEmpty() ? wake.last().at() : vein.at(partialTick);
        boolean near = view.cam().distanceTo(head) < FAR, trail = wake.marks().size() > 1;
        float broken = vein.ended() ? (float) Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        Blade standing = blade(vein, head, now, broken);
        // Stopped on something, it breaks with its leading edge where the head stopped instead of sunk into what it struck.
        Blade b = !vein.struck() ? standing : new Blade(standing.at().subtract(standing.f().scale(standing.length() * .35)), standing.f(),
                standing.up(), standing.length(), standing.high());
        // Fainter where the heads of a ring still crowd together, and close to the camera (the caster, as it sets off).
        float swell = VfxParts.smooth(0, SWELL, (float) (now - born));
        float k = swell * (1 - broken * broken) * VfxParts.fade(view.cam(), head.add(vein.normal().scale(b.high() * .4)), 1, 2.5);
        float glow = k / (float) Math.sqrt(crowd(vein.width(), head));
        boolean blade = broken < 1 && k > .01f;
        Vec3 tip = vein.ended() ? null : head;

        crystals.submit(view.cam(), now, pose, out);
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        // Each layer its own batch, so the deep blended ones always lie under the glow (see VfxParts.layered). Kept in
        // VeinLayers and handed over lowest first: by night the mist goes into the top layer ahead of the ice under it.
        int under = 0, solid = 1, over = 2;
        if (trail) layers.add(under, pose, RIME_TINT, (p, buf) -> rime(p, buf, now, tip, false));
        layers.add(under, o -> patches.submit(pose, o, PATCH, view, now));
        layers.add(under, o -> flowerBeds.submit(pose, o, FLOWER_DEEP, view, now));
        layers.add(under, o -> blooms.submit(pose, o, BLOOM_DEEP, view, now));
        if (blade) layers.add(under, pose, BODY, (p, buf) -> strip(p, buf, b, new float[] {-.03f, .08f, .4f, .75f, 1},
                new float[] {0, .07f, .36f, .68f, .9f}, new int[] {VfxParts.argb(.4f * k, 0x3D9BF0), VfxParts.argb(.88f * k, 0x2C80E6),
                        VfxParts.argb(.66f * k, 0x2468D0), VfxParts.argb(.28f * k, DEEP), 0}, 1.6f, (float) (seed - now * .03), true));
        if (light < NIGHT) layers.add(over, o -> mist.submit(pose, o, MIST_GLOW, view, now));
        else layers.add(solid, o -> mist.submit(pose, o, MIST, view, now));
        if (near && !shards.isEmpty()) layers.add(solid, pose, ICE, (p, buf) -> {
            for (Shard s : shards) shard(p, buf, view, s, now);
        });
        if (blade) layers.add(solid, pose, ICE, (p, buf) -> teeth(p, buf, b, k));
        if (trail) layers.add(over, pose, RIME_GLOW, (p, buf) -> rime(p, buf, now, tip, true));
        layers.add(over, o -> flowers.submit(pose, o, FLOWER, view, now));
        layers.add(over, o -> blooms.submit(pose, o, BLOOM, view, now));
        if (blade) {
            // A soft glow round it, one blob of the glow texture spread over the whole crescent.
            Blade halo = new Blade(b.at().subtract(b.f().scale(b.length() * .06)), b.f(), b.up(), b.length() * 1.15, b.high() * 1.1);
            layers.add(over, pose, HALO, (p, buf) -> strip(p, buf, halo, new float[] {-.35f, .4f, 1.15f}, new float[] {0, .5f, 1},
                    new int[] {VfxParts.argb(.4f * glow, 0x4AA6FF), VfxParts.argb(.45f * glow, 0x4AA6FF), VfxParts.argb(.4f * glow, 0x4AA6FF)},
                    1, 0, false));
            layers.add(over, pose, CRACKS, (p, buf) -> strip(p, buf, b, new float[] {.02f, .12f, .5f, .9f},
                    new float[] {0, .12f, .5f, .9f}, new int[] {VfxParts.argb(.3f * glow, ICY), VfxParts.argb(.7f * glow, PALE),
                            VfxParts.argb(.45f * glow, CYAN), 0}, 2.4f, seed, true));
            layers.add(over, pose, GLOW, (p, buf) -> strip(p, buf, b, new float[] {-.05f, .14f, .55f, 1},
                    new float[] {.24f, .42f, .62f, .8f}, new int[] {VfxParts.argb(.45f * glow, CYAN), VfxParts.argb(.95f * glow, 0x9FE2FF),
                            VfxParts.argb(.5f * glow, 0x5FB8F0), 0}, 1.3f, (float) (seed - now * .06), true));
            layers.add(over, pose, EDGE, (p, buf) -> {
                strip(p, buf, b, new float[] {-.14f, .01f, .17f}, new float[] {0, .5f, 1},
                        new int[] {VfxParts.argb(.6f * glow, CYAN), VfxParts.argb(.6f * glow, CYAN), VfxParts.argb(.6f * glow, CYAN)}, 1, 0, true);
                strip(p, buf, b, new float[] {-.045f, .01f, .065f}, new float[] {0, .5f, 1},
                        new int[] {VfxParts.argb(glow, 0xFFFFFF), VfxParts.argb(glow, 0xFFFFFF), VfxParts.argb(glow, 0xFFFFFF)}, 1, 0, true);
            });
        }
        layers.add(over, o -> flashes.submit(pose, o, FLASH, view, now));
        if (near) {
            layers.add(over, o -> flakes.submit(pose, o, FLAKE, view, now));
            layers.add(over, o -> stars.submit(pose, o, STAR, view, now));
        }
        // The layers as before: order(1) under, order(2) solid, order(3) over.
        layers.flush(out, 1);
        pose.popPose();
    }

    /**
     * A strip over the blade from row to row: {@code across} where each row lies (0 the leading edge, 1 the inner
     * edge), {@code v} its texture V, {@code argb} its colour. U runs from tip to tip {@code uScale} times, shifted by
     * {@code uShift}; with {@code taper} it fades out toward both tips.
     */
    private static void strip(PoseStack.Pose pose, VertexConsumer buf, Blade b, float[] across, float[] v, int[] argb, float uScale,
            float uShift, boolean taper) {
        int rows = across.length;
        Vec3[] last = new Vec3[rows], now = new Vec3[rows];
        float lastU = 0, lastK = 0;
        for (int i = 0; i <= ARC; i++) {
            double t = i / (double) ARC;
            for (int j = 0; j < rows; j++) now[j] = b.point(t, across[j]);
            float k = taper ? (float) Math.pow(Math.sin(Math.PI * t), .6) : 1, u = (float) t * uScale + uShift;
            if (i > 0) for (int j = 0; j + 1 < rows; j++) {
                VfxParts.vertex(pose, buf, last[j], lastU, v[j], scale(argb[j], lastK));
                VfxParts.vertex(pose, buf, last[j + 1], lastU, v[j + 1], scale(argb[j + 1], lastK));
                VfxParts.vertex(pose, buf, now[j + 1], u, v[j + 1], scale(argb[j + 1], k));
                VfxParts.vertex(pose, buf, now[j], u, v[j], scale(argb[j], k));
            }
            Vec3[] swap = last;
            last = now;
            now = swap;
            lastU = u;
            lastK = k;
        }
    }

    /** The teeth of ice set along the blade's leading edge, pointing out of it. */
    private void teeth(PoseStack.Pose pose, VertexConsumer buf, Blade b, float k) {
        Vec3 across = b.across();
        for (Tooth t : teeth) {
            double taper = Math.pow(Math.sin(Math.PI * t.t()), .5);
            double len = b.high() * t.len() * taper * Math.min(1, k * 1.3);
            if (len < .02) continue;
            Vec3 tangent = b.point(t.t() + .02, 0).subtract(b.point(t.t() - .02, 0));
            tangent = tangent.lengthSqr() < 1e-9 ? b.up() : tangent.normalize();
            Vec3 d = b.outward(t.t()).add(tangent.scale(t.tilt())).add(across.scale(t.yaw())).normalize();
            Vec3 x = d.cross(across);
            x = x.lengthSqr() < 1e-9 ? perpendicular(d) : x.normalize();
            Vec3 y = d.cross(x);
            Vec3 xr = x.scale(Math.cos(t.roll())).add(y.scale(Math.sin(t.roll()))), yr = d.cross(xr);
            Vec3 root = b.point(t.t(), .06);
            prism(pose, buf, root.add(d.scale(len * .3)), d, xr, yr, len * .17, len * .7, len * .3, t.u(), t.v(), .95f);
        }
    }

    /**
     * The rime lying on the surface along the wake, each stretch creeping out to both sides as it ages, in
     * {@code core/frost_vein_rime}: {@code glow} its glittering light, otherwise the deep tint under it. While the head
     * crawls the newest stretch ends at {@code tip}, under the blade.
     */
    private void rime(PoseStack.Pose pose, VertexConsumer buf, double now, @Nullable Vec3 tip, boolean glow) {
        VeinWake.Mark last = wake.last(), a = null;
        Vec3 pa = null;
        float ha = 0;
        int ca = 0;
        for (VeinWake.Mark b : wake.marks()) {
            double age = now - b.tick();
            Vec3 pb = (tip != null && b == last ? tip : b.at()).add(b.n().scale(glow ? .03 : .022));
            // A little wider or narrower mark by mark, so the frost's edge is ragged; narrow where the blade first touched down.
            float hb = b.width() * spread(age) * (.85f + .3f * ((b.tick() * 0x9E3779B9L >>> 16 & 255) / 255f))
                    * (.3f + .7f * VfxParts.smooth(0, .8f * b.width(), b.along()));
            float crowd = crowd(b.width(), pb), strength = glow ? (float) Math.pow(crowd, -1.4) : (float) Math.pow(crowd, -.9);
            float fresh = 1 - VfxParts.smooth(0, 14, (float) age);
            int cb = rimColor(frost(age) * VfxParts.smooth(0, .5f * b.width(), b.along()), strength, fresh);
            // A step round a corner (floor to wall) would cut through the block.
            if (a != null && a.n().equals(b.n()) && (ca >>> 24 != 0 || cb >>> 24 != 0) && pa.distanceToSqr(pb) > 1e-8) {
                Vec3 sa = a.side().scale(ha), sb = b.side().scale(hb);
                float u0 = a.along() / Math.max(.5f, a.width()) + seed, u1 = b.along() / Math.max(.5f, b.width()) + seed;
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

    /** The numbers the rime's shader reads from the vertex colour: how much frost is left, how strongly drawn, how fresh. */
    private static int rimColor(float frost, float strength, float fresh) {
        return (int) (Mth.clamp(frost, 0, 1) * 255) << 24 | (int) (Mth.clamp(strength, 0, 1) * 255) << 16 | (int) (Mth.clamp(fresh, 0, 1) * 255) << 8;
    }

    /** How far to each side the rime has crept {@code age} ticks after the head passed, a share of the vein's width. */
    private static float spread(double age) {
        float k = 1 - VfxParts.smooth(0, SPREAD, (float) age);
        return .5f + .55f * (1 - k * k);
    }

    /** How much of the frost there is {@code age} ticks after the head passed: forming at once, melting away at the end. */
    private static float frost(double age) {
        if (age < 0) return 0;
        return VfxParts.smooth(0, 2.5f, (float) age) * (1 - VfxParts.smooth(RIME_HOLD, RIME_GONE, (float) age));
    }

    /**
     * The rime's material ({@code core/frost_vein_rime}): its cracks from {@code pillar_burst/veins}, its ragged edge and
     * melting patches from the frost ray's noise. {@code glow} the additive glitter, otherwise the blended deep tint.
     */
    private static RenderType rime(boolean glow) {
        String name = glow ? "rime_glow" : "rime_tint";
        var pipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET, RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(id("pipeline/frost_vein_" + name)).withFragmentShader(id("core/frost_vein_rime"))
                .withShaderDefine(glow ? "RIME_GLOW" : "RIME_TINT").withSampler("NoiseTex").withCull(false)
                .withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
                .withColorTargetState(new ColorTargetState(glow ? BlendFunction.LIGHTNING : BlendFunction.TRANSLUCENT)).build();
        return RenderType.create("logos_frost_vein_" + name, RenderSetup.builder(pipeline)
                .withTexture("Sampler0", id("textures/vfx/pillar_burst/veins.png"))
                .withTexture("NoiseTex", id("textures/vfx/frost_ray/noise.png")).sortOnUpload().createRenderSetup());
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
        prism(pose, buf, c, d, x, d.cross(x).normalize(), size, size * 2.4, size * 1.3, s.u(), s.v(), .92f);
    }

    /**
     * A six-sided bipyramid of ice centred on {@code c} along {@code d}: its point {@code front} ahead, its other point
     * {@code back} behind, {@code r} round it ({@code x}, {@code y} square to {@code d}); its facets shaded apart, cut
     * from the ice texture at {@code u}/{@code v}.
     */
    private static void prism(PoseStack.Pose pose, VertexConsumer buf, Vec3 c, Vec3 d, Vec3 x, Vec3 y, double r, double front, double back,
            float u, float v, float alpha) {
        Vec3 tip = c.add(d.scale(front)), tail = c.subtract(d.scale(back));
        float du = .12f;
        for (int face = 0; face < 6; face++) {
            double a0 = face * Math.PI / 3, a1 = (face + 1) * Math.PI / 3;
            Vec3 p = c.add(x.scale(Math.cos(a0) * r)).add(y.scale(Math.sin(a0) * r));
            Vec3 q = c.add(x.scale(Math.cos(a1) * r)).add(y.scale(Math.sin(a1) * r));
            int rgb = face % 3 == 0 ? 0xF4FCFF : face % 3 == 1 ? 0x8CC4EC : 0xC4ECFF;
            int up = VfxParts.argb(alpha, rgb), down = VfxParts.argb(alpha, VfxParts.lerpColor(rgb, 0x5E9AD6, .3f));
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

    /** {@code argb} with its alpha times {@code k}. */
    private static int scale(int argb, float k) {
        return VfxParts.argb((argb >>> 24) / 255f * k, argb);
    }

    private static Vec3 perpendicular(Vec3 a) {
        Vec3 p = Math.abs(a.y) < .9 ? new Vec3(0, 1, 0).cross(a) : new Vec3(1, 0, 0).cross(a);
        return p.normalize();
    }

    private static Vec3 randomUnit(RandomSource r) {
        Vec3 v = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
        return v.lengthSqr() < 1e-6 ? new Vec3(0, 1, 0) : v.normalize();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(LogosMod.MODID, path);
    }
}
