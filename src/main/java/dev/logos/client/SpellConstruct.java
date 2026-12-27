package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import dev.logos.lang.ConstructShape;
import dev.logos.lang.Element;
import dev.logos.runtime.ConstructGeometry;
import net.minecraft.world.phys.Vec3;

/** The actual solid boundary of a construct, with an element-specific material and silhouette trim. */
final class SpellConstruct {
    private final SpellInk g;
    private final Vec3 c, x, y, z;
    private final Element e;
    private final Dye d;
    private final double time, a, back;

    SpellConstruct(SpellInk pen, ConstructGeometry shape, Vec3 at, Element element, double t, boolean oneWay) {
        g = pen;
        c = at;
        x = shape.right;
        y = shape.up;
        z = shape.forward;
        e = element;
        d = Dye.of(e);
        time = t;
        a = ease(t/8.);
        back = oneWay ? a*.29 : a*.75;
    }

    void paint(ConstructGeometry shape, boolean sigil) {
        double thick = shape.cell*.5;
        switch (shape.shape) {
            case DOME -> dome(shape.radius);
            case DISK -> {
                double r = shape.radius;
                Vec3 normal = z.scale(thick);
                int type = sigil ? EMBLEM : DISK;
                g.surface(type, e, c.add(normal), x.scale(r), y.scale(r), time, tint(d.main(), a));
                g.surface(type, e, c.subtract(normal), x.scale(r), y.scale(r), time, tint(d.main(), back));
                hoop(c, x, y, normal, r);
                coronet(c, x, y, r);
            }
            default -> {
                boolean flat = shape.shape == ConstructShape.PLANE;
                Vec3 u = x.scale(shape.width*.5);
                Vec3 v = y.scale(flat ? thick : shape.height*.5);
                Vec3 w = z.scale(shape.shape == ConstructShape.WALL ? thick : shape.depth*.5);
                sides(u, v, w, !flat);
                sides(w, u, v, flat);
                sides(v, w, u, false);
                Vec3 height = flat ? v : w, top = flat ? w : v;
                double edge = Math.min(.042, Math.min(u.length(), top.length())*.047);
                for (int sign = -1; sign <= 1; sign += 2) {
                    Vec3 ori = c.add(height.scale(sign));
                    for (int side = -1; side <= 1; side += 2) {
                        Vec3 corner = ori.add(u.scale(side));
                        edge(corner.subtract(top), corner.add(top), edge, sign);
                        corner = ori.add(top.scale(side));
                        edge(corner.subtract(u), corner.add(u), edge, sign);
                    }
                }
            }
        }
    }

    private void sides(Vec3 u, Vec3 v, Vec3 w, boolean front) {
        for (int sign = -1; sign <= 1; sign += 2) {
            double alpha = front && sign > 0 ? a : back;
            g.surface(PANEL, e, c.add(w.scale(sign)), u, v, time, tint(d.main(), alpha*.85));
        }
    }

    private void edge(Vec3 p, Vec3 q, double w, int sign) {
        double f = sign > 0 ? a : back;
        int color = tint(d.accent(), f*.9);
        g.line(p, q, w, w, color, color);
        Vec3 dir = q.subtract(p);
        int count = Math.clamp((int)(dir.length()*1.25), 2, 14);
        Vec3 across = g.cross(p, dir);
        double size = Math.min(.18, .35*dir.length()/count);
        if (ShaderPackOverlay.crowded() || p.distanceToSqr(g.eye)>1600) return;
        for (int i=0; i<count; i++) {
            double k = (i+.5)/count, flow = frac(.016*time + k);
            Vec3 mid = p.lerp(q, k);
            Vec3 h = dir.normalize().scale(size), v = across.scale(size);
            switch (e) {
                case PHYSICAL -> g.quad(SHARD, mid, h.scale(.65), v.scale(.54), tint(d.hot(), f));
                case FIRE -> {
                    Vec3 tip = mid.add(y.scale(size*(.58+1.34*flow)));
                    g.strip(FLAME, mid, tip, h.scale(.8), Vec3.ZERO, tint(d.main(), f*(1-flow)), 0, k-time*.11,k-time*.11+2);
                }
                case FROST -> g.crystal(mid.subtract(v.scale(.36)),mid.add(v.scale(.61+seed(i))),size*.32,.52,4,k,d.shade(),d.hot(),f*.81);
                case LIGHTNING -> {
                    if (flow < .32) SpellMotif.fork(g,mid.subtract(h),mid.add(h),across,size,time,i,d.accent(),f);
                }
                case VOID -> g.glow(p.lerp(q, flow),size*1.9,d.main(),.41*f);
                case ARCANE -> g.quad(SHARD,mid,h.scale(.49),v,tint(d.accent(),f*(.55+.4*Math.cos(6.28*flow))));
                case LIFE -> g.quad(PETAL,mid.add(v.scale(.44)),h.scale(.49),v.scale(.8+flow*.33),tint(d.main(),f));
            }
        }
    }

    private void hoop(Vec3 at, Vec3 u, Vec3 v, Vec3 halfAxis, double r) {
        Vec3 prev = at.add(u.scale(r));
        for (int i=1; i<=48; i++) {
            Vec3 next = at.add(polar(u,v,i*TAU/48).scale(r));
            g.strip(RIBBON,prev,next,halfAxis,halfAxis,tint(d.main(),a*.61),tint(d.main(),a*.61),i*.19,i*.19+.19);
            prev = next;
        }
    }

    private void coronet(Vec3 at, Vec3 u, Vec3 v, double r) {
        double t = time*.019;
        int n = switch (e) {
            case PHYSICAL -> 4;
            case FIRE -> 12;
            case FROST -> 6;
            case LIGHTNING -> 8;
            case VOID -> 2;
            case ARCANE -> 3;
            case LIFE -> 5;
        };
        for (int i=0; i<n; i++) {
            double angle = i*TAU/n + switch (e) {
                case FIRE, ARCANE -> t;
                case VOID -> -t;
                default -> 0;
            };
            Vec3 axis = polar(u,v,angle), lateral = polar(u,v,angle+Math.PI/2);
            Vec3 atRim = at.add(axis.scale(r));
            switch (e) {
                case PHYSICAL -> g.quad(SHARD,atRim,lateral.scale(.17*r),axis.scale(.083*r),tint(d.accent(),a));
                case FIRE -> g.curve(atRim,atRim.add(axis.scale(.19*r)),atRim.add(lateral.scale(.26*r)),
                        .054*r,0,tint(d.accent(),a),tint(d.shade(),0),9);
                case FROST -> g.crystal(atRim.subtract(axis.scale(.15*r)),atRim.add(axis.scale(.14*r)),.057*r,.46,5,angle,d.shade(),d.hot(),a);
                case LIGHTNING -> {
                    if (i%2 == 0) SpellMotif.fork(g,atRim,at.add(polar(u,v,angle+.78).scale(r)),axis,.16*r,time,i,d.accent(),a);
                }
                case VOID -> g.arc(at,u.scale(1.03*r),v.scale(1.03*r),angle,2.48,.045*r,tint(d.accent(),a),32);
                case ARCANE -> g.star(atRim,.21*r,t,d.hot(),a);
                case LIFE -> g.quad(PETAL,atRim,lateral.scale(.087*r),axis.scale(.18*r),tint(d.accent(),a));
            }
        }
    }

    private Vec3 hemisphere(double u, double v, double r) {
        double altitude = v*Math.PI*.5;
        return c.add(polar(x,z,u*TAU).scale(Math.cos(altitude)*r)).add(y.scale(Math.sin(altitude)*r));
    }

    private void dome(double r) {
        double alpha = g.eye.distanceToSqr(c)<r*r ? back : a;
        int n = ShaderPackOverlay.crowded() || c.distanceToSqr(g.eye)>1600 ? 16 : 40;
        int rings = n/4;
        for (int j=0;j<rings;j++) {
            double lo = (double)j/rings, hi = (double)(j+1)/rings;
            Vec3 lower = hemisphere(0,lo,r), upper = hemisphere(0,hi,r);
            for (int i=1;i<=n;i++) {
                double k = (double)i/n;
                Vec3 next = hemisphere(k,lo,r), above = hemisphere(k,hi,r);
                g.patch(VAULT,e,lower,next,above,upper,2.*(i-1)/n-1,2*lo-1,2*k-1,2*hi-1,time,tint(d.main(),alpha));
                lower=next;
                upper=above;
            }
        }
        g.arc(c,x.scale(r),z.scale(r),0,TAU,.023*r,tint(d.accent(),a),n);
        coronet(c,x,z,r);
        for (int i=0;i<6;i++) {
            Vec3 rib = polar(x,z,i*TAU/6).scale(r);
            g.arc(c,rib,y.scale(r),0,Math.PI*.5,.018*r,tint(d.hot(),alpha*.7),20);
        }
    }
}
