shader_type spatial;
// Elemental slime jelly (anime action-RPG style): a glossy toon body, lighter
// on top, a soft glowing core seen through the jelly, a bright rim where the
// skin turns away, a hard toon highlight, and a slow wobble of the surface.
render_mode diffuse_toon, specular_toon;

uniform vec4 body_color : source_color = vec4(0.45, 0.85, 0.4, 1.0);
uniform vec4 core_color : source_color = vec4(0.9, 1.0, 0.7, 1.0);
uniform float wobble = 0.035;
uniform float glow = 0.3;

varying vec3 v_local;

void vertex() {
	v_local = VERTEX;
	// A jelly wobble: rings of the body swell and settle out of step.
	float w = sin(TIME * 3.1 + VERTEX.y * 7.0) * wobble + sin(TIME * 4.3 + VERTEX.x * 5.0) * wobble * 0.5;
	VERTEX.xz *= 1.0 + w;
}

void fragment() {
	float facing = clamp(dot(NORMAL, VIEW), 0.0, 1.0);
	float fres = pow(1.0 - facing, 2.2);
	// Lighter crown, deeper base (read as volume even in shade).
	float top = smoothstep(-0.35, 0.45, v_local.y);
	vec3 base = mix(body_color.rgb * 0.7, body_color.rgb * 1.15, top);
	// The core glows through the middle of the body.
	float core = pow(facing, 3.0);
	ALBEDO = mix(base, core_color.rgb, core * 0.3);
	EMISSION = core_color.rgb * core * glow + body_color.rgb * fres * 0.45;
	ROUGHNESS = 0.12;
	SPECULAR = 0.9;
	RIM = 0.7;
	RIM_TINT = 0.4;
}
