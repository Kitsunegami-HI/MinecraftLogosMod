#version 330
uniform sampler2D Source;
uniform sampler2D NearLight;
uniform sampler2D MidLight;
uniform sampler2D FarLight;
in vec2 texCoord;
out vec4 fragColor;

// A small tent at each scale keeps the coarsest footprint from looking square.
vec3 spread(sampler2D s) {
    vec2 d = 0.72 / vec2(textureSize(s, 0));
    return 0.25 * (texture(s, texCoord + d).rgb + texture(s, texCoord - d).rgb
        + texture(s, texCoord + vec2(d.x,-d.y)).rgb + texture(s, texCoord - vec2(d.x,-d.y)).rgb);
}
void main() {
    vec4 ink = texture(Source, texCoord);
    vec3 glow = .43 * spread(NearLight) + .54 * spread(MidLight) + .68 * spread(FarLight);
    // Preserve negative space in dark cores. Saturate the corona before the white-hot centre.
    glow = max(vec3(0), glow * 1.28 - dot(glow, vec3(.08,.16,.04)));
    vec3 color = ink.rgb + glow * (1.0 - .88 * ink.a) / (1.0 + 1.7 * glow);
    fragColor = vec4(color, ink.a);
}
