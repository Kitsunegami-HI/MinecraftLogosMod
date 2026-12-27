package dev.logos.client;

import static dev.logos.client.SpellInk.*;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.logos.lang.Element;
import dev.logos.runtime.Vfx;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A held stream flows along the interpolated segment. A ray strikes all at once, then sheds its light. */
final class SpellStream implements RayVisual {
    private final Element element;
    private final boolean wake;
    private Vec3 from, to;
    private Vfx.RayEnd end;
    private int age;

    SpellStream(Element element, boolean wake) {
        this.element = element;
        this.wake = wake;
    }

    @Override public boolean legacy() { return false; }

    @Override public void start(Level level, Vec3 from, Vec3 to, Vfx.RayEnd end) {
        this.from = from;
        this.to = to;
        this.end = end;
    }

    private int life() { return wake ? 126 : end == Vfx.RayEnd.LINK ? 28 : 110; }

    @Override public boolean tick(Level level) { return ++age < life(); }

    @Override public void submit(Level level, CameraRenderState camera, float pt, PoseStack pose, SubmitNodeCollector out) {
        if (from.distanceToSqr(to) < .0025) return;
        double time = age + pt;
        draw(camera, pose, out, g -> {
            boolean link = end == Vfx.RayEnd.LINK;
            double flash = wake ? 0 : 1 - ease((time - 2) / (link ? 11 : 7));
            if (flash > 0) new RayStrike(g,element,from,to,end,time,flash).draw(element);
            if (time > 2 || wake) echo(g, time, (wake ? 1 : ease((time - 2) / 4)) * (1 - ease(time / life())));
        });
    }

    private void echo(SpellInk g, double t, double a) {
        Vec3 dir = to.subtract(from).normalize();
        Vec3 u = side(dir), v = dir.cross(u);
        Dye d = Dye.of(element);
        int n = Math.clamp((int)(from.distanceTo(to) * 3), 7, ShaderPackOverlay.crowded() ? 12 : 72);
        if (wake && t < 17) {
            double w = .064 * (1-ease(t/17));
            g.line(from,to,w,w,tint(d.main(),.24*a),tint(d.hot(),.72*a));
        }
        if (element == Element.VOID || element == Element.PHYSICAL) {
            double blink = element == Element.VOID ? 1 : .46 + .54 * Math.cos(t * .53);
            g.line(from, to, .024 * a, .024 * a, tint(d.main(), .22*a*blink), tint(d.hot(), a*blink));
            return;
        }
        for (int i = 0; i < n; i++) {
            double k = seed(i + 19), f = (i + k) / n;
            Vec3 p = from.lerp(to, f);
            if (p.distanceToSqr(g.eye) < 1.45) continue;
            if (element == Element.LIGHTNING) {
                if (frac(t * .048 + k) < .11)
                    SpellMotif.fork(g, p, p.lerp(to, .7 / n / (1.1-f)), polar(u, v, 32*k), .28, t, i, d.main(), .82*a);
                continue;
            }
            double lift = element == Element.LIFE || element == Element.FROST ? -.012 : .012;
            p = p.add(polar(u, v, i * 2.4 + t * .05).scale((.032 + t * .004) * k)).add(0, t * lift * k, 0);
            if (element == Element.FIRE || element == Element.FROST)
                g.sprite(SMOKE, p, .32 + t*.004, .38 + t*.004, k*9 + t*.013, tint(element == Element.FIRE ? 0x947376 : d.main(), .36*a));
            if (i % 2 == 0 || element == Element.LIFE)
                SpellMotif.mote(g, element, p, (.037 + .062*k) * a, k*8 + t*.08, tint(d.accent(), .83*a));
        }
    }

    /** Length has already been clamped to the growing end by FxRender. */
    static void paint(SpellInk g, Element e, Vec3 from, Vec3 to, double r, double t, double strength, boolean motes, boolean crown) {
        double len = from.distanceTo(to);
        if (len < .05) return;
        Vec3 axis = to.subtract(from).scale(1 / len);
        Vec3 x = side(axis), y = axis.cross(x);
        Vec3 normal = g.cross(from, axis);
        Dye d = Dye.of(e);
        r = Math.min(r, .17 + len * .16);
        double near = .15 + .85 * ease((from.distanceTo(g.eye) - .55) / 2.1);
        double endScale = ease((to.distanceTo(g.eye) - .26) / 1.8);
        int samples = Math.clamp((int)(len * (e == Element.LIGHTNING ? 6 : 16)), 20, 144);
        boolean far = ShaderPackOverlay.crowded() || from.lerp(to, .5).distanceToSqr(g.eye) > 36*36;
        if (far) samples = Math.min(32, samples);
        boolean solid = e != Element.LIGHTNING && e != Element.PHYSICAL;
        if (solid) {
            int brush = switch (e) {
                case FIRE -> FLAME;
                case VOID -> RIP;
                case FROST -> RIBBON;
                case LIFE -> GRADIENT;
                default -> LACE;
            };
            double width = r * (e == Element.FIRE ? 1.07 : e == Element.VOID ? .61 : .47);
            int color = tint(d.main(), strength * (e == Element.VOID ? 1 : .8));
            // Break the tube near the muzzle, keeping its taper local even on very long casts.
            Vec3 prev = from, offset = normal.scale(width * near);
            double flow = t * (e == Element.VOID ? .18 : -.21);
            for (int i = 1; i <= samples; i++) {
                double s = len * i / samples;
                Vec3 p = from.add(axis.scale(s));
                double w = near + (1-near) * ease(s/2.8);
                double swell = switch (e) {
                    case VOID -> .48 + 1.84*Math.pow(s/len,4) + .67*Math.pow(1-s/len,4);
                    case FIRE -> 1.18 + .29*Math.sin(s*3.6-t*.43) + .22*Math.sin(5.7*s-t*.28);
                    case FROST -> 1.09;
                    default -> 1 + .12*Math.sin(s*5-t*.37);
                };
                Vec3 n = normal.scale(width*w*swell);
                g.strip(brush, prev, p, offset, n, color, color, flow + (s-len/samples)*1.5, flow + s*1.5);
                prev = p;
                offset = n;
            }
        }
        if (e != Element.VOID && e != Element.LIGHTNING) {
            double w = r * (e == Element.PHYSICAL ? .067 : .21);
            g.line(from, to, w*near, w, tint(d.hot(), strength*near), tint(d.hot(), strength));
        }
        int strands = far && e != Element.PHYSICAL ? 2 : switch (e) {
            case FIRE -> 5;
            case FROST, ARCANE -> 3;
            case LIGHTNING, LIFE, VOID -> 4;
            case PHYSICAL -> 0;
        };
        for (int j = 0; j < strands; j++) {
            Vec3 prev = from;
            Vec3 old = Vec3.ZERO;
            int before = 0;
            double angle = TAU*j/strands;
            for (int i = 1; i <= samples; i++) {
                double k = (double)i / samples, s = k*len;
                double open = Math.min(1, Math.min(s, len-s) / Math.max(.12, 2*r));
                double taper = near + (1-near)*ease(s / 2.8);
                double phase = angle + s * Math.min(2.6, 32/len) - t*.16;
                double radius = switch (e) {
                    case LIGHTNING -> j == 0 ? .21 : .54 + j*.13;
                    case FIRE -> .45 + .31*Math.sin(s*2 - t*.42 + j) + .16*Math.sin(phase*2);
                    case VOID -> .62 + .22*Math.cos(phase*1.3);
                    case LIFE -> .25 + .72*Math.abs(Math.sin(s*1.86 - t*.08 + j*1.57));
                    case ARCANE -> .81 * Math.cos(s*1.38 - t*.12);
                    case FROST -> .56;
                    default -> 0;
                };
                if (e == Element.FROST) phase = angle + t*.06;
                if (e == Element.LIGHTNING) {
                    int key = (int)Math.floor(t * .48) + i*331 + j*1693;
                    phase += seed(key) * 3.4;
                    radius *= .44 + .8*seed(key+27);
                }
                Vec3 arm = polar(x, y, phase).scale(r * open * taper * radius);
                Vec3 next = from.lerp(to, k).add(arm);
                double shine = .5 + .5 * Math.cos(phase + s*2.1);
                double w = (e == Element.LIGHTNING && j == 0 ? .132 : .042 + .05*shine) * r * taper;
                Vec3 edge = normal.scale(w);
                int rgb = j == 0 ? d.hot() : j%2 == 1 ? d.main() : d.accent();
                int color = tint(rgb, strength * (.48 + .5*shine) * taper);
                g.strip(THREAD, prev, next, old, edge, before, color, 0, 1);
                prev = next;
                old = edge;
                before = color;
            }
        }

        int nodes = Math.clamp((int)(len / 1.6), 1, far ? 3 : 12);
        for (int i = 0; i < nodes; i++) {
            double k = frac((i + t * (e == Element.VOID ? -.053 : .047)) / nodes);
            Vec3 p = from.lerp(to, k);
            double a = strength * Math.sin(k*Math.PI) * ease((p.distanceTo(g.eye)-.8)/2);
            if (a < .03) continue;
            double size = r * (1 + .24 * Math.sin(i*5.3+t*.21));
            switch (e) {
                case PHYSICAL -> {
                    // Supersonic slipstream. Long opposed wakes stretch downstream of each pulse.
                    for (int j=0;j<4;j++) {
                        Vec3 arm=polar(x,y,j*Math.PI*.5+t*.041).scale(size*1.26);
                        Vec3 bottom=p.subtract(axis.scale(Math.min(len*k,.85))).add(arm);
                        g.curve(bottom,p.add(arm),p,.018*size,.16*size,tint(d.main(),0),tint(d.accent(),a),12);
                    }
                }
                case ARCANE -> {
                    double scale = size * 1.39;
                    Vec3 u = polar(x, y, t*.083), v = axis.cross(u);
                    g.quad(SEAL, p, u.scale(scale), v.scale(scale), tint(d.accent(), a*.94));
                    g.arc(p, u.scale(scale), v.scale(scale), 0, TAU, .033*r, tint(d.hot(), a*.9), 24);
                    for(int j=0;j<6;j++) {
                        Vec3 edge=polar(u,v,j*TAU/6);
                        g.line(p.add(edge.scale(scale)),p.add(edge.scale(1.36*scale)),.044*r,0,tint(d.accent(),a),0);
                    }
                }
                case VOID -> g.arc(p, x.scale(r*1.51), y.add(axis.scale(.58)).scale(r*1.51),
                        i+t*.095, 5.6, r*.049, tint(d.accent(), a), 28);
                case LIGHTNING -> SpellMotif.fork(g, p, p.add(axis.scale(Math.min(1, (1-k)*len))), polar(x,y,i*2.4), r*1.9, t, i, d.accent(), a);
                case LIFE -> {
                    Vec3 arm=polar(x,y,t*.1+i*2.4);
                    Vec3 petal=p.add(arm.scale(size*.94));
                    for (int k1=-1;k1<=1;k1++) {
                        Vec3 shoot=arm.add(axis.cross(arm).scale(k1*.78));
                        g.quad(PETAL,p.add(shoot.scale(size*.83)),shoot.cross(axis).scale(size*.26),
                                axis.add(shoot).scale(size*.66),tint(k1==0?d.accent():d.main(),a));
                    }
                    g.star(petal,.44*size,i,d.hot(),a);
                }
                case FROST -> {
                    for (int j=0;j<3;j++) {
                        Vec3 u = polar(x,y,t*.08+i*2.4+TAU*j/3);
                        Vec3 start=p.add(u.scale(r*.81)).subtract(axis.scale(Math.min(len*k,1.54*r)));
                        g.crystal(start,p.add(axis.scale(Math.min((1-k)*len,1.1*r))),.22*r,.52,4,t*.08,
                                d.shade(),d.hot(),a);
                    }
                }
                case FIRE -> {
                    g.glow(p, r*1.8, d.accent(), a*.36);
                    Vec3 u=polar(x,y,i+t*.13);
                    g.strip(FLAME,p,p.add(u.scale(.91*r)).subtract(axis.scale(1.7*r)),normal.scale(.55*r),
                            Vec3.ZERO,tint(d.accent(),a),0,i-t*.2,i-t*.2+1.6);
                }
            }
        }
        if (motes && !far) {
            for (int i = 0; i < nodes * 7; i++) {
                double k = frac(seed(i+5) + t*(.11 + .08*seed(i))/len);
                double f = Math.sin(k*Math.PI);
                Vec3 p = from.lerp(to,k).add(polar(x,y,i*2.4 + .052*t).scale(r*(.6 + seed(i+13)*1.35)*f));
                if (p.distanceToSqr(g.eye) < 1.8) continue;
                SpellMotif.mote(g,e,p,r*(.045 + .091*seed(i+37)),i + t*.073,tint(i%3 == 0 ? d.hot() : d.accent(), f*strength));
            }
        }
        if (crown && endScale > 0) {
            Vec3 p = to.subtract(axis.scale(.046));
            outlet(g,e,d,p,axis,x,y,r*endScale,t,strength);
            g.glow(p, r*3, d.main(), .17*strength*endScale);
        }
        g.star(from, 1.85*r*near, .18, d.hot(), .87*strength);
    }

    /** The sustained end vents along its axis. It always follows the visible end of the stream. */
    private static void outlet(SpellInk g, Element e, Dye d, Vec3 p, Vec3 dir, Vec3 x, Vec3 y, double r, double t, double a) {
        if (e == Element.LIGHTNING || e == Element.PHYSICAL) return; // contact is drawn by their own simulations
        if (e == Element.ARCANE) {
            for (int j=0;j<2;j++) {
                double angle=t*(j==0?.12:-.15);
                double size=r*(1.22-j*.33);
                Vec3 u=polar(x,y,angle).scale(size);
                Vec3 c=p.subtract(dir.scale(r*(.08+j*.58)));
                g.quad(SEAL,c,u,dir.cross(u),tint(j==0?d.accent():d.main(),a));
                g.arc(c,u,dir.cross(u),0,TAU,.039*r,tint(d.hot(),a),36);
            }
            g.star(p,r*1.6,t*.06,d.accent(),a);
            return;
        }
        if(e == Element.VOID) g.sprite(ECLIPSE,p,r*1.32,r*1.32,t*.08,tint(d.main(),a));
        for(int i=0;i<9;i++) {
            Vec3 u=polar(x,y,TAU*i/9+t*.064), v=dir.cross(u);
            double k=frac(t*.054+seed(i));
            Vec3 tip=p.add(u.scale(r*(1+.41*Math.sin(k*Math.PI))));
            switch(e) {
                case FROST -> g.crystal(p,tip.subtract(dir.scale(r*(.42+k))),r*.16,.25,5,t*.04+i,d.shade(),d.hot(),a*Math.sin(k*Math.PI));
                case FIRE -> g.curve(p,tip.add(u.scale(.53*r)),tip.subtract(dir.scale(k*r*1.92)),r*.29,0,tint(d.main(),a),0,10);
                case VOID -> g.curve(tip.add(v.scale(r*.8)),tip.subtract(dir.scale(r*1.4)),p,
                        .013*r,.093*r,tint(d.accent(),0),tint(d.main(),a),14);
                case LIFE -> g.quad(PETAL,p.lerp(tip,.56),v.scale(.29*r),u.subtract(dir.scale(.45)).scale(.65*r),
                        tint(i%3==0?d.accent():d.main(),a*.93));
                default -> {}
            }
        }
    }
}
