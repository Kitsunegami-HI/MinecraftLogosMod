package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A life vein passing over the ground (see VEIN_VFX.md): a wave of growth rushing along it, after the Nature slash,
 * enchanted ground and leaf spray of the maintainer's Piloto pack. A low crescent of green light rides the head, its
 * leading edge a warm gold-white, whirling leaves and a few pale petals up behind it. Where it passed the ground
 * blooms for a moment: tufts of grass and small flowers spring up over a trail of glowing vines, golden motes drift
 * up off it, and within about three seconds the plants settle back into the ground, the oldest first, each letting go
 * a mote of light. Where it stops on something it blooms in a ring. Life heals, so it is warm, gentle and bright. The
 * plants are lit by the world like the lingering look's vines, keeping a little light of their own so they show by
 * night; the light is additive over a deeper green, so it reads at noon.
 */
final class LifeBloomVeinVisual implements VeinVisual {
    private static final RenderType WAVE_BODY = VfxParts.blend("charge_aura/noise_cloudy"), WAVE_GLOW = VfxParts.add("physical_ray/wind");
    private static final RenderType POOL_BODY = VfxParts.blend("life_impact/glow"), POOL_GLOW = VfxParts.add("life_impact/glow");
    private static final RenderType GROUND_BODY = VfxParts.blend("life_impact/glow"), GROUND_GLOW = VfxParts.add("life_ray/vines");
    private static final RenderType RING_BODY = VfxParts.blend("life_impact/petal"), RING_GLOW = VfxParts.add("life_impact/petal");
    private static final RenderType FLASH = VfxParts.add("life_impact/rays");
    private static final RenderType LEAVES = VfxParts.blend("life_ray/leaves"), MOTES = VfxParts.add("life_ray/dot");
    /** Grass and flowers in the block atlas's own textures, lit by the world and writing depth. */
    private static final RenderType PLANTS = VfxParts.cut(Identifier.withDefaultNamespace("textures/atlas/blocks.png"));

    private static final int DEEP = 0x177A33, GREEN = 0x3CCB4E, LIME = 0x9BFF6A, GOLD = 0xF2D45A, WARM = 0xF6FFD8;
    /** Leaf tints after {@link LifeFieldGrowth}, and the pale petals of the trees of this world. */
    private static final int[] LEAF = {0x2FB83A, 0x58E83A, 0x8FE83A, 0xB8F25A, 0x46C95A}, PETAL = {0xFFD3E4, 0xFFE6EF, 0xFFF3C6};
    private static final int[] MOTE = {GOLD, GOLD, 0xC8FF7A, 0x9BFFC0};
    /** Grass tinted a fresh spring green, a little brighter than the grass round it. */
    private static final int GRASS = 0xA2EC6A;
    private static final Block[] FLOWERS = {Blocks.DANDELION, Blocks.OXEYE_DAISY, Blocks.AZURE_BLUET, Blocks.CORNFLOWER, Blocks.PINK_TULIP,
            Blocks.LILY_OF_THE_VALLEY, Blocks.ALLIUM, Blocks.POPPY, Blocks.WHITE_TULIP};

    /** How tall and long the wave stands, times the vein's height and width. */
    private static final double WAVE_HIGH = 1.6, WAVE_LONG = 1.9;
    /** Ticks a sprout takes to spring up, and to settle back into the ground. */
    private static final float GROW = 4, WILT = 12;
    /** Ticks a sprout stands at least, and at most this many more. */
    private static final int STAND = 26, STAND_MORE = 14;
    /** Ticks the trail of vines under them glows. */
    private static final int GLOW_KEEP = 44;
    /** Ticks the wave takes to break up once the head has stopped, the ring where it stopped on something to open, and its flash. */
    private static final float BREAK = 5, RING = 16, FLASH_TICKS = 10;
    /** The plants keep a little of the light that grew them: at least this much block light, so they show by night. */
    private static final int OWN_LIGHT = 9;
    /** Sprouts, leaves and motes per block crawled. */
    private static final double SPROUTS_PER_BLOCK = 3.2, LEAVES_PER_BLOCK = 5, MOTES_PER_BLOCK = 1.4;
    /** The fastest a vein crawls, in blocks a tick. */
    private static final double FASTEST = 2;
    /** Flowers in the ring it blooms in where it stopped on something. */
    private static final int RING_FLOWERS = 9;
    /**
     * The most sprouts one head keeps however wide and fast it is. Each is eight vertices, so a ring of 32 heads draws
     * fewer than the same ring's crystals would (240 of 32 vertices a head).
     */
    private static final int MAX_SPROUTS = 768;
    /** The most leaves and motes one head keeps. */
    private static final int MAX_LEAVES = 64, MAX_MOTES = 40;
    /**
     * Ticks the mote a plant lets go as it settles lasts at least, and at most this many more: short, so all the head
     * leaves behind is gone about three seconds after it stops.
     */
    private static final int LET_GO = 12, LET_GO_MORE = 5;
    /** How hard the world pulls a leaf down, a tick each tick, at most. */
    private static final double LEAF_PULL = .006;
    /** The share of its speed a leaf keeps a tick. */
    private static final float LEAF_DRAG = .9f;
    /** How many blocks under a leaf it looks for the ground it falls onto. */
    private static final int LEAF_GROUND = 4;
    /** Beyond these distances from the camera the plants, and the leaves and motes (from both ends of the way), are not drawn. */
    private static final double FAR = 64, FAR_MOTES = 56;

    /**
     * A tuft of grass or a flower sprung up at {@code at} on the surface facing {@code n}, its two crossed faces along
     * {@code a} and {@code b}, {@code high} tall, wearing {@code sprite} tinted {@code tint}, lit {@code light}; up from
     * {@code born}, settling back from {@code wilt}.
     */
    private record Sprout(Vec3 at, Vec3 n, Vec3 a, Vec3 b, float high, TextureAtlasSprite sprite, int tint, int light, float seed, long born,
            long wilt) {
        /** The same sprout settling back from {@code now} on. */
        Sprout settlingFrom(long now) {
            return new Sprout(at, n, a, b, high, sprite, tint, light, seed, born, now);
        }
    }

    /** The ring it blooms in where it stopped on something: at {@code at} on the surface, {@code a} and {@code b} along it. */
    private record Ring(Vec3 at, Vec3 a, Vec3 b, float width, long born) {}

    private final VeinWake wake = new VeinWake(GLOW_KEEP);
    private final VeinWake.Spacer sprouting = new VeinWake.Spacer(SPROUTS_PER_BLOCK), leafing = new VeinWake.Spacer(LEAVES_PER_BLOCK),
            glimmering = new VeinWake.Spacer(MOTES_PER_BLOCK);
    private final List<Sprout> sprouts = new ArrayList<>();
    private final VeinMotes leaves = new VeinMotes(MAX_LEAVES).frames(2, 2), motes = new VeinMotes(MAX_MOTES);
    private Ring ring;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (!vein.ended()) {
            wake.follow(vein, now);
            sprouting.each(vein, (at, dir, n, side) -> sprout(level, vein, r, at, dir, n, side, now));
            // The leaves and motes along the way are skipped while the lists are full, so none is pushed out still bright.
            leafing.each(vein, (at, dir, n, side) -> {
                if (!leaves.full()) whirl(level, vein, r, vein.pos(), dir, n, side, now);
            });
            glimmering.each(vein, (at, dir, n, side) -> {
                if (!motes.full()) glimmer(r, at.add(side.scale((r.nextDouble() - .5) * vein.width() * .9)), n, now, 1, 30 + r.nextInt(22));
            });
            if (now % 4 == 0) LogosFx.accents(level, Element.LIFE, vein.pos().add(vein.normal().scale(vein.height() * .6)), 1,
                    vein.width() * .3, .02);
        } else if (vein.sinceEnd() == 1) {
            if (vein.struck()) bloom(level, vein, r, now);
            else for (int k = 0; k < 5; k++) whirl(level, vein, r, vein.pos(), vein.dir(), vein.normal(), side(vein.dir(), vein.normal()), now);
        }
        // Each plant gives back a mote of light as it settles (while there is room for one).
        for (Sprout s : sprouts) if (s.wilt() == now && !motes.full()) glimmer(r, s.at().add(s.n().scale(s.high() * .6)), s.n(), now, .8f,
                LET_GO + r.nextInt(LET_GO_MORE));
        wake.prune(now);
        sprouts.removeIf(s -> now >= s.wilt() + WILT);
        leaves.prune(now);
        motes.prune(now);
        if (ring != null && now - ring.born() > RING) ring = null;
        return !vein.ended() || !wake.isEmpty() || !sprouts.isEmpty() || !leaves.isEmpty() || !motes.isEmpty() || ring != null;
    }

    /** Springs up tufts and flowers about {@code on} (one a block of the vein's width, at least one), on the surface it crawled. */
    private void sprout(Level level, LiveVein vein, RandomSource r, Vec3 on, Vec3 dir, Vec3 n, Vec3 side, long now) {
        int count = plants(vein);
        float size = Mth.clamp((float) Math.sqrt(vein.width()), .7f, 1.4f);
        for (int k = 0; k < count; k++) {
            Vec3 at = on.add(side.scale(Mth.clamp(r.nextGaussian() * .3, -.5, .5) * vein.width())).add(dir.scale((r.nextDouble() - .5) * .3));
            boolean flower = r.nextFloat() < .45f;
            Block block = flower ? FLOWERS[r.nextInt(FLOWERS.length)] : r.nextFloat() < .15f ? Blocks.FERN : Blocks.SHORT_GRASS;
            long born = now + 1 + r.nextInt(2);
            plant(level, vein, r, at, n, block, size * (flower ? .46f + .14f * r.nextFloat() : .4f + .2f * r.nextFloat()), born,
                    born + STAND + r.nextInt(STAND_MORE), now);
        }
    }

    /** How many plants each spot gets: one a block of the vein's width, at least one. */
    private static int plants(LiveVein vein) {
        return Math.max(1, Math.round(vein.width()));
    }

    /**
     * How many sprouts this head keeps before each new one makes another settle early: as many as the fastest vein of its
     * width has at once (each keeps its place from a tick or two before it springs up until it has settled), and the ring
     * where it stops, so only a wide, fast vein ever runs short. But no more than leaves room under {@link #MAX_SPROUTS}
     * for those settling early meanwhile: up to a tick's plants for every tick they take to settle.
     */
    private static int most(LiveVein vein) {
        int plants = plants(vein), held = 2 + STAND + STAND_MORE - 1 + (int) WILT;
        int all = (int) Math.ceil(SPROUTS_PER_BLOCK * FASTEST * held) * plants + RING_FLOWERS;
        int settling = (int) Math.ceil(SPROUTS_PER_BLOCK * FASTEST) * ((int) WILT + 1) * plants + RING_FLOWERS;
        return Math.min(all, MAX_SPROUTS - settling);
    }

    /** A plant of {@code block} at {@code at}, if the surface there is solid ground and there is room for it. */
    private void plant(Level level, LiveVein vein, RandomSource r, Vec3 at, Vec3 n, Block block, float high, long born, long wilt, long now) {
        // Ground just under its foot, and nothing solid just over it: it may stand in the ground's own block (on a slab, a
        // carpet, mud) or among grass and flowers already there, but not inside a wall or a step.
        Vec3 under = at.subtract(n.scale(.1));
        if (!solid(level, under) || !level.getFluidState(BlockPos.containing(under)).isEmpty() || solid(level, at.add(n.scale(.1)))) return;
        TextureAtlasSprite sprite = sprite(block);
        if (sprite == null) return;
        if (sprouts.size() >= MAX_SPROUTS) return;
        // Full: rather than pull a plant out of the way at full height, the standing one that would settle first starts
        // settling now, so the plants behind a wide, fast vein stand for less time but the whole way still blooms.
        if (sprouts.size() >= most(vein)) {
            int first = -1;
            for (int i = 0; i < sprouts.size(); i++) {
                long settles = sprouts.get(i).wilt();
                if (settles > now && (first < 0 || settles < sprouts.get(first).wilt())) first = i;
            }
            if (first >= 0) sprouts.set(first, sprouts.get(first).settlingFrom(now));
        }
        Vec3 u = perpendicular(n), w = n.cross(u);
        double turn = r.nextDouble() * Math.PI;
        Vec3 a = u.scale(Math.cos(turn)).add(w.scale(Math.sin(turn))), b = n.cross(a);
        int tint = block == Blocks.SHORT_GRASS || block == Blocks.FERN ? GRASS : 0xFFFFFF;
        int light = LightCoordsUtil.max(LevelRenderer.getLightCoords(level, BlockPos.containing(at.add(n.scale(.5)))),
                LightCoordsUtil.pack(OWN_LIGHT, 0));
        sprouts.add(new Sprout(at, n, a, b, high, sprite, tint, light, r.nextFloat(), born, wilt));
    }

    /** A leaf, now and then a petal, whirled up out of the wave at {@code at} and left to drift down behind it. */
    private void whirl(Level level, LiveVein vein, RandomSource r, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, long now) {
        double high = Math.max(.8, vein.height()) * WAVE_HIGH, length = Math.max(.8, vein.width()) * WAVE_LONG;
        // Off the crescent's leading curve, somewhere between its foot and its crest.
        double t = .2 + .6 * r.nextDouble(), s = 1 - t;
        double x = s * s * -.55 + 2 * s * t * 1.1 + t * t * -.35, y = s * s * -.12 + 2 * s * t * .46 + t * t;
        Vec3 p = at.add(dir.scale(x * length * .8)).add(n.scale(Math.max(.1, y * high * .85)))
                .add(side.scale((r.nextDouble() - .5) * vein.width() * .7));
        Vec3 v = n.scale(.05 + .1 * r.nextDouble()).add(dir.scale(-.02 + .12 * r.nextDouble())).add(side.scale(r.nextGaussian() * .07));
        boolean petal = r.nextFloat() < .22f;
        int tint = petal ? PETAL[r.nextInt(PETAL.length)] : LEAF[r.nextInt(LEAF.length)];
        float size = (petal ? .09f : .13f) + .06f * r.nextFloat();
        int life = 22 + r.nextInt(14);
        // It falls with the world's pull, but no harder than lands it on the ground under it as it dies: it settles on the
        // surface instead of sinking through it. (Its fall is lowest at an end of its life, so that is all to check.)
        double pull = LEAF_PULL, ground = groundUnder(level, p);
        if (!Double.isNaN(ground)) {
            double rise = v.y * (1 - Math.pow(LEAF_DRAG, life)) / (1 - LEAF_DRAG);
            pull = Mth.clamp(2 * (p.y + rise - ground - size) / ((double) life * life), 0, LEAF_PULL);
        }
        leaves.add(p, now, life).vel(v).drag(LEAF_DRAG).accel(new Vec3(0, -pull, 0)).size(size * .6f, size)
                .roll(r.nextFloat() * Mth.TWO_PI, (r.nextFloat() - .5f) * .5f).color(tint, petal ? tint : VfxParts.lerpColor(tint, 0xD8E070, .35f))
                .alpha(.95f).fade(.08f, .6f).frame(r.nextInt(4));
    }

    /** Whether {@code p} is inside something solid: the collision shape of the block it is in. */
    private static boolean solid(Level level, Vec3 p) {
        BlockPos pos = BlockPos.containing(p);
        VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
        if (shape.isEmpty()) return false;
        Vec3 in = p.subtract(pos.getX(), pos.getY(), pos.getZ());
        for (AABB box : shape.toAabbs()) if (box.contains(in)) return true;
        return false;
    }

    /** The top of the first thing to stand on at most {@link #LEAF_GROUND} blocks under {@code p}; NaN if none (or {@code p} is in it). */
    private static double groundUnder(Level level, Vec3 p) {
        BlockPos.MutableBlockPos at = BlockPos.containing(p).mutable();
        for (int k = 0; k <= LEAF_GROUND; k++, at.move(Direction.DOWN)) {
            VoxelShape shape = level.getBlockState(at).getCollisionShape(level, at);
            if (shape.isEmpty()) continue;
            double top = at.getY() + shape.max(Direction.Axis.Y);
            return top <= p.y ? top : Double.NaN;
        }
        return Double.NaN;
    }

    /** A mote of golden-green light drifting up off the surface at {@code at}, for {@code life} ticks. */
    private void glimmer(RandomSource r, Vec3 at, Vec3 n, long now, float scale, int life) {
        Vec3 p = at.add(n.scale(.08 + .2 * r.nextDouble()));
        Vec3 v = n.scale(.012 + .012 * r.nextDouble()).add(0, .008, 0).add(r.nextGaussian() * .006, r.nextGaussian() * .006, r.nextGaussian() * .006);
        motes.add(p, now, life).vel(v).drag(.985f).size((.06f + .045f * r.nextFloat()) * scale)
                .color(MOTE[r.nextInt(MOTE.length)], WARM).alpha(.9f).fade(.15f, .5f);
    }

    /** It stopped on something: a ring of flowers opens round it, with a burst of leaves and light. */
    private void bloom(Level level, LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), at = vein.pos(), a = side(vein.dir(), n), b = n.cross(a);
        float w = Math.max(.6f, vein.width());
        ring = new Ring(at, a, b, w, now);
        for (int k = 0; k < RING_FLOWERS; k++) {
            double turn = Math.PI * 2 * (k + .3 * r.nextDouble()) / RING_FLOWERS, radius = w * (.5 + .45 * r.nextDouble());
            Vec3 p = at.add(a.scale(Math.cos(turn) * radius)).add(b.scale(Math.sin(turn) * radius));
            long born = now + k % 3;
            plant(level, vein, r, p, n, FLOWERS[r.nextInt(FLOWERS.length)], .5f + .15f * r.nextFloat(), born, born + 30 + r.nextInt(12), now);
        }
        for (int k = 0; k < 14; k++) {
            double turn = r.nextDouble() * Math.PI * 2;
            Vec3 out = a.scale(Math.cos(turn)).add(b.scale(Math.sin(turn)));
            whirl(level, vein, r, at, out, n, n.cross(out), now);
        }
        for (int k = 0; k < 6; k++) glimmer(r, at.add(a.scale(r.nextGaussian() * w * .4)).add(b.scale(r.nextGaussian() * w * .4)), n, now, 1.2f,
                30 + r.nextInt(22));
        LogosFx.accents(level, Element.LIFE, at.add(n.scale(vein.height() / 2)), 8, w / 2, .06);
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        Vec3 cam = view.cam();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        if (!sprouts.isEmpty()) out.order(1).submitCustomGeometry(pose, PLANTS, (p, buf) -> {
            for (Sprout s : sprouts) if (s.at().distanceToSqr(cam) < FAR * FAR) sprout(p, buf, s, now);
        });
        float broken = vein.ended() ? (float) Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : partialTick)) / BREAK, 0, 1) : 0;
        // While the clock is stopped the server still moves pos on; prev is where the trail was last laid.
        Vec3 head = vein.ended() ? vein.pos() : frozen ? vein.prev() : vein.at(partialTick);
        boolean trailing = wake.marks().size() > 1, riding = broken < 1, blooming = ring != null;
        Vec3 tail = wake.isEmpty() ? head : wake.marks().peekFirst().at();
        boolean near = Math.min(head.distanceToSqr(cam), tail.distanceToSqr(cam)) < FAR_MOTES * FAR_MOTES;
        // Layer by layer (a shader pack draws them in this order too): the deep green bodies, the leaves, the light, the motes.
        OrderedSubmitNodeCollector bodies = out.order(2);
        if (trailing) bodies.submitCustomGeometry(pose, GROUND_BODY, (p, buf) -> wake.ribbon(p, buf, now, .75f, .015f, 0, .5f,
                (m, age) -> VfxParts.argb(.55f * trail(age), DEEP)));
        if (riding) {
            bodies.submitCustomGeometry(pose, POOL_BODY, (p, buf) -> pool(p, buf, vein, head, broken, false));
            bodies.submitCustomGeometry(pose, WAVE_BODY, (p, buf) -> wave(p, buf, vein, view, head, now, broken, false));
        }
        if (blooming) bodies.submitCustomGeometry(pose, RING_BODY, (p, buf) -> ring(p, buf, now, false));
        if (near && !leaves.isEmpty()) leaves.submit(pose, out.order(3), LEAVES, view, now);
        OrderedSubmitNodeCollector glows = out.order(4);
        if (trailing) glows.submitCustomGeometry(pose, GROUND_GLOW, (p, buf) -> wake.ribbon(p, buf, now, .6f, .025f, .5f, 0,
                (m, age) -> VfxParts.argb(.75f * trail(age), age < 4 ? VfxParts.lerpColor(WARM, LIME, (float) age / 4)
                        : VfxParts.lerpColor(LIME, GREEN, (float) (age - 4) / 20))));
        if (riding) {
            glows.submitCustomGeometry(pose, POOL_GLOW, (p, buf) -> pool(p, buf, vein, head, broken, true));
            glows.submitCustomGeometry(pose, WAVE_GLOW, (p, buf) -> wave(p, buf, vein, view, head, now, broken, true));
        }
        if (blooming) {
            glows.submitCustomGeometry(pose, RING_GLOW, (p, buf) -> ring(p, buf, now, true));
            glows.submitCustomGeometry(pose, FLASH, (p, buf) -> flash(p, buf, view, now, true));
            glows.submitCustomGeometry(pose, POOL_GLOW, (p, buf) -> flash(p, buf, view, now, false));
        }
        if (near && !motes.isEmpty()) motes.submit(pose, out.order(5), MOTES, view, now);
        pose.popPose();
    }

    /** How strongly the trail glows {@code age} ticks after the head passed. */
    private static float trail(double age) {
        return age < 0 ? 0 : 1 - VfxParts.smooth(14, GLOW_KEEP, (float) age);
    }

    /**
     * The crescent wave riding the head: its body ({@code glow} false) a silky deep green, its light a streaming
     * green brightening to warm gold-white along the leading edge. It swells and fades as it breaks.
     */
    private static void wave(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, VfxParts.View view, Vec3 at, double now, float broken,
            boolean glow) {
        Vec3 n = vein.normal();
        float grow = 1 + .3f * broken;
        double high = Math.max(.8, vein.height()) * WAVE_HIGH * grow, length = Math.max(.8, vein.width()) * WAVE_LONG * grow;
        float k = (1 - broken) * VfxParts.fade(view.cam(), at.add(n.scale(high * .5)), .8, 2.2);
        if (k <= .01f) return;
        if (glow) VeinWake.crescent(pose, buf, at, vein.dir(), n, length, high, .95f, .3f, VfxParts.argb(k, WARM),
                VfxParts.argb(.55f * k, LIME), VfxParts.argb(0, GREEN), 1.4f, (float) (-now * .09));
        else VeinWake.crescent(pose, buf, at, vein.dir(), n, length, high, .95f, .45f, VfxParts.argb(.88f * k, 0x2AAE45),
                VfxParts.argb(.66f * k, DEEP), VfxParts.argb(.08f * k, DEEP), 1.2f, (float) (-now * .04));
    }

    /** The glowing pool the wave rises out of: a soft green on the surface round the head, brighter in the middle. */
    private static void pool(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, Vec3 at, float broken, boolean glow) {
        Vec3 n = vein.normal(), a = side(vein.dir(), n), b = n.cross(a);
        float r = Math.max(.6f, vein.width()) * (glow ? .95f : 1.2f) * (1 + .4f * broken), k = 1 - broken;
        VfxParts.flat(pose, buf, at.add(n.scale(glow ? .03 : .02)), a, b, r, 0, glow ? VfxParts.argb(.7f * k, LIME) : VfxParts.argb(.6f * k, DEEP));
    }

    /** The ring opening on the surface where it stopped on something: a soft green band under a warm golden one. */
    private void ring(PoseStack.Pose pose, VertexConsumer buf, double now, boolean glow) {
        Ring g = ring;
        if (g == null) return;
        float k = (float) Mth.clamp((now - g.born()) / RING, 0, 1);
        if (k >= 1) return;
        float open = 1 - (1 - k) * (1 - k) * (1 - k), a = (1 - k) * (1 - k);
        float radius = g.width() * (.4f + 1.5f * open);
        Vec3 c = g.at().add(g.a().cross(g.b()).scale(glow ? .035 : .03));
        VfxParts.flat(pose, buf, c, g.a(), g.b(), radius, 0, glow ? VfxParts.argb(.9f * a, VfxParts.lerpColor(WARM, GOLD, k))
                : VfxParts.argb(.5f * a, DEEP));
    }

    /** The flash of light where it stopped on something: rays ({@code rays}) or a soft halo, warm gold fading to green. */
    private void flash(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, double now, boolean rays) {
        Ring g = ring;
        if (g == null) return;
        float k = (float) Mth.clamp((now - g.born()) / FLASH_TICKS, 0, 1);
        if (k >= 1) return;
        Vec3 c = g.at().add(g.a().cross(g.b()).scale(g.width() * .5));
        float a = (1 - k) * (1 - k) * VfxParts.fade(view.cam(), c, .8, 2.2);
        if (rays) VfxParts.sprite(pose, buf, view, c, g.width() * (.7f + .9f * k), k * .6f,
                VfxParts.argb(.9f * a, VfxParts.lerpColor(WARM, GOLD, k)));
        else VfxParts.sprite(pose, buf, view, c, g.width() * (1 + .5f * k), 0, VfxParts.argb(.6f * a, LIME));
    }

    /**
     * A sprout: it springs up out of the surface (a little past its full height), sways, then sinks back in and droops.
     * Two crossed faces wearing its block's texture, a little darker at the foot.
     */
    private static void sprout(PoseStack.Pose pose, VertexConsumer buf, Sprout s, double now) {
        double t = now - s.born();
        if (t <= 0) return;
        float up = t >= GROW ? 1 : backOut((float) (t / GROW));
        float wilt = VfxParts.smooth(0, 1, (float) ((now - s.wilt()) / WILT));
        float out = Math.min(1, up) * (1 - wilt);
        if (out <= .01f) return;
        float size = s.high() * (.55f + .45f * up) * (1 - .3f * wilt);
        Vec3 n = s.n();
        Vec3 base = s.at().subtract(n.scale(s.high() * (1 - out)));
        Vec3 lean = s.a().scale(Math.sin(now * .12 + s.seed() * 6.3) * .07 * size + wilt * .3 * size);
        Vec3 top = base.add(n.scale(size)).add(lean);
        TextureAtlasSprite sp = s.sprite();
        int foot = 0xFF000000 | VfxParts.lerpColor(0, s.tint(), .72f), tip = 0xFF000000 | s.tint();
        float half = size * .5f;
        for (Vec3 axis : new Vec3[] {s.a(), s.b()}) {
            Vec3 h = axis.scale(half);
            vertex(pose, buf, base.subtract(h), sp.getU0(), sp.getV1(), foot, s.light());
            vertex(pose, buf, base.add(h), sp.getU1(), sp.getV1(), foot, s.light());
            vertex(pose, buf, top.add(h), sp.getU1(), sp.getV0(), tip, s.light());
            vertex(pose, buf, top.subtract(h), sp.getU0(), sp.getV0(), tip, s.light());
        }
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer buf, Vec3 p, float u, float v, int color, int light) {
        buf.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color).setUv(u, v).setLight(light).setNormal(pose, 0, 1, 0);
    }

    /** The texture of {@code block} in the block atlas (its particle texture: the plant's own); null if it is elsewhere. */
    private static TextureAtlasSprite sprite(Block block) {
        TextureAtlasSprite sprite = Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(block.defaultBlockState())
                .sprite();
        return sprite.atlasLocation().getPath().contains("blocks") ? sprite : null;
    }

    /** Across {@code dir} on the surface facing {@code n}. */
    private static Vec3 side(Vec3 dir, Vec3 n) {
        Vec3 side = dir.cross(n);
        return side.lengthSqr() < 1e-6 ? perpendicular(n) : side.normalize();
    }

    private static Vec3 perpendicular(Vec3 a) {
        Vec3 p = Math.abs(a.y) < .9 * a.length() ? new Vec3(0, 1, 0).cross(a) : new Vec3(1, 0, 0).cross(a);
        return p.normalize();
    }

    /** Up past 1 and back: something springing up. */
    private static float backOut(float t) {
        float k = 1.7f, s = t - 1;
        return 1 + s * s * ((k + 1) * s + k);
    }
}
