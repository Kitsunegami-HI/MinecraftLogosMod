#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
// A void vein's tear in the ground (VoidVeinVisual), on the field-line vertex stage: a strip lying on the surface along
// where the head crawled, texCoord0.x running along it in blocks, texCoord0.y across it in blocks from its middle.
// Through the slit the ground is only a thin crust over the void: its torn faces lit violet, dimming downward, and
// under it the end portal's stars on planes one under another with the void's nebula drifting between them, seen in
// parallax and fixed in the world, so the slit reads as a hole rather than paint. fieldParam carries how far the view
// goes across and along for each block it goes down into the surface (x * 250 + 16384 in the second UV, which the
// vertex stage divides by 1000); both are affine over the flat strip, so they interpolate exactly. Round the slit its
// lips glow and a web of cracks (Sampler0, void/curse_filament) runs out into the ground. AuraTex is the void nebula
// (void_beam/aura), also the noise the lips are torn by. The vertex colour carries numbers: r the slit's half width
// (/ SLIT blocks), g how fresh the tear is (it burns pale), b the strip's half width (/ STRIP blocks), a how much shows.
uniform sampler2D Sampler0;
uniform sampler2D StarTex;
uniform sampler2D AuraTex;
in vec4 vertexColor;
in vec2 texCoord0;
in vec2 fieldParam;
out vec4 fragColor;

const float SLIT = 2.0, STRIP = 4.0;
const vec3 VIOLET = vec3(.604, .157, 1.0), PALE = vec3(.86, .7, 1.0), DEEP = vec3(.012, .002, .035), DUSK = vec3(.17, .03, .36);

float cloud(vec2 p) {
    return texture(AuraTex, p).r;
}

// Under the crust: four planes of stars, the deeper ones denser, smaller and dimmer, and the nebula between them.
vec3 abyss(vec2 at, vec2 ray, float crust, float seconds) {
    vec3 color = DEEP;
    for (int i = 0; i < 4; i++) {
        float layer = float(i);
        float depth = crust + .25 + layer * .5 + layer * layer * .35;
        vec2 p = at + ray * depth;
        float angle = 1.1 + layer * 2.3;
        mat2 turn = mat2(cos(angle), -sin(angle), sin(angle), cos(angle));
        vec2 uv = turn * p * (.22 + .12 * layer) + vec2(.31 * layer, seconds * (.004 + .002 * layer));
        vec3 s = texture(StarTex, uv).rgb;
        float star = smoothstep(.3 + .05 * layer, .8, max(s.r, max(s.g, s.b)));
        // Each star breathes on its own.
        star *= .65 + .35 * sin(seconds * (1.3 + layer) + dot(floor(uv * 64.0), vec2(12.9898, 78.233)));
        color += star * mix(vec3(1.0), VIOLET, layer / 3.0) * (1.9 - .38 * layer);
    }
    float near = cloud((at + ray * (crust + .8)) * .25 + vec2(seconds * .015, -seconds * .009));
    float far = cloud((at + ray * (crust + 2.4)) * .14 - vec2(seconds * .007, seconds * .005));
    color += mix(DUSK, VIOLET, .35) * smoothstep(.5, 1.0, near) * .42 + DUSK * smoothstep(.45, 1.0, far) * .35;
    return color;
}

void main() {
    float seconds = GameTime * 1200.0;
    float u = texCoord0.x, x = texCoord0.y;
    vec2 ray = (fieldParam * 1000.0 - 16384.0) / 250.0;
    float open = vertexColor.r * SLIT, strip = vertexColor.b * STRIP, fresh = vertexColor.g, shown = vertexColor.a;
    // The slit wanders across the strip, and its lips are ragged.
    float centre = (cloud(vec2(u * .07, .43)) - .5) * strip * .35;
    float rag = .62 + .55 * cloud(vec2(u * .38, .17)) + .35 * (cloud(vec2(u * 1.9, .71)) - .5);
    float lipAt = open * rag;
    float d = abs(x - centre) - lipAt;
    // The rim of light a hair either side of the lip, whiter while the tear is fresh.
    float q = d / (.016 + .025 * open);
    float rim = exp(-q * q);
    vec3 hot = mix(PALE, vec3(1.0), fresh * .7);
    vec4 result;
    if (d < 0.0) {
        float crust = .05 + .2 * open;
        float side = ray.x >= 0.0 ? 1.0 : -1.0;
        float toWall = abs(ray.x) > 1e-3 ? (centre + side * lipAt - x) / ray.x : 1e3;
        // The lit faces' light falling a little way into the dark.
        vec3 color = abyss(vec2(x, u), ray, crust, seconds) + VIOLET * .32 * exp(-max(0.0, toWall - crust) * 4.0);
        if (toWall < crust) {
            // The torn face of the crust: pale where it was torn, violet, then giving way to the dark below, streaked by
            // what pours in.
            float k = toWall / crust;
            float pour = cloud(vec2((u + ray.y * toWall) * .6, toWall * 2.5 + seconds * .5));
            vec3 lit = mix(hot, VIOLET, smoothstep(0.0, .35, k)) * (.65 + .7 * pour);
            color = mix(lit, color, smoothstep(.25, 1.0, k));
        }
        // Light from the lips seen straight down past them; seen aslant, the near lip hides its own face.
        float near = (x - centre) * side < 0.0 ? 1.0 - smoothstep(.5, 3.0, abs(ray.x)) : 1.0;
        color += VIOLET * .4 * near * exp(d / (.035 + .08 * open));
        color = mix(color, hot, clamp(rim * .9, 0.0, 1.0));
        result = vec4(color, shown);
    } else {
        float reach = .06 + .32 * strip;
        float glow = exp(-d / (reach * .4));
        // Cracks spidering out of the lips, energy running along them.
        float web = texture(Sampler0, vec2(u, x) * .8 + .37).r;
        float spread = exp(-d / (reach * .8));
        float crack = smoothstep(.45, .85, web) * spread * (.55 + .45 * sin(u * 3.0 - seconds * 4.0 + x * 5.0));
        vec3 stain = mix(VIOLET, DUSK, smoothstep(0.0, 1.0, d / reach));
        vec3 color = mix(stain, mix(VIOLET, hot, .5 + .5 * fresh), clamp(crack * 1.2, 0.0, 1.0));
        color = mix(color, hot, clamp(rim, 0.0, 1.0));
        float alpha = max(glow * (.48 + .3 * fresh), max(rim, crack * (.75 + .25 * fresh)));
        // Thinning out before the strip's edge.
        alpha *= 1.0 - smoothstep(strip * .65, strip, abs(x));
        result = vec4(color, alpha * shown);
    }
    fragColor = result * ColorModulator;
    if (fragColor.a < .004) discard;
}
