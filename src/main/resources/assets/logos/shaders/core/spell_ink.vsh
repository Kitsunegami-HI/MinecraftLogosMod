#version 330
#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

in vec3 Position;
in vec4 Color;
in vec2 UV0;
out vec4 pigment;
out vec2 uv;
out float distanceToEye;
flat out int brush;
flat out float phase;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.);
    gl_Position = ProjMat * view;
    brush = int(floor((UV0.x + 2.) * .25));
    uv = UV0 - vec2(4 * brush, 0);
    float clockTick = brush >= 16 ? floor((uv.y + 2.) * .25) : 0.;
    uv.y -= clockTick * 4.;
    phase = clockTick * (6.28318530718 / 1440.);
    distanceToEye = length(view.xyz);
    pigment = Color;
}
