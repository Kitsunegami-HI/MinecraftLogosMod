#version 330
in vec4 pigment;
in vec2 uv;
in float distanceToEye;
flat in int brush;
flat in float phase;
out vec4 fragColor;

const float TAU = 6.28318531;

float stroke(float d, float width, float aa) {
    return 1. - smoothstep(max(0., width - aa), width + aa, abs(d));
}

float hash(vec2 p) {
    vec3 v = fract(p.xyx * vec3(.1031, .1030, .0973));
    v += dot(v, v.yzx + 33.33);
    return fract((v.x + v.y) * v.z);
}

float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3. - 2. * f);
    return mix(mix(hash(i), hash(i + vec2(1.,0.)), f.x),
               mix(hash(i + vec2(0.,1.)), hash(i + 1.), f.x), f.y);
}

// A divided limb, six cusps and a pair of interlaced rose curves. Thin strokes
// lose energy as they become smaller than one pixel rather than aliasing.
float dial(vec2 p, float r, float px) {
    float a = atan(p.y, p.x);
    float ring = stroke(r - .948, .005, px) + .45 * stroke(r - .902, .003, px);
    float sector = abs(fract(a * (48. / TAU) + .5) - .5);
    ring += stroke(sector * .12, .005, px) * stroke(r - .865, .022, px);
    float petals = abs(cos(a * 3.));
    float rose = stroke(abs(r - .53) - .285 * petals, .0048, px);
    float cut = cos(mod(a + TAU / 12., TAU / 6.) - TAU / 12.) * r;
    float facets = stroke(cut - .612, .003, px) * .68;
    float jewel = abs(r - .843) + abs(sin(3. * a)) * .42;
    return (ring + .75 * rose + facets + stroke(jewel - .062, .008, px)
        + .6 * stroke(r - .238, .005, px)) * min(1., .017 / px);
}

mat2 spin(float a) {
    float c=cos(a), s=sin(a);
    return mat2(c,s,-s,c);
}

float peak(float x) { return clamp(1.-abs(x),0.,1.); }

float polygon(vec2 p, float sides) {
    float f = TAU/sides;
    return length(p)*cos(mod(atan(p.y,p.x)+f*.5,f)-f*.5);
}

vec2 foldSector(vec2 p, float count) {
    float f = TAU/count;
    float a = mod(atan(p.y,p.x)+f*.5,f)-f*.5;
    return length(p)*vec2(cos(a),abs(sin(a)));
}

float stem(vec2 p, vec2 a, vec2 b, float w, float aa) {
    vec2 ab = b-a;
    return stroke(length(p-a-ab*clamp(dot(p-a,ab)/dot(ab,ab),0.,1.)),w,aa);
}

// Thin panes remain transparent between the metal joints. Each element gets its
// own tessellation, transmission and motion, including on the curved dome.
vec4 glass(vec2 p, float aa, int el, float t, vec3 paint, bool disc, bool sigil, bool vault) {
    float r = length(p);
    if (disc && r>1.) return vec4(0.);
    vec2 q = p * (vault ? vec2(4.,1.) : vec2(1.));
    float rim = disc ? 1.-r : vault ? p.y+1. : 1.-max(abs(p.x),abs(p.y));
    float edge = stroke(rim-.029,.008,aa) + .57*stroke(rim-.072,.0035,aa);
    float line = 0., body = .06, glaze = .20;
    vec3 tint = paint, inlay = vec3(1.,.91,.64);
    float gleam = pow(max(0.,cos(t*4. - q.x*2.+q.y*1.4)),20.);
    if (el == 0) {
        // Staggered riveted armour. Bright steel bevel, a dark recessed channel and four studs.
        vec2 tile = q*vec2(2.,3.);
        tile.x += .5*floor(tile.y);
        vec2 h = abs(fract(tile)-.5);
        float d=max(h.x,h.y*.89);
        float shoulder = max(d,(h.x+h.y)*.604);
        line = .75*stroke(shoulder-.407,.014,aa*2.) + .66*stroke(length(h-.30)-.042,.016,aa*2.);
        body = .095 + .19*stroke(shoulder-.382,.032,aa) + .13*gleam;
        glaze = .32 + .29*smoothstep(.385,.435,shoulder);
        tint = mix(vec3(.13,.17,.27),paint,.63+.27*sign(fract(tile.y)-.5));
        inlay = vec3(1.,.68,.27);
    } else if (el == 1) {
        // Obsidian cooled into plates. Heat rises inside the gaps.
        vec2 s = q*3.5;
        vec2 id = floor(s);
        float a=5., b=5.;
        for(int j=-1;j<=1;j++) for(int i=-1;i<=1;i++){
            vec2 cell = vec2(i,j);
            vec2 seed = vec2(hash(id+cell),hash(id+cell+6.3));
            vec2 delta = fract(s)-cell-.24-.52*seed;
            float f=dot(delta,delta);
            b=min(b,max(a,f));
            a=min(a,f);
        }
        float crack = sqrt(b)-sqrt(a);
        float flame = noise(s*.83+vec2(0.,-t*3.));
        line = stroke(crack,.022,.03+aa*3.)*(.27+flame*1.03);
        body = .045 + .56*exp(-10.*crack)*flame + .36*pow(max(0.,1.-rim*3.),3.);
        tint=mix(vec3(.48,.024,.008),paint,flame);
        inlay = vec3(1.,.34+.49*flame,.085);
        glaze = .36 - .21*line;
    } else if (el == 2) {
        // Diamond lattice cut with opposing steps of clear and blue ice.
        vec2 tile=spin(.7854)*q*3.;
        vec2 h=abs(fract(tile)-.5);
        float d=max(h.x,h.y);
        float lobe=abs(h.x-h.y);
        float prism=hash(floor(tile));
        float f=.5+.5*cos(t*3.+prism*TAU);
        body=.065+.12*f + (.09 + gleam*.15)*step(h.x,h.y);
        glaze=.22+.09*prism;
        tint=mix(vec3(.22,.38,.99),vec3(.75,1.,1.),h.y+f*.34);
        line=.64*stroke(d-.478,.009,aa*3.) + (.24+f*.41)*stroke(lobe,.006,aa*3.)
             + .6*stroke(h.x+h.y-.12,.011,aa*3.);
        inlay=vec3(.69,.95,1.);
    } else if (el == 3) {
        // A hexagonal Faraday mesh with moving junctions and local discharge.
        vec2 s=q*3.46, a=vec2(1.,1.732051);
        vec2 h1=mod(s,a)-a*.5, h2=mod(s+a*.5,a)-a*.5;
        vec2 h=dot(h1,h1)<dot(h2,h2) ? h1 : h2;
        vec2 w=abs(h);
        float d=.5-max(w.x,dot(w,vec2(.5,.8660254)));
        float power=pow(max(0.,cos(t*12. + dot(s-h,vec2(.44,1.11)))),5.);
        body=.045+.19*exp(-12.*d)*power;
        line=(.39+.85*power)*stroke(d,.018,aa*3.);
        line+=power*stroke(w.y-.13*(noise(s*5.+floor(t*13.))-.5),.016,.022);
        tint=vec3(.32,.29,1.);
        inlay=vec3(.39,.88,1.);
    } else if (el == 4) {
        // Parallax stars show through the veil, independently of the construct's UVs.
        vec2 sky=gl_FragCoord.xy/13.+vec2(t*.8,0.);
        vec2 point=fract(sky)-.5;
        float star=step(.86,hash(floor(sky)))*exp(-103.*dot(point,point));
        float wave=sin(10.*q.x+sin(8.*q.y+t*3.)+t*2.)*.055;
        float veil=rim+.093*noise(q*4.+t)+wave;
        line=star*.86+.52*stroke(veil-.22,.006,aa)+.35*stroke(veil-.32,.004,aa);
        body=.035+.31*exp(-5.*abs(veil-.12));
        glaze=.52+.10*sin(q.x*5.-t);
        tint=vec3(.48,.13,.98);
        inlay=vec3(.91,.52,1.);
    } else if (el == 5) {
        // A draughtsman's interlocking squares and tiny floating script bars.
        vec2 h=fract(q*2.)-.5;
        vec2 m=abs(h);
        float s=max(m.x,m.y), diamond=m.x+m.y;
        line=.62*stroke(diamond-.5,.009,aa*2.)+.63*stroke(s-.35,.007,aa*2.);
        line+=.71*stroke(diamond-.132,.016,aa*2.);
        line+=.47*stroke(s-.297,.024,aa*2.)*step(.38,sin((m.x+m.y)*105.+t*5.));
        body=.07+.19*gleam;
        tint=vec3(.94,.33,1.);
        inlay=vec3(1.,.72,.33);
    } else {
        // Stained leaves held in pointed leaded arches.
        vec2 h=fract(vec2(q.x*2.+.5,q.y+.5))-.5;
        float x=abs(h.x);
        float arch=length(vec2(x+.31,h.y*1.29))-.72;
        float vein=x-.14*abs(sin(h.y*8.));
        float sap=pow(max(0.,cos(q.y*6.-t*5.+q.x)),6.);
        line=.84*stroke(arch,.011,aa*2.)+.54*stroke(vein,.009,aa*2.)*step(x,.21);
        line+=.39*stroke(x,.008,aa*2.);
        body=.08+.16*step(arch,0.)+.09*sap;
        tint=mix(vec3(.04,.39,.28),paint,.41+.54*sap);
        inlay=vec3(.86,.99,.48);
        glaze=.26;
    }
    if(sigil) {
        vec2 u=spin(t)*p;
        float crest = 0.;
        if(el==0) crest=stroke(max(abs(u.x),abs(u.y))-.45,.012,aa)+stroke(abs(u.x)+abs(u.y)-.62,.011,aa);
        if(el==1) crest=stroke(r-.46-.102*sin(11.*atan(u.y,u.x)-r*6.),.019,aa);
        if(el==2) crest=stroke(foldSector(u,6.).y,.012,aa);
        if(el==3) crest=stroke(polygon(u,6.)-.49,.018,aa)+stroke(polygon(spin(.52)*u,6.)-.34,.007,aa);
        if(el==4) crest=stroke(length(u+vec2(.12,0.))-.4,.012,aa)+stroke(length(u-vec2(.12,0.))-.4,.012,aa);
        if(el==5) crest=dial(spin(-3.*t)*p/.73,r/.73,aa);
        if(el==6) crest=stroke(length(foldSector(u,5.)-vec2(.33,0.))-.23,.011,aa);
        line=line*.34+crest*step(r,.72)+stroke(r-.75,.009,aa)+stroke(r-.848,.025,aa)*step(.2,cos(48.*atan(u.y,u.x)));
        glaze+=.06;
    }
    float lit = clamp(line+edge,0.,1.3);
    return vec4(tint*body + inlay*lit*.78, min(.94,glaze+lit*.55));
}

// A complete ground engraving in the plane of the actual field. Work in normalized radius
// so an elaborate motif always terminates on the gameplay boundary.
vec4 domain(vec2 p, float aa, int el, float t, vec3 paint) {
    float r = length(p);
    if (r > 1.) return vec4(0.);
    float theta = atan(p.y,p.x);
    float line=0., fill=0., dark=.048;
    vec3 metal=vec3(1.,.87,.58);
    vec3 ground=paint;
    float w=max(.002,aa);
    float ring=stroke(r-.99,.004,w);
    float mask=1.-smoothstep(.988,1.,r);
    if (el==0) {
        // Bronze mosaic. Eight sword guards and a moving ratchet of sunlit metal.
        vec2 q=foldSector(p,8.);
        float blade=abs(q.x-.55)*.33+q.y;
        line=stroke(blade-.113,.007,w)+.72*stem(q,vec2(.33,0.),vec2(.73,0.),.005,w);
        line+=stem(q,vec2(.34,0.),vec2(.28,.106),.01,w);
        float sun=polygon(spin(-t)*p,8.);
        line+=stroke(sun-.242,.012,w)+stroke(sun-.162,.005,w);
        float tooth=step(.08,sin(32.*theta-4.*t));
        line+=stroke(r-.87,.01,w)+.76*stroke(r-.919,.029,w)*tooth;
        fill=step(blade,.11)*(.11+.13*sin(q.x*10.-t*4.))+.08*step(r,.25);
        dark+=.12*step(blade,.14);
        metal=vec3(1.,.71,.35);
    } else if(el==1) {
        // Solar corona and churning channels of lava emerge from a dark caldera.
        vec2 q=spin(t)*p;
        float n=noise(q*5.+1.9*noise(q*3.-t*.68));
        float a=theta-t*.6-r*3.6 + n*.63;
        float tongue=.25+.52*pow(abs(sin(a*6.)),1.7);
        float seam=abs(r-tongue);
        line=stroke(seam,.009,w)+.81*stroke(r-.247-.054*n,.015,w);
        line+=.68*stroke(r-.835-.09*n,.018,w);
        fill=.39*exp(-20.*seam)*n+.51*pow(1.-r,4.)+.12*n*step(r,tongue);
        fill+=.21*stroke(r-.864,.062,.058)*n;
        ground=mix(vec3(.98,.034,.012),vec3(1.,.56,.033),n);
        dark+=.19*(1.-n);
        metal=vec3(1.,.52,.078);
    } else if(el==2) {
        // Six main arms, each with three opposed pairs of barbs and a nested crystal.
        vec2 q=foldSector(p,6.);
        line=stem(q,vec2(.1,0.),vec2(.924,0.),.012,w);
        for(int i=0;i<3;i++) {
            float s=.26+float(i)*.187;
            line+=stem(q,vec2(s,0.),vec2(s+.185,.139),.007,w);
            line+=stem(q,vec2(s+.063,0.),vec2(s+.143,.069),.004,w);
        }
        vec2 m=foldSector(spin(.523599)*p,6.);
        line+=stroke(abs(m.x-.57)*.43+m.y-.117,.006,w);
        line+=stroke(polygon(p,6.)-.786,.006,w)+.44*stroke(polygon(p,6.)-.72,.003,w);
        line+=stroke(polygon(spin(t)*p,6.)-.174,.009,w);
        fill=.14*step(q.y,.037)+.17*step(abs(m.x-.57)*.43+m.y,.117);
        ground=mix(vec3(.13,.33,.88),paint,q.x);
        metal=vec3(.62,.98,1.);
    } else if(el==3) {
        // Radial switchyard. Pulses follow the routed corners of each circuit.
        vec2 z=spin(-t*.24)*p;
        vec2 q=foldSector(z,10.);
        line=stem(q,vec2(.19,.01),vec2(.41,.01),.007,w)
            +stem(q,vec2(.41,.01),vec2(.58,.127),.006,w)
            +stem(q,vec2(.58,.127),vec2(.82,.127),.007,w);
        line+=stroke(length(q-vec2(.82,.127))-.043,.009,w);
        line+=.69*stroke(polygon(z,10.)-.918,.005,w);
        line+=stroke(polygon(spin(t*2.)*p,5.)-.17,.014,w);
        float transit=peak((r-fract(t*1.91))/.17);
        fill=.41*transit*line+.19*exp(-39.*length(q-vec2(.82,.127)));
        line+=.47*stroke(r-.64-.097*noise(p*8.+floor(t*8.)),.004,w);
        metal=vec3(.33,.92,1.);
    } else if(el==4) {
        // A well below the floor, with a differentially rotating dust disc and parallax stars.
        vec2 sky=gl_FragCoord.xy/13.;
        float stars=step(.87,hash(floor(sky)))*exp(-76.*dot(fract(sky)-.5,fract(sky)-.5));
        vec2 q=spin(5.*log(.17+r)-2.*t)*p;
        float n=noise(q*11.);
        float spiral=sin(3.*theta+15.*log(.17+r)-6.*t);
        line=.63*stroke(spiral,.082,w*8.)*step(.33,r)*n;
        line+=.86*stroke(r-.282,.008,w)+.72*stroke(r-.88,.005,w);
        fill=.48*exp(-26.*abs(r-.295))+.19*(.5+.5*spiral)*n*step(.3,r)+stars;
        dark+=.74*(1.-smoothstep(.24,.93,r));
        ground=mix(vec3(.29,.03,.88),paint,n);
        metal=vec3(1.,.35,.72);
    } else if(el==5) {
        // An orrery of offset ellipses with a twelve-house scale and counter-rotating star polygon.
        vec2 q=spin(t)*p;
        float e=length(vec2(q.x,q.y*1.57));
        line=.75*stroke(e-.82,.005,w)+.58*stroke(length(q*vec2(1.57,1.))-.82,.004,w);
        float triangle=polygon(spin(-t)*p,3.);
        float opposite=polygon(-spin(-t)*p,3.);
        line+=stroke(min(triangle,opposite)-.374,.006,w)+stroke(r-.264,.007,w);
        line+=.6*stroke(r-.859,.005,w)+stroke(r-.954,.004,w);
        line+=stroke(r-.91,.035,w)*step(.73,sin(84.*theta-6.*t));
        line+=stroke(length(foldSector(q,12.)-vec2(.86,0.))-.044,.006,w);
        fill=.12*step(min(triangle,opposite),.37);
        metal=vec3(1.,.7,.33);
    } else {
        // Overlapping lotus leaves. Each tier opens on an independent breathing cycle.
        for(int i=0;i<3;i++) {
            float k=float(i);
            vec2 q=foldSector(spin(.71*k+.077*sin(t*3.+k))*p, 5.+k*2.);
            float size=.32+.224*k+.032*cos(t*4.+k);
            float s=q.x/size;
            float side=.18*size*sin(clamp(s,0.,1.)*3.141593);
            if(s<1. && s>.04) {
                line+=.72*stroke(q.y-side,.006,w)+.36*stroke(q.y,.003,w);
                fill+=.127*step(q.y,side);
            }
        }
        line+=.77*stroke(r-.89-.039*cos(theta*14.-t*2.),.008,w);
        ground=mix(vec3(.031,.69,.51),vec3(.76,1.,.29),1.-r);
        metal=vec3(.81,.98,.42);
    }
    float caustic=.72+.28*cos(9.*theta-4.*t+r*12.);
    float energy=min(1.14,(line*mask+ring)*min(1.,.012/w));
    return vec4(ground*(fill+.05)+mix(ground,metal,caustic)*energy*.87,
                clamp(dark+fill*.47+energy*.58,0.,.92));
}

vec4 material(vec2 p, float px, int kind, float t, vec3 paint) {
    int el = kind % 8;
    if(kind>=40 && kind<48) return domain(p,px,el,t,paint);
    return glass(p, px, el, t, paint, kind >= 24 && kind < 40, kind >= 32 && kind < 40, kind >= 48);
}

void main() {
    vec2 p = uv;
    float r = length(p);
    float px = max(.0001, .58 * max(length(dFdx(p)), length(dFdy(p))));
    float x = abs(p.x);
    vec3 color = pigment.rgb;
    float light = 0., cover = 0.;
    if (brush == 0) {
        light = .64 * exp2(-16. * x*x) + .36 * (1. - smoothstep(.0,1.,x));
        cover = .52 * light;
    } else if (brush == 1) {
        light = max(0., exp2(-7.5 * r*r) - .006);
    } else if (brush == 2) {
        vec2 q = abs(p);
        float spike = min(q.x, q.y) * (1. + 12. * max(q.x, q.y));
        light = (exp2(-28. * spike) + .65 * exp2(-16. * r)) * (1. - smoothstep(.08, 1., r));
        cover = .35 * light;
    } else if (brush == 3) {
        // Eclipse with a black centre and a narrow caustic. Sparse stars live in screen space.
        float edge = stroke(r - .73, .025, px);
        float inside = 1. - smoothstep(.71 - px, .76 + px, r);
        vec2 s = gl_FragCoord.xy / 8.;
        float stars = step(.94, hash(floor(s))) * stroke(length(fract(s) - .5), .066, .06);
        light = edge + inside * (.022 + stars + .27 * pow(min(1., r/.74), 7.));
        cover = inside;
    } else if (brush == 4 || brush == 5) {
        float y = abs(p.y);
        float d = brush == 4 ? x + y : abs(p.x + .22 * (1. - y*y)) + y*y;
        float shape = 1. - smoothstep(.89 - px, .93 + px, d);
        float facet = p.x < 0. ? .38 : .85;
        if (p.y < 0.) facet *= .72;
        light = shape * (facet + .7 * stroke(d-.84, .04, px) + .54 * stroke(p.x, .026, px));
        cover = shape * .88;
    } else if (brush == 6 || brush == 10) {
        // Advected folded streamers. Y is travelled distance, in the moving frame of the spell.
        vec2 q = p * vec2(1.65, 1.3);
        float curl = noise(q + 2.7 * noise(q * .74)) - .5;
        float veins = noise(vec2(7. * p.x + 4. * curl, p.y * 2.));
        float d = abs(p.x + curl * .57);
        float fade = 1. - smoothstep(.5, 1., x);
        if (brush == 6) {
            float flame = .96 - d * 1.6 + curl * .88 + (veins - .5) * .5;
            light = smoothstep(.05,.86,flame) * fade;
            color *= mix(vec3(.86,.21,.14), vec3(1.,1.34,1.05), smoothstep(.15,1.,flame));
            cover = .78 * light;
        } else {
            light = fade * (.16 + .7 * stroke(d - .38, .026, px) + .4 * veins * veins);
            cover = fade * (.92 - .35 * veins);
        }
    } else if (brush == 7) {
        light = dial(p, r, px);
        cover = .78 * light;
    } else if (brush == 8) {
        light = .9 * stroke(r - .84, .012, px) + .15 * stroke(r - .84, .1, px);
        cover = light * .55;
    } else if (brush == 9) {
        float inside = 1. - smoothstep(.79-px, .84+px, r);
        light = inside * (.38 + .53 * smoothstep(.26,.84,r) + .17 * p.y
                + .72 * exp2(-16. * dot(p - vec2(-.2,.34),p - vec2(-.2,.34))));
        cover = inside;
    } else if (brush == 12) {
        light = .78 + .45 * smoothstep(.56,.99,x);
        cover = .91;
    } else if (brush == 13) {
        light = (1.-x*x) * (.32+.68*exp2(-8.*x*x));
        cover = .16*light;
    } else if (brush == 14) {
        float rim = abs(p.x + .088*(noise(vec2(2.,p.y*7.))-.5));
        light = .015 + .88*stroke(rim-.76,.062,min(.14,px)) + .12*smoothstep(.45,.8,rim);
        cover = 1.-smoothstep(.78,1.,rim);
        light *= 1.-smoothstep(.81,1.,x);
    } else if (brush == 15) {
        float grain = noise(vec2(9.*p.x,p.y*1.6));
        light = (.22+.46*grain+.29*grain*grain+.58*stroke(x-.89,.035,.035))*(1.-smoothstep(.89,1.,x));
        cover = light*.72;
    } else if (brush >= 16) {
        fragColor = material(p, px, brush, phase, pigment.rgb) * pigment.a * smoothstep(.14,.54,distanceToEye);
        return;
    } else {
        float cloud = noise(p * 4. + noise(p * 3.) * 2.6);
        light = (.08 + cloud * cloud) * (1. - smoothstep(.1,1.,r));
        cover = light * .85;
    }
    float k = pigment.a * smoothstep(.075, .23, distanceToEye);
    fragColor = vec4(color * light * k, min(1., cover * k));
}
