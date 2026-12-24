package com.bayride.app.world3d

/**
 * Five sleek GLSL ES 3.00 shader programs powering BayRide's 60fps OpenGL ES 3.0 3D World Engine:
 * 1. Sky Dome (Rayleigh/Mie California coastal sky + sun disc/halo + drifting marine-layer clouds)
 * 2. Static World (stitched DEM terrain + guardrails + landmarks + articulated cyclist)
 * 3. Procedural Road Ribbon (`fwidth`-antialiased asphalt/gravel, double-yellow centerline, white fog lines, flush uphill chevrons)
 * 4. Hardware-Instanced Scenery (redwoods, live oaks, coastal scrub, SF hillside houses)
 * 5. Animated Specular Water (SF Bay, Pacific Ocean, Crystal Springs & Alpine reservoirs)
 *
 * All shaders share identical ACES filmic tone mapping and exponential height+distance aerial haze.
 */
object World3DShaders {

    private const val SHARED_LIGHTING_GLSL = """
vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

vec3 applyCoastalFog(
    vec3 color,
    vec3 worldPos,
    vec3 camPos,
    vec3 sunDir,
    vec3 fogColor,
    vec3 sunColor,
    float fogDensity
) {
    vec3 delta = worldPos - camPos;
    float dist = length(delta);
    vec3 viewDir = delta / max(0.001, dist);
    // Exponential height+distance haze starting smoothly after 55m so foreground/midground stays crisp
    float avgHeight = max(0.0, (worldPos.y + camPos.y) * 0.5);
    float heightFactor = mix(1.15, 0.55, clamp(avgHeight / 420.0, 0.0, 1.0));
    float effectiveDist = max(0.0, dist - 55.0);
    float fogAmount = 1.0 - exp(-effectiveDist * fogDensity * heightFactor);
    fogAmount = clamp(fogAmount, 0.0, 0.66);
    // Warm Mie sun forward-scatter glow inside the aerial haze
    float sunDot = max(dot(viewDir, sunDir), 0.0);
    vec3 scatterFog = fogColor + sunColor * pow(sunDot, 7.0) * 0.18;
    return mix(color, scatterFog, fogAmount);
}

vec3 gammaEncode(vec3 linearColor) {
    return pow(max(linearColor, vec3(0.0)), vec3(1.0 / 2.2));
}
"""

    // ─── 1. Sky Dome Shader ─────────────────────────────────────────────────────

    const val SKY_VERTEX = """#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
out vec2 vNdc;

void main() {
    vNdc = aPos;
    gl_Position = vec4(aPos, 0.9999, 1.0);
}
"""

    const val SKY_FRAGMENT = """#version 300 es
precision highp float;

in vec2 vNdc;
out vec4 fragColor;

uniform vec3 uCamForward;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform float uTanHalfV;
uniform float uAspect;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform float uCloudCoverage;
uniform float uTime;

$SHARED_LIGHTING_GLSL

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

void main() {
    vec3 ray = normalize(
        uCamForward +
        uCamRight * (vNdc.x * uTanHalfV * uAspect) +
        uCamUp * (vNdc.y * uTanHalfV)
    );

    float elev = clamp(ray.y, 0.0, 1.0);
    // Smooth Rayleigh zenith-to-horizon atmospheric gradient
    vec3 sky = mix(uHorizonColor, uZenithColor, pow(elev, 0.56));

    // Warm horizon band + Mie scattering around the sun
    float sunCos = max(dot(ray, normalize(uSunDir)), 0.0);
    sky += uSunColor * pow(sunCos, 8.0) * 0.28;
    sky += uSunColor * pow(sunCos, 64.0) * 0.65;
    sky += uSunColor * smoothstep(0.9982, 0.9994, sunCos) * 2.8;

    // Soft drifting California coastal marine-layer clouds above horizon
    if (ray.y > 0.025) {
        vec2 cloudUv = ray.xz / (ray.y + 0.16) * 0.65 + vec2(uTime * 0.008, uTime * 0.004);
        float n1 = valueNoise(cloudUv);
        float n2 = valueNoise(cloudUv * 2.3 + vec2(4.1, 1.7));
        float fbm = n1 * 0.65 + n2 * 0.35;
        float cloudMask = smoothstep(0.92 - uCloudCoverage * 0.72, 0.94, fbm) *
            smoothstep(0.025, 0.16, ray.y) *
            smoothstep(0.85, 0.25, ray.y);
        vec3 cloudLit = mix(uHorizonColor * 0.95, uSunColor * 1.05, 0.35 + 0.45 * pow(sunCos, 3.0));
        sky = mix(sky, cloudLit, cloudMask * 0.62);
    } else {
        // Below-horizon soft ocean/fog mist
        sky = mix(uHorizonColor, uHorizonColor * 0.72, clamp(-ray.y * 4.0, 0.0, 1.0));
    }

    fragColor = vec4(gammaEncode(acesToneMap(sky)), 1.0);
}
"""

    // ─── 2. Static Terrain, Landmarks, Guardrails & Articulated Cyclist ─────────

    const val STATIC_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aColor;
layout(location = 3) in float aMatType;

uniform mat4 uViewProj;
uniform mat4 uModel;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vColor;
out float vMatType;

void main() {
    vec4 wp = uModel * vec4(aPos, 1.0);
    vWorldPos = wp.xyz;
    vNormal = normalize(mat3(uModel) * aNormal);
    vColor = aColor;
    vMatType = aMatType;
    gl_Position = uViewProj * wp;
}
"""

    const val STATIC_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vColor;
in float vMatType;

out vec4 fragColor;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uFogColor;
uniform vec3 uGroundAmbient;
uniform float uFogDensity;
uniform vec4 uTintOverride; // rgb = multiplier/override tint, a = alpha (<1 for holo-pacer)

$SHARED_LIGHTING_GLSL

void main() {
    vec3 N = normalize(vNormal);
    vec3 L = normalize(uSunDir);
    vec3 V = normalize(uCamPos - vWorldPos);

    // Terrain micro-detail shading variation (zero texture fetch, crisp rock/grass relief)
    vec3 albedo = vColor;
    if (vMatType < 0.5) {
        float macro = sin(vWorldPos.x * 0.055) * cos(vWorldPos.z * 0.052);
        float micro = sin(vWorldPos.x * 0.34 + vWorldPos.z * 0.29) * 0.5 +
                      cos(vWorldPos.x * 0.71 - vWorldPos.z * 0.63) * 0.5;
        albedo *= (1.0 + macro * 0.08 + micro * 0.05);
    }

    vec3 lit;
    if (vMatType > 3.5) {
        // Emissive glowing strip / taillight / beacon
        lit = albedo * 1.9;
    } else {
        float ndl = max(dot(N, L), 0.0);
        float hemi = N.y * 0.5 + 0.5;
        vec3 skyAmb = mix(uGroundAmbient, mix(uHorizonColor, uZenithColor, 0.35) * 0.62, hemi);

        // Subtle Blinn-Phong sun specular for metal landmarks, guardrails & bike frame
        vec3 H = normalize(L + V);
        float specPow = (vMatType > 1.5 && vMatType < 2.5) ? 36.0 : 14.0;
        float specStrength = (vMatType < 0.5) ? 0.04 : 0.24;
        float spec = pow(max(dot(N, H), 0.0), specPow) * specStrength * ndl;

        // Rim backlight highlight for crisp 3D depth separation
        float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * 0.14;
        lit = albedo * (skyAmb + uSunColor * ndl * 0.88) + uSunColor * spec + uHorizonColor * rim;
    }

    // Apply optional translucent hologram override for Virtual Pacer Ghost cyclist
    float alpha = uTintOverride.a;
    if (alpha < 0.99) {
        float fresnel = pow(1.0 - max(dot(N, V), 0.0), 2.2);
        lit = mix(lit * uTintOverride.rgb, uTintOverride.rgb * 1.85, 0.45 + fresnel * 0.55);
    } else {
        lit *= uTintOverride.rgb;
    }

    lit = applyCoastalFog(lit, vWorldPos, uCamPos, L, uFogColor, uSunColor, uFogDensity);
    fragColor = vec4(gammaEncode(acesToneMap(lit)), alpha);
}
"""

    // ─── 3. Procedural Crowned 3D Road Ribbon Shader ────────────────────────────

    const val ROAD_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;      // x = meters across centerline, y = meters along route
layout(location = 3) in float aGrade;

uniform mat4 uViewProj;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out float vGrade;

void main() {
    vWorldPos = aPos;
    vNormal = normalize(aNormal);
    vUv = aUv;
    vGrade = aGrade;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val ROAD_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in float vGrade;

out vec4 fragColor;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uFogColor;
uniform vec3 uGroundAmbient;
uniform float uFogDensity;
uniform float uRoadHalfWidth;
uniform int uHasCenterline;
uniform int uSurfaceKind; // 0 = smooth asphalt, 1 = rough asphalt, 2 = gravel, 3 = dirt
uniform float uTime;

$SHARED_LIGHTING_GLSL

float hash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float roadNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + vec2(1.0, 0.0)), f.x),
        mix(hash21(i + vec2(0.0, 1.0)), hash21(i + vec2(1.0, 1.0)), f.x),
        f.y
    );
}

vec3 gradeAccentColor(float g) {
    if (g < 8.0) return vec3(1.0, 0.62, 0.16);
    if (g < 12.0) return vec3(0.98, 0.25, 0.24);
    return vec3(0.76, 0.18, 0.94);
}

void main() {
    float u = vUv.x;
    float v = vUv.y;
    float absU = abs(u);
    float edgeDist = absU - uRoadHalfWidth;

    // Multi-frequency procedural aggregate grain (gives crisp close-up sensation of speed!)
    float grainFine = roadNoise(vec2(u * 6.5, v * 6.5));
    float grainMed = roadNoise(vec2(u * 1.4, v * 0.9));
    float grainCoarse = roadNoise(vec2(u * 0.25, v * 0.12));

    vec3 surfaceColor;
    float roughness = 0.72;
    if (uSurfaceKind >= 2) {
        // Gravel / Marin fire road / packed California dirt trail
        vec3 baseDirt = (uSurfaceKind == 2) ? vec3(0.46, 0.41, 0.33) : vec3(0.42, 0.32, 0.22);
        // Subtle twin tire ruts
        float rut = exp(-pow((absU - uRoadHalfWidth * 0.42) * 2.2, 2.0));
        surfaceColor = baseDirt * (0.86 + grainFine * 0.22 + grainMed * 0.12);
        surfaceColor = mix(surfaceColor, baseDirt * 0.78, rut * 0.45);
        roughness = 0.92;
    } else {
        // Crisp dark California road asphalt with aggregate speckle & wheel-track sheen
        vec3 baseAsphalt = (uSurfaceKind == 1) ? vec3(0.115, 0.120, 0.132) : vec3(0.085, 0.092, 0.106);
        float trackWear = exp(-pow((absU - uRoadHalfWidth * 0.48) * 1.8, 2.0));
        surfaceColor = baseAsphalt * (0.84 + grainFine * 0.22 + grainMed * 0.12 + grainCoarse * 0.08);
        surfaceColor = mix(surfaceColor, surfaceColor * 0.84, trackWear * 0.42);
        roughness = mix(0.68, 0.44, trackWear);
    }

    // Road shoulder gravel verge transition outside uRoadHalfWidth
    if (edgeDist > 0.0) {
        float vergeMix = smoothstep(0.0, 0.28, edgeDist);
        vec3 vergeColor = vec3(0.32, 0.30, 0.24) * (0.85 + grainFine * 0.24);
        surfaceColor = mix(surfaceColor, vergeColor, vergeMix);
        roughness = mix(roughness, 0.95, vergeMix);
    }

    // Crisp fwidth-antialiased painted California road markings (paved roads only)
    if (uSurfaceKind < 2) {
        float aa = max(fwidth(u), 0.015);
        // Double-yellow centerline
        if (uHasCenterline == 1) {
            float yLine = smoothstep(0.065 + aa, 0.055 - aa, abs(absU - 0.13));
            vec3 paintYellow = vec3(0.95, 0.72, 0.14) * (0.90 + grainFine * 0.12);
            surfaceColor = mix(surfaceColor, paintYellow, yLine * 0.92);
        }
        // Crisp white outer fog lines
        float fogLinePos = uRoadHalfWidth - 0.26;
        float wLine = smoothstep(0.085 + aa, 0.070 - aa, abs(absU - fogLinePos));
        vec3 paintWhite = vec3(0.92, 0.94, 0.96) * (0.92 + grainFine * 0.10);
        surfaceColor = mix(surfaceColor, paintWhite, wLine * 0.90);
    }

    // Flush-on-asphalt luminous uphill grade chevrons on steep climbs (>= 6.0%)
    vec3 emissive = vec3(0.0);
    if (vGrade >= 6.0 && absU < uRoadHalfWidth * 0.72) {
        float laneU = u - uRoadHalfWidth * 0.36; // centered in right cycling lane
        float chevPeriod = 14.0;
        float chevV = fract((v - uTime * 3.8) / chevPeriod) * chevPeriod;
        // Forward-pointing V shape flush on road
        float arm = abs(chevV - 5.0 + abs(laneU) * 1.45);
        float aaV = max(fwidth(v) * 0.7, 0.08);
        float chevMask = smoothstep(0.30 + aaV, 0.14, arm) *
                         smoothstep(1.25, 0.95, abs(laneU));
        float intensity = smoothstep(6.0, 9.5, vGrade) * 0.58;
        emissive = gradeAccentColor(vGrade) * chevMask * intensity;
    }

    // Lighting
    vec3 N = normalize(vNormal);
    vec3 L = normalize(uSunDir);
    vec3 V = normalize(uCamPos - vWorldPos);
    float ndl = max(dot(N, L), 0.0);
    vec3 amb = mix(uGroundAmbient, mix(uHorizonColor, uZenithColor, 0.35) * 0.65, 0.72);

    vec3 H = normalize(L + V);
    float specPow = mix(48.0, 10.0, roughness);
    float spec = pow(max(dot(N, H), 0.0), specPow) * (1.0 - roughness) * 0.45 * ndl;

    vec3 lit = surfaceColor * (amb + uSunColor * ndl * 0.90) + uSunColor * spec + emissive;
    lit = applyCoastalFog(lit, vWorldPos, uCamPos, L, uFogColor, uSunColor, uFogDensity);
    fragColor = vec4(gammaEncode(acesToneMap(lit)), 1.0);
}
"""

    // ─── 4. Hardware-Instanced Biome Scenery Shader ─────────────────────────────

    const val INSTANCED_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec3 aColor;
layout(location = 3) in float aMatType;
layout(location = 4) in vec4 aInstPosScale; // xyz = world pos, w = uniform scale
layout(location = 5) in vec4 aInstYawColor; // x = yawRad, yzw = color tint

uniform mat4 uViewProj;

out vec3 vWorldPos;
out vec3 vNormal;
out vec3 vColor;
out float vMatType;
out float vLocalY;

void main() {
    float yaw = aInstYawColor.x;
    float cy = cos(yaw);
    float sy = sin(yaw);

    vec3 scaled = aPos * aInstPosScale.w;
    vec3 rotated = vec3(
        scaled.x * cy + scaled.z * sy,
        scaled.y,
        -scaled.x * sy + scaled.z * cy
    );
    vec3 worldPos = rotated + aInstPosScale.xyz;

    vec3 rotNorm = vec3(
        aNormal.x * cy + aNormal.z * sy,
        aNormal.y,
        -aNormal.x * sy + aNormal.z * cy
    );

    vWorldPos = worldPos;
    vNormal = normalize(rotNorm);
    vColor = aColor * aInstYawColor.yzw;
    vMatType = aMatType;
    vLocalY = aPos.y;
    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    const val INSTANCED_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vNormal;
in vec3 vColor;
in float vMatType;
in float vLocalY;

out vec4 fragColor;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uFogColor;
uniform vec3 uGroundAmbient;
uniform float uFogDensity;

$SHARED_LIGHTING_GLSL

void main() {
    vec3 N = normalize(vNormal);
    vec3 L = normalize(uSunDir);
    vec3 V = normalize(uCamPos - vWorldPos);

    if (vMatType > 3.5) {
        // Warm illuminated SF house windows
        vec3 winLit = applyCoastalFog(vColor * 1.45, vWorldPos, uCamPos, L, uFogColor, uSunColor, uFogDensity);
        fragColor = vec4(gammaEncode(acesToneMap(winLit)), 1.0);
        return;
    }

    // Ground contact AO darkens trunk base & shrub bottom cleanly onto terrain
    float contactAo = mix(0.62, 1.0, clamp(vLocalY / 2.6, 0.0, 1.0));
    float ndl = max(dot(N, L), 0.0);
    float hemi = N.y * 0.5 + 0.5;
    vec3 amb = mix(uGroundAmbient, mix(uHorizonColor, uZenithColor, 0.35) * 0.62, hemi);

    // Subtle sunlit leaf translucency when looking toward the California sun through trees
    float backLit = pow(max(dot(-V, L), 0.0), 3.0) * (vMatType > 2.5 ? 0.24 : 0.0);
    vec3 lit = vColor * contactAo * (amb + uSunColor * (ndl * 0.86 + backLit));

    lit = applyCoastalFog(lit, vWorldPos, uCamPos, L, uFogColor, uSunColor, uFogDensity);
    fragColor = vec4(gammaEncode(acesToneMap(lit)), 1.0);
}
"""

    // ─── 5. Animated Specular Fresnel Water Shader ──────────────────────────────

    const val WATER_VERTEX = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;

uniform mat4 uViewProj;

out vec3 vWorldPos;

void main() {
    vWorldPos = aPos;
    gl_Position = uViewProj * vec4(aPos, 1.0);
}
"""

    const val WATER_FRAGMENT = """#version 300 es
precision highp float;

in vec3 vWorldPos;
out vec4 fragColor;

uniform vec3 uCamPos;
uniform vec3 uSunDir;
uniform vec3 uSunColor;
uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uFogColor;
uniform vec3 uWaterDeepColor;
uniform vec3 uWaterShallowColor;
uniform float uFogDensity;
uniform float uTime;

$SHARED_LIGHTING_GLSL

void main() {
    vec3 V = normalize(uCamPos - vWorldPos);
    vec3 L = normalize(uSunDir);

    // Dual-wave animated ripple normal perturbation across Bay/Pacific/Reservoir
    vec2 p = vWorldPos.xz;
    float w1 = sin(p.x * 0.055 + uTime * 1.15) * cos(p.y * 0.048 - uTime * 0.85);
    float w2 = sin(p.x * 0.14 - p.y * 0.11 + uTime * 1.90);
    vec3 N = normalize(vec3((w1 * 0.06 + w2 * 0.03), 1.0, (w1 * 0.05 - w2 * 0.03)));

    // Schlick Fresnel sky reflection
    float cosTheta = max(dot(N, V), 0.0);
    float fresnel = 0.06 + 0.94 * pow(1.0 - cosTheta, 4.2);

    vec3 R = reflect(-V, N);
    vec3 skyRefl = mix(uHorizonColor, uZenithColor, pow(clamp(R.y, 0.0, 1.0), 0.6));
    vec3 baseWater = mix(uWaterDeepColor, uWaterShallowColor, clamp(w1 * 0.5 + 0.5, 0.0, 1.0));
    vec3 col = mix(baseWater, skyRefl, fresnel * 0.84);

    // Sparkling California sun-glint specular path across water
    vec3 H = normalize(L + V);
    float glint = pow(max(dot(N, H), 0.0), 110.0) * 1.85 + pow(max(dot(N, H), 0.0), 18.0) * 0.25;
    col += uSunColor * glint;

    col = applyCoastalFog(col, vWorldPos, uCamPos, L, uFogColor, uSunColor, uFogDensity * 0.85);
    fragColor = vec4(gammaEncode(acesToneMap(col)), 1.0);
}
"""
}
