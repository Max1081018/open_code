#version 150

// THE SMILE - the mod's own colour grade. One full-screen pass, a handful of
// arithmetic per pixel, no extra textures: cheap enough for any machine.
//
//   Day      1 in full sun, 0 at night     -> warm, clear, a little saturated
//   Golden   1 at sunrise / sunset          -> honey-coloured light
//   Dread    0..1, how close it is          -> colder, darker corners, grain, tape roll
//   Blood    0..1, red nights and lunges    -> everything sinks towards red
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

    // ---- night: like an old creepypasta recording. Colour mostly gone, a cold
    // green-blue cast in the shadows, the darks crushed down, but torchlight
    // keeps its warm, cozy pools.
    vec3 grey = mix(vec3(l), src, 0.52);
    vec3 cool = grey * vec3(0.78, 0.90, 1.04);
    cool = pow(max(cool, 0.0), vec3(1.10));
    float warm = smoothstep(0.28, 0.72, l) * smoothstep(0.0, 0.10, src.r - src.b);
    vec3 cozy = src * vec3(1.12, 0.96, 0.78);
    vec3 nightCol = mix(cool, cozy, warm * 0.90);
    nightCol *= mix(0.84, 1.0, smoothstep(0.0, 0.60, l));
    nightCol += vec3(0.010, 0.014, 0.020); // never pure black: the dark has depth

    vec3 col = mix(day, nightCol, night);

    // ---- vignette: barely there at noon, close at night, tight when it is near
    vec2 uv = texCoord - 0.5;
    uv.x *= OutSize.x / max(OutSize.y, 1.0);
    float edge = dot(uv, uv);
    col *= clamp(1.0 - edge * (0.14 + 0.58 * night + 0.95 * Dread), 0.0, 1.0);

    // ---- dread: the colour drains out and goes cold
    float dl = luma(col);
    col = mix(col, vec3(dl) * vec3(0.90, 0.95, 1.06), Dread * 0.45);

    // ---- blood: red nights, and the moment one of them lunges
    vec3 red = vec3(dl * 1.30, dl * 0.30, dl * 0.26);
    col = mix(col, red, Blood * 0.55);
    col += vec3(0.10, 0.0, 0.0) * Blood * edge * 2.2;

    // ---- film grain, mostly at night; and when it is close, a tape that is not
    // quite holding: a thin dark line somewhere new every tick (Time runs 0..1
    // once a second, so floor(Time * 20) changes every tick)
    float g = hash(texCoord * OutSize + vec2(Time * 97.0, Time * 57.0)) - 0.5;
    col += g * (0.010 + 0.030 * night + 0.050 * Dread);
    float lineY = hash(vec2(floor(Time * 20.0), 3.7));
    float band = smoothstep(0.005, 0.0, abs(texCoord.y - lineY));
    col *= 1.0 - band * 0.30 * smoothstep(0.25, 0.8, Dread);

    fragColor = vec4(mix(src, clamp(col, 0.0, 1.0), Strength), 1.0);
}
