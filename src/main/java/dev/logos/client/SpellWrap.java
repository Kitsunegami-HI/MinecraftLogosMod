package dev.logos.client;

import static dev.logos.client.SpellInk.*;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import org.joml.Vector3f;
import dev.logos.lang.Element;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** The weapon is the emitter. Keep surface sockets stable through a swing and let the shed material
 * travel independently of the next hand pose, including a switch from a blade to a bare fist. */
final class SpellWrap {
    private record Socket(Vec3 at, Vec3 outward) {}
    private static final WeakHashMap<ItemSurface, List<Socket>> OUTLINES = new WeakHashMap<>();
    private static final List<Trace> TRACES = new ArrayList<>();

    private static List<Socket> sample(ItemSurface s) {
        var random = RandomSource.create(76123);
        List<Socket> list = new ArrayList<>();
        Vector3f pos = new Vector3f(), normal = new Vector3f();
        for (int i=0;i<36;i++) {
            s.sample(random,true,pos,normal);
            list.add(new Socket(new Vec3(pos),new Vec3(normal)));
        }
        return list;
    }

    private final SpellInk g;
    private final Vec3 center, axis, x, z;
    private final double length, r, t;
    private final Dye d;
    private final List<Socket> edge;

    SpellWrap(SpellInk pen, ItemSurface surface, Element element, double time, boolean fist) {
        g=pen;
        center=new Vec3(surface.center);
        axis=new Vec3(surface.axis);
        x=new Vec3(surface.across);
        z=new Vec3(surface.out);
        length=surface.length() * (fist ? 1.38 : 1);
        r=Math.clamp(surface.radius*(fist ? 1.87 : 1.38), .064*length, .62*length);
        t=time;
        d=Dye.of(element);
        edge=OUTLINES.computeIfAbsent(surface,SpellWrap::sample);
    }

    private Vec3 at(double s) { return center.add(axis.scale((s-.5)*length)); }
    private Vec3 radial(double angle) { return polar(x,z,angle); }

    void paint(Element el) {
        if (length < .005) return;
        switch(el) {
            case PHYSICAL -> temper();
            case FIRE -> coals();
            case FROST -> rime();
            case LIGHTNING -> charge();
            case VOID -> eclipse();
            case ARCANE -> inscription();
            case LIFE -> bramble();
        }
    }

    private void temper() {
        for (int sign=-1;sign<=1;sign+=2) {
            Vec3 offset=x.scale(sign*r);
            for (int j=0;j<3;j++) {
                double k=frac(t*.046+j/3.);
                Vec3 p=at(.16+.54*k).add(offset);
                g.curve(p,at(.66+.28*k).add(offset.scale(1.94)),at(1.08),
                        .043*length,.001,tint(d.accent(),.82*Math.sin(k*Math.PI)),tint(d.hot(),.36),14);
            }
            g.line(at(.16).add(offset),at(1.06),.024*length,.003,tint(d.hot(),.9),tint(d.hot(),.63));
        }
        double f=frac(.035*t);
        double size=r*(.8+.98*f);
        g.arc(at(.13+.81*f),x.scale(size),z.scale(size),0,TAU,length*.019,tint(d.hot(),.87*Math.sin(Math.PI*f)),30);
        for(int i=1;i<edge.size();i+=2) {
            Socket s=edge.get(i);
            double u=frac(.074*t+seed(i));
            double alpha=Math.sin(Math.PI*u);
            g.line(s.at,s.at.add(s.outward.scale(r*alpha)).add(axis.scale(.24*length*u)),
                    .033*length*alpha,0,tint(d.hot(),.79*alpha),0);
        }
    }

    private void coals() {
        for (int i=0;i<edge.size();i++) {
            Socket s=edge.get(i);
            double cycle=frac(t*(.034+.024*seed(i))+seed(i+31));
            double f=Math.sin(cycle*Math.PI);
            Vec3 start=s.at.add(s.outward.scale(length*.012));
            Vec3 tip=start.add(s.outward.scale((.41+seed(i+4))*r*f))
                    .add(g.up.scale(length*(.07+.25*cycle))).add(g.right.scale(.039*length*Math.sin(t*.35+i)));
            Vec3 w=g.right.scale(length*(.016+.063*f));
            g.strip(FLAME,start,tip,w,w.scale(.065),tint(d.main(),.89*f),tint(d.shade(),0),i+t*.13,i+2.1+t*.13);
            if (i%3==0) g.glow(start,.15*length,d.main(),.42*f);
            g.line(start,tip,.013*length*f,0,tint(d.hot(),.79*f),0);
        }
    }

    private void rime() {
        for(int i=0;i<edge.size();i++) {
            Socket s=edge.get(i);
            double v=frac(t*.016+seed(i+27));
            double f=ease(v*5)*ease((1-v)*3);
            Vec3 q=s.at.add(s.outward.scale((.4+seed(i+6))*.89*r*f)).add(axis.scale(length*.081*f));
            g.crystal(s.at,q,length*.028*f,.34,4,i,d.shade(),d.hot(),.86*f);
            if(i%4==0) g.star(q,length*.13,.62,d.hot(),Math.pow(f,8));
            g.glow(s.at,r*.94,d.main(),.18*f);
        }
        for(int i=0;i<6;i++) {
            double k=frac(t*.018+i*.167);
            Vec3 mid=at(k).add(z.scale(.48*r));
            g.line(mid,mid.add(x.scale(i%2==0?r:-r)).add(axis.scale(.14*length)),.008*length,0,
                    tint(d.hot(),Math.sin(Math.PI*k)),tint(d.main(),0));
        }
    }

    private void charge() {
        for (int i=0;i<11;i++) {
            int id=(int)Math.floor(t*.37+i*.27);
            Vec3 p=edge.get(Math.floorMod(17*id+i*7,edge.size())).at;
            Vec3 q=edge.get(Math.floorMod(17*id+i*7+11,edge.size())).at;
            Vec3 bend=radial(i*2.4+t*.18);
            double strength=.54+.46*Math.cos(t*.76+i);
            SpellMotif.fork(g,p,q,bend,r*(1+seed(i)),t,i*23,i%3==0?d.hot():d.accent(),strength);
            g.glow(p,.94*r,d.main(),strength*.58);
        }
        for (int j=0;j<2;j++) {
            Vec3 u=radial(j*Math.PI+t*.13);
            Vec3 p=at(.19).add(u.scale(r)), q=at(.95);
            SpellMotif.fork(g,p,q,u,r*1.52,t,j+43,d.hot(),.95);
            g.star(p,.15*length,t*.15,d.accent(),.77);
        }
    }

    private void eclipse() {
        // Parallel rifts, torn apart at the hilt and swallowed at the tip.
        for (int i=0;i<5;i++) {
            double rot=i*TAU/5-t*.046;
            Vec3 u=radial(rot), v=radial(rot+Math.PI/2);
            double f=frac(t*.021+seed(i));
            Vec3 p=at(.06+.18*f).add(u.scale(1.28*r));
            Vec3 q=at(.93+.08*f).add(v.scale(.61*r));
            g.strip(RIP,p,q,v.scale(r*.58),u.scale(.02*r),tint(d.main(),.96),tint(d.accent(),.65),i+t*.073,i+t*.073+2);
            g.curve(at(.48).add(u.scale(r*2.7*(1-f))),p,q,length*.009,0,tint(d.accent(),.67),0,12);
            g.sprite(SHARD,at(.88*f).add(u.scale((2.48-1.52*f)*r)),.024*length,.046*length,rot,tint(d.main(),Math.sin(Math.PI*f)));
        }
    }

    private void inscription() {
        for(int j=0;j<2;j++) {
            double k=.5+.32*Math.sin(t*.055+j*Math.PI);
            Vec3 p=at(k);
            double size=r*(1.47+.27*j);
            g.arc(p,x.scale(size),z.scale(size),0,TAU,.009*length,tint(d.accent(),.87),28);
            for(int i=0;i<9;i++) {
                double angle=i*TAU/9+t*(j==0?.064:-.046);
                Vec3 v=radial(angle+1.57);
                Vec3 c=p.add(radial(angle).scale(size));
                double h=.039*length;
                int col=tint(i%3==0?d.hot():d.main(),.87+.13*Math.cos(t*.28+i));
                g.line(c.subtract(axis.scale(h)),c.add(axis.scale(h)),h*.24,h*.24,col,col);
                for(int n=0;n<2;n++) {
                    Vec3 b=c.add(axis.scale(h*(n-.5)));
                    g.line(b,b.add(v.scale((n==0?1:-1)*h*.81)).add(axis.scale(h*(i%3-1)*.55)),h*.19,h*.17,col,col);
                }
                if (i%3==0) g.star(c,h*1.8,angle,d.accent(),.9);
            }
        }
    }

    private void bramble() {
        Vec3 last=at(.015);
        for(int j=1;j<=58;j++) {
            double f=j/58., t0=f*15+.45*Math.sin(t*.051);
            Vec3 u=radial(t0), v=radial(t0+Math.PI/2);
            Vec3 p=at(f).add(u.scale(r*(.96+.33*Math.sin(Math.PI*f))));
            double sap=Math.pow(Math.max(0,Math.cos(f*9-t*.17)),6);
            int color=tint(mix(d.main(),d.hot(),sap),.89);
            g.line(last,p,.029*length,.026*length,tint(d.shade(),.94),tint(d.main(),.94));
            g.line(last,p,.009*length,.009*length,color,color);
            if (j%5==1) {
                double leaf=.047*length*(1+.26*Math.cos(j+t*.082));
                Vec3 tip=u.scale(leaf).add(axis.scale(leaf));
                g.quad(PETAL,p.add(tip.scale(.72)),v.scale(leaf*.66),tip,tint(j%3==0?d.accent():d.main(),.91));
                g.line(p,p.add(u.scale(.54*r)).subtract(axis.scale(.05*length)),.019*length,0,tint(0xffba83,.91),0);
            }
            last=p;
        }
        g.glow(last,.16*length,d.accent(),.4);
    }

    private static final class Trace {
        final Vec3 root, velocity;
        final Element el;
        final double r, spin;
        final int life;
        int age;
        Trace(Element el, Vec3 p, Vec3 velocity, double size, double spin, int life) {
            this.el=el;
            root=p;
            this.velocity=velocity;
            r=size;
            this.spin=spin;
            this.life=life;
        }

        void paint(SpellInk pen, double pt) {
            double t=age+pt, k=unit(t/life), a=1-ease(k);
            Vec3 p=root.add(velocity.scale(t));
            Dye palette=Dye.of(el);
            switch (el) {
                case PHYSICAL -> pen.line(root,p,r*.73*a,.002,tint(palette.hot(),a*.5),0);
                case FIRE -> pen.sprite(SHARD,p,r*.43*a,r*1.31*a,spin,tint(palette.accent(),a));
                case FROST -> pen.sprite(SMOKE,p,r*3,r*3,spin+k,tint(palette.main(),a*.35));
                case LIGHTNING -> SpellMotif.fork(pen,p,p.add(velocity.scale(3)),UP,r*2,t,(int)spin,palette.accent(),a);
                case VOID -> pen.sprite(EDGE,root.lerp(p,1-k),r*a,r*a,spin,tint(palette.main(),a));
                case ARCANE -> pen.star(p,r*1.9*a,spin+k,palette.accent(),a);
                case LIFE -> pen.sprite(PETAL,p,r*.53,r,spin+4*k,tint(palette.main(),a));
            }
        }
    }

    static void emit(SurfaceAuras.Emitter emitter, RandomSource random, int room) {
        int count=Math.min(room, Math.min(9, 1+(int)(emitter.moved()*14)));
        for (int i=0;i<count;i++) {
            Vector3f p=new Vector3f(), n=new Vector3f();
            emitter.surface.sample(random,true,p,n);
            double scale=emitter.scale();
            Vec3 pos=emitter.world(p, (i+1f)/count);
            Vec3 vel=emitter.direction(n).normalize().scale(.022*scale);
            double rise=switch(emitter.wrap) {
                case FROST, LIFE -> -.025;
                case FIRE, PHYSICAL -> .055;
                default -> .008;
            };
            TRACES.add(new Trace(emitter.wrap,pos,vel.add(0,rise*scale,0),scale*(.023+.038*random.nextFloat()),
                    random.nextFloat()*TAU,7+random.nextInt(11)));
        }
    }

    static int count() { return TRACES.size(); }
    static void clear() { TRACES.clear(); OUTLINES.clear(); }
    static void tick() { TRACES.removeIf(v -> ++v.age>=v.life); }
    static void world(SpellInk g, double pt) {
        for (Trace trace : TRACES) trace.paint(g,pt);
    }
}
