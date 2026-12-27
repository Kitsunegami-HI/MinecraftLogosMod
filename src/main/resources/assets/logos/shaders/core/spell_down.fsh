#version 330
uniform sampler2D Source;
in vec2 texCoord;
out vec4 fragColor;

void main() {
    vec2 d = 1.35 / vec2(textureSize(Source, 0));
    vec3 a = texture(Source, texCoord).rgb * 4.0;
    a += texture(Source, texCoord + d).rgb + texture(Source, texCoord - d).rgb;
    a += texture(Source, texCoord + vec2(d.x, -d.y)).rgb + texture(Source, texCoord - vec2(d.x, -d.y)).rgb;
    fragColor = vec4(a * 0.125, 1.0);
}
