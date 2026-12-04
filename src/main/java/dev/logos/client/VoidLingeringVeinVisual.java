package dev.logos.client;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * A void vein that lingers (see VEIN_VFX.md): not spikes but a fissure. Where the head crawled the ground splits open
 * and stays open, the void showing deep under it (the torn crust glowing violet, the stars falling away below), its
 * lips glowing and cracks running out round it, a low veil of violet light pouring down into it, after Piloto's
 * {@code EnchantedGround_Void} and {@code BlackHole_Void}. Chunks of the ground torn loose by its lips float over it,
 * tumbling slowly, and small round tears onto the void float up out of it and hover there, ringed in light; pale and
 * dark specks are drawn down into it all the while. When its time is up each stretch seals shut, the oldest first,
 * flaring as it closes, what floats over it drawn back down into it first. A smaller eye of the void tears it open
 * at the head.
 */
final class VoidLingeringVeinVisual extends VoidVeinVisual {
    /** Ticks a stretch takes to open behind the head; at most this many ticks, and this share of its time, to seal. */
    private static final float OPEN = 5, SEAL = 14, SEAL_SHARE = .35f;
    /** Ticks the head's eye takes to collapse once it has stopped. */
    private static final float COLLAPSE = 6;
    /**
     * The longest way one head crawls, in blocks: a sweep's whole round at the widest radius (32), a little over 201,
     * and a tenth more for the steps it climbs and drops. What a head keeps of what it lays along its way is enough for
     * all of it, so the whole fissure keeps its chunks and orbs to the end, a 64-block one and a long sweep alike (a
     * ring's heads crawl 64 blocks at most, so they keep no more than that needs).
     */
    private static final double LONGEST = 2 * Math.PI * 32 * 1.1;
    /** Orbs per block crawled, and the most one head keeps. */
    private static final double ORBS_PER_BLOCK = .4;
    private static final int MAX_ORBS = (int) Math.ceil(ORBS_PER_BLOCK * LONGEST);
    /** Chunks of the ground torn loose per block crawled, and the most one head keeps. */
    private static final double SHARDS_PER_BLOCK = .9;
    private static final int MAX_SHARDS = (int) Math.ceil(SHARDS_PER_BLOCK * LONGEST);

    /**
     * A round tear onto the void floating over the fissure: out of the surface (facing {@code n}) at {@code base},
     * {@code size} across, hovering {@code hover} over it; rises from {@code born}, sinks back in by {@code until}.
     */
    private record Orb(Vec3 base, Vec3 n, float size, float hover, float seed, long born, long until) {
        /** How far it has risen and not yet sunk back, 0 to 1. */
        float up(double now) {
            float rise = VfxParts.smooth(0, 9, (float) (now - born));
            // Never an empty or backward span: a short linger sinks it all at once.
            float sink = 1 - VfxParts.smooth(2, Math.max(2 + 1e-3f, Math.min(12, (until - born) * .4f)), (float) (until - now));
            return rise * (1 - sink);
        }

        /** Where it floats at {@code now}, {@code up} of the way risen: bobbing gently over where it came out. */
        Vec3 at(double now, float up) {
            double bob = Math.sin(now * .11 + seed * 6.3) * size * .6;
            return base.add(n.scale((hover + bob) * up + size));
        }
    }

    private final List<Orb> orbs = new ArrayList<>();
    private final VeinWake.Spacer orbSpacer = new VeinWake.Spacer(ORBS_PER_BLOCK), loose = new VeinWake.Spacer(SHARDS_PER_BLOCK);

    @Override
    protected int keep(LiveVein vein) { return Math.max(1, vein.linger()) + 2; }

    /** Kept for the whole linger: a few marks a block, not one a tick, however slowly it crawls. */
    @Override
    protected double spacing() { return .3; }

    @Override
    protected float slit() { return .36f; }

    @Override
    protected float veil(LiveVein vein) { return vein.height() * .55f; }

    @Override
    protected void shape(LiveVein vein, double age, float[] out) {
        float t = (float) age, life = Math.max(1, vein.linger()), seal = Math.min(SEAL, life * SEAL_SHARE);
        out[0] = VfxParts.smooth(0, OPEN, t) * (1 - VfxParts.smooth(life - seal, Math.max(life - seal + 1e-3f, life - 1), t));
        // A flare runs along the lips as they close.
        float zip = VfxParts.smooth(life - seal, life - seal * .5f, t) * (1 - VfxParts.smooth(life - seal * .4f, life, t));
        out[1] = Math.max(1 - VfxParts.smooth(0, 14, t), zip * .85f);
        out[2] = 1 - VfxParts.smooth(life - 4, life, t);
    }

    @Override
    public boolean tick(Level level, LiveVein vein) {
        long now = ClientCharges.ticks();
        RandomSource r = level.getRandom();
        if (!vein.ended()) {
            follow(vein, now);
            long until = now + Math.max(1, vein.linger());
            orbSpacer.each(vein, (at, dir, n, side) -> {
                if (orbs.size() >= MAX_ORBS) return;
                Vec3 base = at.add(side.scale(r.nextGaussian() * vein.width() * .15));
                orbs.add(new Orb(base, n, vein.width() * (.13f + .06f * r.nextFloat()), vein.height() * (.4f + .45f * r.nextFloat()),
                        r.nextFloat(), now + 3, until));
            });
            loose.each(vein, (at, dir, n, side) -> loosen(level, vein, r, at, n, side, now, until - 2, MAX_SHARDS));
        } else if (vein.sinceEnd() == 1 && vein.struck()) {
            burst(level, vein, r, now);
        }
        // Specks drawn down into the open fissure all along it.
        if (wake != null && !wake.isEmpty()) {
            VeinWake.Mark[] all = wake.marks().toArray(VeinWake.Mark[]::new);
            float[] look = new float[3];
            for (int k = 0; k < 4; k++) {
                VeinWake.Mark m = all[r.nextInt(all.length)];
                shape(vein, now - m.tick(), look);
                if (look[0] < .4f) continue;
                speck(r, vein, m.at(), m.n(), m.side(), now, vein.height() * 1.1, vein.width() * .45, k == 0);
            }
        }
        orbs.removeIf(o -> o.until() <= now);
        boolean left = prune(now);
        return !vein.ended() || left || !orbs.isEmpty() || vein.sinceEnd() <= COLLAPSE + 1;
    }

    @Override
    public void submit(Level level, LiveVein vein, CameraRenderState camera, float partialTick, PoseStack pose, SubmitNodeCollector out) {
        boolean frozen = ClientCharges.frozen();
        double now = ClientCharges.ticks() + (frozen ? 0 : partialTick);
        Vec3 cam = camera.pos;
        VfxParts.View view = VfxParts.View.of(camera);
        Vec3 head = vein.ended() ? null : vein.at(frozen ? 1 : partialTick);
        tear(pose, cam, vein, now, head);
        PoseStack world = world(pose, cam);
        float since = vein.ended() ? vein.sinceEnd() - 1 + (frozen ? 0 : partialTick) : 0;
        float gone = vein.ended() ? Mth.clamp(since / COLLAPSE, 0, 1) : 0;
        float flare = vein.struck() ? Mth.sin(Mth.PI * gone) : 0;
        boolean near = vein.pos().distanceTo(cam) < NEAR;
        shards(world, cam, now);
        // Stopped on something, it breaks a little short of it rather than in it.
        Vec3 at = head != null ? head : vein.struck() ? vein.pos().subtract(vein.dir().scale(vein.width() * .25)) : vein.pos();
        if (gone < 1 && vein.pos().distanceTo(cam) < FAR) eye(world, layers, view, vein, at, now, .75f, gone, flare);
        List<Portal> shown = new ArrayList<>(orbs.size());
        for (Orb o : orbs) {
            float up = o.up(now);
            if (up <= .01f || o.base().distanceTo(cam) > NEAR) continue;
            Vec3 c = o.at(now, up);
            shown.add(new Portal(c, o.size() * (.35f + .65f * up), o.seed() * 6 + (float) now * .02f, up * VfxParts.fade(cam, c, .4, 1.2)));
        }
        portals(world, layers, view, shown);
        if (near) {
            layers.add(BODIES, o -> motes.submit(world, o, MOTE, view, now));
            layers.add(BODIES, o -> shades.submit(world, o, SHADE_MOTE, view, now));
        }
        flush(out);
    }
}
