package dev.logos.client;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A void vein passing over the ground (see VEIN_VFX.md): an eye of the void skims along it, a swirl spinning round a
 * small tear onto the stars, after Piloto's {@code BlackHole_Void} and the void slash's dark swirl and violet rings
 * ({@code ElementalSlash_Void}). Behind it the ground tears open: a seam bursts into a slit just behind the eye,
 * showing the void under the ground, then seals itself again within a second and a half, leaving a glowing violet
 * scar with cracks round it that fades a little later. Chunks of the ground torn loose float up over the slit and are
 * drawn back down into it as it seals; pale specks and dark ones are drawn down into the eye and the fresh tear. Where
 * the head stops on something the eye swells and breaks.
 */
final class VoidRiftVeinVisual extends VoidVeinVisual {
    /** Ticks the slit takes to open behind the head, stays fully open, and has sealed by; the scar is gone by {@link #KEEP}. */
    private static final float OPEN = 3, HELD = 7, SEALED = 30;
    private static final int KEEP = 60;
    /** Ticks the eye takes to collapse once the head has stopped. */
    private static final float COLLAPSE = 5;

    /** Chunks of the ground torn loose per block crawled, and the most one head keeps. */
    private static final double SHARDS_PER_BLOCK = 1.4;
    private static final int MAX_SHARDS = 40;

    private final VeinWake.Spacer loose = new VeinWake.Spacer(SHARDS_PER_BLOCK);

    @Override
    protected int keep(LiveVein vein) { return KEEP; }

    @Override
    protected float slit() { return .3f; }

    @Override
    protected void shape(LiveVein vein, double age, float[] out) {
        float t = (float) age;
        out[0] = VfxParts.smooth(0, OPEN, t) * (1 - VfxParts.smooth(HELD, SEALED, t));
        out[1] = 1 - VfxParts.smooth(0, 10, t);
        out[2] = 1 - VfxParts.smooth(SEALED, KEEP - 2, t);
    }

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        Vec3 n = vein.normal();
        if (!vein.ended()) {
            follow(vein, now);
            // Torn loose as the slit opens, drawn back in as it seals.
            loose.each(vein, (at, dir, nn, side) -> loosen(level, vein, r, at, nn, side, now, now + (long) SEALED - 4, MAX_SHARDS));
            // Drawn into where the eye will be when they reach it.
            Vec3 step = vein.pos().subtract(vein.prev());
            for (int k = 0; k < 3; k++) {
                int life = 8 + r.nextInt(6);
                Vec3 into = vein.pos().add(step.scale(life)).add(n.scale(vein.width() * .17));
                Vec3 dir = new Vec3(r.nextGaussian(), r.nextGaussian(), r.nextGaussian());
                if (dir.dot(n) < 0) dir = dir.subtract(n.scale(2 * dir.dot(n)));
                Vec3 from = into.add(dir.normalize().scale(vein.width() * (.6 + .5 * r.nextDouble())));
                drawIn(motes, from, into, now, life).size(vein.width() * (.025f + .02f * r.nextFloat()), .008f).color(PALE, VIOLET)
                        .streak(2f).fade(.15f, .85f);
            }
            // Into the fresh tear a little behind.
            VeinWake.Mark m = behind(now, 2 + r.nextInt(6));
            if (m != null) speck(r, vein, m.at(), m.n(), m.side(), now, vein.height() * .8, vein.width() * .35, r.nextInt(3) == 0);
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            burst(level, vein, r, now);
        }
        boolean left = prune(now);
        return !vein.ended() || left || vein.sinceEnd() <= COLLAPSE + 1;
    }

    /** The mark laid {@code ago} ticks ago, or the oldest if none is that old; null if there are none. */
    private VeinWake.Mark behind(long now, int ago) {
        if (wake == null) return null;
        VeinWake.Mark found = null;
        for (VeinWake.Mark m : wake.marks()) {
            if (now - m.tick() < ago) break;
            found = m;
        }
        return found;
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        Vec3 cam = camera.pos;
        if (vein.pos().distanceTo(cam) > FAR + 32) return;
        VfxParts.View view = VfxParts.View.of(camera);
        Vec3 head = vein.ended() ? null : vein.at(frozen ? 1 : partialTick);
        tear(pose, out, cam, vein, now, head);
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        float since = vein.ended() ? vein.sinceEnd() - 1 + (frozen ? 0 : partialTick) : 0;
        float gone = vein.ended() ? Mth.clamp(since / COLLAPSE, 0, 1) : 0;
        float flare = vein.struck() ? Mth.sin(Mth.PI * Mth.clamp(since / COLLAPSE, 0, 1)) : 0;
        shards(pose, out, cam, now);
        // Stopped on something, it breaks a little short of it rather than in it.
        Vec3 at = head != null ? head : vein.struck() ? vein.pos().subtract(vein.dir().scale(vein.width() * .3)) : vein.pos();
        if (gone < 1) eye(pose, out, view, vein, at, now, 1, gone, flare);
        if (vein.pos().distanceTo(cam) < NEAR) {
            motes.submit(pose, out, MOTE, view, now);
            shades.submit(pose, out, SHADE_MOTE, view, now);
        }
        pose.popPose();
    }
}
