package dev.logos.client;

import static dev.logos.client.SpellInk.*;

import dev.logos.lang.Element;
import net.minecraft.world.phys.Vec3;

/** Larger forms and enchantments. All dimensions are in the caller's coordinates, including a blade's model space. */
final class SpellForms {
    private SpellForms() {}

    static void sigil(SpellInk g, Vec3 p, Vec3 x, Vec3 y, double r, double spin, Dye d, double a) {
        Vec3 u = polar(x,y,spin).scale(r), v = polar(x,y,spin + Math.PI/2).scale(r);
        g.quad(MIST,p,u,v,tint(d.shade(),.39*a));
        g.quad(SEAL,p,u,v,tint(d.main(),a));
        g.quad(SEAL,p,polar(x,y,-spin*1.8).scale(.51*r),polar(x,y,Math.PI/2-spin*1.8).scale(.51*r),
                tint(d.accent(),a*.89));
        g.arc(p,u,v,0,TAU,.008*r,tint(d.hot(),a),88);
        for (int i=0;i<6;i++) {
            double angle = i * TAU/6;
            Vec3 at = p.add(polar(u,v, angle).scale(.84));
            g.star(at,.12*r,angle+spin,d.hot(),a);
            g.glow(at,.26*r,d.main(),.46*a);
        }
    }

    static void ward(SpellInk g, Vec3 c, double rx, double ry, double t, double a) {
        double angle = .029*t;
        for (int i=0;i<6;i++) {
            Vec3 u = polar(X,Z,angle+i*TAU/6).scale(rx);
            Vec3 v = UP.scale(ry);
            g.arc(c,u,v,-1.44,2.88,.013*rx,tint(0xb7ddff,a*.59),31);
            Vec3 p = c.add(u);
            Vec3 edge = polar(X,Z,angle+i*TAU/6+Math.PI/2);
            g.quad(SHARD,p,edge.scale(.064*rx),UP.scale(.134*ry),tint(0xffda8a,.93*a));
            g.star(p,.21*rx,0,0xfff8df,a);
        }
        for (int sign=-1;sign<=1;sign+=2) {
            double h = .38+.12*Math.cos(t*.075);
            double w = Math.sqrt(1-h*h)*rx;
            g.arc(c.add(0,ry*h*sign,0),X.scale(w),Z.scale(w),angle*sign,5.71,.024*rx,tint(0xffdbaa,.8*a),48);
        }
    }

    static void inlay(SpellInk g, ItemSurface surface, Element element, float hue, double t) {
        Dye d = Dye.of(element);
        Vec3 c = new Vec3(surface.center), axis = new Vec3(surface.axis);
        Vec3 u = new Vec3(surface.across), v = new Vec3(surface.out);
        double length = surface.half;
        if (length < .01) return;
        double r = Math.min(surface.radius*1.33, length*.52);
        int color = VfxParts.hue(d.main(),hue), highlight = VfxParts.hue(d.accent(),hue);
        for (int i=0;i<2;i++) {
            double a = t*.063 + i*Math.PI;
            Vec3 last = c.subtract(axis.scale(length*.6));
            for (int j=1;j<=24;j++) {
                double k = j/24.;
                Vec3 p = c.add(axis.scale(length*(1.61*k-.6)))
                        .add(polar(u,v,a+k*7.2).scale(r*(.51+.74*Math.sin(k*Math.PI))));
                double fade = Math.sin(k*Math.PI);
                g.line(last,p,length*.015,length*.012,tint(color,.79*fade),tint(highlight,.76*fade));
                if (j%7 == 0) SpellMotif.mote(g,element,p,length*.05,a+j,tint(highlight,.83*fade));
                last = p;
            }
            g.arc(c.add(axis.scale(length*.48)),u.scale(1.18*r),v.scale(1.18*r),
                    a,2.8,.014*length,tint(highlight,.74),16);
        }
    }

    static void pillar(SpellInk g, Vec3 base, double r, double top, double t, double narrow, double a) {
        if (top < .02) return;
        double width = r * (1-.982*narrow);
        double near = ease((base.subtract(g.eye).horizontalDistance()/r-.28)/1.46);
        double strength = a * (.23 + .77 * near);
        Dye d = new Dye(0xfff6dc,0xffc451,0x9c4019,0xffefd3);
        double scale = r * 2.65 * ease(t/7);
        sigil(g,base.add(0,.052,0),X,Z,scale,t*.023,d,a*(1-narrow));
        Vec3 line = g.cross(base,UP);
        Vec3 end = base.add(0,top,0);
        g.line(base,end,width*1.08,width*.36,tint(d.main(),strength),tint(d.hot(),.21*strength));
        g.line(base,end,width*.46,width*.18,tint(d.hot(),strength),tint(d.hot(),.52*strength));
        for (int j=0;j<12;j++) {
            double angle = j*TAU/12 + .023*t;
            Vec3 offset = polar(X,Z,angle).scale(width*(.37+seed(j+7)*.66));
            Vec3 p = base.add(offset);
            double h = Math.min(top, r*(5.3+seed(j+87)*11));
            Vec3 q = p.add(0,h,0);
            g.strip(LACE,p,q,line.scale(.16*width),line.scale(.023*width),tint(d.main(),.8*strength),0,-t*.31,h/r-t*.31);
            g.line(p,q,width*.045,width*.008,tint(d.hot(),strength),tint(d.main(),.12*strength));
            g.star(q,.37*width,.07,d.accent(),strength);
        }
        for (int i=0;i<6;i++) {
            double k = frac((i+.047*t)/6.);
            Vec3 c = base.add(0,k*top*.52,0);
            double size = width*(1.63+.26*Math.cos(k*18));
            sigil(g,c,X,Z,size,t*.024*(i%2==0 ? 1 : -1),d,strength*(1-k));
        }
    }

    static void tornado(SpellInk g, Vec3 base, double scale, double t, float hue, double rise, double gone) {
        int cool = VfxParts.hue(0x66aaff,hue), hot = VfxParts.hue(0xff637c,hue);
        int white = VfxParts.hue(0xe1e7ff,hue);
        double a = (1-gone) * rise;
        Vec3 root = base.add(0,.053+gone*3*scale,0);
        Vec3 sky = root.add(0,11.8*scale*rise,0);
        g.line(root,sky,scale*.67,scale*.44,tint(hot,.97*a),tint(cool,.24*a));
        for (int i=0;i<5;i++) {
            double size = scale*rise*(1.47+i*.49);
            g.arc(root,X.scale(size),Z.scale(size),i*2.4+t*.23,4.82,.068*scale,tint(i%2==0?cool:white,.91*a),62);
        }
        // Continuous ribbons become wider and slower as they spiral out of the throat.
        int steps = g.eye.distanceToSqr(base) > 42*42 ? 52 : 106;
        for (int j=0;j<16;j++) {
            double spin = j*2.4 + t*(.17 + .068*seed(j+31));
            boolean inner = j < 5;
            Vec3 prev = root, w = Vec3.ZERO;
            int before = 0;
            double flow = -.18*t;
            for (int i=0;i<=steps;i++) {
                double k = (double)i/steps;
                double theta = spin - k*(23 - k*6);
                double radius = (inner ? .54 : 1.16+seed(j)*.71) * (1.26 - .65*Math.sin(k*3.8) + k*k*.29);
                double h = 11.8 * k * rise;
                Vec3 center = root.add(.38*Math.sin(k*6+t*.094)*k*scale, h*scale, .31*k*scale);
                Vec3 p = center.add(polar(X,Z,theta).scale(radius*scale*rise));
                double flare = Math.sin(k*Math.PI);
                Vec3 edge = UP.scale((inner ? .95 : .19+.58*seed(j+7))*scale*flare);
                int rgb = inner ? hot : j%4==0 ? white : cool;
                int color = tint(rgb, a * (.43+.42*flare) * (1-ease((k-.66)/.34)));
                if (i>0) g.strip(inner ? THREAD : LACE,prev,p,w,edge,before,color,flow+(i-1)*.09,flow+i*.09);
                if (!inner && i>0 && j%2==0) {
                    g.line(prev.add(w),p.add(edge),.026*scale,.025*scale,before,color);
                    if (i%23==0) g.star(p,.17*scale,theta,white,a*flare);
                }
                prev = p;
                w = edge;
                before = color;
            }
        }
    }
}
