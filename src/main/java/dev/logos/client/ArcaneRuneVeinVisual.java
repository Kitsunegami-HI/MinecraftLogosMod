package dev.logos.client;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleToIntFunction;
import java.util.function.DoubleUnaryOperator;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * An arcane vein passing over the ground (see VEIN_VFX.md): a spell written along it as it goes, after Piloto's
 * {@code ElementalSlash_Arcane} (a violet sweep scattering runes and pink glints) and {@code EnchantedGround_Arcane}
 * (runes lying on the ground), in the arcane ray's rose and violet. A seal rides the head flat on the surface, the
 * arcane field's astrolabe turning one way and its star the other, with a ring of runes turning over it as the arcane
 * wrap's turn round the hand. Behind it the ground keeps for a moment a band of mana (the ray's starry ribbon, a ribbon
 * of the arcane projectile's trail flowing down its middle) with runes written into it, white-hot where the head has
 * just passed and cooling to rose and violet; now and then a rune lifts off and floats away, and stardust twinkles over
 * the band. All of it is gone within about two seconds, the oldest first. Where the head stops on something the seal
 * flares and breaks into a ring of runes.
 */
final class ArcaneRuneVeinVisual implements VeinVisual {
    /**
     * The arcane ray's palette (ArcaneRayVisual). Under the glow so it reads on bright ground: DEEP (the arcane charge's
     * deep violet) behind the runes, which also stand against the sky; INK, deeper, the soft shade the band and seal lie on.
     */
    static final int PINK = 0xE668EF, VIOLET = 0xCA38FF, LILAC = 0xE6A0FF, BLUSH = 0xFBB6F2, HOT = 0xF9DCFF, DEEP = 0x8A1AC0, INK = 0x4A0F7A;
    private static final RenderType SEAL = VfxParts.add("arcane_charge/circle_12"), SEAL_INK = VfxParts.blend("arcane_charge/circle_12"),
            STAR = VfxParts.add("arcane_charge/circle_04"), STAR_INK = VfxParts.blend("arcane_charge/circle_04"),
            GLOW = VfxParts.add("arcane/glow"), SHADE = VfxParts.blend("arcane_ray/fuzz"), HALO = VfxParts.add("arcane_impact/halo"),
            RUNES = VfxParts.add("arcane_ray/runes"), RUNES_INK = VfxParts.blend("arcane_ray/runes"),
            DOT = VfxParts.add("arcane_ray/dot"), GLINT = VfxParts.add("arcane_ray/glint");
    private static final RenderType BAND = VfxParts.add("arcane_ray/starry"), THREADS = VfxParts.add("arcane/trail_inner");
    /** Ticks the band and the runes written into it stay behind the head. */
    private static final int KEEP = 40;
    /** Ticks the seal takes to open as the head sets off, and to break up once it has stopped. */
    private static final float OPEN = 4, BREAK = 7;
    /** Runes written into the band, and runes lifting off it, per block crawled. */
    private static final double WRITTEN_PER_BLOCK = 1.3, LOOSE_PER_BLOCK = .6;

    private final VeinWake wake = new VeinWake(KEEP);
    private final VeinWake.Spacer written = new VeinWake.Spacer(WRITTEN_PER_BLOCK), loosed = new VeinWake.Spacer(LOOSE_PER_BLOCK);
    /** Each rune twice: its deep copy under the glow, and the glow. */
    private final VeinMotes runes = new VeinMotes(64).frames(3, 3), runeInk = new VeinMotes(64).frames(3, 3);
    private final VeinMotes dust = new VeinMotes(80), glints = new VeinMotes(16);
    private long born = Long.MIN_VALUE;
    private int count;

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (born == Long.MIN_VALUE) born = now;
        if (!vein.ended()) {
            wake.follow(vein, now);
            written.each(vein, (at, dir, n, side) -> write(vein, r, now, at, dir, n, side, KEEP - 8 + r.nextInt(8), HOT, PINK));
            loosed.each(vein, (at, dir, n, side) -> loose(vein, r, now, at, n, side));
            sparkle(vein, r, now);
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            burst(level, vein, r, now);
        }
        wake.prune(now);
        runes.prune(now);
        runeInk.prune(now);
        dust.prune(now);
        glints.prune(now);
        return !vein.ended() || vein.sinceEnd() <= BREAK || !wake.isEmpty() || !runes.isEmpty() || !dust.isEmpty() || !glints.isEmpty();
    }

    /**
     * A rune written into the band for {@code life} ticks, lying on the surface and reading along the way, a little to
     * one side then the other: {@code from} as it is written, cooling to {@code to}; it goes over its last 12 ticks.
     */
    private void write(LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, int life, int from, int to) {
        write(runes, runeInk, vein, r, now, at, dir, n, side, count++, life, from, to);
    }

    static void write(VeinMotes runes, VeinMotes ink, LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 dir, Vec3 n, Vec3 side, int k,
            int life, int from, int to) {
        float w = vein.width();
        Vec3 p = at.add(side.scale((k % 2 == 0 ? 1 : -1) * w * (.08 + .12 * r.nextDouble()))).add(n.scale(.035));
        int frame = r.nextInt(9);
        float size = w * (.17f + .05f * r.nextFloat()), roll = (r.nextFloat() - .5f) * .5f, out = 1 - Math.min(.5f, 12f / life);
        ink.add(p, now, life).flat(side, dir).frame(frame).size(size).roll(roll, 0).color(DEEP).alpha(.6f).fade(.02f, out);
        runes.add(p, now, life).flat(side, dir).frame(frame).size(size * 1.2f, size).roll(roll, 0).color(from, to).fade(.02f, out);
    }

    /** A rune lifting off the band and floating up and away, facing the camera. */
    private void loose(LiveVein vein, RandomSource r, long now, Vec3 at, Vec3 n, Vec3 side) {
        float w = vein.width();
        Vec3 p = at.add(side.scale((r.nextDouble() - .5) * w * .7)).add(n.scale(.15));
        Vec3 v = n.scale(.03 + .015 * r.nextDouble()).add(side.scale((r.nextDouble() - .5) * .02));
        int frame = r.nextInt(9), life = 24 + r.nextInt(10);
        float size = Math.max(.07f, w * (.09f + .03f * r.nextFloat())), roll = (r.nextFloat() - .5f) * .6f, spin = (r.nextFloat() - .5f) * .03f;
        runeInk.add(p, now, life).vel(v).drag(.93f).frame(frame).size(size).roll(roll, spin).color(DEEP).alpha(.5f).fade(.1f, .45f);
        runes.add(p, now, life).vel(v).drag(.93f).frame(frame).size(size * 1.4f, size).roll(roll, spin).color(HOT, PINK).fade(.1f, .45f);
    }

    /** Stardust twinkling up round the seal as it passes, and now and then a glint over the band just behind it. */
    private void sparkle(LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), dir = vein.dir(), head = vein.pos();
        Vec3 side = side(dir, n);
        float w = vein.width();
        for (int k = 0; k < 2; k++) {
            Vec3 p = head.add(side.scale(r.nextGaussian() * .35 * w)).add(dir.scale(-r.nextDouble() * .6)).add(n.scale(.05 + .4 * r.nextDouble()));
            Vec3 v = n.scale(.008 + .012 * r.nextDouble()).add(r.nextGaussian() * .004, r.nextGaussian() * .004, r.nextGaussian() * .004);
            dust.add(p, now, 16 + r.nextInt(14)).vel(v).drag(.95f).size(.03f + .02f * r.nextFloat(), .012f).color(HOT, BLUSH).fade(.1f, .5f);
        }
        if (r.nextFloat() < .4f) {
            Vec3 p = head.add(dir.scale(-.3 - r.nextDouble() * w)).add(side.scale(r.nextGaussian() * .3 * w)).add(n.scale(.1 + .35 * r.nextDouble()));
            glints.add(p, now, 9 + r.nextInt(5)).size(.14f + .07f * r.nextFloat(), .04f).roll(r.nextFloat() * .8f, 0).color(HOT, LILAC).fade(.15f, .35f);
        }
    }

    /** The head stopped on something: the seal breaks into a ring of runes flung out along the surface, with glints and stardust. */
    private void burst(Level level, LiveVein vein, RandomSource r, long now) {
        Vec3 n = vein.normal(), dir = vein.dir(), c = vein.pos().add(n.scale(.04));
        Vec3 side = side(dir, n);
        float w = Math.max(.6f, vein.width());
        int ring = 8;
        for (int i = 0; i < ring; i++) {
            double th = Math.PI * 2 * (i + .3 * r.nextDouble()) / ring;
            Vec3 out = side.scale(Math.cos(th)).add(dir.scale(Math.sin(th))), across = side.scale(Math.sin(th)).subtract(dir.scale(Math.cos(th)));
            Vec3 p = c.add(out.scale(.3 * w));
            int frame = r.nextInt(9), life = 20 + r.nextInt(6);
            float size = .19f * w;
            runeInk.add(p, now, life).flat(across, out).vel(out.scale(.12)).drag(.84f).frame(frame).size(size, size * 1.3f).color(DEEP).alpha(.55f).fade(.03f, .4f);
            runes.add(p, now, life).flat(across, out).vel(out.scale(.12)).drag(.84f).frame(frame).size(size, size * 1.3f).color(HOT, VIOLET).fade(.03f, .4f);
        }
        for (int k = 0; k < 16; k++) {
            Vec3 v = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian()).normalize().scale(.06 + .06 * r.nextDouble());
            v = v.add(n.scale(Math.abs(v.dot(n)) + .03));
            dust.add(c.add(n.scale(.3)), now, 16 + r.nextInt(12)).vel(v).drag(.88f).size(.04f, .012f).color(HOT, PINK).fade(.05f, .5f);
        }
        for (int k = 0; k < 4; k++) {
            Vec3 p = c.add(n.scale(.3 + .5 * r.nextDouble())).add(side.scale(r.nextGaussian() * .5 * w)).add(dir.scale(r.nextGaussian() * .4 * w));
            glints.add(p, now + r.nextInt(3), 8 + r.nextInt(5)).size(.25f + .1f * r.nextFloat(), .05f).roll(r.nextFloat(), 0).color(HOT, LILAC).fade(.1f, .3f);
        }
        LogosFx.accents(level, Element.ARCANE, vein.pos().add(n.scale(vein.height() / 2)), 8, vein.width() / 2, .06);
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        VfxParts.View view = VfxParts.View.of(camera);
        // In layers, as vanilla draws one order's custom geometry in no set order: the band's shade, the band's glow,
        // then the runes and the seal over it, each a deep copy first and the glow over that.
        SubmitNodeCollector ink = layer(out, 3), glow = layer(out, 4);
        pose.pushPose();
        pose.translate(-camera.pos.x, -camera.pos.y, -camera.pos.z);
        band(wake, pose, layer(out, 1), layer(out, 2), now, vein.width(), 1, ArcaneRuneVeinVisual::fresh, ArcaneRuneVeinVisual::cooling);
        runeInk.submit(pose, ink, RUNES_INK, view, now);
        runes.submit(pose, glow, RUNES, view, now);
        dust.submit(pose, glow, DOT, view, now);
        glints.submit(pose, glow, GLINT, view, now);
        seal(vein, view, now, frozen ? 1 : partialTick, frozen, pose, ink, glow);
        pose.popPose();
    }

    /**
     * The band a head leaves on the surface along {@code wake}, for a vein {@code width} wide: a soft deep violet shade
     * so it reads on bright ground, the arcane ray's starry ribbon of mana glowing over it, and a ribbon of the arcane
     * projectile's trail flowing down its middle, bright at both edges; both ends taper off. {@code strength} is how
     * strong it is, and {@code hue} its colour (RGB), the given number of ticks after the head passed; {@code glare}
     * scales the glow.
     */
    static void band(VeinWake wake, PoseStack pose, SubmitNodeCollector shade, SubmitNodeCollector glow, double now, float width, float glare,
            DoubleUnaryOperator strength, DoubleToIntFunction hue) {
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

    /** How strong the band is {@code age} ticks after the head passed: coming up just behind the seal, gone by {@link #KEEP}. */
    private static double fresh(double age) {
        return VfxParts.smooth(0, 1.5f, (float) age) * (1 - VfxParts.smooth(KEEP * .4f, KEEP, (float) age));
    }

    /** White-hot where the head has just passed, cooling to rose and then violet. */
    private static int cooling(double age) {
        return age < 4 ? VfxParts.lerpColor(HOT, PINK, (float) age / 4) : VfxParts.lerpColor(PINK, VIOLET, (float) (age - 4) / 24);
    }

    /**
     * The seal riding the head flat on the surface: the astrolabe turning one way, the star inside it the other, over a
     * soft violet glow, each on a deep copy of itself, and a ring of runes turning over it. It opens as the head sets
     * off; once it stops the seal swells and goes out, much brighter and wider if it stopped on something.
     */
    private void seal(LiveVein vein, VfxParts.View view, double now, float pt, boolean frozen, PoseStack pose, SubmitNodeCollector ink,
            SubmitNodeCollector glow) {
        if (born == Long.MIN_VALUE) return;
        float open = backOut(Mth.clamp((float) (now - born) / OPEN, 0, 1));
        float broken = vein.ended() ? Mth.clamp((vein.sinceEnd() - 1 + (frozen ? 0 : pt)) / BREAK, 0, 1) : 0;
        if (broken >= 1) return;
        Vec3 n = vein.normal(), along = vein.dir().subtract(n.scale(vein.dir().dot(n)));
        if (along.lengthSqr() < 1e-6) return;
        Vec3 dir = along.normalize(), side = side(dir, n);
        Vec3 at = (vein.ended() ? vein.pos() : vein.at(pt)).add(n.scale(.03));
        float flare = vein.struck() ? 1 : 0;
        float r = (float) Math.max(.6, vein.width()) * 1.1f * open * (1 + (.25f + .6f * flare) * VfxParts.smooth(0, 1, broken));
        float a = (1 - broken * broken) * VfxParts.fade(view.cam(), at, .5, 1.5);
        if (a <= .01f || r <= .01f) return;
        float turn = (float) (now * .07), inner = (float) (-now * .13);
        // A flash of white through the seal as it breaks on something.
        int rim = VfxParts.lerpColor(PINK, HOT, flare * (1 - broken));
        ink.submitCustomGeometry(pose, SHADE, (p, buf) -> VfxParts.flat(p, buf, at, side, dir, r * 1.1f, 0, VfxParts.argb(.4f * a, INK)));
        ink.submitCustomGeometry(pose, SEAL_INK, (p, buf) -> VfxParts.flat(p, buf, at, side, dir, r, turn, VfxParts.argb(.6f * a, INK)));
        ink.submitCustomGeometry(pose, STAR_INK, (p, buf) -> VfxParts.flat(p, buf, at, side, dir, r * .56f, inner, VfxParts.argb(.55f * a, INK)));
        glow.submitCustomGeometry(pose, GLOW, (p, buf) -> VfxParts.flat(p, buf, at.add(n.scale(.01)), side, dir, r * 1.5f, 0,
                VfxParts.argb(.32f * a, VIOLET)));
        glow.submitCustomGeometry(pose, SEAL, (p, buf) -> VfxParts.flat(p, buf, at.add(n.scale(.012)), side, dir, r, turn, VfxParts.argb(a, rim)));
        glow.submitCustomGeometry(pose, STAR, (p, buf) -> VfxParts.flat(p, buf, at.add(n.scale(.014)), side, dir, r * .56f, inner,
                VfxParts.argb(a, HOT)));
        orbit(vein, view, now, at, n, dir, side, r, open, a, pose, ink, glow);
        if (flare > 0 && broken > 0) halo(glow, pose, at.add(n.scale(.016)), side, dir, r, broken, VfxParts.fade(view.cam(), at, .5, 1.5));
    }

    /** A ring of light running out along the surface (spanned by {@code a}, {@code b}) from {@code at}, {@code k} of the way through. */
    static void halo(SubmitNodeCollector glow, PoseStack pose, Vec3 at, Vec3 a, Vec3 b, float r, float k, float alpha) {
        float out = VfxParts.smooth(0, 1, k);
        glow.submitCustomGeometry(pose, HALO, (p, buf) -> VfxParts.flat(p, buf, at, a, b, r * (1 + 2 * out), 0,
                VfxParts.argb(alpha * (1 - out), VfxParts.lerpColor(HOT, PINK, out))));
    }

    /**
     * Runes turning in a ring over the seal on a fine circlet of light, as the arcane wrap's turn round the hand: tipped
     * up toward the way it goes, the far side dimmer, now and then one rewritten as another glyph. They spread with the
     * seal as it breaks.
     */
    private static void orbit(LiveVein vein, VfxParts.View view, double now, Vec3 at, Vec3 n, Vec3 dir, Vec3 side, float r, float open,
            float a, PoseStack pose, SubmitNodeCollector ink, SubmitNodeCollector glow) {
        int count = 5, m = 30;
        float radius = r * .62f, size = (float) Math.max(.6, vein.width()) * .15f * open;
        Vec3 center = at.add(n.scale(Math.max(.7, vein.height()) * .5 * open));
        Vec3 toCam = view.cam().subtract(center).normalize();
        double spin = now * .08;
        Vec3[] p = new Vec3[count];
        float[] alpha = new float[count];
        int[] frame = new int[count];
        for (int i = 0; i < count; i++) {
            double th = spin + Math.PI * 2 * i / count;
            Vec3 off = ring(side, dir, n, th);
            p[i] = center.add(off.scale(radius));
            alpha[i] = a * (.4f + .6f * (float) (off.dot(toCam) * .5 + .5));
            frame[i] = Math.floorMod(i * 4 + (int) Math.floor(now / 24 + i * .37), 9);
        }
        ink.submitCustomGeometry(pose, RUNES_INK, (q, buf) -> {
            for (int i = 0; i < count; i++) glyph(q, buf, view, p[i], size, frame[i], VfxParts.argb(.5f * alpha[i], DEEP));
        });
        glow.submitCustomGeometry(pose, DOT, (q, buf) -> {
            Vec3 last = null;
            for (int j = 0; j <= m; j++) {
                Vec3 off = ring(side, dir, n, spin + Math.PI * 2 * j / m), here = center.add(off.scale(radius));
                if (last != null) VfxParts.streak(q, buf, view, last, here, size * .3f, .5f, 0, .5f, 1,
                        VfxParts.argb(a * .6f * (.35f + .65f * (float) (off.dot(toCam) * .5 + .5)), PINK));
                last = here;
            }
        });
        glow.submitCustomGeometry(pose, RUNES, (q, buf) -> {
            for (int i = 0; i < count; i++) glyph(q, buf, view, p[i], size, frame[i], VfxParts.argb(alpha[i], i % 2 == 0 ? HOT : BLUSH));
        });
    }

    /** A point round the ring over the seal, {@code th} round it: in the surface's plane, tipped up toward the way it goes. */
    private static Vec3 ring(Vec3 side, Vec3 dir, Vec3 n, double th) {
        double c = Math.cos(th), s = Math.sin(th);
        return side.scale(c).add(dir.scale(s * .95)).add(n.scale(s * .3));
    }

    /** A rune of the 3×3 sheet facing the camera. */
    private static void glyph(PoseStack.Pose pose, VertexConsumer buf, VfxParts.View view, Vec3 at, float size,
            int frame, int color) {
        float u0 = frame % 3 / 3f, v0 = frame / 3 / 3f;
        VfxParts.sprite(pose, buf, view, at, size, size, 0, u0, v0, u0 + 1 / 3f, v0 + 1 / 3f, color);
    }

    /** Across the way on the surface facing {@code n}, heading {@code dir}. */
    static Vec3 side(Vec3 dir, Vec3 n) {
        Vec3 side = dir.cross(n);
        return side.lengthSqr() < 1e-6 ? Vec3.ZERO : side.normalize();
    }

    /**
     * Layer {@code n} of {@code out} as a whole collector, so that {@link VeinMotes#submit} (which takes only that) can draw
     * into it: a glow has to draw after the deep layer under it. Under a shader pack {@code out} keeps everything in the
     * order it is submitted, layers included, and is returned as it is. Without one {@code out} is the same every frame,
     * so the layers made for it are kept.
     */
    static SubmitNodeCollector layer(SubmitNodeCollector out, int n) {
        if (out.order(n) == out) return out;
        if (out != layersOf) {
            Arrays.fill(LAYERS, null);
            layersOf = out;
        }
        if (LAYERS[n] == null) LAYERS[n] = (SubmitNodeCollector) Proxy.newProxyInstance(SubmitNodeCollector.class.getClassLoader(),
                new Class<?>[] {SubmitNodeCollector.class}, (proxy, method, args) -> {
                    if (method.getName().equals("order") && args != null && args.length == 1) return out.order((int) args[0]);
                    try {
                        return method.invoke(out.order(n), args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        return LAYERS[n];
    }

    /** The collector {@link #layer} last made layers for, and those layers by number. */
    private static SubmitNodeCollector layersOf;
    private static final SubmitNodeCollector[] LAYERS = new SubmitNodeCollector[5];

    /** Up past 1 and back: the seal snapping open. */
    static float backOut(float t) {
        float k = 1.7f, s = t - 1;
        return 1 + s * s * ((k + 1) * s + k);
    }
}
