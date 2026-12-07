#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:globals.glsl>
// The scorch a passing fire vein leaves (FireSlashVeinVisual): the ground the flaming blade swept over, split by
// molten seams that cool from white-gold through orange to a deep red and close up, the oldest first.
// U runs along the scorch (blocks / the vein's width), V across it (0..1). Vertex alpha is the heat left there
// (1 just swept, 0 cooled out); vertex RGB tints. Sampler0 holds the seams in its alpha (pillar_burst/veins).
//   SCORCH_GLOW - additive: the glowing seams, and a molten line down the middle while it is fresh
//   otherwise   - alpha-blended: the seared ground under them, deep red cooling to a dark ember brown, so the
//                 scorch reads on pale stone at noon
uniform sampler2D Sampler0;
uniform sampler2D NoiseTex;
in vec4 vertexColor;
in vec2 texCoord0;
out vec4 fragColor;

vec3 heat(float h) {
    vec3 c = mix(vec3(.50, .04, .0), vec3(1.0, .32, .03), smoothstep(.0, .45, h));
    c = mix(c, vec3(1.0, .68, .20), smoothstep(.4, .75, h));
    return mix(c, vec3(1.0, .95, .80), smoothstep(.78, 1.0, h));
}

void main() {
    float seconds = GameTime * 1200.0;
    vec2 uv = texCoord0;
    float hot = vertexColor.a;
    // Fixed to the ground: the edge wanders by two slow looks at the noise, and draws in as it cools.
    float n = texture(NoiseTex, vec2(uv.x * .31, uv.y * .53)).a * .65 + texture(NoiseTex, vec2(uv.x * 1.1 + .37, uv.y * .9)).a * .35;
    float side = abs(uv.y * 2.0 - 1.0);
    float across = side + (n - .5) * .7;
    float band = (1.0 - smoothstep(.1 + .3 * hot, .8, across)) * smoothstep(1.0, .7, side);
    float seam = texture(Sampler0, vec2(uv.x * .8, uv.y * .55)).a;
#ifdef SCORCH_GLOW
    float flicker = texture(NoiseTex, vec2(uv.x * .8 + seconds * .07, uv.y * .9 - seconds * .11)).a;
    // The seams close as they cool: only their bright middles stay lit.
    float cut = mix(.95, .55, hot);
    float lit = smoothstep(cut, cut + .14, seam) * band;
    float core = exp(-across * across * 14.0) * smoothstep(.35, 1.0, hot) * (.6 + .6 * n);
    float glow = (lit * (.7 + .3 * hot) + core) * (.75 + .5 * flicker);
    vec3 color = heat(clamp(glow * (.3 + .8 * hot), 0.0, 1.0));
    float alpha = clamp(glow, 0.0, 1.0) * smoothstep(.0, .12, hot);
#else
    float alpha = band * (.8 - .3 * seam) * smoothstep(.0, .3, hot) * .55;
    vec3 color = mix(vec3(.20, .07, .04), vec3(.62, .14, .03), smoothstep(.1, .8, hot));
#endif
    fragColor = vec4(color * vertexColor.rgb, alpha) * ColorModulator;
    if (fragColor.a < .004) discard;
}
