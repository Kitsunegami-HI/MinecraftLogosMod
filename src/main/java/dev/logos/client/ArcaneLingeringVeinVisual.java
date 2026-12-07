package dev.logos.client;

import static dev.logos.client.ArcaneRuneVeinVisual.DEEP;
import static dev.logos.client.ArcaneRuneVeinVisual.FAR;
import static dev.logos.client.ArcaneRuneVeinVisual.FASTEST;
import static dev.logos.client.ArcaneRuneVeinVisual.HOT;
import static dev.logos.client.ArcaneRuneVeinVisual.INK;
import static dev.logos.client.ArcaneRuneVeinVisual.LILAC;
import static dev.logos.client.ArcaneRuneVeinVisual.PINK;
import static dev.logos.client.ArcaneRuneVeinVisual.VIOLET;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * An arcane vein that lingers (see VEIN_VFX.md): clear crystals thrust up all along where it crawled, after the
 * reference the maintainer admired (Piloto's {@code Impale_Arcane}: see-through glittering crystal with a hot magenta
 * fresnel). The bodies are the shared crystal core made see-through, an icy glitter tinted orchid flowing slowly up
 * them, their edges solid rose light. They stand on enchanted ground, as in {@code EnchantedGround_Arcane}: the same
 * band of mana and written runes the passing look leaves ({@link ArcaneRuneVeinVisual#band}), kept here as long as the
 * crystals, with a soft rose glow round each big crystal's foot. As in the reference, chips of crystal drift up off
 * them (the frost projectile's shards in the crystals' colours), with stardust; glints wink on their facets and now and
 * then a rune floats away. Each big crystal winks at its point and knocks off chips as it breaks out. The band and its
 * runes go with the crystals, the oldest first. Where the head stops on something a ring of light runs out from it.
 */
final class ArcaneLingeringVeinVisual extends CrystalVeinVisual {
    /** The crystals' rim, the reference's hot magenta fresnel softened toward the arcane rose; and the orchid tint of their glitter. */
    private static final int RIM = 0xFF5CE2, TINT = 0xE674F2;
    /** Ticks the band and the written runes take to go at the end, as the crystals sink. */
    private static final float GO = 12;
    /** Runes written into the band per block crawled; the longest way a head crawls, a full sweep round the widest arc. */
    private static final double WRITTEN_PER_BLOCK = 1.1, LONGEST = 2 * Math.PI * 32;
    /** How much longer the way along the surface is than its stride, over steps up and drops down a ledge. */
    private static final double UNEVEN = 1.3;
    /** How far apart (blocks) the band's marks are kept, so a slow vein kept for many seconds lays a few a block. */
    private static final double MARK_SPACING = .3;
    private static final RenderType GLOW = VfxParts.add("arcane/glow"), GLOW_INK = VfxParts.blend("arcane/glow"),
            RUNES = VfxParts.add("arcane_ray/runes"), RUNES_INK = VfxParts.blend("arcane_ray/runes"),
            DOT = VfxParts.add("arcane_ray/dot"), GLINT = VfxParts.add("arcane_ray/glint"), CHIPS = VfxParts.blend("frost/winter_shards");

    private final VeinMotes dust = new VeinMotes(40), glints = new VeinMotes(14);
    /** Chips of crystal (the frost projectile's shards, in the crystals' own colours) drifting up off them. */
    private final VeinMotes chips = new VeinMotes(24).frames(2, 1);
    /** Runes floating away, each twice: its deep copy under the glow, and the glow. */
    private final VeinMotes runes = new VeinMotes(64).frames(3, 3), runeInk = new VeinMotes(64).frames(3, 3);
    /**
     * The runes written into the band, likewise, in lists of their own that nothing else takes room in. Made at the
     * first tick, with room for all the vein can write over its linger (each lasts as long).
     */
    private VeinMotes inscribed, inscribedInk;
    private final VeinWake.Spacer written = new VeinWake.Spacer(WRITTEN_PER_BLOCK);
    /** Made at the first tick, when the vein's linger is known. */
    private VeinWake wake;
    private int linger, count;

    ArcaneLingeringVeinVisual() {
        super(Element.ARCANE, VeinCrystals.Style.of("frost_vein/crystal", RIM).withTint(TINT).withClear(.46f).withContrast(.85f)
                .withFlow(.8f, .04f, .1f).withShape(6, .3f, .25f, 26).withSize(.9f, 1.1f));
    }

    @Override
    protected void crawling(Level level, LiveVein vein, RandomSource r) {
        long now = ClientCharges.ticks();
        if (wake == null) {
            linger = Math.max(1, vein.linger());
            wake = new VeinWake(linger + 1, MARK_SPACING);
            // At the fastest along the longest way, over uneven ground (steps and drops lengthen it).
            int most = (int) Math.ceil(WRITTEN_PER_BLOCK * UNEVEN * Math.min(LONGEST, FASTEST * (linger + 1))) + 8;
            inscribed = new VeinMotes(most).frames(3, 3);
            inscribedInk = new VeinMotes(most).frames(3, 3);
        }
        wake.follow(vein, now);
        written.each(vein, (at, dir, n, side) -> ArcaneRuneVeinVisual.write(inscribed, inscribedInk, vein, r, now, at, dir, n, side, count++, linger,
                HOT, VfxParts.lerpColor(PINK, VIOLET, .3f)));
        Vec3 n = vein.normal(), side = ArcaneRuneVeinVisual.side(vein.dir(), n);
        for (int k = 0; k < 2; k++) {
            Vec3 p = vein.pos().add(side.scale(r.nextGaussian() * .3 * vein.width())).add(n.scale(.1 + .4 * r.nextDouble() * vein.height()));
            mote(p, n, r, now, 1.3f);
        }
    }

    @Override
    protected void thrust(Level level, LiveVein vein, VeinCrystals.Crystal c, RandomSource r) {
        if (!c.big()) return;
        long now = ClientCharges.ticks();
        // A wink at its point as it reaches its full height.
        if (!glints.full()) glints.add(c.top(), now + 2, 7 + r.nextInt(3)).size(c.radius() * 2.6f, .03f).roll(r.nextFloat(), 0).color(HOT, PINK).fade(.1f, .3f);
        // Chips knocked off as it breaks out, flung up and out and settling.
        Vec3 foot = c.base().add(c.axis().scale(c.length() * .15f));
        for (int k = 0; k < 2; k++) {
            Vec3 out = c.x().scale(r.nextGaussian()).add(c.y().scale(r.nextGaussian())).normalize();
            chip(foot.add(out.scale(c.radius())), vein.normal().scale(.07 + .04 * r.nextDouble()).add(out.scale(.04)), r, now, 14 + r.nextInt(8), true);
        }
    }

    /**
     * A chip of crystal at {@code at}, moving {@code v}, tumbling as it goes, for {@code life} ticks; floating, or falling
     * back if it {@code falls}. Skipped while the list is full.
     */
    private void chip(Vec3 at, Vec3 v, RandomSource r, long now, int life, boolean falls) {
        if (chips.full()) return;
        float size = .035f + .03f * r.nextFloat();
        chips.add(at, now, life).vel(v).drag(falls ? .88f : .97f).accel(falls ? new Vec3(0, -.004, 0) : Vec3.ZERO).frame(r.nextInt(2)).size(size, size * .6f)
                .roll(r.nextFloat() * 6, (r.nextFloat() - .5f) * .5f).color(PINK, VIOLET).alpha(.95f).fade(.05f, .6f);
    }

    @Override
    protected void standing(Level level, LiveVein vein, RandomSource r) {
        long now = ClientCharges.ticks();
        if (wake != null) wake.prune(now);
        dust.prune(now);
        chips.prune(now);
        glints.prune(now);
        runes.prune(now);
        runeInk.prune(now);
        if (inscribed != null) {
            inscribed.prune(now);
            inscribedInk.prune(now);
        }
        VeinCrystals.Crystal c = any(r);
        if (c != null && c.dissolved(now) < .2f && r.nextFloat() < .7f) {
            Vec3 at = c.base().add(c.axis().scale(c.length() * (.15 + .5 * r.nextDouble())))
                    .add(c.x().scale(r.nextGaussian() * c.radius() * 2)).add(c.y().scale(r.nextGaussian() * c.radius() * 2));
            mote(at, vein.normal(), r, now, 1);
        }
        c = any(r);
        if (c != null && c.big() && c.dissolved(now) < .2f && r.nextInt(4) == 0) {
            // A chip drifting slowly up off a big crystal's flank.
            Vec3 at = c.base().add(c.axis().scale(c.length() * (.2 + .5 * r.nextDouble()))).add(c.x().scale(c.radius() * 1.4));
            chip(at, vein.normal().scale(.012 + .008 * r.nextDouble()).add(c.x().scale(.004)), r, now, 30 + r.nextInt(16), false);
        }
        c = any(r);
        if (c != null && c.big() && c.out(now) > .9f && c.dissolved(now) <= 0 && r.nextInt(3) == 0 && !glints.full()) {
            Vec3 at = c.base().add(c.axis().scale(c.length() * (.4 + .45 * r.nextDouble())))
                    .add(c.x().scale(c.radius() * .8 * (r.nextBoolean() ? 1 : -1)));
            glints.add(at, now, 8 + r.nextInt(6)).size(.1f + .08f * r.nextFloat(), .03f).roll(r.nextFloat(), 0).color(HOT, LILAC).fade(.3f, .45f);
        }
        c = any(r);
        // A rune floating away; skipped while the lists are full.
        if (c != null && c.big() && c.dissolved(now) <= 0 && r.nextInt(14) == 0 && !runes.full() && !runeInk.full()) {
            Vec3 n = vein.normal();
            Vec3 at = c.base().add(c.axis().scale(c.length() * .2)).add(c.x().scale(c.radius() * 2.5));
            Vec3 v = n.scale(.02 + .01 * r.nextDouble()).add(c.x().scale(.006));
            int frame = r.nextInt(9), life = 30 + r.nextInt(12);
            float size = .08f + .03f * r.nextFloat(), roll = (r.nextFloat() - .5f) * .5f;
            runeInk.add(at, now, life).vel(v).drag(.95f).frame(frame).size(size).roll(roll, .01f).color(DEEP).alpha(.5f).fade(.15f, .5f);
            runes.add(at, now, life).vel(v).drag(.95f).frame(frame).size(size * 1.3f, size).roll(roll, .01f).color(HOT, PINK).fade(.15f, .5f);
        }
    }

    /** A mote of stardust drifting up off the surface facing {@code n}, {@code scale} its usual size; skipped while the list is full. */
    private void mote(Vec3 at, Vec3 n, RandomSource r, long now, float scale) {
        if (dust.full()) return;
        Vec3 v = n.scale(.006 + .008 * r.nextDouble()).add(r.nextGaussian() * .003, r.nextGaussian() * .003, r.nextGaussian() * .003);
        dust.add(at, now, 26 + r.nextInt(20)).vel(v).drag(.97f).size((.025f + .015f * r.nextFloat()) * scale, .01f).color(HOT, PINK).fade(.2f, .55f);
    }

    @Override
    protected void stopped(Level level, LiveVein vein, RandomSource r) {
        super.stopped(level, vein, r);
        long now = ClientCharges.ticks();
        Vec3 n = vein.normal(), c = vein.pos().add(n.scale(.4 * vein.height()));
        for (int k = 0; k < 4; k++) {
            Vec3 p = c.add(r.nextGaussian() * .4, r.nextGaussian() * .4, r.nextGaussian() * .4);
            glints.add(p, now + r.nextInt(3), 9 + r.nextInt(4)).size(.22f + .1f * r.nextFloat(), .04f).roll(r.nextFloat(), 0).color(HOT, LILAC).fade(.1f, .3f);
        }
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        super.submit(level, vein, camera, partialTick, pose, out);
        if (crystals.isEmpty() && dust.isEmpty() && glints.isEmpty() && chips.isEmpty()) return;
        double now = ClientCharges.ticks() + (ClientCharges.frozen() ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        // All after the crystals, so the crystals hide what is behind them; in layers, as vanilla draws one order's custom
        // geometry in no set order: the ground's shade, its glow, then the runes and the rest over it, deep copies first.
        // Submitted lowest layer first, as a shader pack draws them in the order they come.
        OrderedSubmitNodeCollector shade = out.order(1), ground = out.order(2), ink = out.order(3), glow = out.order(4);
        Vec3 n = vein.normal();
        Vec3 a = Math.abs(n.y) < .9 ? new Vec3(0, 1, 0).cross(n).normalize() : new Vec3(1, 0, 0), b = n.cross(a);
        boolean near = near(vein, view.cam());
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        if (!crystals.isEmpty()) shade.submitCustomGeometry(pose, GLOW_INK, (p, buf) -> {
            for (VeinCrystals.Crystal c : crystals.crystals()) if (c.big()) foot(p, buf, c, n, a, b, now, 6, .3f, INK);
        });
        ArcaneRuneVeinVisual.band(wake, pose, shade, ground, now, vein.width(), .75f, this::kept, ArcaneLingeringVeinVisual::hue);
        if (!crystals.isEmpty()) ground.submitCustomGeometry(pose, GLOW, (p, buf) -> {
            for (VeinCrystals.Crystal c : crystals.crystals()) if (c.big()) foot(p, buf, c, n, a, b, now, 5, .55f, PINK);
        });
        if (inscribed != null) inscribedInk.submit(pose, ink, RUNES_INK, view, now);
        runeInk.submit(pose, ink, RUNES_INK, view, now);
        if (near) chips.submit(pose, ink, CHIPS, view, now);
        if (inscribed != null) inscribed.submit(pose, glow, RUNES, view, now);
        runes.submit(pose, glow, RUNES, view, now);
        if (near) {
            dust.submit(pose, glow, DOT, view, now);
            glints.submit(pose, glow, GLINT, view, now);
        }
        // Where it stopped on something, a ring of light running out along the surface.
        float hit = vein.ended() && vein.struck() ? (float) (vein.sinceEnd() - 1 + (ClientCharges.frozen() ? 0 : partialTick)) / 10 : 1;
        if (hit >= 0 && hit < 1) ArcaneRuneVeinVisual.halo(glow, pose, vein.pos().add(n.scale(.03)), a, b, Math.max(.6f, vein.width()),
                hit, VfxParts.fade(view.cam(), vein.pos(), .5, 1.5));
        pose.popPose();
    }

    /** Whether the head or any crystal is within {@link ArcaneRuneVeinVisual#FAR} of the camera: past that the small motes are not drawn. */
    private boolean near(LiveVein vein, Vec3 cam) {
        double far = FAR * FAR;
        if (vein.pos().distanceToSqr(cam) < far) return true;
        for (VeinCrystals.Crystal c : crystals.crystals()) if (c.base().distanceToSqr(cam) < far) return true;
        return false;
    }

    /** How strong the band is {@code age} ticks after the head passed: there as long as the crystals laid then, going as they sink. */
    private double kept(double age) {
        return VfxParts.smooth(0, 2, (float) age) * (1 - VfxParts.smooth(linger - GO, linger, (float) age));
    }

    /** White-hot as it is laid, then a steady rose. */
    private static int hue(double age) {
        return VfxParts.lerpColor(HOT, PINK, (float) age / 6);
    }

    /** The glow round the foot of big crystal {@code c}, lying on the surface (spanned by {@code a}, {@code b}), as long as it stands. */
    private static void foot(PoseStack.Pose pose, VertexConsumer buf, VeinCrystals.Crystal c, Vec3 n, Vec3 a, Vec3 b, double now,
            float size, float alpha, int rgb) {
        float k = Mth.clamp(c.out(now), 0, 1) * (1 - c.dissolved(now));
        if (k <= .02f) return;
        Vec3 foot = c.base().add(c.axis().scale(c.length() * .12f)).add(n.scale(.02));
        float breathe = .85f + .15f * Mth.sin((float) (now * .12 + c.seed() * 40));
        VfxParts.flat(pose, buf, foot, a, b, c.radius() * size, c.seed() * 6, VfxParts.argb(alpha * k * breathe, rgb));
    }
}
