package com.myassistant.app.ui.universe

import android.graphics.RuntimeShader

/**
 * The scene's AGSL shaders, compiled once per process.
 *
 * - [moon]: one complete sphere, lit per pixel. The phase comes only from the sun direction against the view
 *   direction; the surface (basalt plains, crater walls and pale ejecta) turns with the
 *   rotation matrix, so rotating never changes how much is lit. Low neutral ambient keeps the dark half barely visible;
 *   a faint edge light and the interactive [rimGlow] sit on the limb only.
 * - [rocket]: the Silent Voyager, ray-marched from a small signed-distance model (an ogive body, a nozzle and three
 *   curved fins, with a porthole and a coral nose), shaded as soft matte pearl and coral. Orthographic, in a small box.
 * - [flame]: a live, tapered thruster flame from time-varying noise, its length and light following thrust.
 */
object UniverseShaders {

    /** Null if the phone's AGSL compiler refused a shader; the renderer then draws a plain fallback instead. */
    val sky: RuntimeShader? by lazy { compile("sky", SKY) }
    private val moon by lazy { compile("moon", MOON) { setFloatUniform("craters", craters) } }
    private val ice by lazy { compile("ice", SPHERE + ICE + LIGHT) }
    private val copper by lazy { compile("copper", SPHERE + COPPER + LIGHT) }
    private val giant by lazy { compile("giant", SPHERE + GIANT + LIGHT) }
    private val ocean by lazy { compile("ocean", SPHERE + OCEAN + LIGHT) }

    fun sphere(body: CelestialBody) = when (body) {
        CelestialBody.Moon -> moon
        CelestialBody.Ice -> ice
        CelestialBody.Copper -> copper
        CelestialBody.Giant -> giant
        CelestialBody.Ocean -> ocean
        CelestialBody.Atlas -> atlas ?: moon
    }

    /** Atlas on a plain sphere. Null until [loadAtlas], or if this phone refused it. */
    @Volatile var atlas: RuntimeShader? = null; private set

    /** Reads Atlas' small map (reflectance and slopes, not a picture). Call it off the UI thread. */
    @Synchronized fun loadAtlas(assets: android.content.res.AssetManager) {
        if (atlas != null) return
        val map = try {
            assets.open("atlas/lite.png").use { android.graphics.BitmapFactory.decodeStream(it) }
        } catch (e: java.io.IOException) {
            android.util.Log.e("NovaUniverse", "Atlas' small map did not load", e)
            null
        } ?: return
        atlas = compile("atlas", AtlasShaders.LITE) {
            val repeat = android.graphics.Shader.TileMode.REPEAT
            val input = android.graphics.BitmapShader(map, repeat, android.graphics.Shader.TileMode.CLAMP)
            input.filterMode = android.graphics.BitmapShader.FILTER_MODE_LINEAR
            setInputBuffer("atlasMap", input)
        }
    }

    val rocket: RuntimeShader? by lazy { compile("rocket", ROCKET) }
    val flame: RuntimeShader? by lazy { compile("flame", FLAME) }

    private fun compile(name: String, src: String, init: RuntimeShader.() -> Unit = {}): RuntimeShader? = try {
        RuntimeShader(src).apply(init)
    } catch (e: RuntimeException) {
        android.util.Log.e("NovaUniverse", "AGSL $name shader did not compile", e)
        null
    }

    /** Crater centres on the unit sphere (xyz) and their radii (w): many small, a few broad, never a pattern. */
    val craters: FloatArray by lazy {
        val rnd = java.util.Random(7L)
        val n = CRATERS
        FloatArray(n * 4).also { a ->
            for (i in 0 until n) {
                // Uniform point on the sphere.
                val z = rnd.nextFloat() * 2f - 1f
                val t = rnd.nextFloat() * 2f * Math.PI.toFloat()
                val r = kotlin.math.sqrt(1f - z * z)
                a[i * 4] = r * kotlin.math.cos(t)
                a[i * 4 + 1] = r * kotlin.math.sin(t)
                a[i * 4 + 2] = z
                val big = rnd.nextFloat()
                a[i * 4 + 3] = if (big > 0.85f) 0.14f + rnd.nextFloat() * 0.08f
                else 0.026f + big * 0.095f
            }
        }
    }

    const val CRATERS = 20

    // Interleaved gradient noise, centred on zero and fixed to the display (no shimmering grain).
    private const val DITHER = """
float dither(float2 p) {
    return (fract(52.9829189 * fract(dot(floor(p), float2(0.06711056, 0.00583715)))) - 0.5) / 255.0;
}
"""

    // Composite both gradients in float before the single conversion to the display's colour depth.
    private const val SKY = DITHER + """
uniform float2 resolution;
uniform float starDensity;
uniform float bright;


half4 main(float2 fc) {
    float2 uv = fc / resolution;
    float2 p = (uv - float2(0.62, 0.30)) * float2(1.1, 2.2);
    float haze = exp(-dot(p, p) * 2.1) * (0.55 + 0.45 * starDensity);
    float3 sky = float3(16.0, 18.0, 22.0) + float3(8.0, 8.5, 10.0) * haze;
    return half4(half3(sky * (bright / 255.0) + dither(fc)), 1.0);
}
"""

    private const val SPHERE = DITHER + """
uniform float2 center;
uniform float radius;
uniform float3x3 viewToBody;
uniform float3 sun;
uniform float bright;
uniform float rimGlow;
uniform float alpha;

// smoothstep that is defined for reversed edges too (GLSL leaves edge0 >= edge1 undefined).
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float hash(float3 p) {
    p = fract(p * 0.3183099 + 0.1);
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}
float noise(float3 x) {
    float3 i = floor(x);
    float3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + float3(1.0, 0.0, 0.0)), f.x),
                   mix(hash(i + float3(0.0, 1.0, 0.0)), hash(i + float3(1.0, 1.0, 0.0)), f.x), f.y),
               mix(mix(hash(i + float3(0.0, 0.0, 1.0)), hash(i + float3(1.0, 0.0, 1.0)), f.x),
                   mix(hash(i + float3(0.0, 1.0, 1.0)), hash(i + float3(1.0, 1.0, 1.0)), f.x), f.y), f.z);
}

half4 main(float2 fc) {
    float2 q = (fc - center) / radius;
    q.y = -q.y;
    float rr = dot(q, q);
    float rad = sqrt(rr);
    float aa = 1.4 / radius;
    float cover = 1.0 - ss(1.0 - aa, 1.0, rad);
    if (cover <= 0.0) return half4(0.0);
    float3 n = float3(q, sqrt(max(0.0, 1.0 - min(rr, 1.0))));
    float3 p = viewToBody * n;
    float3 L = viewToBody * sun;

"""

    private const val FINISH = """
    float3 lit = col * dif * 1.06 + col * 0.05;
    // A subtle edge light all round the limb, and the interactive glow on top of it (never on the lit area).
    float fres = pow(1.0 - n.z, 3.0);
    lit += float3(0.87, 0.86, 0.84) * fres * (0.05 + 0.2 * rimGlow);
    lit = lit * bright + dither(fc);
    float a = cover * alpha;
    return half4(half3(lit * a), half(a));
}
"""

    // Materials only change albedo. Rotation moves the texture, never the terminator.
    private const val LIGHT = """
    float geo = dot(p, L);
    float dif = pow(max(geo, 0.0), 0.9) * ss(-0.035, 0.12, geo);
""" + FINISH

    // Two intersecting systems of hairline faults under blue-white frost.
    private const val ICE = """
    float frost = noise(p * 4.0);
    float3 rock = p * 6.0 + 0.65 * frost;
    float fault = abs(noise(rock) - 0.49);
    float seam = abs(noise(rock.yzx * 1.7 + 4.2) - 0.56);
    float crack = 1.0 - ss(0.004, 0.043, min(fault, seam * 1.65));
    float3 col = mix(float3(0.41, 0.59, 0.68), float3(0.86, 0.91, 0.92), frost);
    col *= 1.0 - 0.46 * crack + 0.11 * (1.0 - ss(0.0, 0.07, abs(fault - 0.055)));
"""

    // Iron oxide highlands with terraced edges around smooth basalt basins.
    private const val COPPER = """
    float h = noise(p * 2.65 + 4.3) + noise(p * 7.0) * 0.22 + noise(p * 21.0) * 0.05;
    float3 col = mix(float3(0.33, 0.19, 0.15), float3(0.76, 0.45, 0.28), ss(0.51, 0.565, h));
    col += float3(0.12, 0.17, 0.14) * ss(0.66, 0.85, h);
    col *= 1.0 + 0.15 * (1.0 - ss(0.0, 0.032, abs(h - 0.59)));
"""

    // Tilted wind belts, deflected around an oval anticyclone anchored on the globe.
    private const val GIANT = """
    float lat = dot(p, float3(0.30, 0.95394, 0.0));
    float3 storm = p - float3(-0.36, -0.12, 0.925);
    float eye = length(float3(storm.x - storm.y * 0.32, (storm.y + storm.x * 0.32) * 2.1, storm.z));
    float wind = lat + 0.054 * noise(p * 8.0) + 0.075 * exp(-eye * eye * 12.0);
    float belts = 0.5 + 0.29 * sin(wind * 21.0) + 0.14 * sin(wind * 49.0) + 0.07 * sin(wind * 102.0);
    float3 col = mix(float3(0.41, 0.30, 0.31), float3(0.90, 0.81, 0.68), belts);
    col = mix(float3(0.58, 0.31, 0.24) + 0.18 * sin(eye * 42.0), col, ss(0.13, 0.26, eye));
"""

    // Shallow turquoise shelves, deep ocean, windswept clouds and polar caps.
    private const val OCEAN = """
    float depth = noise(p * 2.9 + 1.2) + 0.23 * noise(p * 9.4);
    float3 col = mix(float3(0.10, 0.23, 0.30), float3(0.29, 0.60, 0.58), ss(0.39, 0.67, depth));
    col = mix(col, float3(0.58, 0.61, 0.46), ss(0.65, 0.69, depth));
    float3 flow = float3(p.x + p.y * p.y, p.y * 2.8, p.z);
    float cloud = noise(flow * 3.1) + 0.27 * noise(flow * 10.0);
    float coverCloud = max(ss(0.69, 0.92, cloud), ss(0.84, 0.99, abs(p.y) + 0.08 * cloud));
    col = mix(col, float3(0.86, 0.89, 0.87), coverCloud * 0.86);
"""

    private const val MOON = "uniform float4 craters[20];" + SPHERE + """
    // Shallow, smooth round craters: a gentle bowl and a soft raised rim, felt as a tilt of the normal.
    float3 tilt = float3(0.0);
    float floorShade = 0.0;
    for (int i = 0; i < 20; i++) {
        float4 c = craters[i];
        float3 v = p - c.xyz;
        float d = length(v) / c.w;
        if (d < 1.7) {
            float3 g = v - dot(v, p) * p;
            float gl = length(g);
            g = gl > 0.0001 ? g / gl : float3(0.0);
            float bowl = d < 1.0 ? 0.16 * d : 0.0;
            float e = (d - 1.0);
            float rim = exp(-e * e / 0.045);
            float rimSlope = -2.0 * e / 0.045 * rim * 0.035;
            tilt += g * (bowl + rimSlope) * 1.85;
            floorShade += (d < 0.92 ? 0.12 * (1.0 - d * d) : 0.0) - rim * 0.10;
        }
    }
    float3 nb = normalize(p - tilt);

    // The phase: geometry alone decides lit and dark; craters only shade within the light.
    float geo = dot(p, L);
    float nl = clamp(dot(nb, L), 0.0, 1.0);
    float terminator = ss(-0.008, 0.038, geo);
    // Lunar dust backscatters strongly. Retain detail near the limb and soften the high sun.
    float dif = (0.42 * sqrt(nl) + 0.58 * min(1.0, 2.0 * nl / (nl + n.z + 0.035))) * terminator;

    // Dark basalt maria, broken highland ridges and fine ejecta, all in body space.
    float highlands = noise(p * 3.2) + noise(p * 8.5 + 3.1) * 0.38;
    float ridges = noise(p * 23.0) - 0.5;
    float regolith = noise(p * 87.0) - 0.5;
    float sea = ss(0.69, 0.83, highlands + 0.18 * ridges + 0.06 * regolith);
    float albedo = 0.86 - 0.26 * sea - floorShade + 0.14 * ridges + 0.095 * regolith;
    float3 col = mix(float3(1.0, 0.985, 0.955), float3(0.91, 0.93, 0.97), sea) * albedo;

""" + FINISH

    private const val ROCKET = """
uniform float2 center;
uniform float unit;
uniform float3x3 toLocal;
uniform float3 light;
uniform float thrust;
uniform float bright;
uniform float alpha;

// smoothstep that is defined for reversed edges too (GLSL leaves edge0 >= edge1 undefined).
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float sdVesica(float2 p, float r, float d) {
    p = abs(p);
    float b = sqrt(r * r - d * d);
    return ((p.y - b) * d > p.x * b) ? length(p - float2(0.0, b)) : length(p - float2(-d, 0.0)) - r;
}
float sdTri(float2 p, float2 p0, float2 p1, float2 p2) {
    float2 e0 = p1 - p0; float2 e1 = p2 - p1; float2 e2 = p0 - p2;
    float2 v0 = p - p0; float2 v1 = p - p1; float2 v2 = p - p2;
    float2 pq0 = v0 - e0 * clamp(dot(v0, e0) / dot(e0, e0), 0.0, 1.0);
    float2 pq1 = v1 - e1 * clamp(dot(v1, e1) / dot(e1, e1), 0.0, 1.0);
    float2 pq2 = v2 - e2 * clamp(dot(v2, e2) / dot(e2, e2), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    float2 d = min(min(float2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
                       float2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
                       float2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x)));
    return -sqrt(d.x) * sign(d.y);
}
// Body: an ogive (a revolved vesica), pointed and softly rounded at the nose, cut flat above the nozzle.
float body(float3 p) {
    float2 q = float2(length(p.xz), p.y - 0.06);
    float v = sdVesica(q, 1.3608, 1.1008) - 0.012;
    return max(v, -0.50 - p.y);
}
float nozzle(float3 p) {
    float y = p.y + 0.5;
    float t = clamp(-y / 0.15, 0.0, 1.0);
    float rr = mix(0.12, 0.17, t);
    float2 q = float2(length(p.xz) - rr, abs(y + 0.075) - 0.075);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0))) - 0.008;
}
// Three small curved fins, 120 degrees apart: one away from you, two out to the sides.
float fins(float3 p) {
    float ang = atan(p.z, p.x);
    float sector = 2.0943951;
    float a = mod(ang + 1.5707963 + sector * 0.5, sector) - sector * 0.5;
    float r = length(p.xz);
    float3 f = float3(r * cos(a), p.y, r * sin(a));
    float2 xy = float2(f.x - 0.06 * (f.y + 0.3) * (f.y + 0.3), f.y);
    float d = min(sdTri(xy, float2(0.13, -0.02), float2(0.45, -0.56), float2(0.13, -0.46)),
                  sdTri(xy, float2(0.45, -0.56), float2(0.43, -0.70), float2(0.13, -0.46)));
    float th = abs(f.z) - 0.026;
    return length(max(float2(d, th), float2(0.0))) + min(max(d, th), 0.0) - 0.014;
}
float map(float3 p) { return min(min(body(p), nozzle(p)), fins(p)); }

half4 main(float2 fc) {
    float2 q = (fc - center) / unit;
    q.y = -q.y;
    if (dot(q, q) > 1.35) return half4(0.0);
    float3 ro = toLocal * float3(q, 2.0);
    float3 rd = toLocal * float3(0.0, 0.0, -1.0);
    float t = 0.0;
    float minD = 1000.0;
    float tMin = 0.0;
    bool hit = false;
    for (int i = 0; i < 56; i++) {
        float d = map(ro + rd * t);
        if (d < minD) { minD = d; tMin = t; }
        if (d < 0.0012) { hit = true; break; }
        t += d * 0.85;
        if (t > 4.2) break;
    }
    float px = 1.0 / unit;
    float cover = hit ? 1.0 : 1.0 - ss(0.0, px * 1.25, minD);
    if (cover <= 0.0) return half4(0.0);
    float3 p = ro + rd * (hit ? t : tMin);
    float h = 0.0025;
    float3 n = normalize(float3(1.0, -1.0, -1.0) * map(p + float3(1.0, -1.0, -1.0) * h) + float3(-1.0, -1.0, 1.0) * map(p + float3(-1.0, -1.0, 1.0) * h)
        + float3(-1.0, 1.0, -1.0) * map(p + float3(-1.0, 1.0, -1.0) * h) + float3(1.0, 1.0, 1.0) * map(p + float3(1.0, 1.0, 1.0) * h));

    float3 pearl = float3(0.87, 0.86, 0.84);
    float3 coral = float3(0.949, 0.388, 0.408);
    float3 col = pearl;
    bool glass = false;
    float db = body(p); float dn = nozzle(p); float df = fins(p);
    if (df < db && df < dn) {
        col = coral;
    } else if (dn < db) {
        col = float3(0.40, 0.41, 0.44);
    } else {
        if (p.y > 0.41) col = coral;
        else if (p.y > 0.385) col = float3(0.70, 0.71, 0.73);
        float pr = length(float2(p.x, p.y - 0.10));
        if (p.z > 0.0) {
            if (pr < 0.1) { col = float3(0.11, 0.125, 0.14); glass = true; }
            else if (pr < 0.135) col = float3(0.64, 0.65, 0.68);
        }
    }
    float3 L = normalize(toLocal * light);
    float3 V = toLocal * float3(0.0, 0.0, 1.0);
    float hl = clamp(dot(n, L) * 0.5 + 0.5, 0.0, 1.0);
    float dif = hl * hl;
    float facing = clamp(dot(n, V), 0.0, 1.0);
    float3 c = col * (0.2 + 0.7 * dif + 0.16 * facing);
    if (glass) {
        float3 hv = normalize(L + V);
        c += float3(0.85) * pow(max(dot(n, hv), 0.0), 36.0) * 0.32;
        c += float3(0.05, 0.06, 0.07) * facing;
    }
    c += pearl * pow(1.0 - facing, 3.0) * 0.1;
    // Warm light from the flame on the tail.
    c += float3(1.0, 0.62, 0.36) * thrust * 0.32 * ss(-0.2, -0.62, p.y) * clamp(0.5 - n.y * 0.5, 0.0, 1.0);
    c *= bright;
    float a = cover * alpha;
    return half4(half3(c * a), half(a));
}
"""

    private const val FLAME = DITHER + """
uniform float2 origin;
uniform float2 dir;
uniform float len;
uniform float wid;
uniform float time;
uniform float spacecraftSpeed;
uniform float thrust;
uniform float alpha;
uniform float cool; // 0 the warm flame, 1 a blue one

// smoothstep that is defined for reversed edges too (GLSL leaves edge0 >= edge1 undefined).
float ss(float a, float b, float x) { float t = clamp((x - a) / (b - a), 0.0, 1.0); return t * t * (3.0 - 2.0 * t); }

float hash2(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453); }
float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash2(i), hash2(i + float2(1.0, 0.0)), f.x), mix(hash2(i + float2(0.0, 1.0)), hash2(i + float2(1.0, 1.0)), f.x), f.y);
}

half4 main(float2 fc) {
    float2 d = fc - origin;
    float u = dot(d, dir) / len;
    float v = dot(d, float2(-dir.y, dir.x)) / wid;
    if (u < -0.4 || u > 1.3 || abs(v) > 1.8) return half4(0.0);
    float n1 = vnoise(float2(u * 5.0 - time * 9.0, v * 2.0)) - 0.5;
    float n2 = vnoise(float2(u * 11.0 - time * 15.0, v * 3.0 + 7.0)) - 0.5;
    float vv = v + (n1 * 0.32 + n2 * 0.14) * u;
    float uu = u + n1 * 0.07;
    float shape = pow(clamp(1.0 - uu, 0.0, 1.0), 0.85) * ss(-0.12, 0.16, uu);
    float w = 0.5 * shape + 0.0001;
    float body = ss(w, w * 0.25, abs(vv));
    float core = ss(w * 0.55, 0.0, abs(vv)) * ss(0.62, 0.0, uu);
    float3 cOut = mix(float3(1.0, 0.53, 0.27), float3(0.27, 0.55, 1.0), cool);
    float3 cMid = mix(float3(1.0, 0.75, 0.56), float3(0.56, 0.87, 1.0), cool);
    float3 cHot = mix(float3(1.0, 0.95, 0.84), float3(0.93, 1.0, 1.0), cool);
    float3 col = mix(cOut, cMid, ss(0.9, 0.2, uu));
    col = mix(col, cHot, core);
    float a = body * (0.55 + 0.45 * core) * (0.85 + 0.15 * spacecraftSpeed) * ss(1.05, 0.5, uu);
    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float s = fract(time * 0.8 + fi * 0.333);
        float wu = 0.55 + s * 0.65;
        float wv = sin(fi * 2.3 + time * 1.7) * 0.35 * s;
        float2 k = float2((u - wu) * 3.0, v - wv);
        a += exp(-dot(k, k) * 30.0) * 0.22 * (1.0 - s) * thrust;
    }
    a = clamp(a * alpha, 0.0, 1.0);
    // A faint light spill round the nozzle.
    float g = exp(-(u * u * 5.0 + v * v * 1.1)) * 0.16 * thrust * alpha;
    float3 c = col * a + mix(float3(1.0, 0.7, 0.45), float3(0.45, 0.75, 1.0), cool) * g;
    float cover = clamp(a + g, 0.0, 1.0);
    return half4(half3(min(c + dither(fc) * cover, float3(cover))), half(cover));
}
"""
}
