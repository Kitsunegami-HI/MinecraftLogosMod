package dev.logos.client;

import static dev.logos.client.SpellInk.*;

import dev.logos.lang.Element;
import net.minecraft.world.phys.Vec3;

/** Element silhouettes shared by the seed of a charge, its flying body and the point of contact. */
final class SpellMotif {
    private SpellMotif() {}

    static void jewel(SpellInk g, Element e, Dye d, Vec3 p, Vec3 axis, double r, double t, double a) {
        if (r <= .001 || a <= .002) return;
        if (ShaderPackOverlay.crowded() || p.distanceToSqr(g.eye) > 44*44) {
            g.glow(p, r*2.2, d.main(), .57*a);
            g.sprite(e == Element.VOID ? ECLIPSE : SHARD, p, r*.66, r, t*.059, tint(d.main(), a));
            if (e != Element.VOID) g.star(p, 1.24*r, .22, d.hot(), a);
            return;
        }
        Vec3 x = side(axis), y = axis.cross(x);
        g.glow(p, r * 3.6, d.main(), .44 * a);
        switch (e) {
            case FIRE -> {
                for (int k = 0; k < 5; k++) {
                    Vec3 u = polar(x, y, k * TAU / 5 + t * .19);
                    Vec3 root = p.add(axis.scale(r * .62));
                    Vec3 tip = p.add(u.scale(r * .91)).subtract(axis.scale(r * (1.1 + .6 * seed(k))));
                    g.quad(PETAL, root.lerp(tip, .5), g.cross(p, tip.subtract(root)).scale(.43 * r),
                            tip.subtract(root).scale(.5), tint(k % 2 == 0 ? d.main() : d.shade(), .96 * a));
                }
                Vec3 plume = g.cross(p, axis).scale(r*1.06);
                g.strip(FLAME,p.add(axis.scale(.47*r)),p.subtract(axis.scale(2.24*r)),plume,
                        plume.scale(.14),tint(d.main(),a),0,t*.23,t*.23+2.41);
                g.sprite(PEARL, p, r*.86, r*.86, t * .07, tint(d.accent(), a));
                g.star(p, r * 2, .48, d.hot(), a);
            }
            case FROST -> {
                // A spear of ice with splayed splinters and a long central bevel.
                for (int i = 0; i < 6; i++) {
                    Vec3 u = polar(x, y, t * .082 + i * TAU / 6);
                    Vec3 tip = p.add(u.scale(r * .94)).subtract(axis.scale(r * .94));
                    Vec3 base = p.add(axis.scale(r * .75));
                    g.quad(SHARD, base.lerp(tip, .5), g.cross(p, tip.subtract(base)).scale(.26 * r),
                            tip.subtract(base).scale(.64), tint(i % 2 == 0 ? d.main() : d.accent(), .92 * a));
                }
                g.quad(SHARD, p, g.cross(p, axis).scale(.58*r), axis.scale(1.95*r), tint(d.hot(), a));
                g.star(p, r * 1.65, .75, d.hot(), a);
            }
            case LIGHTNING -> {
                for (int i = 0; i < 3; i++) {
                    Vec3 u = polar(x, y, t * .14 + i * TAU / 3);
                    fork(g, p.subtract(axis.scale(r)), p.add(axis.scale(r * 1.15)),
                            u, r * 1.2, t, 47 * i, d.accent(), a);
                }
                g.sprite(SHARD, p, r * .58, r * 1.4, -.58, tint(d.hot(), a));
                g.star(p, r * 3.5, -.58, d.hot(), a);
            }
            case VOID -> {
                Vec3 v = polar(g.right, g.up, .34 + .17 * Math.sin(t * .05)).scale(1.86*r);
                Vec3 w = polar(g.right, g.up, .34 + .17 * Math.sin(t * .05) + Math.PI/2).scale(.46*r);
                g.arc(p, v, w, 0, Math.PI, .11*r, tint(d.main(), a), 25);
                g.sprite(ECLIPSE, p, r * 1.31, r * 1.31, 0, tint(d.main(), a));
                g.arc(p, v, w, Math.PI, Math.PI, .088*r, tint(d.hot(), a), 25);
                g.arc(p, v.scale(.87), w.scale(.8), 3.2, 2.83, .06*r, tint(d.accent(), a), 20);
                g.star(p.add(v.scale(.85)), .72*r, 0, d.accent(), a);
            }
            case ARCANE -> {
                g.sprite(SEAL, p, 1.56*r, 1.56*r, .08*t, tint(d.accent(), a));
                for (int i = 0; i < 3; i++) {
                    Vec3 u = polar(x, y, i * Math.PI/3 + .07*t);
                    g.arc(p, u.scale(r), axis.scale(1.24*r), .15*t, TAU, r * .055, tint(d.main(), a), 24);
                }
                g.sprite(SHARD, p, .62*r, 1.12*r, .075*t, tint(d.hot(), a));
                g.star(p, r*1.7, -.07*t, d.hot(), a);
            }
            case LIFE -> flower(g, d, p, g.right, g.up, r * 1.25, t * .07, a);
            case PHYSICAL -> {
                g.quad(SHARD, p, g.cross(p, axis).scale(.36*r), axis.scale(2.15*r), tint(d.hot(), a));
                g.arc(p, x.scale(r), y.scale(r), 0, TAU, .056*r, tint(d.accent(), .91*a), 24);
                g.star(p, 1.75*r, .08, d.hot(), a);
            }
        }
    }

    static void flower(SpellInk g, Dye d, Vec3 at, Vec3 x, Vec3 y, double r, double turn, double a) {
        for (int k = 0; k < 10; k++) {
            double angle = k * TAU / 5 + turn + (k >= 5 ? .63 : 0);
            Vec3 u = polar(x, y, angle).scale(r * (k >= 5 ? .66 : 1));
            Vec3 w = polar(x, y, angle + Math.PI / 2).scale(.235 * r);
            g.quad(PETAL, at.add(u.scale(.56)), w, u.scale(.61), tint(k >= 5 ? d.accent() : d.main(), .89 * a));
        }
        g.glow(at, .81*r, d.accent(), a);
        g.star(at, .84*r, turn, d.hot(), a);
    }

    static void fork(SpellInk g, Vec3 from, Vec3 to, Vec3 bend, double r, double t, int key, int color, double a) {
        Vec3 prev = from;
        int step = (int)Math.floor(t * .53);
        for (int i = 1; i <= 7; i++) {
            double u = i / 7.;
            double offset = Math.sin(Math.PI * u) * (.26 + seed(step + key + 17*i));
            Vec3 p = from.lerp(to, u).add(bend.scale(r * offset));
            g.line(prev, p, .038*r, .032*r, tint(color, a), tint(color, .88*a));
            if (i == 3) g.line(p, p.lerp(to, .4).add(bend.scale(.53*r)), .024*r, 0, tint(color, a), 0);
            prev = p;
        }
    }

    static void mote(SpellInk g, Element e, Vec3 p, double r, double angle, int color) {
        switch (e) {
            case FIRE -> g.sprite(SHARD, p, r * .44, r * 1.75, angle, color);
            case LIFE -> g.sprite(PETAL, p, r * .62, r * 1.35, angle, color);
            case FROST -> g.sprite(SHARD, p, r * .58, r * 1.64, angle, color);
            case ARCANE -> g.sprite(STAR, p, r * 2.2, r * 2.2, angle, color);
            case VOID -> g.sprite(EDGE, p, r, r, angle, color);
            case LIGHTNING, PHYSICAL -> g.sprite(STAR, p, r * .77, r * 2.8, angle, color);
        }
    }
}
