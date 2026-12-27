package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.client.LiveCharge.Phase;
import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The spell grows at the actual cast point. Loose streams resolve into a still jewel once full. */
final class SpellCharge implements ChargeVisual {
    @Override public boolean legacy() { return false; }

    @Override public boolean tick(Level level, LiveCharge charge) {
        return charge.phaseAge(0) < (charge.phase() == Phase.FIZZLED ? 10 : 19);
    }

    @Override public void submit(Level level, LiveCharge c, CameraRenderState camera, float pt, PoseStack pose, SubmitNodeCollector out) {
        Vec3 tip = c.tip(pt), feet = c.feet(pt).add(0,.036,0), axis = c.look(pt);
        double t = c.age(pt), phase = c.phaseAge(pt), progress = c.progress(pt);
        boolean released = c.phase() == Phase.RELEASED;
        double exit = c.phase().over() ? ease(phase / (released ? 17 : 9)) : 0;
        double a = (1 - exit) * (released ? 1 : ease((t+1) / 5));
        if (a <= .001) return;
        Dye d = Dye.of(c.element(), c.shade());
        boolean first = c.firstPerson();
        double size = (.084 + .038*c.tier()) * (.46 + .72*ease(progress)) * c.near();
        if (first) size = Math.min(size,tip.distanceTo(camera.pos)*.096);
        double radius = size * (released ? 1 - ease(phase/5) : (1 - exit) * (1 + .046*Math.cos(.25*t)));
        double span = (.49 + c.tier()*.19) * c.near() * (first ? .57 : 1);
        draw(camera, pose, out, g -> {
            if (c.tier() > 0) {
                double r = (.74 + .39*c.tier()) * (.32 + .68*ease((t+3)/14)) * (1 + (released ? exit*.26 : -.24*exit));
                boolean far = ShaderPackOverlay.crowded() || feet.distanceToSqr(g.eye) > 40*40;
                SpellCircle.floor(g,feet,c.element(),d,r,t,a*(first?.48:.87),progress,far);
                if (!first && !far && c.tier() > 1) mantle(g,c.element(),d,feet,axis,r,c.height(),t,a,progress,c.tier()==3);
            }
            if (!c.phase().over()) {
                gather(g,c.element(),d,tip,axis,t,span,a*(1-ease((progress-.73)/.27)),c.tier());
                if (c.tier() > 0) {
                    double seal = (.17 + progress*.23) * span;
                    g.sprite(SEAL,tip,seal,seal,-.057*t,tint(d.accent(),a*.69));
                }
            }
            SpellMotif.jewel(g,c.element(),d,tip,axis,radius,t,a);
            if (released) {
                double wave = span * (.24 + 1.53*ease(phase / 12));
                Vec3 plane = side(axis).scale(wave);
                g.arc(tip.add(axis.scale(phase*.043)),plane,axis.cross(plane),0,TAU,.025*span,
                        tint(d.main(),a*(first?.52:1)),40);
                g.star(tip,span*(first?.75:1.7),.18,d.hot(),1-ease(phase/7));
            }
        });
    }

    private static void gather(SpellInk g, Element e, Dye d, Vec3 tip, Vec3 axis, double t, double r, double a, int tier) {
        if (a < .008) return;
        Vec3 x = side(axis), y = axis.cross(x);
        for (int i=0;i<9 + tier*4;i++) {
            double k = frac(seed(i+13) + t*(.028+.013*seed(i+5)));
            double angle = i * 2.4 + k * 3.71;
            double length = r * (1 - k*k);
            Vec3 p = tip.add(polar(x,y,angle).scale(length*(.51+.49*seed(i+9))))
                    .add(axis.scale(length*(seed(i+1)-.31)));
            double light = a*Math.sin(k*Math.PI);
            SpellMotif.mote(g,e,p,r*(.018+.05*k),angle,tint(i%3 == 0 ? d.hot() : d.main(),light));
        }
        for (int i=0;i<tier+1;i++) {
            Vec3 prev = tip;
            for (int j=1;j<=24;j++) {
                double k = j / 24.;
                double angle = i*TAU/(tier+1) + k*4.7 - t*.13;
                Vec3 p = tip.add(polar(x,y,angle).scale(r*k*.78)).add(axis.scale(.37*r*k));
                g.line(prev,p,r*.022*(1-k),r*.021*(1-k),tint(d.accent(),a*(1-k)),tint(d.main(),a*(1-k)));
                prev = p;
            }
        }
    }

    /** Two spreading fans, then a vertical astrolabe behind the caster at the highest tier. */
    private static void mantle(SpellInk g, Element e, Dye d, Vec3 feet, Vec3 look, double r, double h,
                               double t, double a, double progress, boolean colossal) {
        Vec3 forward = new Vec3(look.x,0,look.z);
        forward = forward.lengthSqr() < .0001 ? Z : forward.normalize();
        Vec3 side = forward.cross(UP);
        double raised = .3 + .7*ease(progress*1.32);
        Vec3 heart = feet.add(0,h*.69,0).subtract(forward.scale(.46));
        if (colossal) {
            Vec3 back = heart.subtract(forward.scale(.23)).add(0,.36,0);
            Vec3 u = polar(side,UP,t*.013).scale(r*.86*raised);
            Vec3 v = polar(side,UP,t*.013+Math.PI/2).scale(r*.86*raised);
            if (e == Element.VOID) {
                g.sprite(ECLIPSE,back,r*raised,r*raised,.11,tint(d.main(),.83*a));
                g.arc(back,side.scale(r*1.36*raised),UP.scale(.32*r*raised).add(side.scale(.23*r)),
                        t*.052,5.66,.03,tint(d.accent(),a),52);
            } else g.quad(SEAL,back,u,v,tint(d.main(),a*.77));
            g.arc(back,u.scale(1.09),v.scale(1.09),0,TAU,.014,tint(d.accent(),.79*a),82);
            for (int i=0;i<12;i++) {
                double f = frac(t*.023 + seed(i));
                Vec3 p = feet.add(polar(X,Z,i*TAU/12-t*.012).scale(r*.92));
                g.line(p,p.add(0,h*(1+f*1.9),0),.087,.005,tint(d.main(),.52*a*(1-f)),0);
                g.glow(p,.55,d.main(),.32*a);
            }
        }
        for (int sign=-1;sign<=1;sign+=2) {
            Vec3 wing = side.scale(sign*r);
            for (int i=0;i<7;i++) {
                double f = i/6.;
                double tilt = f*1.36-.34+.08*Math.sin(t*.09+f*2);
                Vec3 u = wing.scale(Math.cos(tilt)).add(UP.scale(r*Math.sin(tilt)));
                Vec3 end = heart.add(u.scale(raised*(.81+f*.51))).add(0,-.35+.36*f,0);
                Vec3 start = heart.add(0,-.47,0);
                Vec3 prev = start;
                for (int j=1;j<=13;j++) {
                    double k = j/13.;
                    Vec3 p = start.lerp(end,k).add(wing.scale(.24*Math.sin(k*Math.PI))).add(0,-.24*Math.sin(k*Math.PI),0);
                    double width = (.011+.035*Math.sin(k*Math.PI))*raised;
                    g.line(prev,p,width,width*.94,tint(d.main(),a*.7),tint(d.main(),a*.67));
                    prev = p;
                }
                Vec3 root = end.lerp(start,.49);
                Vec3 tangent = end.subtract(root);
                Vec3 edge = g.cross(root,tangent).scale(.097*raised);
                switch (e) {
                    case FIRE -> {
                        Vec3 flame = end.add(0,.28+.14*Math.sin(t*.31+i),0);
                        g.strip(FLAME,root,flame,edge.scale(1.65),Vec3.ZERO,
                                tint(d.main(),a*.87),tint(d.accent(),a*.21),i-t*.17,i+1.5-t*.17);
                    }
                    case FROST -> g.quad(SHARD,root.lerp(end,.51),edge,tangent.scale(.71),tint(d.main(),a*.69));
                    case LIGHTNING -> {
                        if (i%2 == 0) SpellMotif.fork(g,root,end,side.scale(sign),.27,t,i,d.accent(),.78*a);
                    }
                    case LIFE -> g.quad(PETAL,root.lerp(end,.54),edge.scale(1.42),tangent.scale(.62),tint(d.main(),a*.72));
                    case PHYSICAL -> g.line(root,end.add(tangent.scale(.48)),.041,0,tint(d.hot(),a),tint(d.accent(),a));
                    case VOID, ARCANE -> SpellMotif.mote(g,e,end,.096*raised,sign*(tilt-1.56),tint(d.accent(),a));
                }
                if (i%2 == 0) g.star(end,.18,t*.06,d.hot(),a);
            }
        }
    }
}
