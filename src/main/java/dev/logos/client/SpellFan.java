package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import dev.logos.lang.Element;
import dev.logos.net.FxPayload;
import dev.logos.runtime.Limits;
import net.minecraft.world.phys.Vec3;

/** The split itself. Each spoke follows a paid aim, even for a split containing fields or another split. */
final class SpellFan {
    private final Vec3 aim;
    private final int requested, emitted;
    private final double spread;

    SpellFan(FxPayload p) {
        aim = new Vec3(p.ax(), p.ay(), p.az()).normalize();
        requested = Math.clamp(p.id(), 1, Limits.MAX_SPLIT);
        emitted = Math.clamp(p.variant(), 0, requested);
        spread = Math.clamp(p.size(), 0, TAU);
    }

    static double offset(int i, int n, double spread) {
        if (n <= 1) return 0;
        return spread >= TAU-1e-3 ? TAU*i/n : spread*(i/(n-1.)-.5);
    }

    void paint(SpellInk g, Element e, Dye d, Vec3 origin, double t) {
        if (aim.lengthSqr()<.001) return;
        boolean full = spread >= TAU-.001 && emitted == requested;
        double near = ease((origin.distanceTo(g.eye)-.3)/2.);
        double radius = (.63+.73*near)*(.36+.68*ease(t/7)+.19*ease(t/19));
        double alpha = (1-ease((t-5)/14))*(.62+.38*near);
        // The fan unfolds out from its hinge. A vertical aim or zero spread uses a small axial fan,
        // so identical headings do not stack sixteen bright strokes at the crosshair.
        boolean axial = aim.horizontalDistanceSqr()<.01 || spread<.012;
        Vec3 east = side(aim), north = aim.cross(east);
        Vec3 last = null;
        for (int i=0; i<emitted+(full ? 1 : 0); i++) {
            double k = i/(double)Math.max(1,emitted-1);
            double open = ease((t+.65-k*2.1)/5.5);
            double angle = offset(i,requested,spread) * (.43+.57*open);
            Vec3 dir = axial ? aim.add(polar(east,north,i*TAU/emitted).scale(.31*open)).normalize()
                    : aim.yRot((float)angle);
            if (i == emitted) dir = axial ? aim.add(east.scale(.31)).normalize()
                    : aim.yRot((float)offset(0,requested,spread));
            Vec3 wing = axial ? polar(east,north,i*TAU/emitted+Math.PI/2) : dir.cross(UP).normalize();
            Vec3 up = wing.cross(dir).normalize();
            double scale = radius*(.48+.52*open);
            Vec3 tip = origin.add(dir.scale(scale));
            double f = alpha*open;
            Vec3 root = origin.add(dir.scale(.14*radius));
            int bright = tint(d.hot(),f), tone = tint(d.main(),f);
            if (last != null && (i<emitted || t>7)) {
                Vec3 middle = last.lerp(tip,.5);
                switch(e) {
                    case PHYSICAL -> g.line(last,tip,.013,.013,tint(d.accent(),f),bright);
                    case FIRE -> g.curve(last,middle.add(up.scale(.42*scale)),tip,.073,.012,tone,tint(d.accent(),f),12);
                    case FROST -> {
                        Vec3 peak = middle.lerp(origin,.28);
                        g.line(last,peak,.019,.033,bright,tone);
                        g.line(peak,tip,.033,.019,tone,bright);
                    }
                    case LIGHTNING -> SpellMotif.fork(g,last,tip,up,.29*scale,t,i*73,d.accent(),f);
                    case VOID -> g.curve(last,middle.lerp(origin,.76),tip,.018,.038,tint(d.accent(),f),tone,12);
                    case ARCANE -> {
                        g.line(last,tip,.016,.016,bright,tone);
                        g.line(last.lerp(origin,.15),tip.lerp(origin,.15),.012,.012,tone,bright);
                    }
                    case LIFE -> g.curve(last,middle.add(up.scale(-.43*scale)),tip,.021,.013,tone,bright,12);
                }
            }
            last=tip;
            if(i==emitted) break;
            switch (e) {
                case PHYSICAL -> { // Hinged metal vanes unfold like a fighting fan.
                    double w = Math.min(.17,Math.max(.038,spread/(requested*2.7)))*scale;
                    g.strip(RIBBON,root,tip,wing.scale(.007),wing.scale(w),tint(d.shade(),0),tint(d.accent(),f*.72),0,1);
                    g.line(root,tip,.014,.034,bright,bright);
                    g.line(tip,tip.add(dir.scale(.33*scale)),.034,0,bright,tone);
                }
                case FIRE -> {
                    double sweep = .29*scale;
                    for(int j=0;j<3;j++) {
                        Vec3 curl = root.lerp(tip,.45).add(wing.scale(sweep*(1+j*.31))).add(up.scale(j*.064));
                        g.curve(root,curl,tip.add(dir.scale(j*.094)),.086-j*.017,0,
                                tint(j==1 ? d.hot():d.main(), f),tint(d.shade(),0),14);
                    }
                    g.glow(tip,.31,d.main(),f*.72);
                }
                case FROST -> {
                    g.line(root,tip,.024,.013,tone,bright);
                    for (int j=1;j<=3;j++) {
                        Vec3 p = root.lerp(tip,j*.235);
                        for (int s=-1;s<=1;s+=2) {
                            Vec3 q=p.add(wing.scale(.106*s*scale)).add(dir.scale(.117*scale));
                            g.line(p,q,.019,.004,bright,tone);
                        }
                    }
                    g.crystal(tip.subtract(dir.scale(.09)),tip.add(dir.scale(.17*scale)),.058,.4,5,t*.1,d.shade(),d.hot(),f);
                }
                case LIGHTNING -> {
                    Vec3 mid = root.lerp(tip,.46).add(wing.scale(.086*scale));
                    SpellMotif.fork(g,root,mid,up,.21*scale,t,i,d.main(),f);
                    SpellMotif.fork(g,mid,tip,wing,.16*scale,t,i+14,d.hot(),f);
                    g.star(tip,.32,k,d.accent(),f);
                }
                case VOID -> {
                    Vec3 r = root.lerp(tip,.18);
                    g.strip(RIP,r,tip,wing.scale(.006),wing.scale(.118*scale),tone,tone,0,1);
                    g.arc(tip,wing.scale(.12*scale),up.scale(.22*scale),t*.29,5.66,.023,tint(d.accent(),f),18);
                    g.line(tip,tip.add(dir.scale(.43)),.027,0,bright,0);
                }
                case ARCANE -> {
                    g.line(root,tip,.011,.023,tone,bright);
                    Vec3 u=polar(wing,up,t*.11).scale(.133*scale), v=dir.cross(u);
                    for(int j=0;j<4;j++) {
                        Vec3 p = tip.add(polar(u,v,j*Math.PI*.5));
                        g.line(p,tip.add(polar(u,v,(j+1)*Math.PI*.5)),.015,.015,tint(d.accent(),f),bright);
                        g.line(p,tip.add(dir.scale(.23*scale)),.009,.003,tone,bright);
                    }
                    g.glow(tip,.31,d.main(),.71*f);
                }
                case LIFE -> {
                    Vec3 neck = root.lerp(tip,.62).add(wing.scale(-.12*scale));
                    g.curve(root,neck,tip,.024,.012,tone,bright,11);
                    for(int s=-1;s<=1;s+=2) {
                        Vec3 leaf = wing.scale(s*.088*scale).add(up.scale(.066*scale));
                        g.quad(PETAL,tip.add(leaf),dir.scale(.067*scale),leaf.scale(1.44),tint(s>0 ? d.accent():d.main(),f));
                    }
                    g.star(tip,.16,t*.13,d.hot(),f);
                }
            }
        }
    }
}
