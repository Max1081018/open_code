#version 150

// THE SMILE - the mod's own colour grade. One full-screen pass, a handful of
// arithmetic per pixel, no extra textures: cheap enough for any machine.
//
//   Day      1 in full sun, 0 at night     -> warm, clear, a little saturated
//   Golden   1 at sunrise / sunset          -> honey-coloured light
//   Dread    0..1, how close it is          -> colder, darker corners, grain
//   Blood    0..1, rituals and red nights   -> everything sinks towards red
//   Strength 0..1, the player's setting

uniform sampler2D DiffuseSampler;
uniform vec2 OutSize;
uniform float Time;
uniform float Day;
uniform float Golden;
uniform float Dread;
uniform float Blood;
uniform float Strength;

in vec2 texCoord;

out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec3 src = texture(DiffuseSampler, texCoord).rgb;
    float night = 1.0 - Day;
    float l = luma(src);

    // ---- day: warm, clear, gently saturated, soft S-curve
    vec3 day = mix(vec3(l), src, 1.12);
    day *= vec3(1.035, 1.012, 0.962);
    day = mix(day, day * day * (3.0 - 2.0 * day), 0.16);
    day = mix(day, day * vec3(1.10, 0.97, 0.82), Golden * 0.55);

    // ---- night: cool and close, but torchlight stays warm (cozy)
    vec3 grey = mix(vec3(l), src, 0.70);
    vec3 cool = grey * vec3(0.80, 0.89, 1.10);
    float warm = smoothstep(0.30, 0.75, l) * smoothstep(0.0, 0.12, src.r - src.b);
    vec3 cozy = src * vec3(1.10, 0.97, 0.80);
    vec3 nightCol = mix(cool, cozy, warm * 0.85);
    nightCol *= mix(0.74, 1.0, smoothstep(0.0, 0.55, l));

    vec3 col = mix(day, nightCol, night);

    // ---- vignette: barely there at noon, close at night, tight when it is near
    vec2 uv = texCoord - 0.5;
    uv.x *= OutSize.x / max(OutSize.y, 1.0);
    float edge = dot(uv, uv);
    col *= clamp(1.0 - edge * (0.14 + 0.50 * night + 0.95 * Dread), 0.0, 1.0);

    // ---- dread: the colour drains out and goes cold
    float dl = luma(col);
    col = mix(col, vec3(dl) * vec3(0.90, 0.95, 1.06), Dread * 0.45);

    // ---- blood: rituals and red nights
    vec3 red = vec3(dl * 1.30, dl * 0.30, dl * 0.26);
    col = mix(col, red, Blood * 0.55);
    col += vec3(0.10, 0.0, 0.0) * Blood * edge * 2.2;

    // ---- film grain, mostly at night
    float g = hash(texCoord * OutSize + vec2(Time * 97.0, Time * 57.0)) - 0.5;
    col += g * (0.010 + 0.022 * night + 0.045 * Dread);

    fragColor = vec4(mix(src, clamp(col, 0.0, 1.0), Strength), 1.0);
}
