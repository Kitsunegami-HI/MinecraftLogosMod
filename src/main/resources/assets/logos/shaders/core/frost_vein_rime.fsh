#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
// The rime a passing frost vein leaves on the ground (FrostSlashVeinVisual): a thin film of frost, mostly clear so the
// stone shows through, cracked like ice, feathers of frost (ferns) growing out of its ragged edges, which glitter white,
// melting away in patches. U runs along the band (blocks / the vein's width), V across it (0..1). The vertex colour
// carries numbers: r how strongly it is drawn (less where the bands of a ring lie over one another), g how fresh it is
// (1 just formed), a how much of the frost is left (1 all of it, 0 none). Sampler0 holds a crack network in its alpha
// (pillar_burst/veins), NoiseTex a soft noise (frost_ray/noise).
//   RIME_GLOW - additive: the glittering edge and ferns, the cracks lit pale cyan, and a few points of glitter
//   otherwise   - alpha-blended: a deep cyan tint at the edges, in the ferns and along the cracks, barely any between,
//                 so the frost reads on pale stone at noon
uniform sampler2D Sampler0;
uniform sampler2D NoiseTex;
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;

void main() {
    vec2 uv = texCoord0;
    float strength = vertexColor.r, fresh = vertexColor.g, left = vertexColor.a;
    float n = texture(NoiseTex, vec2(uv.x * .37, uv.y * .5)).a * .6 + texture(NoiseTex, vec2(uv.x * 1.3 + .41, uv.y * 1.1 + .17)).a * .4;
    // The frost reaches farther out where the noise is high, so its edge is ragged.
    float across = abs(uv.y * 2.0 - 1.0);
    float e = across / (.58 + .42 * n);
    float inside = 1.0 - smoothstep(.86, 1.0, e);
    // Ferns: the noise drawn out into fine streaks slanting back from the edge both ways, a herringbone of frost
    // feathers growing from just inside the edge to a little past it.
    float f1 = texture(NoiseTex, vec2((uv.x + across * .6) * 2.6, across * .3 + .13)).a;
    float f2 = texture(NoiseTex, vec2((uv.x - across * .6) * 2.6 + .5, across * .3 + .61)).a;
    float fern = max(smoothstep(.62, .8, f1), smoothstep(.64, .82, f2)) * smoothstep(.5, .85, e) * (1.0 - smoothstep(1.0, 1.3, e));
    // It melts in patches, the thinnest of it (near the edge, low in the noise) first.
    float thick = (1.0 - e) * .55 + n * .6 + fern * .2;
    float alive = smoothstep(1.0 - left, 1.0 - left + .16, thick);
    float edge = smoothstep(.58, .93, e) * inside;
    // V spans about 1.6 times the blocks U does, so it is sampled that much finer to keep the cracks round.
    float c1 = texture(Sampler0, vec2(uv.x * .8, uv.y * 1.3)).a, c2 = texture(Sampler0, vec2(uv.x * 1.9 + .3, uv.y * 3.0 + .6)).a;
    float cracks = max(smoothstep(.62, .9, c1), smoothstep(.72, .94, c2) * .6) * inside;
#ifdef RIME_GLOW
    float seconds = GameTime * 1200.0;
    // Glitter: where two looks at the crack network cross, now and then, twinkling by a drifting look at the noise.
    float knot = smoothstep(.74, .95, texture(Sampler0, uv * vec2(1.9, 3.1) + vec2(.21, .57)).a
            * texture(Sampler0, uv * vec2(-2.2, 2.7) + vec2(.63, .18)).a);
    float twinkle = smoothstep(.5, .9, texture(NoiseTex, uv * vec2(1.7, 2.1) + vec2(seconds * .23, -seconds * .31)).a);
    float glitter = knot * twinkle * (.7 + .8 * fresh) * inside;
    // Where bands overlap (a ring's centre) every point is near some band's edge: the edges and ferns are left to the
    // lone bands, so the overlap stays a cracked plate of frost instead of burning white.
    float lone = strength * strength;
    float a = alive * ((edge * edge * (.5 + .5 * n) + fern * (.4 + .25 * fresh)) * lone + cracks * (.28 + .3 * fresh) + glitter * 2.4) * strength;
    vec3 color = mix(vec3(.55, .86, 1.0), vec3(1.0), clamp(edge * .7 + fern * .5 + glitter + fresh * .3, 0.0, 1.0));
#else
    float a = alive * (.06 * inside + (.55 * edge + .45 * fern) * strength + .34 * cracks) * strength;
    vec3 color = mix(vec3(.07, .42, .80), vec3(.30, .68, .95), fresh * .6);
#endif
    fragColor = vec4(color, min(a, .85)) * ColorModulator;
    if (fragColor.a < .004) discard;
}
