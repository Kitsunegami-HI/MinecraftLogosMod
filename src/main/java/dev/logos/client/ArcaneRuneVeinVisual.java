package dev.logos.client;

import java.util.ArrayDeque;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleToIntFunction;
import java.util.function.DoubleUnaryOperator;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * An arcane vein passing over the ground (see VEIN_VFX.md): a spell slashed along it and written into the ground
 * behind, after Piloto's {@code ElementalSlash_Arcane} (an electric violet sweep with a silky body, hot pink glints, a
 * burst of runes) and {@code EnchantedGround_Arcane} (runes lying on the ground), in the reference's electric violet
 * and hot pink. Like the other passing looks it rides a crescent ({@link VeinWake#crescent}): a deep violet sweep
 * streaming with magenta light under a white-hot edge, throwing glints and stardust off it. Just behind it a seal
 * twice the vein's width lies on the surface, the arcane field's astrolabe and its inner wheel turning against each
 * other round a white heart, a soft column of light rising from it, and a tilted ring of big runes circles it. Behind
 * it the ground keeps for two seconds an inscription: a band of mana on deep violet, its edges weaving a chain of
 * cartouches with a rune written white in each, cooling from rose to violet; runes peel off it and float up, glints
 * wink and stardust rises over it. Every bright part lies on a blended deep violet copy of itself, so it reads violet
 * and rose rather than washed out on pale stone at noon; by night the inscription and the seal throw a violet light on
 * the ground round them. Where the head stops on something the seal flares and breaks into a ring of runes and a ring
 * of light. Among a ring's crowded heads the seals shrink and fewer runes circle them, so they do not pile up white.
 */
final class ArcaneRuneVeinVisual implements VeinVisual {
    /**
     * The arcane ray's palette (ArcaneRayVisual), which the lingering look keeps. Under the glow so it reads on bright
     * ground: DEEP (the arcane charge's deep violet) behind the runes; INK, deeper, the soft shade its band lies on.
     */
    static final int PINK = 0xE668EF, VIOLET = 0xCA38FF, LILAC = 0xE6A0FF, BLUSH = 0xFBB6F2, HOT = 0xF9DCFF, DEEP = 0x8A1AC0, INK = 0x4A0F7A;
    /**
     * The reference slash's electric violet and hot pink, and ROSE between hot pink and white for lines of light;
     * ROYAL the deep saturated violet the crescent's body is, SHADOW the deeper one rune outlines take, UNDER the
     * violet everything lying on the ground is laid on (violet, not black, on pale stone).
     */
    private static final int ELECTRIC = 0x8300FF, MAGENTA = 0xFF5CDD, ROSE = 0xFF7AEC, ROYAL = 0x5A16C8, SHADOW = 0x3A0C8C, UNDER = 0x4A10B4;
    /** The band and ring the lingering look shares ({@link #band}, {@link #halo}). */
    private static final RenderType SHADE = VfxParts.blend("arcane_ray/fuzz"), HALO = VfxParts.add("arcane_impact/halo"),
            BAND = VfxParts.add("arcane_ray/starry"), THREADS = VfxParts.add("arcane/trail_inner");
    /** The seal: the astrolabe and the wheel inside it, the disc it lies on (the soft mote's plateau) and its light. */
    private static final RenderType ASTROLABE = VfxParts.add("arcane_charge/circle_04"), WHEEL = VfxParts.add("arcane_charge/circle_12"),
            DISC = VfxParts.blend("arcane_impact/mote"), LIGHT = VfxParts.add("arcane_impact/mote"), GLOW = VfxParts.add("arcane_impact/glow"),
            COLUMN = VfxParts.add("charge/pillar"), FLASH = VfxParts.add("arcane_impact/rays");
    private static final RenderType RUNES = VfxParts.add("arcane_ray/runes"), RUNES_INK = VfxParts.blend("arcane_ray/runes"),
            DOT = VfxParts.add("arcane_ray/dot"), GLINT = VfxParts.add("arcane_ray/glint");
    /** The projectile's outer trail, tiled along the band into a chain of cartouches. */
    private static final RenderType LENS = VfxParts.add("arcane/trail_outer");
    /** The crescent: a cloudy deep violet body (blended), wind streaming over it, a streak along its edge. */
    private static final RenderType SLASH_BODY = VfxParts.blend("charge_aura/noise_cloudy"), SLASH = VfxParts.add("physical_ray/wind"),
            EDGE = VfxParts.add("arcane_ray/streak");

    /** Ticks the inscription stays behind the head. */
    private static final int KEEP = 40;
    /**
     * Ticks the seal and crescent take to open as the head sets off, and to break up once it has stopped; ticks the
     * flash plays; ticks a written rune made to go before its time takes to fade out.
     */
    private static final float OPEN = 4, BREAK = 7, BURST = 9, EARLY = 4;
    /** The fastest a vein crawls, blocks a tick (FormRunes clamps {@code :speed} to 2); the lingering look's too. */
    static final double FASTEST = 2;
    /** Runes written into the band (one to each cartouche), and runes lifting off it, per block crawled. */
    private static final double WRITTEN_PER_BLOCK = 1.8, LOOSE_PER_BLOCK = 1.6;
    /** The fewest ticks a rune lifting off lasts, and how many more it may; runes flung out where the head stopped. */
    private static final int LOOSE_LIFE = 26, LOOSE_SPREAD = 12, FLUNG = 10;
    /**
     * The most runes written into the band at once: all the fastest vein writes while the band shows (and a few over,
     * for a drop down a ledge), so each goes only once it has faded; runes circling the head.
     */
    private static final int MAX_WRITTEN = (int) Math.ceil(WRITTEN_PER_BLOCK * FASTEST * KEEP) + 8, ORBIT = 6;
    /** The most runes lifting off kept at once: all the fastest vein looses over their longest life, and the ring flung out. */
    private static final int MAX_LOOSE = (int) Math.ceil(LOOSE_PER_BLOCK * FASTEST * (LOOSE_LIFE + LOOSE_SPREAD)) + FLUNG;
    /** Past this far from the camera the small motes are not drawn (the lingering look's too). */
    static final double FAR = 40;

    /**
     * A rune written into the band at {@code at}, lying in the surface ({@code side} across, {@code dir} up the glyph);
     * {@code going} the tick it was made to go before its time, to make room ({@link Long#MAX_VALUE} while it keeps it).
     */
    private static final class Written {
        final Vec3 at, side, dir;
        final int frame;
        final float size, roll;
        final long born;
        long going = Long.MAX_VALUE;

        Written(Vec3 at, Vec3 side, Vec3 dir, int frame, float size, float roll, long born) {
            this.at = at;
            this.side = side;
            this.dir = dir;
            this.frame = frame;
            this.size = size;
            this.roll = roll;
            this.born = born;
        }

        boolean early() { return going != Long.MAX_VALUE; }

        /** How much of it is left at {@code now}: all of it, unless it was made to go early and is fading out. */
        float left(double now) { return early() ? 1 - VfxParts.smooth(0, EARLY, (float) (now - going)) : 1; }

        /** Whether it is gone by {@code now}: faded with the band, or made to go early and faded out. */
        boolean gone(long now) { return now - born >= KEEP || early() && now - going >= EARLY; }
    }

    private final VeinWake wake = new VeinWake(KEEP);
    private final VeinWake.Spacer written = new VeinWake.Spacer(WRITTEN_PER_BLOCK), loosed = new VeinWake.Spacer(LOOSE_PER_BLOCK);
    private final ArrayDeque<Written> inscription = new ArrayDeque<>();
    /** Runes lifting off and flung out, each twice: its deep copy under the glow, and the glow. */
    private final VeinMotes runes = new VeinMotes(MAX_LOOSE).frames(3, 3), runeInk = new VeinMotes(MAX_LOOSE).frames(3, 3);
    private final VeinMotes dust = new VeinMotes(110), glints = new VeinMotes(36);
    private long born = Long.MIN_VALUE, burstAt = Long.MIN_VALUE;
    private float seed, light = 1;
    /** How far the nearest other head of the same vein is (a ring's heads crowd together), so the seals do not pile up. */
    private double room = Double.MAX_VALUE;
    private int lastFrame;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born == Long.MIN_VALUE) {
            born = now;
            seed = r.nextFloat() * 40;
        }
        // Before writing, so the band only makes room early when what it still shows fills it.
        inscription.removeIf(g -> g.gone(now));
        if (!vein.ended()) {
            wake.follow(vein, now);
            light = level.getMaxLocalRawBrightness(BlockPos.containing(vein.pos().add(vein.normal().scale(.5)))) / 15f;
            room = Double.MAX_VALUE;
            for (LiveVein o : VeinVisuals.crawling(vein.id()))
                if (o != vein && !o.ended()) room = Math.min(room, o.pos().distanceTo(vein.pos()));
            written.each(vein, (at, dir, n, side) -> inscribe(vein, r, now, at, dir, n, side));
            loosed.each(vein, (at, dir, n, side) -> loose(vein, r, now, at, dir, n, side));
            sparkle(vein, r, now);
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            burst(level, vein, r, now);
        }
        wake.prune(now);
        runes.prune(now);
        runeInk.prune(now);
        dust.prune(now);
        glints.prune(now);
        return !vein.ended() || vein.sinceEnd() <= BREAK || !wake.isEmpty() || !inscription.isEmpty() || !runes.isEmpty() || !dust.isEmpty()
                || !glints.isEmpty();
    }

    /**
     * A rune written into the middle of the band, reading along the way; never the same glyph twice running. The band
     * holds all the fastest vein writes; should it still be full (a drop down a ledge writes more), the oldest rune still
     * showing fades out over a few ticks to make room, so the fresh band behind the seal is never blank.
     */
    private void inscribe(LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 dir, Vec3 n, Vec3 side) {
        // Those made to go early are the oldest, at the front.
        int going = 0;
        for (Written g : inscription) {
            if (!g.early()) {
                if (inscription.size() - going >= MAX_WRITTEN) g.going = now;
                break;
            }
            going++;
        }
        if (inscription.size() >= 2 * MAX_WRITTEN) inscription.removeFirst();
        lastFrame = (lastFrame + 1 + r.nextInt(8)) % 9;
        float size = .22f * Math.max(.75f, vein.width());
        inscription.addLast(new Written(at.add(n.scale(.03)), side, dir, lastFrame, size, (r.nextFloat() - .5f) * .3f, now));
    }

    /**
     * A rune written into the band for {@code life} ticks, lying on the surface and reading along the way, a little to
     * one side then the other: {@code from} as it is written, cooling to {@code to}; it goes over its last 12 ticks.
     * The lingering crystals' enchanted ground.
     */
    static void write(VeinMotes runes, VeinMotes ink, LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, int k,
            int life, int from, int to) {
        float w = vein.width();
        Vec3 p = at.add(side.scale((k % 2 == 0 ? 1 : -1) * w * (.08 + .12 * r.nextDouble()))).add(n.scale(.035));
        int frame = r.nextInt(9);
        float size = w * (.17f + .05f * r.nextFloat()), roll = (r.nextFloat() - .5f) * .5f, out = 1 - Math.min(.5f, 12f / life);
        ink.add(p, now, life).flat(side, dir).frame(frame).size(size).roll(roll, 0).color(DEEP).alpha(.6f).fade(.02f, out);
        runes.add(p, now, life).flat(side, dir).frame(frame).size(size * 1.2f, size).roll(roll, 0).color(from, to).fade(.02f, out);
    }

    /** A rune peeling off the band and floating up and back, facing the camera, turning a little; skipped while the lists are full. */
    private void loose(LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 dir, Vec3 n, Vec3 side) {
        if (runes.full() || runeInk.full()) return;
        float w = Math.max(.6f, vein.width());
        Vec3 p = at.add(side.scale(r.nextGaussian() * .22 * w)).add(n.scale(.12));
        Vec3 v = n.scale(.035 + .02 * r.nextDouble()).add(side.scale((r.nextDouble() - .5) * .03)).subtract(dir.scale(.01));
        int frame = r.nextInt(9), life = LOOSE_LIFE + r.nextInt(LOOSE_SPREAD);
        float size = .11f * w + .04f * r.nextFloat(), roll = (r.nextFloat() - .5f) * .6f, spin = (r.nextFloat() - .5f) * .04f;
        runeInk.add(p, now, life).vel(v).drag(.93f).frame(frame).size(size * 1.12f).roll(roll, spin).color(SHADOW).alpha(.8f).fade(.08f, .45f);
        runes.add(p, now, life).vel(v).drag(.93f).frame(frame).size(size).roll(roll, spin).color(HOT, MAGENTA).fade(.08f, .45f);
    }

    /**
     * Each tick the head crawls: stardust rising off the fresh band, four-point glints winking over it, and glints and
     * dust thrown off the crescent's leading edge; each skipped while its list is full (the struck burst makes room).
     */
    private void sparkle(LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), dir = vein.dir(), head = vein.pos();
        Vec3 side = side(dir, n);
        float w = Math.max(.6f, vein.width());
        // Among a ring's crowded heads fewer, or their stardust piles up white.
        boolean crowded = room < 2 * w;
        for (int k = crowded ? 3 : 0; k < 4; k++) {
            if (dust.full()) break;
            Vec3 p = head.add(side.scale(r.nextGaussian() * .3 * w)).add(dir.scale(-r.nextDouble() * 2)).add(n.scale(.04 + .15 * r.nextDouble()));
            Vec3 v = n.scale(.01 + .016 * r.nextDouble()).add(r.nextGaussian() * .004, r.nextGaussian() * .004, r.nextGaussian() * .004);
            dust.add(p, now, 18 + r.nextInt(16)).vel(v).drag(.95f).size(.04f + .03f * r.nextFloat(), .012f).color(HOT, MAGENTA).fade(.1f, .5f);
        }
        for (int k = crowded ? 1 : 0; k < 2; k++) {
            if (r.nextFloat() > .7f || glints.full()) continue;
            Vec3 p = head.add(dir.scale(-.4 - r.nextDouble() * 2.4)).add(side.scale(r.nextGaussian() * .3 * w)).add(n.scale(.06 + .3 * r.nextDouble()));
            glints.add(p, now, 8 + r.nextInt(7)).size(.16f + .14f * r.nextFloat(), .04f).roll(r.nextFloat() * .8f, 0).color(HOT, MAGENTA)
                    .fade(.2f, .4f);
        }
        // Off the crescent's leading edge, somewhere between its foot and its crest.
        double t = .2 + .65 * r.nextDouble();
        Vec3 edge = head.add(dir.scale(crescentAhead(vein) + edgeX(t) * bladeLong(vein))).add(n.scale(edgeY(t) * bladeHigh(vein)));
        if (r.nextFloat() < .6f && !glints.full()) {
            Vec3 v = dir.scale(.02 + .04 * r.nextDouble()).add(n.scale(.02 + .03 * r.nextDouble())).add(side.scale(r.nextGaussian() * .02));
            glints.add(edge, now, 7 + r.nextInt(5)).vel(v).drag(.9f).size(.12f + .1f * r.nextFloat(), .03f).roll(r.nextFloat(), 0)
                    .color(HOT, MAGENTA).fade(.1f, .4f);
        }
        for (int k = crowded ? 1 : 0; k < 2; k++) {
            if (dust.full()) break;
            Vec3 v = dir.scale(-.03 - .03 * r.nextDouble()).add(n.scale(.01 * r.nextDouble())).add(side.scale(r.nextGaussian() * .015));
            dust.add(edge.add(side.scale(r.nextGaussian() * .1)), now, 12 + r.nextInt(8)).vel(v).drag(.93f).size(.035f + .02f * r.nextFloat(), .01f)
                    .color(BLUSH, MAGENTA).fade(.05f, .5f);
        }
    }

    /**
     * The head stopped on something: the seal breaks into a ring of runes flung out along the surface, with glints and
     * stardust. All of it is laid even when the lists are full of the trail's motes (they make room, the furthest gone first).
     */
    private void burst(Level level, LiveVein vein, RandomSource r, long now) {
        burstAt = now;
        Vec3 n = vein.normal(), dir = vein.dir(), c = vein.pos().add(n.scale(.04));
        Vec3 side = side(dir, n);
        float w = Math.max(.6f, vein.width());
        for (int i = 0; i < FLUNG; i++) {
            double th = Math.PI * 2 * (i + .3 * r.nextDouble()) / FLUNG;
            Vec3 out = side.scale(Math.cos(th)).add(dir.scale(Math.sin(th))), across = side.scale(Math.sin(th)).subtract(dir.scale(Math.cos(th)));
            Vec3 p = c.add(out.scale(.4 * w));
            int frame = r.nextInt(9), life = 22 + r.nextInt(6);
            float size = .22f * w;
            runeInk.add(p, now, life).flat(across, out).vel(out.scale(.14)).drag(.84f).frame(frame).size(size * 1.12f).color(SHADOW).alpha(.35f)
                    .fade(.03f, .4f);
            runes.add(p, now, life).flat(across, out).vel(out.scale(.14)).drag(.84f).frame(frame).size(size).color(HOT, MAGENTA).fade(.03f, .4f);
        }
        for (int k = 0; k < 20; k++) {
            Vec3 v = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize().scale(.07 + .07 * r.nextDouble());
            v = v.add(n.scale(Math.abs(v.dot(n)) + .03));
            dust.add(c.add(n.scale(.4)), now, 16 + r.nextInt(12)).vel(v).drag(.88f).size(.05f, .012f).color(HOT, MAGENTA).fade(.05f, .5f);
        }
        for (int k = 0; k < 6; k++) {
            Vec3 p = c.add(n.scale(.3 + .8 * r.nextDouble())).add(side.scale(r.nextGaussian() * .6 * w)).add(dir.scale(r.nextGaussian() * .4 * w));
            glints.add(p, now + r.nextInt(3), 8 + r.nextInt(5)).size(.28f + .15f * r.nextFloat(), .05f).roll(r.nextFloat(), 0).color(HOT, MAGENTA)
                    .fade(.1f, .3f);
        }
        // A few bright vanilla sparks drifting off the surface (the element's own witch particles read as dark specks on the flash).
        Vec3 at = vein.pos().add(n.scale(vein.height() / 2));
        for (int k = 0; k < 6; k++) {
            Vec3 p = at.add(side.scale(r.nextGaussian() * .3 * w)).add(dir.scale(r.nextGaussian() * .3 * w)).add(n.scale(r.nextGaussian() * .3));
            Vec3 v = n.scale(.02 + .03 * r.nextDouble()).add(side.scale(r.nextGaussian() * .04)).add(dir.scale(r.nextGaussian() * .04));
            level.addParticle(ParticleTypes.END_ROD, p.x, p.y, p.z, v.x, v.y, v.z);
        }
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        if (born == Long.MIN_VALUE) return;
        boolean frozen = ClientCharges.frozen();
        float pt = frozen ? 0 : partialTick;
        double now = ClientCharges.ticks() + pt;
        VfxParts.View view = VfxParts.View.of(camera);
        // While the clock is stopped the server still moves the head on; it stays where the last tick left it.
        Vec3 head = vein.ended() ? vein.pos() : frozen && !wake.isEmpty() ? wake.last().at() : vein.at(partialTick);
        Vec3 n = vein.normal(), along = vein.dir().subtract(n.scale(vein.dir().dot(n)));
        float open = backOut(Mth.clamp((float) (now - born) / OPEN, 0, 1));
        float broken = vein.ended() ? Mth.clamp((vein.sinceEnd() - 1 + pt) / BREAK, 0, 1) : 0;
        boolean near = view.cam().distanceTo(head) < FAR, trail = wake.marks().size() > 1;
        Seal seal = broken < 1 && along.lengthSqr() > 1e-6 ? new Seal(vein, view, head, n, along.normalize(), now, open, broken) : null;
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        // In layers, as vanilla draws one order's custom geometry in no set order: the deep violet everything on the
        // ground lies on, the light lying on the ground (and the column, which the crescent's body then covers), the deep
        // copies of what stands over it (the crescent's body, the runes' outlines), and last the light of all that.
        OrderedSubmitNodeCollector shade = out.order(1), ground = out.order(2), deep = out.order(3), glow = out.order(4);
        if (trail) shade.submitCustomGeometry(pose, DISC, (p, buf) -> inscriptionShade(p, buf, now));
        if (seal != null) shade.submitCustomGeometry(pose, DISC, seal::shade);
        if (trail) {
            if (light < .9f) ground.submitCustomGeometry(pose, LIGHT, (p, buf) -> spill(p, buf, now));
            ground.submitCustomGeometry(pose, BAND, (p, buf) -> inscriptionGlow(p, buf, now, false));
            ground.submitCustomGeometry(pose, LENS, (p, buf) -> inscriptionGlow(p, buf, now, true));
        }
        if (seal != null) {
            ground.submitCustomGeometry(pose, LIGHT, seal::light);
            ground.submitCustomGeometry(pose, ASTROLABE, (p, buf) -> seal.circle(p, buf, true));
            ground.submitCustomGeometry(pose, WHEEL, (p, buf) -> seal.circle(p, buf, false));
            ground.submitCustomGeometry(pose, COLUMN, seal::column);
        }
        if (!inscription.isEmpty()) deep.submitCustomGeometry(pose, RUNES_INK, (p, buf) -> inscription(p, buf, view, now, true));
        if (seal != null) {
            deep.submitCustomGeometry(pose, RUNES_INK, (p, buf) -> seal.orbit(p, buf, view, true));
            deep.submitCustomGeometry(pose, SLASH_BODY, (p, buf) -> seal.crescent(p, buf, 0));
        }
        runeInk.submit(pose, deep, RUNES_INK, view, now);
        if (!inscription.isEmpty()) glow.submitCustomGeometry(pose, RUNES, (p, buf) -> inscription(p, buf, view, now, false));
        runes.submit(pose, glow, RUNES, view, now);
        if (seal != null) {
            glow.submitCustomGeometry(pose, SLASH, (p, buf) -> seal.crescent(p, buf, 1));
            // The edge twice over, so it burns white through the magenta.
            glow.submitCustomGeometry(pose, EDGE, (p, buf) -> {
                seal.crescent(p, buf, 2);
                seal.crescent(p, buf, 2);
            });
            glow.submitCustomGeometry(pose, GLOW, (p, buf) -> {
                seal.crescent(p, buf, 3);
                seal.halo(p, buf, view);
                seal.orbitGlow(p, buf, view);
            });
            glow.submitCustomGeometry(pose, RUNES, (p, buf) -> seal.orbit(p, buf, view, false));
            if (near) glow.submitCustomGeometry(pose, DOT, (p, buf) -> seal.tails(p, buf, view));
        }
        if (near) {
            dust.submit(pose, glow, DOT, view, now);
            glints.submit(pose, glow, GLINT, view, now);
        }
        if (burstAt != Long.MIN_VALUE && now - burstAt < BURST) {
            float k = (float) Mth.clamp((now - burstAt) / BURST, 0, 1);
            Vec3 a = side(along.lengthSqr() > 1e-6 ? along.normalize() : vein.dir(), n), b = n.cross(a);
            float w = Math.max(.6f, vein.width()), fade = VfxParts.fade(view.cam(), vein.pos(), .5, 1.5);
            halo(glow, pose, vein.pos().add(n.scale(.03)), a, b, w * 1.3f, k, .7f * fade);
            glow.submitCustomGeometry(pose, FLASH, (p, buf) -> flash(p, buf, vein, view, k));
        }
        pose.popPose();
    }

    /** The deep violet the inscription lies on, so it reads on bright ground: the soft mote's middle column across it. */
    private void inscriptionShade(PoseStack.Pose pose, VertexConsumer buf, double now) {
        float end = wake.last().along();
        wake.ribbon(pose, buf, now, .66f, .012f, 0, .5f, (m, age) -> VfxParts.argb(.82f * strength(m, age, end), UNDER));
    }

    /** The violet light the inscription throws on the ground round it, soft and wide: by night; by day it would only wash it out. */
    private void spill(PoseStack.Pose pose, VertexConsumer buf, double now) {
        float end = wake.last().along(), k = .9f * (1 - light);
        wake.ribbon(pose, buf, now, 1.3f, .016f, 0, .5f, (m, age) -> VfxParts.argb(k * strength(m, age, end), ELECTRIC));
    }

    /**
     * The light of the inscription: the ray's starry ribbon of mana flowing along it, or ({@code cartouches}) the
     * projectile's outer trail weaving its edges into a chain of cartouches, one round each rune written into it; each
     * as hot as its age leaves it.
     */
    private void inscriptionGlow(PoseStack.Pose pose, VertexConsumer buf, double now, boolean cartouches) {
        float end = wake.last().along(), w = Math.max(.5f, wake.last().width());
        // The cartouches' middles fall on the written runes: both are laid by the length crawled.
        if (cartouches) wake.ribbon(pose, buf, now, .5f, .024f, (float) WRITTEN_PER_BLOCK, .5f,
                (m, age) -> VfxParts.argb(strength(m, age, end), VfxParts.lerpColor(HOT, ROSE, VfxParts.smooth(0, 12, (float) age))));
        else wake.ribbon(pose, buf, now, .55f, .02f, .45f / w, (float) (now * .015) + seed,
                (m, age) -> VfxParts.argb(.75f * strength(m, age, end), cooling(age)));
    }

    /** How strong the inscription is at mark {@code m}, {@code age} ticks after the head passed: both ends drawn in. */
    private static float strength(VeinWake.Mark m, double age, float end) {
        return (float) fresh(age) * VfxParts.smooth(0, 1.2f, m.along()) * VfxParts.smooth(0, .3f, end - m.along());
    }

    /**
     * The runes written into the inscription, lying in it: their deep outline ({@code ink}; four copies spread apart),
     * or their light (four copies close together, which thickens the strokes). Each is written with a flash, a little
     * larger, and cools with the band. Those behind the camera are left out: a fast ring round the caster writes a
     * long band on every side.
     */
    private void inscription(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, double now, boolean ink) {
        Vec3 ahead = view.up().cross(view.right());
        for (Written g : inscription) {
            double age = now - g.born;
            if (age < 0 || g.at.subtract(view.cam()).dot(ahead) < -3 * g.size) continue;
            float k = (float) fresh(age) * g.left(now) * VfxParts.fade(view.cam(), g.at, .6, 1.5);
            if (k <= .01f) continue;
            float size = g.size * (1 + .45f * (1 - VfxParts.smooth(0, 3, (float) age)));
            if (ink) bold(pose, buf, g.at, g.side, g.dir, size, g.roll, g.frame, .12f, VfxParts.argb(.8f * k, SHADOW));
            else bold(pose, buf, g.at.add(g.side.cross(g.dir).scale(-.004)), g.side, g.dir, size, g.roll, g.frame, .03f,
                    VfxParts.argb(k, VfxParts.lerpColor(HOT, ROSE, VfxParts.smooth(6, 30, (float) age))));
        }
    }

    /** How strong the inscription is {@code age} ticks after the head passed: coming up just behind the seal, gone by {@link #KEEP}. */
    private static double fresh(double age) {
        return VfxParts.smooth(0, 1.5f, (float) age) * (1 - VfxParts.smooth(KEEP * .35f, KEEP, (float) age));
    }

    /** The band's mana: hot pink where the head has just passed, cooling to electric violet. */
    private static int cooling(double age) {
        if (age < 6) return VfxParts.lerpColor(ROSE, MAGENTA, (float) age / 6);
        return VfxParts.lerpColor(MAGENTA, 0xA43CFF, (float) (age - 6) / 24);
    }

    /**
     * The band of mana the lingering crystals stand on, along {@code wake}, for a vein {@code width} wide: a soft deep
     * violet shade so it reads on bright ground, the arcane ray's starry ribbon of mana glowing over it, and a ribbon of
     * the arcane projectile's trail flowing down its middle, bright at both edges; both ends taper off. {@code strength}
     * is how strong it is, and {@code hue} its colour (RGB), the given number of ticks after the head passed;
     * {@code glare} scales the glow.
     */
    static void band(VeinWake wake, PoseStack pose, OrderedSubmitNodeCollector shade, OrderedSubmitNodeCollector glow, double now, float width,
            float glare, DoubleUnaryOperator strength, DoubleToIntFunction hue) {
        if (wake == null || wake.marks().size() < 2) return;
        float w = Math.max(.5f, width), flow = (float) (now * .012), end = wake.last().along();
        DoubleBinaryOperator k = (along, age) -> strength.applyAsDouble(age) * VfxParts.smooth(0, .8f, (float) along)
                * VfxParts.smooth(0, .5f, (float) (end - along));
        // The shade is the soft dot's middle column across the band, the same all along it.
        shade.submitCustomGeometry(pose, SHADE, (p, buf) -> wake.ribbon(p, buf, now, .7f, .015f, 0, .5f,
                (m, age) -> VfxParts.argb(.42f * (float) k.applyAsDouble(m.along(), age), INK)));
        glow.submitCustomGeometry(pose, BAND, (p, buf) -> wake.ribbon(p, buf, now, .6f, .02f, .5f / w, flow,
                (m, age) -> VfxParts.argb(.6f * glare * (float) k.applyAsDouble(m.along(), age), hue.applyAsInt(age))));
        glow.submitCustomGeometry(pose, THREADS, (p, buf) -> wake.ribbon(p, buf, now, .36f, .024f, .3f / w, -flow * 2.5f,
                (m, age) -> VfxParts.argb(glare * (float) k.applyAsDouble(m.along(), age), VfxParts.lerpColor(hue.applyAsInt(age), HOT, .25f))));
    }

    /** A ring of light running out along the surface (spanned by {@code a}, {@code b}) from {@code at}, {@code k} of the way through. */
    static void halo(OrderedSubmitNodeCollector glow, PoseStack pose, Vec3 at, Vec3 a, Vec3 b, float r, float k, float alpha) {
        float out = VfxParts.smooth(0, 1, k);
        glow.submitCustomGeometry(pose, HALO, (p, buf) -> VfxParts.flat(p, buf, at, a, b, r * (1 + 2 * out), 0,
                VfxParts.argb(alpha * (1 - out), VfxParts.lerpColor(HOT, PINK, out))));
    }

    /** The flash where the seal broke on something, facing the camera: rays of white light going hot pink. */
    private void flash(PoseStack.Pose pose, VertexConsumer buf, LiveVein vein, VfxParts.View view, float k) {
        Vec3 at = vein.pos().add(vein.normal().scale(Math.max(.8f, vein.height()) * .55));
        float a = (1 - VfxParts.smooth(.1f, 1, k)) * VfxParts.fade(view.cam(), at, .6, 1.6);
        float r = Math.max(.8f, vein.height()) * (1.2f + 1.2f * VfxParts.smooth(0, .4f, k));
        VfxParts.sprite(pose, buf, view, at, r, seed, VfxParts.argb(.9f * a, MAGENTA));
        VfxParts.sprite(pose, buf, view, at, r * .5f, seed * 2, VfxParts.argb(a, HOT));
    }

    /** How tall and how long the crescent is, and how far ahead of the head it rides. */
    private static float bladeHigh(LiveVein vein) {
        return Math.max(.8f, vein.height()) * 2.1f;
    }

    private static float bladeLong(LiveVein vein) {
        return Math.max(.8f, vein.width()) * 2.1f;
    }

    private static float crescentAhead(LiveVein vein) {
        return Math.max(.6f, vein.width()) * .1f;
    }

    /** Where the crescent's leading edge is {@code t} of the way from its foot to its crest, along and up (as VeinWake draws it). */
    private static double edgeX(double t) {
        double s = 1 - t;
        return s * s * -.55 + 2 * s * t * 1.1 + t * t * -.35;
    }

    private static double edgeY(double t) {
        double s = 1 - t;
        return s * s * -.12 + 2 * s * t * .46 + t * t;
    }

    /**
     * What rides the head this frame, seen from {@code view}: the crescent just ahead of the head and the seal lying a
     * little behind it on the surface (facing {@code n}, heading {@code dir}), {@code open} how far it has opened and
     * {@code broken} how far it has broken up since the head stopped.
     */
    private final class Seal {
        final LiveVein vein;
        final Vec3 cam, head, at, n, dir, side;
        /**
         * The seal's half size, how strong it all is, 1 if the head stopped on something, how much it pulses now; how
         * much room it has, 1 alone, less among a ring's crowded heads.
         */
        final float r, a, flare, broken, open, pulse, room;
        final double now;

        Seal(LiveVein vein, VfxParts.View view, Vec3 head, Vec3 n, Vec3 dir, double now, float open, float broken) {
            float w = Math.max(.6f, vein.width());
            this.vein = vein;
            this.cam = view.cam();
            this.head = head;
            this.n = n;
            this.dir = dir;
            this.side = side(dir, n);
            this.at = head.add(n.scale(.03)).subtract(dir.scale(.25 * w));
            this.flare = vein.struck() ? 1 : 0;
            this.room = (float) Mth.clamp(ArcaneRuneVeinVisual.this.room * .5 / (1.25 * w), .4, 1);
            this.r = w * 1.25f * this.room * open * (1 + (.2f + .5f * flare) * VfxParts.smooth(0, 1, broken));
            this.a = (1 - broken * broken) * VfxParts.fade(cam, at, .5, 1.5) * (.5f + .5f * this.room);
            this.broken = broken;
            this.open = open;
            this.now = now;
            pulse = .88f + .12f * Mth.sin((float) (now * .3 + seed));
        }

        /** The deep violet disc the seal lies on. */
        void shade(PoseStack.Pose pose, VertexConsumer buf) {
            VfxParts.flat(pose, buf, at, side, dir, r * 1.18f, 0, VfxParts.argb(.85f * a, UNDER));
        }

        /**
         * The astrolabe ({@code outer}) turning one way, or the wheel inside it the other: rose lines, white-hot in the
         * wheel, each drawn four times nudged apart so the fine lines still read at a grazing angle and burn white where
         * the copies overlap.
         */
        void circle(PoseStack.Pose pose, VertexConsumer buf, boolean outer) {
            float size = outer ? r : r * .62f, turn = (float) (outer ? now * .04 : -now * .085);
            Vec3 c = at.add(n.scale(outer ? .01 : .013));
            int color = VfxParts.argb((outer ? .4f : .34f) * a * (.9f + .1f * pulse), outer ? ROSE : HOT);
            double d = size * .007;
            for (int k = 0; k < 4; k++) {
                Vec3 o = c.add(side.scale(k == 0 ? d : k == 1 ? -d : 0)).add(dir.scale(k == 2 ? d : k == 3 ? -d : 0));
                VfxParts.flat(pose, buf, o, side, dir, size, turn, color);
            }
        }

        /** The seal's light on the ground: an electric violet wash under it and a white heart. */
        void light(PoseStack.Pose pose, VertexConsumer buf) {
            if (light < .9f) VfxParts.flat(pose, buf, at.add(n.scale(.004)), side, dir, r * 1.8f, 0, VfxParts.argb(.75f * (1 - light) * a, ELECTRIC));
            VfxParts.flat(pose, buf, at.add(n.scale(.006)), side, dir, r * 1.05f, 0, VfxParts.argb(.4f * a * pulse, ELECTRIC));
            VfxParts.flat(pose, buf, at.add(n.scale(.008)), side, dir, r * .4f, 0, VfxParts.argb(.6f * a * pulse, MAGENTA));
            VfxParts.flat(pose, buf, at.add(n.scale(.009)), side, dir, r * .15f, 0, VfxParts.argb(.85f * a * pulse, HOT));
        }

        /** A soft light over the seal's heart, facing the camera, so the head reads from any side; mostly by night. */
        void halo(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view) {
            Vec3 c = at.add(n.scale(Math.max(.8f, vein.height()) * .4f));
            float k = a * VfxParts.fade(view.cam(), c, 1, 2.5) * (1 - .55f * light);
            VfxParts.sprite(pose, buf, view, c, r * .9f, 0, VfxParts.argb(.4f * k * pulse, ELECTRIC));
            VfxParts.sprite(pose, buf, view, c.subtract(n.scale(.25)), r * .4f, 0, VfxParts.argb(.4f * k * pulse, MAGENTA));
        }

        /** A soft column of light rising off the seal: streaks of light running up a tube that widens and fades as it goes. */
        void column(PoseStack.Pose pose, VertexConsumer buf) {
            float high = Math.max(.8f, vein.height()) * 1.7f * Math.min(1, open);
            tube(pose, buf, at, r * .36f, r * .5f, high, (float) (now * .035), VfxParts.argb(.5f * a, MAGENTA), VfxParts.argb(0, ELECTRIC));
            tube(pose, buf, at, r * .16f, r * .24f, high * .8f, (float) (now * .05 + .5), VfxParts.argb(.45f * a, BLUSH), VfxParts.argb(0, MAGENTA));
        }

        private void tube(PoseStack.Pose pose, VertexConsumer buf, Vec3 base, float r0, float r1, float high, float v0, int bottom, int top) {
            int segments = 14;
            Vec3 up = n.scale(high);
            for (int i = 0; i < segments; i++) {
                double t0 = Math.PI * 2 * i / segments, t1 = Math.PI * 2 * (i + 1) / segments;
                Vec3 d0 = side.scale(Math.cos(t0)).add(dir.scale(Math.sin(t0))), d1 = side.scale(Math.cos(t1)).add(dir.scale(Math.sin(t1)));
                float u0 = 2f * i / segments, u1 = 2f * (i + 1) / segments;
                VfxParts.vertex(pose, buf, base.add(d0.scale(r0)), u0, v0 + 1, bottom);
                VfxParts.vertex(pose, buf, base.add(up).add(d0.scale(r1)), u0, v0, top);
                VfxParts.vertex(pose, buf, base.add(up).add(d1.scale(r1)), u1, v0, top);
                VfxParts.vertex(pose, buf, base.add(d1.scale(r0)), u1, v0 + 1, bottom);
            }
        }

        /**
         * The crescent riding just ahead of the head: {@code layer} 0 its deep violet body (blended), 1 the magenta
         * light streaming over it, 2 its white-hot edge, 3 a soft violet bloom round it. It flares up as the head sets
         * off and swells and fades as the seal breaks; close to the camera it fades out.
         */
        void crescent(PoseStack.Pose pose, VertexConsumer buf, int layer) {
            float size = (.65f + .35f * Math.min(1, open)) * (1 + .3f * broken);
            double high = bladeHigh(vein) * size, length = bladeLong(vein) * size;
            Vec3 c = head.add(dir.scale(crescentAhead(vein)));
            float k = (1 - broken * broken) * VfxParts.smooth(0, 1, open) * VfxParts.fade(cam, c.add(n.scale(high * .4)), 1, 2.5);
            if (k <= .01f) return;
            float shift = seed + (float) (-now * .06);
            switch (layer) {
                case 0 -> VeinWake.crescent(pose, buf, c, dir, n, length, high, 1.05f, .4f, VfxParts.argb(.95f * k, 0x6A22E8),
                        VfxParts.argb(.9f * k, ROYAL), VfxParts.argb(.25f * k, SHADOW), 1.1f, shift);
                case 1 -> VeinWake.crescent(pose, buf, c, dir, n, length, high, 1, .35f, VfxParts.argb(.95f * k, MAGENTA),
                        VfxParts.argb(.6f * k, 0x9A3CFF), VfxParts.argb(0, ELECTRIC), 1.1f, shift * 1.4f + 3.7f);
                case 2 -> VeinWake.crescent(pose, buf, c, dir, n, length * 1.02, high * 1.01, .2f, .5f, VfxParts.argb(.8f * k, BLUSH),
                        VfxParts.argb(k, HOT), VfxParts.argb(.5f * k, MAGENTA), 1, 0);
                default -> VeinWake.crescent(pose, buf, c.subtract(dir.scale(length * .08)), dir, n, length * 1.2, high * 1.12, 1.25f, .5f,
                        VfxParts.argb(.3f * k * (1 - .5f * light), VIOLET), VfxParts.argb(.35f * k * (1 - .5f * light), VIOLET),
                        VfxParts.argb(.2f * k, ELECTRIC), 1, 0);
            }
        }

        /**
         * The ring of big runes circling the seal, tipped up toward the way it goes (from about 0.4 to 1.4 blocks up):
         * their deep outlines ({@code ink}) or their bright light, the far side dimmer, now and then one rewritten as
         * another glyph. They spread out with the seal as it breaks.
         */
        void orbit(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, boolean ink) {
            float hgt = Math.max(.8f, vein.height()), size = runeSize();
            int count = orbiting();
            for (int i = 0; i < count; i++) {
                Vec3 p = ringPoint(spin() + Math.PI * 2 * i / count, hgt);
                float alpha = runeAlpha(view, p, hgt);
                int frame = Math.floorMod(i * 4 + (int) Math.floor(now / 20 + i * .37), 9);
                if (ink) bold(pose, buf, p, view.right(), view.up(), size, 0, frame, .12f, VfxParts.argb(.7f * alpha, SHADOW));
                else bold(pose, buf, p, view.right(), view.up(), size, 0, frame, .03f, VfxParts.argb(alpha, i % 2 == 0 ? HOT : BLUSH));
            }
        }

        /** A soft hot pink light behind each circling rune. */
        void orbitGlow(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view) {
            float hgt = Math.max(.8f, vein.height()), size = runeSize();
            int count = orbiting();
            for (int i = 0; i < count; i++) {
                Vec3 p = ringPoint(spin() + Math.PI * 2 * i / count, hgt);
                VfxParts.sprite(pose, buf, view, p, size * 2.2f, 0, VfxParts.argb(.45f * runeAlpha(view, p, hgt), MAGENTA));
            }
        }

        /** A short comet tail of hot pink light behind each circling rune, along the ring. */
        void tails(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view) {
            float hgt = Math.max(.8f, vein.height()), wide = .1f * Math.max(.8f, vein.width());
            int steps = 6, count = orbiting();
            for (int i = 0; i < count; i++) {
                double th = spin() + Math.PI * 2 * i / count;
                Vec3 last = null;
                for (int j = 0; j <= steps; j++) {
                    double back = .75 * (1 - j / (double) steps);
                    Vec3 here = ringPoint(th - back - .14, hgt);
                    if (last != null) VfxParts.streak(pose, buf, view, last, here, wide * (.4f + .6f * j / steps), .5f, 0, .5f, 1,
                            VfxParts.argb(.6f * a * j / steps, VfxParts.lerpColor(ELECTRIC, MAGENTA, (float) j / steps)));
                    last = here;
                }
            }
        }

        private float runeSize() {
            return .18f * Math.max(.8f, vein.width()) * Math.min(1, open) * (.6f + .4f * room);
        }

        /** How many runes circle it: fewer among a ring's crowded heads. */
        private int orbiting() {
            return room >= .99f ? ORBIT : room > .7f ? 4 : 2;
        }

        /** How bright a circling rune at {@code p} is: the far side of the ring dimmer, fading close to the camera. */
        private float runeAlpha(VfxParts.View view, Vec3 p, float hgt) {
            Vec3 center = at.add(n.scale(.9 * hgt * Math.min(1, open)));
            float facing = (float) (p.subtract(center).normalize().dot(view.cam().subtract(center).normalize()) * .5 + .5);
            return a * (.5f + .5f * facing) * VfxParts.fade(view.cam(), p, .5, 1.2);
        }

        private double spin() {
            return now * .12 + seed;
        }

        /** A point round the ring circling the seal, {@code th} round it, the ring spreading as the seal breaks. */
        private Vec3 ringPoint(double th, float hgt) {
            Vec3 center = at.add(n.scale(.9 * hgt * Math.min(1, open)));
            double radius = Math.max(.6f, vein.width()) * 1.1 * room * (.6 + .4 * Math.min(1, open)) * (1 + 1.2 * broken);
            double c = Math.cos(th), s = Math.sin(th);
            return center.add(side.scale(c * radius)).add(dir.scale(s * radius)).add(n.scale(s * .5 * hgt));
        }
    }

    /**
     * Frame {@code frame} of the 3×3 rune sheet at {@code c}, in the plane of the unit vectors {@code a} (across it) and
     * {@code b} (up it), half size {@code r}, turned by {@code roll}; drawn four times, nudged {@code spread} of its half
     * size apart: close together that thickens the strokes, further apart it makes an outline.
     */
    private static void bold(PoseStack.Pose pose, VertexConsumer buf, Vec3 c, Vec3 a, Vec3 b, float r, float roll, int frame, float spread,
            int color) {
        float u0 = frame % 3 / 3f, v0 = frame / 3 / 3f, u1 = u0 + 1 / 3f, v1 = v0 + 1 / 3f;
        float cos = Mth.cos(roll) * r, sin = Mth.sin(roll) * r;
        Vec3 x = a.scale(cos).add(b.scale(sin)), y = b.scale(cos).subtract(a.scale(sin));
        double d = r * spread;
        for (int k = 0; k < 4; k++) {
            Vec3 o = c.add(a.scale(k == 0 ? d : k == 1 ? -d : 0)).add(b.scale(k == 2 ? d : k == 3 ? -d : 0));
            VfxParts.vertex(pose, buf, o.subtract(x).add(y), u0, v0, color);
            VfxParts.vertex(pose, buf, o.subtract(x).subtract(y), u0, v1, color);
            VfxParts.vertex(pose, buf, o.add(x).subtract(y), u1, v1, color);
            VfxParts.vertex(pose, buf, o.add(x).add(y), u1, v0, color);
        }
    }

    /** Across the way on the surface facing {@code n}, heading {@code dir}. */
    static Vec3 side(Vec3 dir, Vec3 n) {
        Vec3 side = dir.cross(n);
        return side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
    }

    /** Up past 1 and back: the seal snapping open. */
    static float backOut(float t) {
        float k = 1.7f, s = t - 1;
        return 1 + s * s * ((k + 1) * s + k);
    }
}
