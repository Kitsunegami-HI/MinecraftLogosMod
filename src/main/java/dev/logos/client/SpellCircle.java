package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import java.util.ArrayDeque;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A field is a clock. Its minute hand takes the full lifetime, its wave answers each pulse. */
final class SpellCircle implements FieldVisual {
    private static final int CLOSE = 20, WAVE = 14;
    private final ArrayDeque<Long> waves = new ArrayDeque<>();
    private final ArrayDeque<LiveField.Entry> entries = new ArrayDeque<>();

    @Override public boolean legacy() { return false; }

    @Override public boolean tick(Level level, LiveField f) {
        long now = ClientCharges.ticks();
        waves.removeIf(t -> now - t >= WAVE);
        entries.removeIf(entry -> now - entry.tick() >= 16);
        for (long t : f.newPulses()) {
            if (waves.size() == 6) waves.removeFirst();
            waves.addLast(t);
        }
        for (var entry : f.newEntries()) {
            if (entries.size() == 16) entries.removeFirst();
            entries.addLast(entry);
        }
        return f.sinceEnd(0) < CLOSE;
    }

    @Override public void submit(Level level, LiveField f, CameraRenderState camera, float pt, PoseStack pose, SubmitNodeCollector out) {
        Vec3 center = f.floor(pt).add(0, .038, 0);
        double t = f.age(pt) + f.sinceEnd(pt);
        double opened = ease(f.age(pt) / 10);
        double fade = 1 - ease(f.sinceEnd(pt) / CLOSE);
        double r = f.radius() * opened;
        if (r < .05 || fade < .003) return;
        double now = ClientCharges.ticks() + (ClientCharges.frozen() ? 0 : pt);
        double progress = f.progress(pt);
        boolean inside = f.cameraInside(camera.pos, pt);
        draw(camera, pose, out, g -> {
            Element e = f.element();
            Dye d = Dye.of(e);
            boolean far = ShaderPackOverlay.crowded() || center.distanceToSqr(g.eye) > 40*40;
            double pulse = 1 - ease(f.sincePulse(pt) / 15);
            g.surface(FLOOR, e, center, X.scale(r), Z.scale(r), t, tint(d.main(),fade*(.86+.14*pulse)));
            // The last spoke makes one complete turn. The engraved plate stays centred under a follower.
            g.arc(center,X.scale(.77*r),Z.scale(.77*r),0,TAU,.004*r,tint(d.main(),.69*fade),far ? 32 : 76);
            double clock = progress*TAU - Math.PI/2;
            Vec3 u = X.scale(.77*r), v = Z.scale(.77*r);
            Vec3 hand = center.add(polar(u,v,clock)).add(0,.052,0);
            g.arc(center,u,v,clock-1.34,1.34,.016*r,tint(d.accent(),fade),36);
            g.star(hand,.19*r,.32,d.hot(),fade);
            g.glow(hand,.29*r,d.accent(),.53*fade);
            for (long born : waves) {
                double k = unit((now-born)/WAVE);
                double radius = r * (1 - (1-k)*(1-k));
                g.arc(center,X.scale(radius),Z.scale(radius),0,TAU,.022*r,tint(d.hot(),fade*(1-k)),64);
            }
            for (var entry : entries) {
                double k = unit((now-entry.tick())/16);
                Vec3 p = new Vec3(entry.at().x, center.y+.021, entry.at().z);
                g.quad(EDGE,p,X.scale(k*1.2),Z.scale(k*1.2),tint(d.hot(),fade*(1-k)));
                g.glow(p,.6,d.main(),fade*(1-k));
            }
            if (!far) boundary(g,center,e,d,r,t,fade,pulse,inside);
        });
    }

    /** Smaller invocation instrument worn only under a charging caster. */
    static void floor(SpellInk g, Vec3 c, Element e, Dye d, double r, double t, double a, double pulse, boolean far) {
        double spin = .009*t;
        double w = Math.min(.044, .009*r);
        g.quad(SEAL,c,polar(X,Z,spin).scale(r),polar(X,Z,spin+Math.PI/2).scale(r),tint(d.main(),a*(.69+.26*pulse)));
        g.quad(MIST,c,X.scale(r),Z.scale(r),tint(d.shade(),a*(.21+.23*pulse)));
        g.arc(c,X.scale(r),Z.scale(r),0,TAU,w,tint(d.hot(),a*(.69+.28*pulse)),far ? 48 : 96);
        if (far) return;
        int count = switch (e) {
            case FROST -> 6;
            case VOID -> 3;
            case ARCANE -> 8;
            case LIGHTNING -> 7;
            case PHYSICAL -> 4;
            case LIFE -> 5;
            case FIRE -> 9;
        };
        for (int i=0;i<count;i++) {
            double angle = TAU * i / count - t*.013;
            Vec3 u = polar(X,Z,angle), v = polar(X,Z,angle+Math.PI/2);
            Vec3 p = c.add(u.scale(.52*r));
            double span = r * Math.min(.28, 1.42/count);
            if (e == Element.LIFE || e == Element.VOID) {
                g.arc(p,u.scale(.36*r),v.scale(span),0,TAU,w*.73,tint(d.accent(),a*.77),32);
            } else {
                Vec3 inner = c.add(u.scale(.18*r)), outer = c.add(u.scale(.84*r));
                for (int j=-1;j<=1;j+=2) {
                    Vec3 elbow = p.add(v.scale(span*j));
                    g.line(inner,elbow,w*.3,w,tint(d.main(),a),tint(d.accent(),.81*a));
                    g.line(elbow,outer,w,w*.3,tint(d.accent(),.81*a),tint(d.hot(),a));
                }
            }
            g.arc(c,X.scale(.981*r),Z.scale(.981*r),angle,TAU*.81/count,w*1.25,tint(d.accent(),a),20);
            g.quad(SHARD,c.add(u.scale(.84*r)),u.scale(.065*r),v.scale(.028*r),tint(d.accent(),a));
        }
    }

    private static void boundary(SpellInk g, Vec3 c, Element e, Dye d, double r, double t, double a, double pulse, boolean inside) {
        double height = Math.min(1.83,r*.36) * (1+pulse*.54);
        double body = a*(inside ? .62 : 1);
        int n = switch(e) {
            case PHYSICAL -> 12;
            case FIRE -> 24;
            case FROST -> 6;
            case LIGHTNING -> 10;
            case VOID -> 14;
            case ARCANE -> 12;
            case LIFE -> 9;
        };
        double spin = switch(e) {
            case VOID -> -.024*t;
            case FIRE -> .011*t;
            case ARCANE -> .026*t;
            default -> 0;
        };
        // A soft shell carries the actual outer radius, independent of the height of the ornaments.
        int steps=Math.max(54,n*4);
        Vec3 prev=c.add(X.scale(r));
        for(int j=1;j<=steps;j++) {
            double angle=j*TAU/steps;
            Vec3 next=c.add(polar(X,Z,angle).scale(r));
            Vec3 w=UP.scale(height*(.19+.055*Math.sin(angle*n+t*.09)));
            double alpha=body*(.24+.18*pulse)*ease((next.distanceTo(g.eye)-.81)/1.62);
            g.strip(GRADIENT,prev,next,w,w,tint(d.main(),alpha),tint(d.main(),alpha),0,1);
            prev=next;
        }
        for (int i=0;i<n;i++) {
            double angle = TAU*i/n+spin;
            Vec3 u=polar(X,Z,angle), v=polar(X,Z,angle+Math.PI*.5);
            Vec3 p=c.add(u.scale(r));
            double f=body*ease((p.distanceTo(g.eye)-.68)/1.61);
            if (f < .007) continue;
            double k=frac(seed(i+7)+.037*t);
            double h=height*(.68+.26*Math.cos(i*2.4+t*.094));
            double w=Math.min(r*Math.sin(Math.PI/n),1.2);
            int hot=tint(d.hot(),f), tone=tint(d.main(),f);
            switch(e) {
                case PHYSICAL -> {
                    // A low parapet of bevelled golden shields. They drive upwards together on a pulse.
                    Vec3 foot=p.add(0,.023,0);
                    Vec3 crown=foot.add(0,height*(.39+.27*pulse),0);
                    Vec3 edge=v.scale(.8*w);
                    g.strip(RIBBON,foot,crown,edge.scale(.72),edge,tint(d.shade(),f*.53),tint(d.accent(),f*.61),0,1);
                    g.line(crown.subtract(edge),crown.add(edge),.024,.024,hot,hot);
                    for(int sign=-1;sign<=1;sign+=2) {
                        Vec3 end=crown.add(edge.scale(sign*.72));
                        g.line(foot.lerp(crown,.31),end,.028,.012,tone,hot);
                    }
                }
                case FIRE -> {
                    Vec3 tip=p.add(0,h*(.51+k*.64),0).add(v.scale(.73*w)).subtract(u.scale(.19*w));
                    g.strip(FLAME,p,tip,v.scale(w*1.32),Vec3.ZERO,tint(d.main(),.91*f),0,i-t*.19,i+2.9-t*.19);
                    g.curve(p,p.add(0,h,0).subtract(v.scale(.38*w)),tip,.043*h,0,tint(d.accent(),f),0,12);
                    g.sprite(SHARD,tip.add(0,k*h,0),.017*h,.07*h,i,tint(d.accent(),f*(1-k)));
                }
                case FROST -> {
                    for(int j=-2;j<=2;j++) {
                        double size=height*(1.01-.31*Math.abs(j));
                        Vec3 root=p.add(v.scale(j*w*.24)).subtract(u.scale(.16*w));
                        Vec3 apex=root.add(0,size,0).add(v.scale(j*.157*w));
                        g.crystal(root,apex,.159*w,.24,5,i+j,d.shade(),d.hot(),.85*f);
                        if(j==0) g.star(apex,.24*h,.6,d.hot(),f);
                    }
                    Vec3 middle=c.add(polar(X,Z,angle+.52).scale(r*.71));
                    g.sprite(SMOKE,middle.add(0,.18*h,0),w*1.32,h*.39,0,tint(d.main(),f*.28));
                }
                case LIGHTNING -> {
                    Vec3 pole=p.add(0,.62*h,0);
                    Vec3 next=c.add(polar(X,Z,angle+TAU/n).scale(r)).add(0,height*.42,0);
                    g.line(p,pole,.044,.018,tone,hot);
                    g.glow(pole,.42*h,d.main(),.59*f);
                    if (pulse>.21 || Math.sin(t*.23+i*2.3)>.14)
                        SpellMotif.fork(g,pole,next,UP,h*.43,t,i,d.accent(),f);
                    if (pulse>.43 && i%2==0) SpellMotif.fork(g,c.add(0,.14,0),pole,u.cross(UP),w*.54,t,i,d.main(),f*pulse);
                }
                case VOID -> {
                    Vec3 at=c.add(u.scale(r*(1-k*.68))).add(0,h*(1-k)*.81,0);
                    g.crystal(at,at.add(v.scale(.19*w)).add(0,h*.18,0),.095*w,.47,4,i+t*.14,0x10061d,d.main(),f*(1-k));
                    g.curve(at,at.subtract(v.scale(.41*r)),c.add(0,.08,0),.019*w,.001,
                            tint(d.accent(),f*(1-k)),0,12);
                    if (i%2==0) g.arc(c.add(0,.1*h,0),X.scale(.43*r),Z.scale(.43*r),
                            angle,.83,.034*h,tint(d.accent(),f),17);
                }
                case ARCANE -> {
                    // Independent swinging, rotating pages of a celestial calendar.
                    Vec3 mid=p.add(0,.62*h,0);
                    Vec3 edge=v.scale(.35*w), top=UP.scale(.44*w);
                    int ink=tint(d.accent(),f);
                    g.quad(RIBBON,mid,edge,top,tint(d.shade(),.57*f));
                    g.line(mid.add(top).subtract(edge),mid.add(top).add(edge),.019,.019,ink,ink);
                    g.line(mid.subtract(top).subtract(edge),mid.subtract(top).add(edge),.019,.019,ink,ink);
                    g.line(mid.subtract(top.scale(.71)),mid.add(top.scale(.71)),.021,.021,hot,hot);
                    for(int j=-1;j<=1;j++) {
                        double sign=(i & (1<<(j+1)))==0 ? -1 : 1;
                        Vec3 join=mid.add(top.scale(.47*j));
                        g.line(join,join.add(edge.scale(.65*sign)).add(top.scale(.19)),.016,.016,hot,ink);
                    }
                    g.star(p,.21*h,t*.05,d.hot(),f);
                }
                case LIFE -> {
                    // The open lotus faces the sky. New flowers rise just inside the rim.
                    Vec3 root=c.add(u.scale(.67*r));
                    for(int j=-1;j<=1;j++) {
                        Vec3 petal=u.scale(.16*r).add(v.scale(.27*w*j)).add(0,h*(.21+.11*Math.cos(4*k+j)),0);
                        g.quad(PETAL,root.add(petal),v.scale(.29*w),petal,tint(j==0?d.main():d.accent(),f*.63));
                    }
                    Vec3 head=p.subtract(u.scale(.28*w)).add(0,h*.79,0);
                    g.curve(p,p.add(v.scale(.44*w)).add(0,.57*h,0),head,.04*w,.022*w,tone,hot,12);
                    for(int j=0;j<6;j++) {
                        Vec3 leaf=polar(X,Z,j*TAU/6+t*.026);
                        g.quad(PETAL,head.add(leaf.scale(w*.13)),leaf.cross(UP).scale(.081*w),
                                leaf.add(UP.scale(.43)).scale(w*.151),tint(0xffbfbb,f));
                    }
                    g.glow(head,.29*w,d.accent(),.67*f);
                }
            }
        }
    }
}
