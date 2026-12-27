package dev.logos.client;

import static dev.logos.client.SpellInk.*;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.lang.Element;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

/** An interpolated projectile and its tapered wake. Photon continues to carry the detached element motes. */
final class SpellFlight {
    private final Element element;
    private final ProjectileMotion motion;
    private final ProjectilePath path;
    private final double born;
    private Vec3 dir = Z, last;
    private double distance, radius;

    SpellFlight(Element element, Vec3 p, double now) {
        this.element = element;
        motion = new ProjectileMotion(p, now);
        path = new ProjectilePath(p);
        born = now;
        last = p;
    }

    void move(Vec3 p, Vec3 heading, float size, double now) {
        motion.move(p, now);
        path.move(p);
        if (heading.lengthSqr() > .000001) dir = heading.normalize();
        radius = Math.clamp(size * .91, .085, 1.2);
        distance += last.distanceTo(p);
        last = p;
    }

    void submit(CameraRenderState camera, double now, PoseStack pose, SubmitNodeCollector out, boolean head, boolean tail) {
        Vec3 p = motion.sample(now);
        double t = now - born;
        double r = radius * (.27 + .73 * ease((p.distanceTo(camera.pos) - .25) / 1.3));
        double length = Math.min(distance, 1.1 + radius * 7.3);
        draw(camera, pose, out, g -> {
            if (tail && length > .04) trail(g, p, r, t, length);
            if (head) body(g, p, r, t);
        });
    }

    /** Only the projectile owns these silhouettes. Wings, fins and vanes rotate around the travel axis. */
    private void body(SpellInk g, Vec3 p, double r, double t) {
        Vec3 u = side(dir), v = dir.cross(u);
        Dye d = Dye.of(element);
        double roll = t*.14;
        Vec3 nose = p.add(dir.scale(r)), back = p.subtract(dir.scale(r));
        g.glow(p,r*2.49,d.main(),.43);
        boolean simple = ShaderPackOverlay.crowded() || p.distanceToSqr(g.eye)>1600;
        switch (element) {
            case PHYSICAL -> {
                // A flattened broadhead, swept shoulders and fletching. The channel is hollow.
                Vec3 front = p.add(dir.scale(1.72*r));
                for(int sign=-1; sign<=1; sign+=2) {
                    Vec3 vane = u.scale(sign*r);
                    Vec3 wing = back.add(vane.scale(.85));
                    g.strip(RIBBON,wing,front,vane.scale(.22),Vec3.ZERO,tint(d.shade(),.74),tint(d.hot(),1),0,1);
                    g.line(wing,front,.045*r,.094*r,tint(d.accent(),1),tint(d.hot(),1));
                    g.line(wing,p,.041*r,.013*r,tint(d.accent(),1),tint(d.hot(),1));
                    g.crystal(back.add(vane.scale(.68)),p.add(vane.scale(.23)),.129*r,.38,4,.2,d.shade(),d.hot(),.91);
                }
                g.crystal(back,front,.23*r,.4,4,.7,d.shade(),d.hot(),1);
                g.star(front,.84*r,.14,d.hot(),1);
            }
            case FIRE -> {
                // A tumbling cinder with bright seams and a swept mantle of molten jets.
                g.crystal(back,nose,r*.91,.47,7,roll,0x8d0c08,d.accent(),1);
                int flames=simple?4:11;
                for(int i=0;i<flames;i++) {
                    Vec3 arm=polar(u,v,i*TAU/flames+roll);
                    Vec3 shoulder=p.add(arm.scale(r*(.97+.16*Math.sin(i+t*.32))));
                    Vec3 end=back.add(arm.scale(r*.75)).subtract(dir.scale(r*(.32+.54*seed(i))));
                    g.strip(FLAME,shoulder,end,dir.cross(arm).scale(.53*r),Vec3.ZERO,
                            tint(d.main(),.94),tint(d.shade(),.12),i+t*.15,i+1.6+t*.15);
                    g.curve(nose,shoulder.add(arm.scale(r)),end,.135*r,0,tint(d.hot(),1),tint(d.main(),.3),9);
                }
                g.glow(nose,r*1.65,d.accent(),.79);
            }
            case FROST -> {
                // A hollow drill, three rows of inclined, counter-rotating ice vanes.
                g.crystal(back,p.add(dir.scale(2.01*r)),.39*r,.49,6,-roll,d.shade(),d.hot(),1);
                for(int i=0;i<(simple?3:9);i++) {
                    double f=(i%3)*.36;
                    Vec3 arm=polar(u,v,i*TAU/9 + roll);
                    Vec3 root=nose.subtract(dir.scale(f*r));
                    Vec3 fin=back.add(arm.scale(r*(.79+f*.51))).add(dir.scale((.5-f)*r));
                    g.crystal(fin,root,.195*r,.46,4,i,0x1758a4,i%2==0?d.main():d.hot(),.89);
                    g.line(fin,root,.031*r,.006*r,tint(d.hot(),1),tint(d.main(),.49));
                }
            }
            case LIGHTNING -> {
                // Never a rigid shell. New discharges jump from one rotating charge to the next.
                int n=simple ? 3 : 7;
                for(int i=0;i<n;i++) {
                    double angle=i*TAU/n+t*.28;
                    Vec3 q=p.add(polar(u,v,angle).scale(r)).add(dir.scale(.61*r*Math.sin(3*angle)));
                    Vec3 z=p.add(polar(u,v,angle+2.19).scale(r));
                    SpellMotif.fork(g,q,z,dir,r*.91,t*1.6,i*17,d.accent(),.95);
                    g.star(q,.72*r,angle,d.hot(),.91);
                    g.line(q,p,r*.032,r*.17,tint(d.accent(),1),tint(d.main(),.46));
                }
                g.glow(p,r*1.43,d.hot(),.86);
            }
            case VOID -> {
                // A rotating six-bladed iris, cut out between the blades.
                for(int i=0;i<6;i++) {
                    double angle=roll*1.66+i*TAU/6;
                    Vec3 arm=polar(g.right,g.up,angle), blade=polar(g.right,g.up,angle+1.57);
                    Vec3 hilt=p.add(arm.scale(.57*r)).subtract(dir.scale(.09*r));
                    Vec3 tip=p.add(arm.scale(1.19*r)).add(blade.scale(.96*r));
                    g.strip(RIP,hilt,tip,blade.scale(.29*r),Vec3.ZERO,tint(d.main(),1),tint(d.accent(),.77),0,1);
                    g.curve(hilt,p.add(arm.scale(1.4*r)),tip,.094*r,.006*r,tint(d.main(),1),tint(d.accent(),.93),10);
                }
                g.sprite(ECLIPSE,p,r,r,0,tint(d.main(),1));
            }
            case ARCANE -> {
                // Two interpenetrating tetrahedra, each spinning in its own plane.
                for(int n=0;n<2;n++) {
                    Vec3 pole=polar(dir,u,roll*.92+n*Math.PI);
                    Vec3 a=p.add(pole.scale(1.36*r));
                    Vec3 right=pole.cross(v);
                    for(int i=0;i<3;i++) {
                        double angle=TAU*i/3+roll*(n==0?1:-1);
                        Vec3 center=p.subtract(pole.scale(.46*r));
                        Vec3 b=center.add(polar(v,right,angle).scale(1.17*r));
                        Vec3 c=center.add(polar(v,right,angle+TAU/3).scale(1.17*r));
                        int col=tint(n==0?d.accent():d.main(),.89);
                        g.line(a,b,.051*r,.047*r,col,col);
                        g.line(b,c,.047*r,.047*r,col,col);
                        g.star(b,r*.51,roll,d.hot(),.93);
                    }
                }
                g.star(p,r*2.41,.37,d.hot(),1);
                g.glow(p,r*1.58,d.main(),.67);
            }
            case LIFE -> {
                // Two unequal pairs of wings fold in flight.
                g.crystal(back,nose,r*.24,.47,5,roll,d.shade(),d.hot(),1);
                for(int sign=-1;sign<=1;sign+=2) {
                    Vec3 wing=polar(u.scale(sign),v,.42+.68*Math.sin(t*.68));
                    for(int i=0;i<2;i++) {
                        Vec3 root=p.subtract(dir.scale(i*r*.42));
                        Vec3 fin=wing.scale(r*(i==0?1.05:.68)).add(dir.scale(r*(i==0?.43:-.55)));
                        Vec3 width=dir.scale(r*(i==0?.59:.47));
                        g.quad(PETAL,root.add(fin.scale(.86)),width,fin,tint(i==0?d.main():d.accent(),.92));
                        g.curve(root,root.add(fin).add(width),root.add(fin.scale(1.66)),.053*r,.014*r,tint(d.hot(),1),tint(0xffcfa8,.77),10);
                    }
                    g.line(nose,nose.add(dir.scale(.51*r)).add(wing.scale(.39*r)),.043*r,0,tint(d.accent(),1),0);
                }
            }
        }
    }

    private void trail(SpellInk g, Vec3 p, double r, double t, double length) {
        var points = path.samples(p, dir, length, 0);
        Dye d = Dye.of(element);
        Vec3 u = side(dir), v = dir.cross(u);
        boolean far = ShaderPackOverlay.crowded() || p.distanceToSqr(g.eye) > 24*24;
        int count = far ? 7 : 19;
        int streams = far ? 1 : switch (element) {
            case LIFE, PHYSICAL -> 3;
            case LIGHTNING, ARCANE -> 5;
            case FIRE -> 6;
            case FROST, VOID -> 4;
        };
        Vec3[] spine = new Vec3[count + 1];
        for (int i = 0; i <= count; i++) spine[i] = ProjectilePath.point(points, (float)i/count);
        for (int j = 0; j < streams; j++) {
            boolean core = j == 0;
            int brush = switch (element) {
                case FIRE -> FLAME;
                case FROST -> core ? LACE : RIBBON;
                case VOID -> core ? RIP : THREAD;
                default -> THREAD;
            };
            Vec3 previous = p, w = Vec3.ZERO;
            int color = 0;
            double flow = t*.14;
            for (int i = 0; i <= count; i++) {
                double k = (double)i/count, f = 1 - k;
                double phase = switch(element) {
                    case PHYSICAL -> j*Math.PI;
                    case FIRE -> j*1.26 + t*.23 - k*5 + .41*Math.sin(k*11+j);
                    case FROST -> j*2.094 + t*.14;
                    case LIGHTNING -> seed(397*i+j+(int)t/2)*TAU;
                    case VOID -> j*2.094 + t*.19 + 11*k;
                    case ARCANE -> j*1.57 - t*.17 - Math.floor(k*6)*.54;
                    case LIFE -> j*Math.PI + .31*Math.sin(t*.68 - k*8);
                };
                double reach = core ? 0 : r * f * switch(element) {
                    case PHYSICAL -> .71;
                    case FROST -> .88;
                    case VOID -> 1.3-.51*Math.cos(k*14);
                    case LIFE -> .82+.47*Math.sin(k*9-t*.68);
                    default -> .21+.94*Math.sin(k*3.8);
                };
                Vec3 q = spine[i].add(polar(u,v,phase).scale(reach));
                Vec3 tangent = spine[Math.max(0,i-1)].subtract(spine[Math.min(count,i+1)]);
                Vec3 n = g.cross(q, tangent);
                if (n.dot(w) < 0) n = n.scale(-1);
                double width = core ? (element == Element.FIRE ? 1.24 : element == Element.PHYSICAL ? .16 : .64)
                        : element == Element.FIRE ? .45 : .088;
                Vec3 edge = n.scale(width * r * f * (.74 + .26 * Math.sin(k*9 + t*.17 + j)));
                int hue = core ? mix(element == Element.VOID ? d.shade() : d.main(), d.shade(), k)
                        : mix(j == 1 ? d.hot() : d.accent(), d.main(), k);
                int next = tint(hue, f * (core ? .89 : 1));
                if (i > 0) g.strip(brush, previous, q, w, edge, color, next, flow + (i-1)*.22, flow + i*.22);
                if (j == 2 && (i % 4 == 0) && i > 0)
                    SpellMotif.mote(g, element, q, r*.18*f, phase, tint(d.hot(), f));
                previous = q;
                w = edge;
                color = next;
            }
        }
    }
}
