#version 150

// THE SMILE night filter. One full-screen pass, a few lines of arithmetic.
// Daytime is left exactly as the game draws it. Nights get a little colder and
// a little less colourful, never darker than the game made them. The strong
// stuff only shows up when one of them is close.
//
//   Day      1 in full day, 0 at night
//   Dread    0..1, how close it is     -> colour drains, edges close in, a little grain
//   Blood    0..1, red nights, lunges  -> the picture goes red
//   Strength 0..1, the player's setting

uniform sampler2D DiffuseSampler;
uniform vec2 OutSize;
uniform float Time;
uniform float Day;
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
    vec3 col = src;
    float l = luma(col);

    // Night: a bit of the colour goes and the shadows turn slightly blue. Torches
    // and lava are bright and warm, so they keep their colour.
    float keep = smoothstep(0.35, 0.75, l);
    vec3 cold = mix(vec3(l), col, 0.72) * vec3(0.94, 0.98, 1.05);
    col = mix(col, mix(cold, col, keep), night * 0.8);

    // Corners: hardly anything at night, closing in only when it is near.
    vec2 uv = texCoord - 0.5;
    uv.x *= OutSize.x / max(OutSize.y, 1.0);
    float edge = dot(uv, uv);
    col *= clamp(1.0 - edge * (0.10 * night + 0.75 * Dread), 0.0, 1.0);

    // Dread: the colour drains out.
    float dl = luma(col);
    col = mix(col, vec3(dl) * vec3(0.92, 0.96, 1.04), Dread * 0.5);

    // Blood: red nights and lunges. Multiplied, so the picture stays readable.
    col = mix(col, col * vec3(1.25, 0.45, 0.42) + vec3(0.03, 0.0, 0.0), Blood * 0.6);

    // Grain only while one of them is close.
    float g = hash(texCoord * OutSize + vec2(Time * 97.0, Time * 57.0)) - 0.5;
    col += g * 0.05 * Dread;

    fragColor = vec4(mix(src, clamp(col, 0.0, 1.0), Strength), 1.0);
}
