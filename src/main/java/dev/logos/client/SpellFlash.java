package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.List;

import com.lowdragmc.photon.client.gameobject.emitter.particle.ParticleEmitter;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.lang.Element;
import dev.logos.lang.Shade;
import dev.logos.net.FxPayload;
import dev.logos.net.FxPayload.Kind;
import dev.logos.runtime.Vfx.Burst;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Short-lived contact, effect and invocation choreography. No emitters are started by the frame loop. */
record SpellFlash(Kind kind, Burst action, Element element, Dye dye, Vec3 point, Vec3 normal,
                  double size, long born, int life, int seed, SpellFan fan) {
    private static final ArrayDeque<SpellFlash> LIVE = new ArrayDeque<>();
    private static WeakReference<Level> world = new WeakReference<>(null);
    static final int CAP = 128;

    static void tick(Level level) {
        if (level == null && LIVE.isEmpty()) return;
        if (level == null || world.get() != level) {
            LIVE.clear();
            world = new WeakReference<>(level);
        } else {
            long now = level.getGameTime();
            LIVE.removeIf(f -> now < f.born || now - f.born >= f.life);
        }
    }

    static boolean any() { return !LIVE.isEmpty(); }

    /** Called only after admission by FxBudget. The outward normal points back towards the source. */
    static void add(Level level, FxPayload packet, Element el, Vec3 p) {
        if (world.get() != level) tick(level);
        Kind kind = packet.kindEnum();
        Burst action = kind == Kind.BURST ? Burst.values()[Math.floorMod(packet.variant(), Burst.values().length)] : Burst.GENERIC;
        Vec3 n = new Vec3(packet.ax(), packet.ay(), packet.az());
        double size = Math.clamp(packet.size(), .6, 2.1);
        boolean directed = n.lengthSqr() > 1e-6;
        if (kind == Kind.BURST && directed) {
            n = n.normalize().scale(-1);
            p = p.add(n.scale(.3 + .45*size));
        } else if (kind == Kind.PROJECTILE_IMPACT) {
            n = directed ? n.normalize() : UP;
            p = p.add(n.scale(.035));
            size = Math.clamp(packet.size()/.3, .65, 1.45);
        } else n = UP;
        int life = switch (kind) {
            case CAST -> 19;
            case EXECUTE -> 32;
            case MARK -> 29;
            case PROJECTILE_IMPACT -> 22;
            default -> action == Burst.DAMAGE || action == Burst.FORCE ? 16 : 26;
        };
        SpellFan fan = null;
        if (kind == Kind.CAST && packet.variant() > 0) {
            fan = new SpellFan(packet);
            var caster = packet.look() < 0 ? null : level.getEntity(packet.look());
            if (caster != null) p = CastPoints.of(caster, 1);
        }
        Dye d = Dye.of(el, kind == Kind.CAST && fan == null ? Shade.of(packet.look(), el) : null);
        if (LIVE.size() == CAP) LIVE.removeFirst();
        long time = level.getGameTime();
        LIVE.addLast(new SpellFlash(kind, action, el, d, p, n, size, time, life, (int)time + LIVE.size()*37, fan));
    }

    /** Freely travelling sparks linger after the oriented contact geometry has gone. */
    static List<ParticleEmitter> sparks(Element element, boolean collision) {
        return List.of(FxLayers.layer(element, false, 0, collision ? 9 : 5, FxLayers.size(.025f,.065f),
                FxLayers.range(.025f, collision ? .156f : .08f), FxLayers.range(7,16), FxLayers.sphere(.13f)));
    }

    static void submit(Level level, CameraRenderState cam, float pt, PoseStack pose, SubmitNodeCollector out) {
        if (!any() || world.get() != level) return;
        double now = level.getGameTime() + pt;
        for (SpellFlash f : LIVE) {
            double age = now - f.born;
            if (age >= f.life || age < 0 || f.point.distanceToSqr(cam.pos) > 96*96) continue;
            draw(cam, pose, out, g -> f.paint(g, age));
        }
    }

    private void paint(SpellInk g, double t) {
        if (fan != null) {
            fan.paint(g, element, dye, point, t);
            return;
        }
        double k = t/life, fade = 1 - ease(k), rise = 1 - Math.pow(1-k, 4);
        double a = fade * ease((point.distanceTo(g.eye)-.32)/1.24);
        double r = size * rise;
        if (a <= .003) return;
        if (kind == Kind.CAST) {
            double radius = .4 + .69 * rise;
            g.quad(SEAL, point, polar(X,Z,k).scale(radius), polar(X,Z,k+Math.PI/2).scale(radius), tint(dye.main(), a));
            g.arc(point,X.scale(radius),Z.scale(radius),-k,5.63,.016,tint(dye.hot(),a),50);
            for (int i = 0; i < 9; i++) {
                Vec3 root = point.add(polar(X,Z,i*TAU/9).scale(.82*radius));
                g.line(root, root.add(0, rise*(.18 + SpellInk.seed(i+seed)*.58), 0), .032, 0, tint(dye.main(),.87*a),0);
            }
        } else if (kind == Kind.EXECUTE) {
            double s = Math.sin(k * Math.PI);
            SpellMotif.jewel(g,element,dye,point,UP,.75*s*s,t,a);
            for (int i=0;i<4;i++) {
                double l = 1.55*(1-k);
                g.arc(point, polar(X,Z,i*.81).scale(l),UP.scale(l*1.2),t*.24+i,5.68,.048*s,tint(dye.accent(),a),32);
            }
            g.star(point,2.6*s,.3,dye.hot(),ease((k-.4)*4)*fade);
        } else if (kind == Kind.MARK) {
            Vec3 p = point.add(0, .67*rise, 0);
            g.sprite(SEAL,p,.43,.43,k*2,tint(dye.accent(),a));
            g.sprite(SHARD,p,.104,.29,0,tint(dye.hot(),a));
            g.glow(p,.77,dye.main(),a*.45);
        } else if (kind == Kind.PROJECTILE_IMPACT || action == Burst.DAMAGE || action == Burst.GENERIC) {
            hit(g,t,k,r,a);
        } else if (action == Burst.FORCE) {
            for (int i=0;i<3;i++) {
                double q = unit(k*1.55-i*.16);
                Vec3 p = point.subtract(normal.scale(q*size*1.43));
                Vec3 x = side(normal).scale((.19+q*.62)*size);
                g.arc(p,x,normal.cross(x),0,TAU,.04,tint(dye.hot(),a*Math.sin(q*Math.PI)),42);
            }
        } else if (action == Burst.HEAL || action == Burst.WARD) {
            boolean heal = action == Burst.HEAL;
            Vec3 p = point.add(0, .61*k, 0);
            if (heal) SpellMotif.flower(g,dye,p,g.right,g.up,.56*r,t*.046,a);
            else g.sprite(SEAL,p,r,r,-.06*t,tint(0xffedbe,a));
            for (int i=0;i<3;i++) {
                double angle = i*TAU/3 + t*.149;
                Vec3 x = polar(X,Z,angle).scale(.7*r);
                Vec3 y = polar(X,Z,angle+Math.PI/2).scale(.66*r).add(0,.86*r,0);
                g.arc(p,x,y,-1.49,3.22,.036,tint(heal ? dye.main() : 0xffedbe,a),20);
                g.star(p.add(x),.19,angle,dye.hot(),a);
            }
        } else {
            int hue = switch (action) {
                case POTION_BENEFICIAL -> 0xff90be;
                case POTION_HARMFUL -> 0x97df45;
                default -> 0x85c9ff;
            };
            for (int i=0;i<12;i++) {
                Vec3 p = point.add(polar(X,Z,i*2.4+t*.041).scale(.61*r*SpellInk.seed(i+2)))
                        .add(0,r*(SpellInk.seed(i+7)-.6)+k*.74,0);
                g.sprite(SMOKE,p,.43*r,.67*r,i+t*.024,tint(hue,a*.56));
                g.sprite(EDGE,p,.079*r,.079*r,0,tint(hue,a*.84));
            }
        }
    }

    private void hit(SpellInk g, double t, double k, double r, double a) {
        boolean impact = kind == Kind.PROJECTILE_IMPACT;
        Vec3 x = side(normal), y = normal.cross(x);
        double flash = a * (1 - ease(t / (impact ? 10 : 8)));
        double scale = size*(impact ? 1 : .77);
        g.glow(point, scale*1.35,dye.main(),flash*.83);
        g.star(point, scale*1.72, seed*.63,dye.hot(),flash);
        if (impact) {
            switch (element) {
                case PHYSICAL -> {
                    for (int j=0;j<3;j++) {
                        double wave = r*(1.17-j*.17);
                        g.arc(point.add(normal.scale(.14*j*r)),x.scale(wave),y.scale(wave),0,TAU,
                                .021*size,tint(dye.accent(),a*(1-j*.24)),48);
                    }
                }
                case FIRE -> {
                    for(int j=0;j<11;j++) {
                        Vec3 u=polar(x,y,TAU*j/11+.11*t);
                        Vec3 tip=point.add(u.scale(r)).add(normal.scale(size*(.19+.48*SpellInk.seed(j))));
                        g.strip(FLAME,point.lerp(tip,.28),tip,normal.cross(u).scale(.25*r),Vec3.ZERO,
                                tint(dye.accent(),a),0,j-.28*t,j+2-.28*t);
                    }
                }
                case FROST -> {
                    for(int j=0;j<13;j++) {
                        Vec3 dir=polar(x,y,j*2.4).add(normal.scale(SpellInk.seed(j)*.83));
                        g.crystal(point.add(dir.scale(r*.34)),point.add(dir.scale(r*(.71+.46*SpellInk.seed(j+4)))),
                                .087*size*a,.28,4,j+t*.09,dye.main(),dye.hot(),a);
                    }
                }
                case LIGHTNING -> {
                    for(int j=0;j<5;j++) {
                        Vec3 u=polar(x,y,j*TAU/5);
                        SpellMotif.fork(g,point,point.add(u.scale(1.34*r)),u.cross(normal),.39*size,t,j,dye.accent(),a);
                    }
                }
                case VOID -> {
                    double radius=size*(1-k);
                    g.sprite(ECLIPSE,point,radius*.64,radius*.64,0,tint(dye.main(),a));
                    for (int j=0;j<4;j++) {
                        Vec3 u=polar(x,y,j*TAU/4-.14*t);
                        Vec3 edge=point.add(u.scale(radius));
                        g.curve(edge,edge.add(normal.cross(u).scale(.78*radius)),point,.012,.08*a,
                                tint(dye.accent(),a),tint(dye.main(),a),16);
                    }
                }
                case ARCANE -> {
                    for(int i=0;i<3;i++) {
                        Vec3 u=polar(x,y,t*.067+i*TAU/3);
                        Vec3 v=polar(x,y,t*.067+(i+1)*TAU/3);
                        for (int j=-1;j<=1;j+=2)
                            g.line(point.add(u.scale(j*r)),point.add(v.scale(j*r)),.032,.007,tint(dye.main(),a),tint(dye.accent(),a));
                    }
                }
                case LIFE -> {
                    for(int i=0;i<13;i++) {
                        Vec3 u=polar(x,y,i*2.4);
                        Vec3 end=point.add(u.scale(r*(.63+.44*SpellInk.seed(i)))).add(normal.scale(.3*r));
                        g.curve(point,point.add(normal.scale(r)),end,.037*a,.006,tint(dye.main(),a),tint(dye.accent(),a),9);
                        g.quad(PETAL,end,normal.cross(u).scale(.081*size*a),u.scale(.19*size*a),tint(i%2==1?0xff95ae:dye.accent(),a));
                    }
                }
            }
        } else {
            cut(g,t,r,a);
        }
        int count = impact ? 27 : 18;
        for (int i=0;i<count;i++) {
            double f = SpellInk.seed(seed+i), speed = (.45 + .95*f) * (impact ? 1 : .78);
            Vec3 axis = polar(x, y, i * 2.4 + seed).add(normal.scale(.24 + SpellInk.seed(i+5)*.9));
            Vec3 p = point.add(axis.scale(r * speed)).add(0, (element==Element.FIRE ? .45 : -.42)*k*k, 0);
            int rgb = i%4 == 0 ? dye.hot() : i%3 == 0 ? dye.accent() : dye.main();
            double alpha = a * (1 - ease((k - f*.42)*1.82));
            if (element == Element.LIGHTNING && i%4 == 0)
                SpellMotif.fork(g,point,p,x,.41*scale,t,seed+i,rgb,alpha);
            else if (i%2 == 1) {
                double length = element == Element.FROST ? .61 : .39;
                g.line(p.subtract(axis.scale(length*scale*a)),p,.009,.049*scale*a,tint(rgb,.09*alpha),tint(rgb,alpha));
            }
            SpellMotif.mote(g,element,p,(.032+.093*f)*scale*a,seed+i+k,tint(rgb,alpha));
        }
    }

    private void cut(SpellInk g, double t, double r, double a) {
        double roll = seed*.71;
        Vec3 x = polar(g.right,g.up,roll), y = polar(g.right,g.up,roll + Math.PI/2);
        switch (element) {
            case FIRE -> {
                for (int i=0;i<3;i++) {
                    double angle = i*2.09 + t*.193;
                    Vec3 prev = point;
                    for (int j=1;j<=22;j++) {
                        double f = j/22.;
                        Vec3 p = point.add(polar(x,y,angle+f*3.1).scale(r*f*1.25));
                        int c = tint(mix(dye.hot(),dye.main(),f),a);
                        g.line(prev,p,.137*size*a*(1-f),.133*size*a*(1-f),c,c);
                        prev = p;
                    }
                }
            }
            case FROST -> {
                for (int i=0;i<6;i++) {
                    Vec3 u = polar(g.right,g.up,i*TAU/6 + .17);
                    g.quad(SHARD,point.add(u.scale(.67*r)),u.scale(.45*r),polar(g.right,g.up,i*TAU/6+1.74).scale(.09*size*a),
                            tint(i%2==0 ? dye.hot() : dye.main(),a));
                }
            }
            case LIGHTNING -> {
                for (int i=0;i<5;i++) SpellMotif.fork(g,point,point.add(polar(x,y,i*TAU/5).scale(r*1.23)),x,.32*r,t,i,dye.accent(),a);
            }
            case VOID -> {
                g.sprite(ECLIPSE,point,.56*size*a,.56*size*a,roll,tint(dye.main(),a));
                g.arc(point,x.scale(r*1.44),y.scale(r*.26),t*.13,5.2,.048*size,tint(dye.accent(),a),43);
            }
            case LIFE -> SpellMotif.flower(g,dye,point,x,y,r*.66,t*.08,a);
            case ARCANE -> g.sprite(SEAL,point,r,r,t*.09,tint(dye.accent(),a));
            case PHYSICAL -> {
                g.sprite(STAR,point,r*1.94,r*.73,roll,tint(dye.hot(),a));
                for (int i=0;i<2;i++) g.arc(point,x.scale(r*1.34),y.scale(.43*r),i*Math.PI+t*.13,
                        2.82,.062*size*a,tint(dye.hot(),a),24);
            }
        }
    }
}
