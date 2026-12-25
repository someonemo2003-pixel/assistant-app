package com.myassistant.app.ui.universe

/**
 * The red rockets' light: one soft sun, a cool rim and a small procedural studio for the metal to mirror. The studio's
 * numbers come from the approved prototype, so no picture has to be loaded for it.
 */
internal object RocketMeshShaders {
    /** Colours, roughness, metal and glow of a model's materials. */
    const val MATERIALS = 16

    const val VERTEX = """#version 300 es
layout(location = 0) in vec3 position;
layout(location = 1) in vec3 normal;
layout(location = 2) in uint material;
uniform mat3 toView;
uniform float scale;
out vec3 n;
out float along;
flat out uint id;
void main() {
    n = toView * normal;
    along = position.y;
    id = material;
    vec3 p = toView * position * scale;
    gl_Position = vec4(p.xy, -p.z * 0.5, 1.0);
}
"""

    const val FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
in vec3 n;
in float along;
flat in uint id;
uniform vec4 paint[$MATERIALS]; // linear colour, roughness
uniform vec4 glow[$MATERIALS];  // linear light of its own, metal
uniform vec3 sun;
uniform vec3 fire;
uniform float nozzle;
uniform float thrust;
uniform float bright;
out vec4 result;

float band(float x, float a, float b, float w) { return smoothstep(a - w, a + w, x) * (1.0 - smoothstep(b - w, b + w, x)); }

// What the metal mirrors: sky above, dark horizon, ground below and four softboxes.
vec3 studio(vec3 d, float a) {
    float u = atan(d.z, d.x) * 0.15915494 + 0.5;
    float v = 0.5 - asin(clamp(d.y, -1.0, 1.0)) * 0.31830989;
    vec3 c = mix(vec3(0.322, 0.392, 0.533), vec3(0.690, 0.757, 0.863), smoothstep(0.0, 0.25, v));
    c = mix(c, vec3(0.118, 0.161, 0.231), smoothstep(0.25, 0.48, v));
    c = mix(c, vec3(0.024, 0.031, 0.063), smoothstep(0.48 - a * 0.2, 0.50 + a * 0.2, v));
    c = mix(c, vec3(0.279, 0.349, 0.463), smoothstep(0.50, 0.76, v));
    c = mix(c, vec3(0.118, 0.133, 0.165), smoothstep(0.76, 1.0, v));
    c = pow(c, vec3(2.2));
    float wv = 0.004 + a * 0.22;
    float wu = wv * 0.5 / max(0.25, sqrt(max(0.0, 1.0 - d.y * d.y)));
    c = mix(c, vec3(1.0, 0.965, 0.831), band(u, 0.0586, 0.3516, wu) * band(v, 0.1758, 0.4102, wv));
    c = mix(c, vec3(0.708, 0.823, 1.0), band(u, 0.7227, 0.8203, wu) * band(v, 0.3418, 0.7520, wv));
    c = mix(c, vec3(1.0), band(u, 0.4980, 0.5371, wu) * band(v, 0.2344, 0.6836, wv));
    return mix(c, vec3(0.242, 0.309, 0.423), band(u, 0.2539, 0.4297, wu) * band(v, 0.6445, 0.7344, wv));
}

// The same studio, seen by a rough surface.
vec3 room(vec3 d) {
    vec3 e = vec3(0.7358, 0.8321, 1.0050) + vec3(0.5014, 0.5341, 0.5804) * d.y
        + vec3(-0.0490, 0.0133, 0.1423) * d.z + vec3(0.0356, 0.0401, 0.0558) * d.x
        + vec3(-0.0696, -0.0632, -0.0432) * d.x * d.y + vec3(-0.2863, -0.2526, -0.1635) * d.y * d.z
        + vec3(0.0437, 0.0439, 0.0367) * (3.0 * d.z * d.z - 1.0) + vec3(0.0332, 0.0137, -0.0248) * d.x * d.z
        + vec3(-0.0533, -0.0699, -0.1021) * (d.x * d.x - d.y * d.y);
    return max(e, vec3(0.0)) * 0.31830989;
}

vec3 lamp(vec3 N, vec3 L, vec3 light, vec3 base, vec3 f0, float a) {
    float nl = max(dot(N, L), 0.0);
    if (nl <= 0.0) return vec3(0.0);
    vec3 H = normalize(L + vec3(0.0, 0.0, 1.0));
    float nv = max(N.z, 0.001);
    float nh = max(dot(N, H), 0.0);
    float a2 = a * a;
    float q = nh * nh * (a2 - 1.0) + 1.0;
    float D = a2 / (3.14159265 * q * q);
    float V = 0.5 / max(nl * sqrt(a2 + (1.0 - a2) * nv * nv) + nv * sqrt(a2 + (1.0 - a2) * nl * nl), 0.0001);
    vec3 F = f0 + (1.0 - f0) * pow(1.0 - max(H.z, 0.0), 5.0);
    return light * nl * (base * 0.31830989 + F * D * V);
}

vec3 film(vec3 c) {
    c *= 1.04 / 0.6;
    c = mat3(0.59719, 0.07600, 0.02840, 0.35458, 0.90834, 0.13383, 0.04823, 0.01566, 0.83777) * c;
    c = (c * (c + 0.0245786) - 0.000090537) / (c * (0.983729 * c + 0.4329510) + 0.238081);
    c = mat3(1.60475, -0.10208, -0.00327, -0.53108, 1.10813, -0.07276, -0.07367, -0.00605, 1.07602) * c;
    c = clamp(c, 0.0, 1.0);
    return mix(c * 12.92, 1.055 * pow(c, vec3(0.41666)) - 0.055, step(vec3(0.0031308), c));
}

void main() {
    int k = int(id);
    vec3 N = normalize(n);
    float rough = max(paint[k].a, 0.0525);
    float metal = glow[k].a;
    vec3 base = paint[k].rgb * (1.0 - metal);
    vec3 f0 = mix(vec3(0.04), paint[k].rgb, metal);
    float a = rough * rough;
    vec3 V = vec3(0.0, 0.0, 1.0);
    vec3 R = reflect(-V, N);
    float nv = clamp(N.z, 0.0, 1.0);

    vec3 c = lamp(N, sun, vec3(3.35, 3.029, 2.413), base, f0, a)
        + lamp(N, vec3(0.5345, 0.2673, -0.8018), vec3(0.297, 0.436, 0.59), base, f0, a);
    vec3 ambient = mix(vec3(0.227, 0.314, 0.491), vec3(0.752, 0.855, 1.0), 0.5 * N.y + 0.5) * 0.79 * 0.31830989;
    c += base * (ambient + room(N));
    vec4 r = rough * vec4(-1.0, -0.0275, -0.572, 0.022) + vec4(1.0, 0.0425, 1.04, -0.04);
    float g = min(r.x * r.x, exp2(-9.28 * nv)) * r.x + r.y;
    vec2 split = vec2(-1.04, 1.04) * g + r.zw;
    vec3 mirror = mix(studio(R, a), room(R), smoothstep(0.35, 0.75, rough));
    c += mirror * (f0 * split.x + split.y) + glow[k].rgb;
    // The flame warms the tail.
    c += fire * thrust * 0.5 * (1.0 - smoothstep(nozzle, nozzle + 0.42, along)) * clamp(0.5 - 0.5 * N.y, 0.0, 1.0) * (base + 0.1);
    result = vec4(min(film(c) * bright, 1.0), 1.0);
}
"""
}
