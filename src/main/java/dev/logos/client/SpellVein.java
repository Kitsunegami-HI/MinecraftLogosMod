package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import java.util.ArrayDeque;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Surface calligraphy. Each stroke remembers the normal it was laid on, including after a corner. */
final class SpellVein implements VeinVisual {
    private record Stroke(Vec3 from, Vec3 to, Vec3 normal, Vec3 across, long born, double distance, int ground) {}
    // At most one span per tick of the longest supported linger. Detail is sampled by distance.
    private final ArrayDeque<Stroke> path = new ArrayDeque<>();
    private Vec3 previous, lastNormal;
    private double distance;
    private static final int MAX_STROKES = 601;

    @Override public boolean tick(Level level, LiveVein v) {
        long now = ClientCharges.ticks();
        int life = v.linger() > 0 ? v.linger() : 8;
        while (!path.isEmpty() && now - path.peekFirst().born >= life) path.removeFirst();
        if (!v.ended() || v.sinceEnd() == 1) {
            Vec3 n = v.normal(), p = v.pos().add(n.scale(.048));
            Vec3 across = v.dir().cross(n);
            across = across.lengthSqr() < .00001 ? side(n) : across.normalize();
            boolean gap = previous == null || !n.equals(lastNormal)
                    || Math.abs(p.subtract(previous).dot(n)) > .14 || p.distanceToSqr(previous) > 64;
            if (gap || p.distanceToSqr(previous) > .00001) {
                Vec3 start = gap ? p : previous;
                double length = start.distanceTo(p);
                if (path.size() == MAX_STROKES) path.removeFirst();
                int soil = 0x867763;
                if (v.element() == Element.PHYSICAL) {
                    var pos = net.minecraft.core.BlockPos.containing(p.subtract(n.scale(.14)));
                    var block = level.getBlockState(pos);
                    if (!block.isAir()) soil = mix(block.getMapColor(level,pos).col,0x998576,.4);
                }
                path.addLast(new Stroke(start,p,n,across,now,distance,soil));
                distance += length;
            }
            previous = p;
            lastNormal = n;
        }
        return !path.isEmpty();
    }

    @Override public void submit(Level level, LiveVein v, CameraRenderState camera, float pt, PoseStack pose, SubmitNodeCollector out) {
        double clock = ClientCharges.ticks() + (ClientCharges.frozen() ? 0 : pt);
        draw(camera, pose, out, g -> paint(g,v,clock,pt));
    }

    private void paint(SpellInk g, LiveVein v, double clock, float pt) {
        Dye d = Dye.of(v.element());
        double width = v.width()*.5, h = v.height();
        boolean lingering = v.linger() > 0;
        int life = lingering ? v.linger() : 8;
        boolean crowded = ShaderPackOverlay.crowded();
        int remaining = crowded ? 12 : 180;
        double spacing = Math.max(crowded ? 1.3 : .4, width*.83);
        for (Stroke s : path) {
            double age = clock - s.born;
            double a = lingering ? ease((life-age)/Math.min(12,life*.3)) : 1-ease(age/life);
            double dist = s.to.distanceToSqr(g.eye);
            if (a < .002 || dist > 128*128) continue;
            Vec3 tangent = s.normal.cross(s.across);
            double length = s.from.distanceTo(s.to);
            double w = width * (lingering ? .73 : .46*a);
            Vec3 cross = s.across.scale(w);
            int paint = tint(d.main(),a*.76), hot = tint(d.hot(),a*.93);
            if (length > .0001) {
                switch (v.element()) {
                    case PHYSICAL -> {
                        g.strip(THREAD,s.from,s.to,cross.scale(.29),cross.scale(.29),hot,hot,0,1);
                        g.strip(GRADIENT,s.from,s.to,cross,cross,tint(d.accent(),a*.52),paint,0,1);
                    }
                    case FIRE -> g.strip(FLAME,s.from,s.to,cross,cross,paint,hot,s.distance-clock*.19,s.distance+length-clock*.19);
                    case VOID -> g.strip(RIP,s.from,s.to,cross,cross,paint,paint,s.distance,s.distance+length);
                    case LIGHTNING -> SpellMotif.fork(g,s.from,s.to,s.across,w*.84,clock,(int)s.born,d.accent(),a);
                    case LIFE -> runners(g,s,length,h,w,age,clock,a,d);
                    case ARCANE -> {
                        g.strip(RIBBON,s.from,s.to,cross,cross,tint(d.shade(),a*.65),paint,s.distance,s.distance+length);
                        for (int j=-1;j<=1;j+=2) g.line(s.from.add(cross.scale(j)),s.to.add(cross.scale(j)),
                                .017,.017,hot,tint(d.accent(),a));
                    }
                    case FROST -> g.strip(LACE,s.from,s.to,cross,cross,paint,hot,s.distance,s.distance+length);
                }
            }
            if (dist>40*40 || remaining<=0) continue;
            double first = Math.ceil(s.distance/spacing-1e-6)*spacing-s.distance;
            for (double step=first; step < length-.00001 && remaining>0; step+=spacing) {
                remaining--;
                Vec3 p = s.from.lerp(s.to,unit(step/length));
                int key = (int)Math.round((s.distance+step)/spacing)+v.head()*101;
                if (lingering) garden(g,v.element(),d,p,s.normal,tangent,s.across,width,h,age,clock,a,key,s.ground,s.distance+step);
                else wake(g,v.element(),d,p,s.normal,tangent,s.across,width,h,age,a,key,s.ground);
            }
        }
        if (!v.ended()) {
            Vec3 n=v.normal(), dir=v.dir(), u=dir.cross(n);
            u=u.lengthSqr()<1e-6 ? side(n) : u.normalize();
            Vec3 p=v.at(pt).add(n.scale(.06));
            if (p.distanceToSqr(g.eye)>128*128) return;
            advance(g,v.element(),d,p,n,n.cross(u),u,width,h,clock);
        } else if (v.struck() && v.sinceEnd()<7) {
            g.star(v.pos().add(v.normal().scale(.11)),width*1.92,.18,d.hot(),1-v.sinceEnd()/7.);
        }
    }

    /** The cutting edge lies in the plane of travel, even when that plane is a wall. */
    private static void advance(SpellInk g, Element el, Dye d, Vec3 p, Vec3 n, Vec3 f, Vec3 s, double w, double h, double t) {
        double b=Math.min(w*1.29,h*.75);
        g.glow(p.add(n.scale(.14*h)),b*1.53,d.main(),.44);
        switch (el) {
            case PHYSICAL -> {
                // Forward convex edge and hollow trailing bevel of a standing crescent.
                for (int blade=0; blade<3; blade++) {
                    Vec3 up=n.add(s.scale((blade-1)*.32));
                    Vec3 last=p, prev=p;
                    double size=blade==1 ? 1.36 : .87;
                    for(int j=1;j<=24;j++) {
                        double k=j/24., y=k*h*size;
                        double bow=Math.sin(k*Math.PI);
                        Vec3 q=p.add(up.scale(y)).add(f.scale((.54*bow-1.16*k*k)*h));
                        Vec3 inside=q.subtract(f.scale(h*bow*(blade==1?.33:.115)));
                        g.strip(RIBBON,last.lerp(prev,.5),q.lerp(inside,.5),last.subtract(prev).scale(.5),q.subtract(inside).scale(.5),
                                tint(d.accent(),.69),tint(d.hot(),.71),k,k+.05);
                        g.line(last,q,.046*b,.047*b,tint(d.hot(),1),tint(0xffde92,.98));
                        prev=inside;
                        last=q;
                    }
                }
            }
            case FIRE -> {
                for(int j=0;j<9;j++) {
                    double k=j/8.-.5;
                    Vec3 root=p.add(s.scale(1.8*w*k)).subtract(f.scale(w*k*k));
                    double lift=h*(.57+.33*Math.cos(5*k)+.14*Math.sin(t*.63+j*2.4));
                    Vec3 tip=root.add(n.scale(lift)).subtract(f.scale(.53*h));
                    g.strip(FLAME,root,tip,s.add(f.scale(.69)).scale(w*.38),Vec3.ZERO,
                            tint(d.accent(),.97),tint(d.shade(),.12),j-t*.24,j+1.9-t*.24);
                    g.curve(root,root.add(n.scale(lift*.75)).add(f.scale(.32*w)),tip,.069*w,0,tint(d.hot(),.87),0,10);
                }
            }
            case FROST -> {
                for(int i=-3;i<=3;i++) {
                    double k=i/3.;
                    Vec3 root=p.add(s.scale(k*w)).subtract(f.scale(k*k*w));
                    g.crystal(root,root.add(n.scale(h*(.72-.41*Math.abs(k)))).subtract(f.scale(.53*h))
                            .add(s.scale(.38*w*k)),w*.24,.24,5,i,d.shade(),d.hot(),.93);
                }
            }
            case LIGHTNING -> {
                for(int i=-2;i<=2;i++) {
                    Vec3 end=p.add(s.scale(w*i*.64)).subtract(f.scale(w*1.82));
                    SpellMotif.fork(g,p.add(f.scale(.37*w)),end,n,h*(.28+.26*seed(7+i)),t,i,d.accent(),.98);
                    g.star(end,.29*w,.1,d.hot(),.85);
                }
            }
            case VOID -> {
                for(int sign=-1;sign<=1;sign+=2) {
                    Vec3 v=s.scale(w*sign);
                    g.curve(p.add(f.scale(w*.7)),p.add(v).add(n.scale(h*.34)),p.add(v).subtract(f.scale(.95*h)),
                            b*.21,0,tint(d.accent(),.98),0,18);
                }
                g.strip(RIP,p.add(f.scale(w*.7)),p.subtract(f.scale(w*1.5)),Vec3.ZERO,s.scale(.81*w),
                        tint(d.main(),1),tint(d.main(),1),0,1);
            }
            case ARCANE -> {
                Vec3 point=p.add(n.scale(.11*h));
                for(int i=0;i<3;i++) {
                    double z=(i+1)*.26*h;
                    Vec3 corner=point.add(n.scale(z)).subtract(f.scale(z*.36));
                    for(int sign=-1;sign<=1;sign+=2) {
                        Vec3 end=corner.add(s.scale(sign*w*.86)).subtract(f.scale(.69*w));
                        g.line(corner,end,.047,.018,tint(d.hot(),1),tint(d.main(),.75));
                    }
                }
                g.arc(p,s.scale(w),n.scale(h),.08,Math.PI-.16,.027,tint(d.accent(),.97),30);
            }
            case LIFE -> {
                for(int i=-1;i<=1;i++) {
                Vec3 root=p.add(s.scale(i*w*.53));
                    Vec3 up=n.add(s.scale(.32*i));
                    Vec3 bud=root.add(up.scale((.81-.21*Math.abs(i))*h)).add(f.scale(.19*h));
                    g.curve(root,root.subtract(f.scale(.32*h)).add(up.scale(.76*h)),bud,
                            .18*w,.042*w,tint(d.shade(),1),tint(d.accent(),1),16);
                    g.arc(bud.subtract(n.scale(.16*h)),f.scale(.18*h),n.scale(.16*h),-1.7,3.44,.035,tint(d.main(),1),15);
                    g.quad(PETAL,bud,s.scale(w*.18),n.add(f).scale(h*.18),tint(d.accent(),.88));
                }
            }
        }
    }

    private static void wake(SpellInk g, Element e, Dye d, Vec3 p, Vec3 n, Vec3 f, Vec3 s,
                             double w, double h, double age, double a, int key, int soil) {
        double rand=seed(key+21), u=age/8;
        Vec3 q=p.add(s.scale(w*(rand-.5))).add(n.scale(h*u*.68));
        switch(e) {
            case PHYSICAL -> {
                for(int i=-1;i<=1;i+=2) {
                    Vec3 rock=p.add(s.scale(i*w*(.29+u))).add(n.scale(h*u*(1-u)*(1+rand)));
                    g.crystal(rock,rock.add(polar(n,s,u*4+i).scale(.24*w*a)),.155*w*a,.42,4,key,soil,0xe1c69b,a);
                }
            }
            case FIRE -> g.sprite(SMOKE,q,w*.8,h*.52,key+u,tint(d.main(),.43*a));
            case FROST -> {
                for(int i=-1;i<=1;i+=2) g.line(p,p.add(s.scale(i*w*.9)).add(f.scale(.25*w)),
                        .025*a,0,tint(d.hot(),a),tint(d.main(),a));
            }
            case LIGHTNING -> g.star(q,.16*a,rand,d.hot(),a);
            case VOID -> g.line(q,q.lerp(p,.86),.016,.04*a,tint(d.accent(),a),0);
            case ARCANE -> g.quad(SHARD,p,f.scale(.22*w),s.scale(.38*w),tint(d.accent(),a));
            case LIFE -> g.quad(PETAL,q,s.scale(w*.29*a),f.add(n).scale(w*.57*a),tint(d.main(),a));
        }
    }

    /** Rooted growth remembers its face and has a separate attack and retreat for each span. */
    private static void garden(SpellInk g, Element el, Dye d, Vec3 p, Vec3 n, Vec3 f, Vec3 s,
                               double w, double h, double age, double clock, double a, int key, int soil, double along) {
        double k=seed(19+key*113);
        double growth=ease((age+.61)/(el==Element.LIFE?6:2.84));
        double height=h*growth*a*(.61+.48*k);
        Vec3 root=p.add(s.scale(w*(k-.5)));
        Vec3 top=root.add(n.scale(height));
        if (height<.002) return;
        switch(el) {
            case PHYSICAL -> {
                // Stepped basalt, fractured at an angle. The molten fault remains visible at its foot.
                Vec3 lean=f.scale(.16+.34*k).add(s.scale(.33*(k-.5)));
                monolith(g,root,n,f,s,lean,w*.43,height,soil,a,k);
                Vec3 spur=root.add(s.scale((key%2==0?.55:-.55)*w));
                monolith(g,spur,n,f,s,lean.scale(-.51),w*.23,height*(.34+k*.29),soil,a,k+.31);
                if(age<9) {
                    for (int i=0;i<3;i++) {
                        double u=age/9;
                        Vec3 stone=spur.add(s.scale((i-1)*w*u*1.72)).add(n.scale(2*h*u*(1-u)));
                        g.crystal(stone,stone.add(polar(n,s,key+i+u*5).scale(w*.23)),w*.105,.46,4,i,soil,0xecc991,1-u);
                    }
                }
            }
            case FIRE -> {
                for(int j=-1;j<=1;j++) {
                    Vec3 tip=top.add(s.scale(j*w*.62)).subtract(n.scale(height*.34*Math.abs(j)));
                    g.crystal(root,tip,w*.29*a,.33,5,k,d.shade(),d.main(),a);
                    g.strip(FLAME,tip.lerp(root,.69),tip.add(n.scale(.24*h)),s.add(f).scale(.29*w),Vec3.ZERO,
                            tint(d.accent(),a),0,key-clock*.16,key+2-clock*.16);
                }
                g.glow(root,w*1.4,d.main(),.43*a);
            }
            case FROST -> {
                for(int j=-1;j<=1;j++) {
                    Vec3 b=root.add(s.scale(j*.33*w));
                    double length=height*(j==0 ? 1.04 : .26+.4*seed(j+key));
                    Vec3 tip=b.add(n.scale(length)).add(s.scale((j*.58+k-.5)*w*a))
                            .add(f.scale((.48*seed(3*key+j)-.24)*length));
                    ice(g,b,tip,w*(j==0?.31:.19)*a,key+j,d,a);
                    if(j==0) g.star(tip,.33*w,.72,d.hot(),a*(.5+.5*Math.cos(key+clock*.17)));
                }
            }
            case LIGHTNING -> {
                Vec3 left=root.add(s.scale(.6*w)), right=root.subtract(s.scale(.6*w));
                Vec3 l=left.add(n.scale(height*.69)), r=right.add(n.scale(height*.69));
                g.line(left,l,.061,.019,tint(d.main(),a),tint(d.hot(),a));
                g.line(right,r,.061,.019,tint(d.main(),a),tint(d.hot(),a));
                g.glow(l,.38*w,d.main(),.57*a);
                g.glow(r,.38*w,d.main(),.57*a);
                SpellMotif.fork(g,l,r,n,.29*height,clock,key,d.accent(),a);
                if (key%3==0) SpellMotif.fork(g,r,l,n,.52*height,clock+2,key,d.hot(),a);
            }
            case VOID -> {
                double turn=frac(.024*clock+k);
                Vec3 chip=top.lerp(p,turn).add(s.scale(.37*w*Math.sin(key+turn*5)));
                g.crystal(chip,chip.add(f.scale(.16*a)),w*.13,.6,4,turn*6,0x160a27,d.main(),a);
                g.curve(p,p.add(n.scale(.44*height)),chip,.012,0,tint(d.accent(),a),0,8);
            }
            case ARCANE -> {
                Vec3 mid=root.lerp(top,.51).add(n.scale(.05*Math.sin(clock*.11+key)));
                g.quad(SHARD,mid,s.scale(.3*w),n.scale(height*.51),tint(d.shade(),a*.81));
                for(int i=-1;i<2;i++) {
                    Vec3 q=mid.add(n.scale(height*.17*i));
                    g.line(q.subtract(s.scale(.19*w)),q.add(s.scale(.19*w)).add(n.scale(.051*h)),
                            .015,.015,tint(d.accent(),a),tint(d.hot(),a));
                }
            }
            case LIFE -> {
                // A shoot grows up from the runner. Leaves and barbs use points on the same curve.
                root=p.add(n.scale(h*.14*growth*a));
                Vec3 last=root;
                Vec3 bud=root;
                for(int j=1;j<=18;j++) {
                    double u=j/18., phase=along*4+u*5.6+clock*.026;
                    Vec3 turn=polar(s,f,phase);
                    bud=root.add(n.scale(height*u*.87)).add(turn.scale(w*(.36+.12*k)*Math.sin(u*2.1)*growth*a));
                    double thickness=(.14-.084*u)*w*a;
                    g.line(last,bud,thickness*1.6,thickness*1.55,tint(0x006240,a),tint(0x007353,a));
                    g.line(last,bud,thickness,thickness,tint(0x47eb86,a),tint(0xb7e864,a));
                    if(j%4==0) {
                        Vec3 leaf=turn.scale(w*(.33+.27*k)).add(n.scale(.082*h));
                        Vec3 across=n.cross(turn).scale(.178*w*a);
                        g.quad(PETAL,bud.add(leaf.scale(.55)),across,leaf.scale(.65*a),tint(j==12?d.accent():d.main(),a*.91));
                        g.line(bud,bud.add(leaf),.012*w,0,tint(d.hot(),a),0);
                        g.line(bud,bud.subtract(leaf.scale(.43)),.062*w,0,tint(0xffbf96,a),0);
                    }
                    last=bud;
                }
                if (k>.33) {
                    double bloom=w*.34*ease((age-4)/5)*a;
                    for (int j=0;j<5;j++) {
                        Vec3 petal=polar(g.right,g.up,j*TAU/5+k).scale(bloom);
                        g.quad(PETAL,bud.add(petal.scale(.72)),polar(g.right,g.up,j*TAU/5+k+1.57).scale(.4*bloom),
                                petal.scale(.72),tint(0xffb0ae,a));
                    }
                    g.glow(bud,bloom*2.4,d.accent(),.57*a);
                }
            }
        }
    }

    private static void runners(SpellInk g, Stroke s, double length, double h, double w, double age,
                                double clock, double a, Dye d) {
        double rise=ease((age+1)/4)*a;
        for(int strand=0; strand<2; strand++) {
            double phase=3.7*s.distance+clock*.03+strand*Math.PI;
            double next=phase+3.7*length;
            Vec3 p=s.from.add(s.normal.scale((.17+.069*Math.cos(phase))*h*rise)).add(s.across.scale(w*.31*Math.sin(phase)));
            Vec3 q=s.to.add(s.normal.scale((.17+.069*Math.cos(next))*h*rise)).add(s.across.scale(w*.31*Math.sin(next)));
            int light=tint(mix(d.main(),d.hot(),.5+.5*Math.cos(phase-clock*.22)),a);
            g.line(p,q,w*.29,w*.29,tint(0x14662d,a),tint(0x12593c,a));
            g.line(p,q,w*.083,w*.083,light,light);
        }
    }

    /** A chisel-cut stone pier, its slanted crown and inlaid fault share the same tilt. */
    private static void monolith(SpellInk g, Vec3 p, Vec3 up, Vec3 forward, Vec3 across, Vec3 lean,
                                 double width, double h, int soil, double a, double k) {
        Vec3 top=p.add(up.add(lean).scale(h));
        Vec3 x=forward.scale(width*a), y=across.scale(width*a);
        Vec3 lip=x.scale(.69).add(up.scale(-.117*h)), edge=y.scale(.71);
        for(int i=-1;i<=1;i+=2) {
            int dark=tint(mix(0x271e22,soil,.39),a);
            int upper=tint(mix(soil,0xdb995d,.31+.29*k),a);
            Vec3 lo=p.add(x.scale(i)), hi=top.add(lip.scale(i));
            g.strip(FACE,lo,hi,y,edge,dark,upper,0,1);
            g.strip(FACE,p.add(y.scale(i)),top.add(edge.scale(i)),x,lip,dark,upper,0,1);
            g.line(lo.add(y),hi.add(edge),.018,.008,tint(0xff8830,a),tint(0xffeda7,a));
            Vec3 mid=lo.lerp(hi,.62);
            g.line(mid.subtract(y.scale(.82)),mid.add(y.scale(.82)),.014,.012,
                    tint(0xffb04e,a),tint(0xffdd94,a));
        }
        g.quad(FACE,top,lip,edge,tint(0xeac083,a));
        g.line(top.subtract(lip).subtract(edge),top.subtract(lip).add(edge),.021,.021,tint(0xffe9ab,a),tint(0xffe9ab,a));
    }

    private static void ice(SpellInk g, Vec3 p, Vec3 tip, double r, int key, Dye d, double alpha) {
        Vec3 axis=tip.subtract(p).normalize(), u=side(axis), v=axis.cross(u);
        Vec3 belt=p.lerp(tip,.58+.16*seed(key+1));
        Vec3 last=polar(u,v,key).scale(r);
        for(int j=1;j<=5;j++) {
            Vec3 next=polar(u,v,key+TAU*j/5).scale(r);
            Vec3 offset=last.lerp(next,.5), w=next.subtract(last).scale(.5);
            double face=.25+.5*seed(13*key+j*71);
            int mid=tint(mix(d.shade(),d.main(),face),alpha*.86);
            g.strip(FACE,p.add(offset),belt.add(offset),w,w,tint(0x143f8b,alpha),mid,0,1);
            g.strip(FACE,belt.add(offset),tip,w,Vec3.ZERO,mid,tint(d.hot(),alpha),0,1);
            if(j%2==1) g.line(belt.add(next),tip,.011,.004,tint(d.hot(),alpha*.78),tint(d.main(),alpha));
            last=next;
        }
    }
}
