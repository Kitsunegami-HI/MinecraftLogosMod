#version 330

#moj_import <minecraft:fog.glsl>
#moj_import <minecraft:dynamictransforms.glsl>

// The rime a passing frost vein leaves on the ground (FrostSlashVeinVisual), on the particle vertex stage. U runs along
// the band and V across it; vertexColor is the frost's colour and its alpha how much of the frost there is (0 none,
// 1 all of it). The texture is a tiling noise in alpha. The frost is thickest down the middle and reaches out to the
// ragged edges where the noise is high; it grows from its thickest points as it forms, and as it melts the thinnest
// of it goes first, so it breaks into patches instead of fading evenly. Where it is thick it is whiter.

uniform sampler2D Sampler0;

in float sphericalVertexDistance;
in float cylindricalVertexDistance;
in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

void main() {
    // Two scales of the noise, so the patches never fall into a regular pattern.
    float n = texture(Sampler0, vec2(texCoord0.x, texCoord0.y * .45)).a * .6
            + texture(Sampler0, vec2(texCoord0.x * 2.3 + .37, texCoord0.y * 1.1 + .61)).a * .4;
    float across = 1. - abs(texCoord0.y * 2. - 1.);
    float thick = clamp(across * 1.5 - (1. - n) * .7, 0., 1.);
    float left = vertexColor.a;
    float a = smoothstep(1. - left, 1. - left + .15, thick) * smoothstep(0., .2, thick);
    if (a < .01) {
        discard;
    }
    vec3 color = mix(vertexColor.rgb, vec3(1.), smoothstep(.5, 1., thick * n) * .5);
    fragColor = apply_fog(vec4(color, a * .85) * ColorModulator, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}
