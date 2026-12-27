package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import dev.logos.lang.Element;
import dev.logos.runtime.Vfx;
import net.minecraft.world.phys.Vec3;

/** A ray has no travelling head. Every point on the line strikes in the same frame, then breaks apart. */
final class RayStrike {
    private final SpellInk g;
    private final Vec3 from, to, axis, x, y, side;
    private final Dye d;
    private final double length, t, a, scale, near;
    private final int steps;
    private final boolean hit;

    RayStrike(SpellInk g, Element e, Vec3 from, Vec3 to, Vfx.RayEnd end, double t, double a) {
        this.g=g;
        this.from=from;
        this.to=to;
        this.t=t;
        this.a=a;
        d=Dye.of(e);
        length=from.distanceTo(to);
        axis=to.subtract(from).normalize();
        x=side(axis);
        y=axis.cross(x);
        side=g.cross(from,axis);
        near=.08+.92*ease((g.eye.distanceTo(from)-.44)/2.);
        scale=Math.min(1.,length*.49)*(end==Vfx.RayEnd.LINK ? .37 : 1.);
        steps=Math.clamp((int)(length*3.4),6,ShaderPackOverlay.crowded()?13:90);
        hit=end==Vfx.RayEnd.BLOCK || end==Vfx.RayEnd.CREATURE;
    }

    private Vec3 along(double k) { return from.lerp(to,k); }
    private Vec3 radial(double angle) { return polar(x,y,angle); }
    private double open(double k) { return scale*(near+(1-near)*ease(k*length/2)); }

    void draw(Element e) {
        switch(e) {
            case PHYSICAL -> sonic();
            case FIRE -> flashover();
            case FROST -> fracture();
            case LIGHTNING -> returnStroke();
            case VOID -> slit();
            case ARCANE -> cipher();
            case LIFE -> petals();
        }
        if (hit) {
            double fade=a*ease((to.distanceTo(g.eye)-.25)/1.25);
            Vec3 p=to.subtract(axis.scale(.081));
            g.glow(p,.91*scale,d.main(),.38*fade);
            g.star(p,(.94+.43*a)*scale,.58,d.hot(),fade);
            for(int i=0;i<9;i++) {
                Vec3 slope=radial(i*2.4).subtract(axis.scale(.29));
                g.line(p.add(slope.scale(.071*t)),p.add(slope.scale((.16+t*.146)*seed(i+3))),
                        .027*a,0,tint(d.accent(),fade),0);
            }
        }
    }

    private void sonic() {
        double w=scale*(.018+.035*a);
        g.line(from,to,w*near,w,tint(d.hot(),a),tint(d.hot(),a));
        g.star(from,1.31*near*scale,.04,d.hot(),a);
        for(int i=0;i<Math.max(1,steps/6);i++) {
            double k=(i+.5)/Math.max(1,steps/6);
            Vec3 p=along(k);
            double r=open(k)*(.15+.24*t)*(.48+.35*seed(i+1));
            Vec3 u=x.scale(r), v=y.scale(r);
            g.arc(p,u,v,0,TAU,.024*scale,tint(d.hot(),a*.69),30);
            for(int j=0;j<9;j++) {
                Vec3 q=p.add(radial(j*TAU/9).scale(r));
                g.line(q,p.add(axis.scale(r*1.14)),.025*scale,0,tint(d.accent(),.51*a),0);
            }
        }
    }

    private void flashover() {
        g.line(from,to,.061*near*scale,.107*scale,tint(d.hot(),a),tint(d.accent(),a));
        Vec3 rise=UP.subtract(axis.scale(axis.y));
        rise=rise.lengthSqr()<.08 ? side : rise.normalize();
        for(int i=0;i<steps;i++) {
            double k=(i+.5)/steps, rand=seed(i+17);
            Vec3 p=along(k);
            double size=open(k)*(.48+.76*rand)*(.61+.51*Math.sin(t*.51+i));
            Vec3 u=rise.add(radial(i*2.4).scale(.57));
            Vec3 tip=p.add(u.scale(size)).add(axis.scale(size*.51));
            Vec3 w=axis.scale(.317*open(k));
            g.strip(FLAME,p.subtract(u.scale(.07)),tip,w,Vec3.ZERO,tint(d.accent(),a),tint(d.shade(),0),i-t*.29,i+1.86-t*.29);
            g.curve(p,tip.subtract(axis.scale(.4*size)),tip,.048*size,0,tint(d.hot(),.78*a),0,7);
            if(i%3==0) g.glow(p,.69*size,d.main(),.57*a);
        }
    }

    private void fracture() {
        g.line(from,to,.052*near*scale,.046*scale,tint(d.hot(),a),tint(d.hot(),a));
        for(int i=0;i<steps;i++) {
            double k=(i+.5)/steps;
            Vec3 p=along(k), u=radial(i*2.4);
            double w=open(k)*(.36+.64*seed(i+3));
            Vec3 dir=u.add(axis.scale(.36));
            Vec3 root=p.add(u.scale(w*(1-a)*.44));
            Vec3 point=root.add(dir.scale(w*.62));
            g.crystal(root,point,.061*w,.27,4,i,d.shade(),d.hot(),a);
            Vec3 mid=root.lerp(point,.5);
            if (i%2==0) {
                g.line(mid,mid.add(axis.scale(.26*w)).add(u.scale(.17*w)),.024*w,0,tint(d.main(),a),tint(d.hot(),a));
                g.star(point,.19*w,i,d.hot(),a);
            }
        }
    }

    private void returnStroke() {
        int phase=(int)Math.floor(t*1.17);
        Vec3 prev=from;
        for (int i=1; i<=steps; i++) {
            double k=(double)i/steps;
            double w=open(k)*Math.sin(k*Math.PI);
            Vec3 u=radial(6.28*seed(phase*17+i));
            Vec3 next=along(k).add(u.scale(w*(.081+.28*seed(i+phase))));
            double thick=(.041+.045*(1-k))*scale;
            g.line(prev,next,thick*3,thick*3,tint(d.shade(),a*.61),tint(d.main(),a*.52));
            g.line(prev,next,thick,thick,tint(d.hot(),a),tint(d.hot(),a));
            if(i%3==1) {
                Vec3 tip=next.add(u.scale(w*(.42+.64*seed(i+13)))).add(axis.scale(w*.67));
                SpellMotif.fork(g,next,tip,axis,.37*w,t,i,d.accent(),a);
                g.line(tip,tip.add(u.scale(.35*w)),.018,0,tint(d.hot(),a),0);
            }
            prev=next;
        }
    }

    private void slit() {
        // A single black aperture snaps open and stitches shut from both ends.
        Vec3 prev=from, width=Vec3.ZERO;
        for(int i=1;i<=steps;i++) {
            double k=(double)i/steps;
            double w=open(k)*Math.sin(k*Math.PI)*(.34+.052*Math.sin(i*1.5))*a;
            Vec3 next=along(k), edge=side.scale(w);
            g.strip(RIP,prev,next,width,edge,tint(d.main(),a),tint(d.main(),a),i*.38,i*.38+.38);
            if(i%2==1) {
                Vec3 tip=next.add(edge.scale(2)).add(axis.scale(w*.46));
                g.line(next.subtract(edge.scale(1.5)),tip,w*.096,0,tint(d.accent(),a),0);
            }
            width=edge;
            prev=next;
        }
    }

    private void cipher() {
        // A broken line of calligraphic strokes punctuated by counter-rotating square stamps.
        for(int i=0;i<steps;i++) {
            double k=(i+.5)/steps;
            double w=open(k);
            Vec3 p=along(k);
            int hue=i%3==0?d.accent():d.main();
            g.line(along((double)i/steps),along((i+.86)/steps),.047*w,.018*w,tint(d.hot(),a),tint(hue,a));
            if(i%3!=0) continue;
            double turn=t*.17*(i%2==0?1:-1)+.72;
            double r=(.12+.041*t)*w;
            Vec3 up=g.up.scale(r), right=g.right.scale(r);
            for(int j=0;j<4;j++) {
                Vec3 corner=p.add(polar(right,up,turn+j*Math.PI*.5));
                g.line(corner,p.add(polar(right,up,turn+(j+1)*Math.PI*.5)),.015*w,.015*w,tint(hue,a),tint(d.hot(),a));
            }
            g.star(p,.31*w,turn,d.accent(),a);
        }
    }

    private void petals() {
        Vec3 prev=from;
        for(int i=1;i<=steps;i++) {
            double k=(double)i/steps,w=open(k);
            Vec3 u=radial(i*2.4), v=axis.cross(u);
            Vec3 q=along(k);
            g.line(prev,q,.053*w,.049*w,tint(d.hot(),a),tint(d.main(),a));
            Vec3 petal=q.add(u.scale(w*(.13+.067*t)));
            g.quad(PETAL,petal,v.scale(.11*w),u.add(axis).scale(.28*w),tint(i%3==0?0xff99a6:d.accent(),a));
            g.curve(q,petal.subtract(v.scale(.14*w)),petal,.018*w,0,tint(d.main(),a),0,6);
            if (i%3==0) g.star(petal,.21*w,i,d.hot(),a);
            prev=q;
        }
    }
}
