import Foundation
import Metal
import simd

/// Uniform buffer shared between Swift and `World3DShaders.swift` (strictly 16-byte aligned).
struct WorldFrameUniforms: Sendable {
    var viewProj: simd_float4x4
    var invViewProj: simd_float4x4
    var cameraPosAndTime: SIMD4<Float>        // xyz = eye, w = elapsedTimeSeconds
    var sunDirAndExposure: SIMD4<Float>       // xyz = sunDir, w = exposure
    var sunColorAndFogDensity: SIMD4<Float>   // xyz = sunColor, w = fogDensity
    var skyZenithAndCloud: SIMD4<Float>       // xyz = skyZenith, w = cloudDensity
    var skyHorizonAndWaterY: SIMD4<Float>     // xyz = skyHorizon, w = waterLevelY
    var fogColorAndRiderDist: SIMD4<Float>    // xyz = fogColor, w = riderDistanceMeters
    var ambientSkyAndSpeed: SIMD4<Float>      // xyz = ambientSky, w = speedMPS
    var ambientGroundAndPad: SIMD4<Float>     // xyz = ambientGround, w = 0
    var waterDeepAndPad: SIMD4<Float>         // xyz = waterDeep, w = 0
    var waterShallowAndPad: SIMD4<Float>      // xyz = waterShallow, w = 0
}

struct WorldDrawUniforms: Sendable {
    var modelMatrix: simd_float4x4
    var tintColor: SIMD4<Float>
    var flags: SIMD4<Float> // x = forceMaterialOverride (<0 = use vertex), y = alpha, z = glow, w = 0
}

/// Runtime-compiled Metal Shading Language (MSL) shaders for BayRide's 60fps 3D Cycling World Engine.
enum World3DShaderSource {
    static let msl: String = #"""
    #include <metal_stdlib>
    using namespace metal;

    struct WorldVertexIn {
        float4 posAndPad;
        float4 normAndPad;
        float4 uvAndAux;
        float4 color;
        float4 materialParams;
    };

    struct WorldInstanceIn {
        float4x4 modelMatrix;
        float4 tintColor;
    };

    struct FrameUniforms {
        float4x4 viewProj;
        float4x4 invViewProj;
        float4 cameraPosAndTime;
        float4 sunDirAndExposure;
        float4 sunColorAndFogDensity;
        float4 skyZenithAndCloud;
        float4 skyHorizonAndWaterY;
        float4 fogColorAndRiderDist;
        float4 ambientSkyAndSpeed;
        float4 ambientGroundAndPad;
        float4 waterDeepAndPad;
        float4 waterShallowAndPad;
    };

    struct DrawUniforms {
        float4x4 modelMatrix;
        float4 tintColor;
        float4 flags;
    };

    struct SkyVertOut {
        float4 position [[position]];
        float2 ndc;
    };

    struct MeshVertOut {
        float4 position [[position]];
        float3 worldPos;
        float3 worldNormal;
        float2 uv;
        float4 color;
        float4 materialParams;
        float4 drawFlags;
    };

    // MARK: - Procedural Hash / Noise Helpers

    static inline float hash21(float2 p) {
        p = fract(p * float2(123.34, 456.21));
        p += dot(p, p + 45.32);
        return fract(p.x * p.y);
    }

    static inline float valueNoise(float2 p) {
        float2 i = floor(p);
        float2 f = fract(p);
        float2 u = f * f * (3.0 - 2.0 * f);
        float a = hash21(i);
        float b = hash21(i + float2(1.0, 0.0));
        float c = hash21(i + float2(0.0, 1.0));
        float d = hash21(i + float2(1.0, 1.0));
        return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
    }

    static inline float fbm3(float2 p) {
        float v = 0.0;
        float amp = 0.5;
        for (int i = 0; i < 3; i++) {
            v += amp * valueNoise(p);
            p = p * 2.07 + float2(17.1, 31.7);
            amp *= 0.5;
        }
        return v;
    }

    static inline float3 acesToneMap(float3 x) {
        const float a = 2.51;
        const float b = 0.03;
        const float c = 2.43;
        const float d = 0.59;
        const float e = 0.14;
        return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
    }

    static inline float3 toSRGB(float3 linearCol) {
        return pow(max(linearCol, float3(0.0)), float3(1.0 / 2.2));
    }

    static inline float3 computeSkyColor(float3 rayDir, constant FrameUniforms &f) {
        float3 dir = normalize(rayDir);
        float elev = clamp(dir.y, -0.15, 1.0);
        float horizonT = pow(1.0 - clamp(elev, 0.0, 1.0), 2.8);
        float3 sky = mix(f.skyZenithAndCloud.xyz, f.skyHorizonAndWaterY.xyz, horizonT);

        // Soft Rayleigh/Mie solar glow & crisp sun disc
        float3 sunDir = normalize(f.sunDirAndExposure.xyz);
        float sunDot = max(dot(dir, sunDir), 0.0);
        float mieGlow = pow(sunDot, 10.0) * 0.42 + pow(sunDot, 96.0) * 0.75;
        float sunDisc = smoothstep(0.9986, 0.9994, sunDot) * 2.8;
        sky += f.sunColorAndFogDensity.xyz * (mieGlow + sunDisc);

        // Drifting marine-layer / coastal cirrus clouds on upper hemisphere
        if (dir.y > 0.025 && f.skyZenithAndCloud.w > 0.01) {
            float2 cloudUV = dir.xz / (dir.y + 0.16) * 1.45;
            cloudUV += float2(f.cameraPosAndTime.w * 0.008, -f.cameraPosAndTime.w * 0.004);
            float n1 = fbm3(cloudUV * 1.3);
            float n2 = fbm3(cloudUV * 2.8 + float2(4.2, 9.1));
            float cloud = smoothstep(0.54 - f.skyZenithAndCloud.w * 0.16, 0.84, n1 * 0.68 + n2 * 0.32);
            float horizonFade = smoothstep(0.025, 0.22, dir.y);
            float3 cloudCol = mix(f.skyHorizonAndWaterY.xyz * 0.95, float3(1.0, 0.97, 0.92) * f.sunColorAndFogDensity.xyz, 0.45 + 0.35 * sunDot);
            sky = mix(sky, cloudCol, cloud * horizonFade * f.skyZenithAndCloud.w * 0.85);
        }

        // Below horizon smoothly blends into atmospheric haze
        if (dir.y < 0.0) {
            sky = mix(f.skyHorizonAndWaterY.xyz, f.fogColorAndRiderDist.xyz * 0.85, clamp(-dir.y * 5.0, 0.0, 1.0));
        }
        return sky;
    }

    // MARK: - Sky Dome Shaders

    vertex SkyVertOut worldSkyVertex(uint vid [[vertex_id]]) {
        float2 positions[3] = {
            float2(-1.0, -1.0),
            float2( 3.0, -1.0),
            float2(-1.0,  3.0)
        };
        SkyVertOut out;
        float2 p = positions[vid];
        out.position = float4(p, 0.99999, 1.0);
        out.ndc = p;
        return out;
    }

    fragment float4 worldSkyFragment(
        SkyVertOut in [[stage_in]],
        constant FrameUniforms &f [[buffer(0)]]
    ) {
        float4 farWorld = f.invViewProj * float4(in.ndc, 1.0, 1.0);
        float3 rayDir = normalize(farWorld.xyz / max(abs(farWorld.w), 1e-5) - f.cameraPosAndTime.xyz);
        float3 col = computeSkyColor(rayDir, f);
        col = toSRGB(acesToneMap(col * f.sunDirAndExposure.w));
        return float4(col, 1.0);
    }

    // MARK: - Static & Instanced Mesh Vertex Shaders

    vertex MeshVertOut worldStaticVertex(
        uint vid [[vertex_id]],
        const device WorldVertexIn *verts [[buffer(0)]],
        constant FrameUniforms &f [[buffer(1)]],
        constant DrawUniforms &d [[buffer(2)]]
    ) {
        WorldVertexIn v = verts[vid];
        float4 worldP = d.modelMatrix * float4(v.posAndPad.xyz, 1.0);
        float3 worldN = normalize((d.modelMatrix * float4(v.normAndPad.xyz, 0.0)).xyz);

        MeshVertOut out;
        out.position = f.viewProj * worldP;
        out.worldPos = worldP.xyz;
        out.worldNormal = worldN;
        out.uv = v.uvAndAux.xy;
        out.color = v.color * d.tintColor;
        out.materialParams = v.materialParams;
        out.drawFlags = d.flags;
        return out;
    }

    vertex MeshVertOut worldInstancedVertex(
        uint vid [[vertex_id]],
        uint iid [[instance_id]],
        const device WorldVertexIn *verts [[buffer(0)]],
        constant FrameUniforms &f [[buffer(1)]],
        const device WorldInstanceIn *instances [[buffer(2)]]
    ) {
        WorldVertexIn v = verts[vid];
        WorldInstanceIn inst = instances[iid];
        float4 worldP = inst.modelMatrix * float4(v.posAndPad.xyz, 1.0);
        float3 worldN = normalize((inst.modelMatrix * float4(v.normAndPad.xyz, 0.0)).xyz);

        MeshVertOut out;
        out.position = f.viewProj * worldP;
        out.worldPos = worldP.xyz;
        out.worldNormal = worldN;
        out.uv = v.uvAndAux.xy;
        out.color = v.color * inst.tintColor;
        out.materialParams = v.materialParams;
        out.drawFlags = float4(-1.0, 1.0, 0.0, 0.0);
        return out;
    }

    // MARK: - Unified PBR-Inspired Bay Area World Fragment Shader

    static inline float3 landcoverAlbedo(int lc, float2 xz, float slopeRock, float elevY) {
        float macro = fbm3(xz * 0.008);
        float micro = fbm3(xz * 0.09);
        float3 base;
        if (lc == 0) {
            base = float3(0.08, 0.24, 0.34); // water edge
        } else if (lc == 1) {
            // Coastal Headlands scrub: olive-sage + golden coastal grasses
            base = mix(float3(0.24, 0.33, 0.19), float3(0.48, 0.43, 0.25), macro);
        } else if (lc == 2) {
            // Redwood Canyon floor: deep mossy forest green & redwood duff
            base = mix(float3(0.11, 0.22, 0.11), float3(0.22, 0.30, 0.15), macro);
        } else if (lc == 3) {
            // Oak Woodland: lush olive-green & sunlit meadow patches
            base = mix(float3(0.22, 0.34, 0.15), float3(0.46, 0.44, 0.22), macro);
        } else if (lc == 4) {
            // Golden California Chaparral: iconic warm golden hills + sage brush
            base = mix(float3(0.56, 0.48, 0.24), float3(0.32, 0.35, 0.19), macro);
        } else if (lc == 5) {
            // Urban Hillside: park lawns & terraced concrete/soil
            base = mix(float3(0.26, 0.36, 0.21), float3(0.42, 0.43, 0.40), macro);
        } else {
            // Bay Shore: sandy coastal earth & sage
            base = mix(float3(0.42, 0.40, 0.30), float3(0.25, 0.34, 0.21), macro);
        }

        // Exposed Marin/Bay Area coastal cliff rock on steep slopes
        float3 cliffRock = mix(float3(0.35, 0.33, 0.30), float3(0.49, 0.43, 0.36), micro);
        base = mix(base * (0.84 + 0.30 * micro), cliffRock, slopeRock);

        // Subtle shoreline sandy band just above sea level
        float shore = 1.0 - smoothstep(0.5, 4.5, elevY);
        base = mix(base, float3(0.56, 0.50, 0.39), shore * 0.45);
        return base;
    }

    static inline float3 gradeAccentColor(float grade) {
        if (grade < 5.0) return float3(0.08, 0.85, 0.72);
        if (grade < 8.0) return float3(0.98, 0.82, 0.18);
        if (grade < 11.0) return float3(1.0, 0.48, 0.12);
        return float3(0.98, 0.20, 0.24);
    }

    fragment float4 worldMeshFragment(
        MeshVertOut in [[stage_in]],
        constant FrameUniforms &f [[buffer(0)]]
    ) {
        float3 N = normalize(in.worldNormal);
        float3 camPos = f.cameraPosAndTime.xyz;
        float3 toCam = camPos - in.worldPos;
        float dist = length(toCam);
        float3 V = toCam / max(dist, 1e-4);
        float3 L = normalize(f.sunDirAndExposure.xyz);
        float3 H = normalize(L + V);

        int matKind = (in.drawFlags.x >= 0.0) ? int(in.drawFlags.x + 0.5) : int(in.materialParams.x + 0.5);

        // Material 4: Luminous Translucent Cyan Virtual Pacer Hologram
        if (matKind == 4) {
            float fresnel = pow(1.0 - max(dot(N, V), 0.0), 2.2);
            float pulse = 0.88 + 0.12 * sin(f.cameraPosAndTime.w * 4.5 + in.worldPos.y * 5.0);
            float3 holo = mix(float3(0.05, 0.72, 0.96), float3(0.68, 0.98, 1.0), fresnel) * pulse * 1.45;
            float alpha = clamp(0.42 + fresnel * 0.45, 0.35, 0.86);
            return float4(toSRGB(acesToneMap(holo * f.sunDirAndExposure.w)), alpha);
        }

        // Material 3: Animated Bay / Pacific / Reservoir Water with Specular Sun Glint
        if (matKind == 3) {
            float t = f.cameraPosAndTime.w;
            float2 wuv = in.worldPos.xz * 0.055;
            float r1 = fbm3(wuv + float2(t * 0.32, t * 0.18));
            float r2 = fbm3(wuv * 1.9 - float2(t * 0.24, -t * 0.28));
            float3 waterN = normalize(float3((r1 - 0.5) * 0.24 + (r2 - 0.5) * 0.14, 1.0, (r2 - 0.5) * 0.24 - (r1 - 0.5) * 0.14));
            float fresnel = 0.04 + 0.96 * pow(1.0 - max(dot(waterN, V), 0.0), 4.5);
            float3 reflDir = reflect(-V, waterN);
            float3 skyRefl = computeSkyColor(float3(reflDir.x, max(0.03, reflDir.y), reflDir.z), f);
            float3 baseWater = mix(f.waterDeepAndPad.xyz, f.waterShallowAndPad.xyz, clamp(r1 * 0.7 + 0.15, 0.0, 1.0));
            float3 col = mix(baseWater, skyRefl, clamp(fresnel * 0.85, 0.12, 0.92));

            // Sparkling golden sun-glint path
            float3 wH = normalize(L + V);
            float spec = pow(max(dot(waterN, wH), 0.0), 180.0) * 3.2 + pow(max(dot(waterN, wH), 0.0), 28.0) * 0.32;
            col += f.sunColorAndFogDensity.xyz * spec;

            // Coastal aerial haze
            float fogAmt = 1.0 - exp(-dist * f.sunColorAndFogDensity.w * 0.82);
            float3 fogTint = mix(f.fogColorAndRiderDist.xyz, f.sunColorAndFogDensity.xyz * 0.95, pow(max(dot(-V, L), 0.0), 6.0) * 0.35);
            col = mix(col, fogTint, clamp(fogAmt, 0.0, 0.94));
            return float4(toSRGB(acesToneMap(col * f.sunDirAndExposure.w)), 1.0);
        }

        float3 albedo = in.color.rgb;
        float roughness = clamp(in.materialParams.z, 0.12, 0.96);
        float emissiveBoost = 0.0;

        if (matKind == 0) {
            // Stitched Real-DEM Terrain
            int lc = int(in.materialParams.y + 0.5);
            float slopeRock = smoothstep(0.60, 0.88, 1.0 - clamp(N.y, 0.0, 1.0));
            albedo = landcoverAlbedo(lc, in.worldPos.xz, slopeRock, in.worldPos.y);
            // Subtle ambient occlusion tucking right under the road shoulder
            float shoulderAO = smoothstep(3.0, 11.0, in.materialParams.w);
            albedo *= (0.76 + 0.24 * shoulderAO);
            roughness = 0.92;
        } else if (matKind == 1) {
            // Procedural Crowned Road Surface (uv.x = lateral / halfWidth, uv.y = distanceMeters)
            int surf = int(in.materialParams.y + 0.5);
            float hasCenter = in.materialParams.z;
            float grade = in.materialParams.w;
            float lat = in.uv.x;
            float distM = in.uv.y;

            float fine = valueNoise(float2(lat * 18.0, distM * 3.8));
            float coarse = fbm3(float2(lat * 4.5, distM * 0.65));

            if (surf >= 2) {
                // Gravel / Dirt trail with wheel ruts & warm pebbles
                float3 trailBase = (surf == 2) ? float3(0.44, 0.39, 0.31) : float3(0.39, 0.29, 0.20);
                float rut = smoothstep(0.18, 0.55, abs(abs(lat) - 0.34));
                albedo = trailBase * (0.78 + 0.34 * fine) * (0.86 + 0.14 * rut);
                // Natural grass/earth shoulder past |lat| > 1.0
                float edgeBlend = smoothstep(0.92, 1.15, abs(lat));
                albedo = mix(albedo, float3(0.28, 0.33, 0.20), edgeBlend);
                roughness = 0.94;
            } else {
                // Smooth or Rough California Charcoal Asphalt (sRGB-authored, converted to linear below)
                float3 asphalt = (surf == 0) ? float3(0.22, 0.23, 0.25) : float3(0.26, 0.27, 0.28);
                asphalt *= (0.86 + 0.24 * fine) * (0.90 + 0.18 * coarse);

                // Subtle darker twin tire wear tracks in each lane
                float trackL = exp(-pow((lat + 0.50) * 5.0, 2.0));
                float trackR = exp(-pow((lat - 0.50) * 5.0, 2.0));
                asphalt *= (1.0 - 0.14 * (trackL + trackR));

                // Gravel verge & earthen embankment skirt outside paved shoulder (|lat| > 1.0)
                float shoulderMask = smoothstep(0.98, 1.12, abs(lat));
                float skirtMask = smoothstep(1.30, 1.75, abs(lat));
                float3 gravelVerge = float3(0.42, 0.39, 0.32) * (0.84 + 0.30 * fine);
                float3 earthBerm = float3(0.32, 0.34, 0.22) * (0.85 + 0.28 * coarse);
                albedo = mix(asphalt, mix(gravelVerge, earthBerm, skirtMask), shoulderMask);

                float aa = max(0.008, fwidth(lat) * 1.4);

                // Crisp white fog lines at |lat| = 0.89
                float fogLine = 1.0 - smoothstep(0.020, 0.020 + aa, abs(abs(lat) - 0.89));
                albedo = mix(albedo, float3(0.88, 0.89, 0.90), fogLine * 0.85 * (1.0 - shoulderMask));

                // Double-yellow California mountain-road centerline
                if (hasCenter > 0.5) {
                    float y1 = 1.0 - smoothstep(0.016, 0.016 + aa, abs(lat - 0.032));
                    float y2 = 1.0 - smoothstep(0.016, 0.016 + aa, abs(lat + 0.032));
                    float yellowMask = max(y1, y2);
                    albedo = mix(albedo, float3(0.92, 0.72, 0.14), yellowMask * 0.90);
                }

                // Subtle painted pace chevrons directly flush on steep uphill asphalt (grade >= 6%)
                if (grade >= 6.0 && abs(lat - 0.38) < 0.34) {
                    float localX = (lat - 0.38) / 0.34;
                    float scrollDist = distM - f.cameraPosAndTime.w * max(2.0, f.ambientSkyAndSpeed.w * 0.45);
                    float cellY = fract(scrollDist / 12.0);
                    float chevronShape = abs((cellY - 0.45) - (1.0 - abs(localX)) * 0.16);
                    float chev = (1.0 - smoothstep(0.025, 0.055, chevronShape)) * smoothstep(1.0, 0.75, abs(localX));
                    float distFade = 1.0 - smoothstep(12.0, 75.0, abs(distM - f.fogColorAndRiderDist.w));
                    float3 chevCol = gradeAccentColor(grade);
                    albedo = mix(albedo, chevCol, chev * 0.42 * distFade);
                    emissiveBoost = chev * 0.20 * distFade;
                }

                roughness = mix(0.46, 0.90, shoulderMask);
            }
        } else {
            // Solid scenery, foliage, landmarks, cyclist: subtle world-space variation + self-glow taillights
            float grain = 0.94 + 0.12 * valueNoise(in.worldPos.xz * 0.35 + in.worldPos.y * 0.25);
            albedo *= grain;
            if (in.materialParams.w > 0.8) {
                emissiveBoost = 0.85; // Glowing cyclist taillight / arch accents
            }
        }

        // Convert sRGB-authored material colors into linear working space before PBR lighting
        float3 linearAlbedo = pow(max(albedo, float3(0.001)), float3(2.2));

        // Hemisphere sky/ground ambient + directional California sun + crisp Blinn-Phong specular + rim light
        float ndl = max(dot(N, L), 0.0);
        float hemi = N.y * 0.5 + 0.5;
        float3 ambient = mix(f.ambientGroundAndPad.xyz, f.ambientSkyAndSpeed.xyz, hemi);
        float3 diffuse = f.sunColorAndFogDensity.xyz * ndl;

        float specPower = mix(96.0, 8.0, roughness);
        float specStrength = mix(0.46, 0.025, roughness);
        float spec = pow(max(dot(N, H), 0.0), specPower) * specStrength * step(0.01, ndl);

        // Subtle atmospheric rim highlight on cyclists, landmarks, and sunlit ridges
        float rim = pow(1.0 - max(dot(N, V), 0.0), 3.4) * 0.14 * max(0.25, dot(L, -V) * 0.5 + 0.5);

        float3 lit = linearAlbedo * (ambient + diffuse) + f.sunColorAndFogDensity.xyz * spec + f.skyHorizonAndWaterY.xyz * rim + linearAlbedo * emissiveBoost;

        // Exponential height + distance California coastal aerial perspective haze
        float heightFactor = exp(-max(0.0, in.worldPos.y - f.skyHorizonAndWaterY.w) * 0.0020);
        float effectiveFogDensity = f.sunColorAndFogDensity.w * (0.55 + 0.65 * heightFactor);
        float fogAmt = 1.0 - exp(-dist * effectiveFogDensity);
        float sunScatter = pow(max(dot(-V, L), 0.0), 5.0);
        float3 fogColor = mix(f.fogColorAndRiderDist.xyz, f.sunColorAndFogDensity.xyz * 0.55, sunScatter * 0.35);
        lit = mix(lit, fogColor, clamp(fogAmt, 0.0, 0.88));

        float3 finalCol = toSRGB(acesToneMap(lit * f.sunDirAndExposure.w));
        return float4(finalCol, in.drawFlags.y);
    }
    """#

    static func makeLibrary(device: MTLDevice) throws -> MTLLibrary {
        try device.makeLibrary(source: msl, options: nil)
    }
}
