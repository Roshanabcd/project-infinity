package com.example.game.engine

import android.opengl.GLES30
import android.util.Log

/**
 * Compiles and manages OpenGL ES 3.0 GLSL shader programs (Phase 2.4 Scalable PBR + Post-Process):
 * 1. World Lit PBR Shader (linear-space GGX, normal/PBR maps, reflections, headlights, ACES tone map)
 * 2. Batched Static Sector World PBR Shader (macro anti-tiling, foliage sway, dynamic headlights, shadows)
 * 3. GPU-Skinned PBR Character Shader (4-bone skinning, linear GGX, skin wrap shading, normal map, rim/IBL)
 * 4. Vehicle Clearcoat PBR Shader (embedded GLB textures, dual-lobe clearcoat, reflections, glass, gauges)
 * 5. Shadow Depth Shaders (World, Batched Static, GPU-Skinned Character)
 * 6. Coastal Ocean & Marina Water Shader (multi-layer normals, depth tint, Fresnel reflections, shoreline foam)
 * 7. Golden-Hour Atmospheric Sky Dome Shader (Rayleigh/Mie gradient, sun corona, multi-layer drifting clouds)
 * 8. Soft Radial Particle Billboard Shader
 * 9. Scalable Post-Processing Shader (ACES Filmic, Bloom, FXAA, Contact AO, Vignette, Motion Blur, DoF, CAS Sharpen)
 * 10. Fast Raw Blit Shader (Low-preset zero-overhead fallback)
 *
 * CRITICAL GLSL ES 3.00 RULE: Every uniform referenced in both vertex and fragment shaders MUST
 * declare identical precision qualifiers across both stages (e.g. `uniform highp float uTime;`).
 */
class ShaderProgram(vertexSource: String, fragmentSource: String) {
    val programId: Int

    init {
        val vertexShader = compileShader(GLES30.GL_VERTEX_SHADER, vertexSource)
        val fragmentShader = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSource)
        programId = GLES30.glCreateProgram()
        GLES30.glAttachShader(programId, vertexShader)
        GLES30.glAttachShader(programId, fragmentShader)
        GLES30.glLinkProgram(programId)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(programId, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(programId)
            GLES30.glDeleteProgram(programId)
            Log.e("InfinityShader", "Program link failed: $log")
            throw IllegalStateException("GLSL program link failed: $log")
        }
        GLES30.glDeleteShader(vertexShader)
        GLES30.glDeleteShader(fragmentShader)
    }

    fun use() = GLES30.glUseProgram(programId)
    fun uniform(name: String): Int = GLES30.glGetUniformLocation(programId, name)
    fun delete() = GLES30.glDeleteProgram(programId)

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            Log.e("InfinityShader", "Shader compile failed: $log")
            throw IllegalStateException("GLSL compile failed: $log")
        }
        return shader
    }

    companion object {
        // =========================================================================
        // 1. Dynamic World PBR Shader (per-object draw path)
        // =========================================================================
        val WORLD_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aTexCoord;

            uniform mat4 uModel;
            uniform mat4 uViewProj;
            uniform mat4 uLightSpaceMatrix;
            uniform vec2 uUvScale;

            out highp vec3 vWorldPos;
            out highp vec3 vNormal;
            out highp vec2 vTexCoord;
            out highp vec4 vLightSpacePos;

            void main() {
                vec4 worldPos = uModel * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vNormal = normalize(mat3(uModel) * aNormal);
                vTexCoord = aTexCoord * uUvScale;
                vLightSpacePos = uLightSpaceMatrix * worldPos;
                gl_Position = uViewProj * worldPos;
            }
        """.trimIndent()

        val WORLD_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in highp vec3 vNormal;
            in highp vec2 vTexCoord;
            in highp vec4 vLightSpacePos;

            uniform sampler2D uDiffuseMap;
            uniform sampler2D uNormalMap;
            uniform sampler2D uPbrMap;
            uniform sampler2D uShadowMap;

            uniform vec3 uColorTint;
            uniform vec3 uSunDir;
            uniform vec3 uCameraPos;
            uniform float uEmissive;
            uniform float uShininess;
            uniform float uSpecularStrength;
            uniform int uShadowsEnabled;
            uniform int uPcfEnabled;
            uniform int uEnhancedSpecular;
            uniform int uNormalMapEnabled;
            uniform int uReflectionQuality;
            uniform int uOutputLinear;
            uniform float uFogStart;
            uniform float uFogEnd;

            uniform vec3 uHeadlightPos;
            uniform vec3 uHeadlightDir;
            uniform float uHeadlightStrength;

            out vec4 fragColor;

            const float PI = 3.14159265;

            vec3 srgbToLinear(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv) {
                vec3 mapN = texture(uNormalMap, uv).xyz * 2.0 - 1.0;
                mapN.xy *= 0.85;
                vec3 dp1 = dFdx(pos);
                vec3 dp2 = dFdy(pos);
                vec2 duv1 = dFdx(uv);
                vec2 duv2 = dFdy(uv);
                vec3 dp2perp = cross(dp2, N);
                vec3 dp1perp = cross(N, dp1);
                vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
                vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
                float invMax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-6);
                mat3 TBN = mat3(T * invMax, B * invMax, N);
                return normalize(TBN * mapN);
            }

            vec3 evalEnvReflection(vec3 R, float rough) {
                float h = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 gnd = vec3(0.09, 0.07, 0.06);
                vec3 hor = vec3(0.92, 0.48, 0.28);
                vec3 zen = vec3(0.08, 0.18, 0.42);
                vec3 env = mix(gnd, hor, smoothstep(0.32, 0.54, h));
                env = mix(env, zen, smoothstep(0.52, 0.92, h));
                return mix(env, vec3(0.28, 0.24, 0.24), rough * 0.65);
            }

            float computeShadow(vec4 lightSpacePos, vec3 normal, vec3 sunDir) {
                if (uShadowsEnabled == 0) return 0.0;
                vec3 projCoords = lightSpacePos.xyz / lightSpacePos.w;
                projCoords = projCoords * 0.5 + 0.5;
                if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
                    return 0.0;
                }
                float ndotl = max(dot(normal, sunDir), 0.0);
                float bias = max(0.0036 * (1.0 - ndotl), 0.0009);
                float currentDepth = projCoords.z;

                if (uPcfEnabled == 0) {
                    float closest = texture(uShadowMap, projCoords.xy).r;
                    return currentDepth - bias > closest ? 0.62 : 0.0;
                }

                float shadow = 0.0;
                vec2 texel = 1.0 / vec2(textureSize(uShadowMap, 0));
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                return (shadow * 0.2) * 0.66;
            }

            void main() {
                vec3 N = normalize(vNormal);
                if (uNormalMapEnabled == 1) {
                    N = perturbNormal(N, vWorldPos, vTexCoord);
                }
                vec3 L = normalize(uSunDir);
                vec3 V = normalize(uCameraPos - vWorldPos);
                vec3 H = normalize(L + V);

                vec3 albedo = srgbToLinear(texture(uDiffuseMap, vTexCoord).rgb * uColorTint);
                vec3 pbr = texture(uPbrMap, vTexCoord).rgb; // R=roughness, G=metallic, B=AO
                float rough = clamp(mix(pbr.r, 1.0 - clamp(uSpecularStrength * 0.75, 0.0, 0.8), 0.35), 0.12, 0.96);
                float metallic = clamp(pbr.g, 0.0, 0.95);
                float ao = mix(0.65, 1.0, pbr.b);

                float NdotL = max(dot(N, L), 0.0);
                float NdotV = max(dot(N, V), 0.001);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);

                float alpha = rough * rough;
                float alpha2 = alpha * alpha;
                vec3 F0 = mix(vec3(0.04), albedo, metallic);
                vec3 F = F0 + (1.0 - F0) * pow(1.0 - HdotV, 5.0);
                float denom = (NdotH * NdotH * (alpha2 - 1.0) + 1.0);
                float D = alpha2 / max(PI * denom * denom, 0.001);
                float k = (rough + 1.0) * (rough + 1.0) * 0.125;
                float G = (NdotV / (NdotV * (1.0 - k) + k)) * (NdotL / (NdotL * (1.0 - k) + k));
                vec3 specular = (D * G * F) / max(4.0 * NdotV * NdotL, 0.001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);

                vec3 sunCol = vec3(1.85, 1.36, 0.90);
                float shadow = computeShadow(vLightSpacePos, N, L);

                float hemi = N.y * 0.5 + 0.5;
                vec3 ambient = albedo * mix(vec3(0.14, 0.11, 0.09), vec3(0.28, 0.38, 0.62), hemi) * ao * 0.92;
                vec3 direct = (kD * albedo / PI + specular * (0.45 + uSpecularStrength * 0.9)) * sunCol * NdotL * (1.0 - shadow);

                vec3 lit = ambient + direct;

                // Analytical environment reflection for glossy / glass / metallic surfaces
                if (uReflectionQuality >= 1 && (rough < 0.55 || metallic > 0.25)) {
                    vec3 R = reflect(-V, N);
                    float fres = pow(1.0 - NdotV, 4.0);
                    float reflAmt = (1.0 - rough) * (0.12 + fres * 0.48) * (uReflectionQuality >= 2 ? 1.0 : 0.55);
                    lit += evalEnvReflection(R, rough) * mix(vec3(1.0), albedo, metallic) * reflAmt * ao;
                }

                // Dynamic vehicle headlight cone illumination on nearby road/world geometry
                if (uHeadlightStrength > 0.05) {
                    vec3 toFrag = vWorldPos - uHeadlightPos;
                    float distH = length(toFrag);
                    if (distH < 34.0) {
                        vec3 dirToFrag = toFrag / max(distH, 0.001);
                        float spot = smoothstep(0.76, 0.94, dot(dirToFrag, normalize(uHeadlightDir)));
                        float atten = 1.0 / (1.0 + 0.06 * distH + 0.012 * distH * distH);
                        float hDiff = max(dot(N, -dirToFrag), 0.15);
                        lit += albedo * vec3(1.8, 1.65, 1.32) * spot * atten * hDiff * uHeadlightStrength * 1.45;
                    }
                }

                lit = mix(lit, albedo * 2.2, clamp(uEmissive, 0.0, 1.0));

                // Aerial perspective haze with warm sun scattering
                float dist = length(uCameraPos - vWorldPos);
                float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 0.86);
                float sunScatter = pow(max(dot(-V, L), 0.0), 6.0) * 0.35;
                vec3 fogColor = mix(vec3(0.46, 0.32, 0.28), vec3(0.95, 0.55, 0.30), sunScatter);
                lit = mix(lit, fogColor, fogFactor);

                if (uOutputLinear == 1) {
                    fragColor = vec4(lit, 1.0);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(lit)), 1.0);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 2. GPU 4-Bone Skinned PBR Character Shader (Preserved Stage A/B/C Skinning)
        // =========================================================================
        val SKINNED_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aTexCoord;
            layout(location = 3) in uvec4 aJoints;
            layout(location = 4) in vec4 aWeights;

            uniform mat4 uModel;
            uniform mat4 uViewProj;
            uniform mat4 uLightSpaceMatrix;
            uniform mat4 uBoneMatrices[32];
            uniform int uSkinningMode; // 0 = GPU skinned, 1 = Static unskinned diagnostic (Stage A)

            out highp vec3 vWorldPos;
            out highp vec3 vNormal;
            out highp vec2 vTexCoord;
            out highp vec4 vLightSpacePos;

            void main() {
                vec4 localPos;
                vec3 localNorm;
                if (uSkinningMode == 1) {
                    localPos = vec4(aPosition, 1.0);
                    localNorm = aNormal;
                } else {
                    uvec4 j = min(aJoints, uvec4(31u));
                    vec4 w = max(aWeights, vec4(0.0));
                    float wSum = w.x + w.y + w.z + w.w;
                    w = (wSum > 0.0001) ? (w / wSum) : vec4(1.0, 0.0, 0.0, 0.0);

                    mat4 skinMat =
                        w.x * uBoneMatrices[j.x] +
                        w.y * uBoneMatrices[j.y] +
                        w.z * uBoneMatrices[j.z] +
                        w.w * uBoneMatrices[j.w];

                    localPos = skinMat * vec4(aPosition, 1.0);
                    localNorm = mat3(skinMat) * aNormal;
                }

                vec4 worldPos = uModel * localPos;
                vWorldPos = worldPos.xyz;
                vec3 wn = mat3(uModel) * localNorm;
                float wnLen = length(wn);
                vNormal = (wnLen > 0.0001) ? (wn / wnLen) : vec3(0.0, 1.0, 0.0);
                vTexCoord = aTexCoord;
                vLightSpacePos = uLightSpaceMatrix * worldPos;
                gl_Position = uViewProj * worldPos;
            }
        """.trimIndent()

        // Linear-Space Cook-Torrance GGX PBR + Subsurface Skin Wrap + Normal Map + Studio 3-Point Lighting
        val SKINNED_PBR_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in highp vec3 vNormal;
            in highp vec2 vTexCoord;
            in highp vec4 vLightSpacePos;

            uniform sampler2D uBaseColorMap;
            uniform sampler2D uNormalMap;
            uniform sampler2D uShadowMap;

            uniform int uHasBaseColorMap;
            uniform int uHasNormalMap;
            uniform int uUseSkinMask;
            uniform int uUnlitDiagnostic;
            uniform int uStudioMode;
            uniform int uOutputLinear;
            uniform float uNormalScale;
            uniform vec3 uCustomTint;
            uniform float uMetallic;
            uniform float uRoughness;

            uniform vec3 uSunDir;
            uniform vec3 uCameraPos;
            uniform int uShadowsEnabled;
            uniform int uPcfEnabled;
            uniform int uEnhancedSpecular;
            uniform float uFogStart;
            uniform float uFogEnd;

            // Phase 3.3.3 fragment-only facial expressions, natural blinking & eye contact (NEAR_HIGH NPCs)
            // uFaceExpr  = (blinkAmount, smileCurve, browHeight, browFurrow)
            // uFaceExpr2 = (eyeWiden, mouthOpen, eyeGazeU, eyeGazeV)
            uniform int uFaceExprEnabled;
            uniform vec4 uFaceExpr;
            uniform vec4 uFaceExpr2;

            out vec4 fragColor;

            const float PI = 3.14159265;

            vec3 srgbToLinear(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv) {
                vec3 mapN = texture(uNormalMap, uv * 2.5).xyz * 2.0 - 1.0;
                mapN.xy *= uNormalScale;
                vec3 dp1 = dFdx(pos);
                vec3 dp2 = dFdy(pos);
                vec2 duv1 = dFdx(uv);
                vec2 duv2 = dFdy(uv);
                vec3 dp2perp = cross(dp2, N);
                vec3 dp1perp = cross(N, dp1);
                vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
                vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
                float invMax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-6);
                mat3 TBN = mat3(T * invMax, B * invMax, N);
                return normalize(TBN * mapN);
            }

            float computeShadow(vec4 lightSpacePos, vec3 normal, vec3 sunDir) {
                if (uShadowsEnabled == 0) return 0.0;
                vec3 projCoords = lightSpacePos.xyz / lightSpacePos.w;
                projCoords = projCoords * 0.5 + 0.5;
                if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
                    return 0.0;
                }
                float bias = max(0.0038 * (1.0 - dot(normal, sunDir)), 0.0011);
                float currentDepth = projCoords.z;
                if (uPcfEnabled == 0) {
                    float closest = texture(uShadowMap, projCoords.xy).r;
                    return currentDepth - bias > closest ? 0.50 : 0.0;
                }
                float shadow = 0.0;
                vec2 texel = 1.0 / vec2(textureSize(uShadowMap, 0));
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                shadow += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                return (shadow * 0.2) * 0.54;
            }

            vec3 tintFaceSample(vec4 s) {
                vec3 tinted = s.rgb * uCustomTint;
                return mix(s.rgb, tinted, s.a);
            }

            vec3 evaluateFaceExpressionSrgb(vec2 uv, vec3 baseSrgb) {
                float du = uv.x - 0.50;
                float absDu = abs(du);
                // Early-out outside front face region to keep mobile fragment fill-rate fast
                if (absDu > 0.16 || uv.y < 0.35 || uv.y > 0.69) {
                    return baseSrgb;
                }

                float blink = clamp(uFaceExpr.x, 0.0, 1.0);
                float smile = clamp(uFaceExpr.y, -1.0, 1.0);
                float browH = clamp(uFaceExpr.z, -1.0, 1.0);
                float browF = clamp(uFaceExpr.w, -1.0, 1.0);
                float eyeWide = clamp(uFaceExpr2.x, -0.45, 1.0);
                float mouthOp = clamp(uFaceExpr2.y, 0.0, 1.0);
                float gazeU = clamp(uFaceExpr2.z, -0.011, 0.011);
                float gazeV = clamp(uFaceExpr2.w, -0.006, 0.006);

                vec3 col = baseSrgb;

                // 1. Expressive eyebrows (UV-warped over brow band + subtle glabella furrow crease)
                if (uv.y >= 0.365 && uv.y <= 0.436 && absDu <= 0.125) {
                    float browBand = smoothstep(0.365, 0.382, uv.y) * (1.0 - smoothstep(0.422, 0.436, uv.y));
                    float horizMask = smoothstep(0.016, 0.032, absDu) * (1.0 - smoothstep(0.102, 0.122, absDu));
                    float bMask = browBand * horizMask;
                    if (bMask > 0.001) {
                        float innerToOuter = clamp((absDu - 0.024) / 0.082, 0.0, 1.0);
                        float tilt = browF * 0.011 * (1.0 - innerToOuter * 1.45);
                        float shiftV = (browH * 0.011 - tilt) * bMask;
                        vec2 bUv = vec2(uv.x, clamp(uv.y + shiftV, 0.365, 0.434));
                        col = mix(col, tintFaceSample(texture(uBaseColorMap, bUv)), bMask);
                    }
                    // Soft crease shadow between brows when furrowed in anger
                    if (browF > 0.25 && absDu < 0.022) {
                        float glabella = (1.0 - absDu / 0.022) *
                            (1.0 - smoothstep(0.0, 0.016, abs(uv.y - 0.415))) * (browF - 0.25);
                        col *= (1.0 - glabella * 0.20);
                    }
                }

                // 2. Eye contact iris gaze, widen/squint, and natural eyelid blinking
                if (uv.y >= 0.430 && uv.y <= 0.494 && absDu >= 0.024 && absDu <= 0.106) {
                    float eyeSign = (du < 0.0) ? -1.0 : 1.0;
                    float ecx = eyeSign * 0.064;
                    float ex = (du - ecx) / 0.032;
                    float ey = (uv.y - 0.460) / 0.0185;
                    float eyAlmond = ey - eyeSign * ex * 0.11;
                    float ed = sqrt(ex * ex + eyAlmond * eyAlmond);

                    if (ed < 1.04) {
                        float eyeMask = 1.0 - smoothstep(0.84, 1.04, ed);
                        float openScale = 1.0 + eyeWide * 0.24;
                        float warpedV = 0.460 + (uv.y - 0.460) / max(openScale, 0.72) - gazeV;
                        float warpedU = clamp(uv.x - gazeU, 0.50 + ecx - 0.030, 0.50 + ecx + 0.030);
                        vec2 gUv = vec2(warpedU, clamp(warpedV, 0.440, 0.480));
                        vec3 eyeSample = tintFaceSample(texture(uBaseColorMap, gUv));
                        col = mix(col, eyeSample, eyeMask);

                        // Sweeping skin-tone upper eyelid + crisp lash border during blink
                        if (blink > 0.01) {
                            float lidCurve = 0.0045 * ex * ex;
                            float lidEdge = mix(0.437, 0.483, blink) + lidCurve;
                            float lidCover = 1.0 - smoothstep(lidEdge - 0.0035, lidEdge + 0.0025, uv.y);
                            vec3 lidSkin = uCustomTint * vec3(0.90, 0.87, 0.85);
                            col = mix(col, lidSkin, lidCover * eyeMask);
                            float lashLine = (1.0 - smoothstep(0.0, 0.0032, abs(uv.y - lidEdge))) * blink * eyeMask;
                            col = mix(col, vec3(0.08, 0.065, 0.065), lashLine * 0.85);
                        }
                    }
                }

                // 3. Natural smile/frown mouth curvature & speech/gasp parting
                if (uv.y >= 0.606 && uv.y <= 0.674 && absDu <= 0.062) {
                    float mx = absDu / 0.047;
                    float my = (uv.y - 0.638) / 0.017;
                    float mRad = sqrt(mx * mx + my * my);
                    if (mRad < 1.38) {
                        float mMask = 1.0 - smoothstep(0.88, 1.36, mRad);
                        float cornerLift = smile * 0.0125 * clamp(mx * mx, 0.0, 1.25) * (1.0 - smoothstep(0.95, 1.35, mx));
                        float openGap = mouthOp * 0.0105 * (1.0 - smoothstep(0.15, 0.92, mx));
                        float relV = uv.y - 0.638 + cornerLift;

                        if (mouthOp > 0.06 && abs(relV) < openGap && mx < 0.88) {
                            float cavityFade = 1.0 - smoothstep(openGap * 0.55, openGap, abs(relV));
                            vec3 cavityCol = vec3(0.18, 0.075, 0.085);
                            // Subtle natural upper teeth glint when smiling or talking warmly
                            if (relV < 0.0 && smile > 0.10 && mx < 0.62) {
                                float teethW = (1.0 - smoothstep(0.0, 0.62, mx)) * smoothstep(0.10, 0.55, smile);
                                cavityCol = mix(cavityCol, vec3(0.84, 0.82, 0.78), teethW * 0.65);
                            }
                            col = mix(col, cavityCol, cavityFade * mMask);
                        } else {
                            float pushSign = (relV >= 0.0) ? -1.0 : 1.0;
                            float sampleV = clamp(uv.y + cornerLift + pushSign * openGap * 0.55, 0.610, 0.668);
                            vec3 lipSample = tintFaceSample(texture(uBaseColorMap, vec2(uv.x, sampleV)));
                            col = mix(col, lipSample, mMask);
                        }
                    }
                }

                return col;
            }

            void main() {
                vec4 texSample = (uHasBaseColorMap == 1) ? texture(uBaseColorMap, vTexCoord) : vec4(1.0);
                vec3 albedoSrgb;
                if (uUseSkinMask == 1) {
                    vec3 tinted = texSample.rgb * uCustomTint;
                    albedoSrgb = mix(texSample.rgb, tinted, texSample.a);
                    if (uFaceExprEnabled == 1 && uHasBaseColorMap == 1) {
                        albedoSrgb = evaluateFaceExpressionSrgb(vTexCoord, albedoSrgb);
                    }
                } else {
                    albedoSrgb = texSample.rgb * uCustomTint;
                }

                if (uUnlitDiagnostic == 1) {
                    fragColor = vec4(albedoSrgb, 1.0);
                    return;
                }

                vec3 albedo = srgbToLinear(albedoSrgb);

                vec3 N = normalize(vNormal);
                if (uHasNormalMap == 1 && uEnhancedSpecular == 1) {
                    N = perturbNormal(N, vWorldPos, vTexCoord);
                }

                vec3 V = normalize(uCameraPos - vWorldPos);
                vec3 L = normalize(uSunDir);
                vec3 H = normalize(V + L);

                float rough = clamp(uRoughness, 0.14, 0.98);
                float alpha = rough * rough;
                float alpha2 = alpha * alpha;
                float NdotL = max(dot(N, L), 0.0);
                float NdotV = max(dot(N, V), 0.001);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);

                vec3 F0 = mix(vec3(0.035), albedo, uMetallic);
                vec3 F = F0 + (1.0 - F0) * pow(1.0 - HdotV, 5.0);
                float denom = (NdotH * NdotH * (alpha2 - 1.0) + 1.0);
                float D = alpha2 / max(PI * denom * denom, 0.001);
                float k = (rough + 1.0) * (rough + 1.0) * 0.125;
                float G = (NdotV / (NdotV * (1.0 - k) + k)) * (NdotL / (NdotL * (1.0 - k) + k));
                vec3 specular = (D * G * F) / max(4.0 * NdotV * NdotL, 0.001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - uMetallic);

                vec3 keyRadiance = (uStudioMode == 1) ? vec3(1.85, 1.78, 1.70) : vec3(1.95, 1.48, 1.05);
                float shadow = (uStudioMode == 1) ? 0.0 : computeShadow(vLightSpacePos, N, L);

                // Soft subsurface wrap lighting for realistic warm skin without plastic shine
                float wrapDiff = (uUseSkinMask == 1) ? max((dot(N, L) + 0.34) / 1.34, 0.0) : NdotL;
                vec3 sssTint = (uUseSkinMask == 1) ? vec3(0.20, 0.06, 0.03) * max(0.0, 1.0 - abs(dot(N, L))) * 0.45 : vec3(0.0);
                float specScale = (uUseSkinMask == 1) ? 0.42 : 0.85;
                vec3 direct = (kD * albedo / PI * wrapDiff + specular * NdotL * specScale + albedo * sssTint) * keyRadiance * (1.0 - shadow);

                // Hemisphere sky/ground bounce + cool fill + warm rim for clear silhouette readability
                float hemi = N.y * 0.5 + 0.5;
                vec3 skyAmb = (uStudioMode == 1) ? vec3(0.36, 0.42, 0.54) : vec3(0.30, 0.40, 0.62);
                vec3 gndAmb = (uStudioMode == 1) ? vec3(0.16, 0.18, 0.22) : vec3(0.18, 0.14, 0.12);
                vec3 ambient = albedo * mix(gndAmb, skyAmb, hemi) * 1.05;

                vec3 fillDir = normalize(vec3(-uSunDir.x, 0.38, -uSunDir.z));
                float fillDiff = max(dot(N, fillDir), 0.0) * ((uStudioMode == 1) ? 0.46 : 0.34);
                vec3 fillColor = (uStudioMode == 1) ? vec3(0.45, 0.55, 0.72) : vec3(0.34, 0.46, 0.72);
                vec3 fillLight = albedo * fillColor * fillDiff;

                float rim = pow(1.0 - NdotV, 3.2) * (0.14 + (1.0 - rough) * 0.10);
                vec3 rimColor = (uStudioMode == 1) ? vec3(0.55, 0.70, 0.92) : vec3(0.95, 0.52, 0.28);
                vec3 rimLight = rimColor * rim;

                vec3 color = ambient + fillLight + direct + rimLight;

                if (uStudioMode == 0) {
                    float dist = length(uCameraPos - vWorldPos);
                    float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 0.72);
                    vec3 fogColor = vec3(0.46, 0.32, 0.28);
                    color = mix(color, fogColor, fogFactor);
                }

                if (uOutputLinear == 1) {
                    fragColor = vec4(color, 1.0);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(color)), 1.0);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 3. Shadow Depth Shaders
        // =========================================================================
        val SKINNED_SHADOW_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 3) in uvec4 aJoints;
            layout(location = 4) in vec4 aWeights;

            uniform mat4 uModel;
            uniform mat4 uLightSpaceMatrix;
            uniform mat4 uBoneMatrices[32];
            uniform int uSkinningMode;

            void main() {
                vec4 localPos;
                if (uSkinningMode == 1) {
                    localPos = vec4(aPosition, 1.0);
                } else {
                    uvec4 j = min(aJoints, uvec4(31u));
                    vec4 w = max(aWeights, vec4(0.0));
                    float wSum = w.x + w.y + w.z + w.w;
                    w = (wSum > 0.0001) ? (w / wSum) : vec4(1.0, 0.0, 0.0, 0.0);

                    mat4 skinMat =
                        w.x * uBoneMatrices[j.x] +
                        w.y * uBoneMatrices[j.y] +
                        w.z * uBoneMatrices[j.z] +
                        w.w * uBoneMatrices[j.w];
                    localPos = skinMat * vec4(aPosition, 1.0);
                }
                gl_Position = uLightSpaceMatrix * uModel * localPos;
            }
        """.trimIndent()

        val SHADOW_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            uniform mat4 uModel;
            uniform mat4 uLightSpaceMatrix;
            void main() {
                gl_Position = uLightSpaceMatrix * uModel * vec4(aPosition, 1.0);
            }
        """.trimIndent()

        val SHADOW_FRAGMENT = """
            #version 300 es
            precision mediump float;
            void main() {}
        """.trimIndent()

        val BATCHED_SHADOW_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            uniform mat4 uLightSpaceMatrix;
            void main() {
                gl_Position = uLightSpaceMatrix * vec4(aPosition, 1.0);
            }
        """.trimIndent()

        // =========================================================================
        // 4. Golden-Hour Atmospheric Sky Dome Shader (Rayleigh/Mie + Multi-Layer Clouds)
        // =========================================================================
        val SKY_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            uniform mat4 uViewProjNoTranslate;
            out highp vec3 vDir;
            void main() {
                vDir = aPosition;
                vec4 clip = uViewProjNoTranslate * vec4(aPosition, 1.0);
                gl_Position = clip.xyww;
            }
        """.trimIndent()

        val SKY_FRAGMENT = """
            #version 300 es
            precision highp float;
            in highp vec3 vDir;
            uniform vec3 uSunDir;
            uniform int uStudioBg;
            uniform int uOutputLinear;
            uniform highp float uTime;
            out vec4 fragColor;

            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            float cloudFbm(vec2 p) {
                float v = 0.0;
                float amp = 0.52;
                for (int i = 0; i < 3; i++) {
                    v += (sin(p.x) * cos(p.y) * 0.5 + 0.5) * amp;
                    p = mat2(1.6, 1.2, -1.2, 1.6) * p + vec2(2.3, 1.7);
                    amp *= 0.5;
                }
                return v;
            }

            void main() {
                vec3 d = normalize(vDir);
                if (uStudioBg == 1) {
                    float h = clamp(d.y * 0.5 + 0.5, 0.0, 1.0);
                    vec3 floorTone = vec3(0.015, 0.020, 0.034);
                    vec3 midTone   = vec3(0.038, 0.052, 0.088);
                    vec3 topTone   = vec3(0.018, 0.024, 0.042);
                    vec3 col = mix(floorTone, midTone, smoothstep(0.28, 0.54, h));
                    col = mix(col, topTone, smoothstep(0.56, 0.92, h));
                    float spot = pow(max(dot(d, normalize(vec3(-0.15, 0.10, -0.98))), 0.0), 6.0) * 0.09;
                    col += vec3(0.24, 0.42, 0.72) * spot;
                    fragColor = vec4((uOutputLinear == 1) ? col : linearToSrgb(acesToneMap(col)), 1.0);
                    return;
                }

                float h = clamp(d.y, 0.0, 1.0);
                // Linear-space golden-hour sky gradient
                vec3 zenith  = vec3(0.035, 0.075, 0.24);
                vec3 midSky  = vec3(0.14, 0.26, 0.52);
                vec3 horizon = vec3(0.88, 0.36, 0.18);
                vec3 lowMist = vec3(0.54, 0.32, 0.24);

                vec3 sky = mix(horizon, midSky, smoothstep(0.0, 0.26, h));
                sky = mix(sky, zenith, smoothstep(0.20, 0.85, h));
                // Below-horizon soft atmospheric bounce
                sky = mix(lowMist, sky, smoothstep(-0.08, 0.04, d.y));

                // Mie forward scattering + solar corona + crisp sun disc
                vec3 sun = normalize(uSunDir);
                float sunDot = max(dot(d, sun), 0.0);
                float mieGlow = pow(sunDot, 5.0) * 0.42;
                float corona  = pow(sunDot, 42.0) * 1.15;
                float disc    = smoothstep(0.9972, 0.9990, sunDot);
                sky += vec3(1.15, 0.54, 0.22) * mieGlow;
                sky += vec3(1.80, 1.15, 0.55) * corona;
                sky = mix(sky, vec3(3.2, 2.8, 2.1), disc);

                // Multi-layer drifting atmospheric clouds projected onto dome plane
                if (d.y > 0.03) {
                    vec2 cloudUv = d.xz / (d.y + 0.22);
                    vec2 drift1 = vec2(uTime * 0.018, -uTime * 0.008);
                    vec2 drift2 = vec2(-uTime * 0.010, uTime * 0.014);
                    float c1 = cloudFbm(cloudUv * 2.1 + drift1);
                    float c2 = cloudFbm(cloudUv * 4.4 + drift2);
                    float density = smoothstep(0.46, 0.82, c1 * 0.72 + c2 * 0.34);
                    float bandFade = smoothstep(0.04, 0.18, d.y) * (1.0 - smoothstep(0.58, 0.92, d.y));
                    float cloudAmt = density * bandFade * 0.65;
                    vec3 cloudDark = vec3(0.24, 0.22, 0.32);
                    vec3 cloudLit  = vec3(1.32, 0.72, 0.44);
                    vec3 cloudCol  = mix(cloudDark, cloudLit, clamp(0.32 + pow(sunDot, 2.5) * 0.85, 0.0, 1.0));
                    sky = mix(sky, cloudCol, cloudAmt);
                }

                if (uOutputLinear == 1) {
                    fragColor = vec4(sky, 1.0);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(sky)), 1.0);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 5. High-Performance Batched Static Sector World PBR Shader
        // =========================================================================
        val BATCHED_WORLD_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aTexCoord;
            layout(location = 3) in vec3 aColor;
            layout(location = 4) in vec2 aMat; // x = emissive, y = specularStrength

            uniform mat4 uViewProj;
            uniform mat4 uLightSpaceMatrix;
            uniform highp float uTime;
            uniform highp float uFoliageSway;

            out highp vec3 vWorldPos;
            out mediump vec3 vNormal;
            out highp vec2 vTexCoord;
            out mediump vec3 vColor;
            out mediump vec2 vMat;
            out highp vec4 vLightSpacePos;

            void main() {
                vec3 wp = aPosition;
                if (uFoliageSway > 0.01) {
                    float phase = wp.x * 0.34 + wp.z * 0.27 + uTime * 1.85;
                    float gust = sin(uTime * 0.45 + wp.x * 0.05) * 0.35 + 0.65;
                    float sway = sin(phase) * uFoliageSway * gust;
                    wp.x += sway;
                    wp.z += cos(phase * 0.82) * uFoliageSway * 0.65 * gust;
                    wp.y += sin(phase * 1.4) * uFoliageSway * 0.18;
                }
                vWorldPos = wp;
                vNormal = aNormal;
                vTexCoord = aTexCoord;
                vColor = aColor;
                vMat = aMat;
                vLightSpacePos = uLightSpaceMatrix * vec4(wp, 1.0);
                gl_Position = uViewProj * vec4(wp, 1.0);
            }
        """.trimIndent()

        val BATCHED_WORLD_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in mediump vec3 vNormal;
            in highp vec2 vTexCoord;
            in mediump vec3 vColor;
            in mediump vec2 vMat;
            in highp vec4 vLightSpacePos;

            uniform sampler2D uDiffuseMap;
            uniform sampler2D uNormalMap;
            uniform sampler2D uPbrMap;
            uniform sampler2D uShadowMap;

            uniform mediump vec3 uSunDir;
            uniform highp vec3 uCameraPos;
            uniform int uShadowsEnabled;
            uniform int uPcfEnabled;
            uniform int uEnhancedSpecular;
            uniform int uNormalMapEnabled;
            uniform int uReflectionQuality;
            uniform int uOutputLinear;
            uniform float uFogStart;
            uniform float uFogEnd;

            uniform highp vec3 uHeadlightPos;
            uniform mediump vec3 uHeadlightDir;
            uniform mediump float uHeadlightStrength;
            uniform highp vec3 uStreetlightPos;
            uniform mediump float uStreetlightStrength;

            out vec4 fragColor;

            const float PI = 3.14159265;

            vec3 srgbToLinear(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            // World-space macro variation eliminates visible texture tiling on roads, grass, sand and roofs
            float macroVariation(vec2 p) {
                float a = sin(p.x * 0.095 + p.y * 0.062) * cos(p.y * 0.088 - p.x * 0.051);
                float b = sin(p.x * 0.24 - p.y * 0.19) * 0.5;
                return clamp(0.90 + (a * 0.08 + b * 0.045), 0.78, 1.12);
            }

            vec3 perturbNormal(vec3 N, vec3 pos, vec2 uv) {
                vec3 mapN = texture(uNormalMap, uv).xyz * 2.0 - 1.0;
                mapN.xy *= 0.78;
                vec3 dp1 = dFdx(pos);
                vec3 dp2 = dFdy(pos);
                vec2 duv1 = dFdx(uv);
                vec2 duv2 = dFdy(uv);
                vec3 dp2perp = cross(dp2, N);
                vec3 dp1perp = cross(N, dp1);
                vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
                vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
                float invMax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-6);
                mat3 TBN = mat3(T * invMax, B * invMax, N);
                return normalize(TBN * mapN);
            }

            vec3 evalEnvReflection(vec3 R, float rough) {
                float h = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 gnd = vec3(0.08, 0.065, 0.055);
                vec3 hor = vec3(0.92, 0.48, 0.28);
                vec3 zen = vec3(0.08, 0.18, 0.42);
                vec3 env = mix(gnd, hor, smoothstep(0.32, 0.54, h));
                env = mix(env, zen, smoothstep(0.52, 0.92, h));
                return mix(env, vec3(0.24, 0.21, 0.21), rough * 0.65);
            }

            float computeShadow(highp vec4 lightSpacePos, vec3 normal, vec3 sunDir) {
                if (uShadowsEnabled == 0) return 0.0;
                highp vec3 projCoords = lightSpacePos.xyz / lightSpacePos.w;
                projCoords = projCoords * 0.5 + 0.5;
                if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
                    return 0.0;
                }
                float ndotl = max(dot(normal, sunDir), 0.0);
                highp float bias = max(0.0038 * (1.0 - ndotl), 0.0009);
                highp float currentDepth = projCoords.z;

                if (uPcfEnabled == 0) {
                    highp float closest = texture(uShadowMap, projCoords.xy).r;
                    return currentDepth - bias > closest ? 0.58 : 0.0;
                }

                highp vec2 texel = 1.0 / vec2(textureSize(uShadowMap, 0));
                float s = 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                return (s * 0.2) * 0.64;
            }

            void main() {
                vec3 N = normalize(vNormal);
                float dist = length(uCameraPos - vWorldPos);
                if (uNormalMapEnabled == 1 && dist < 85.0) {
                    N = perturbNormal(N, vWorldPos, vTexCoord);
                }

                vec3 L = normalize(uSunDir);
                vec3 V = normalize(uCameraPos - vWorldPos);

                vec3 rawTex = texture(uDiffuseMap, vTexCoord).rgb;
                float macro = macroVariation(vWorldPos.xz + vec2(vWorldPos.y * 0.35));
                vec3 albedo = srgbToLinear(rawTex * vColor * macro);

                vec3 pbr = texture(uPbrMap, vTexCoord).rgb; // R=roughness, G=metallic, B=AO
                float rough = clamp(mix(pbr.r, 1.0 - clamp(vMat.y * 0.72, 0.0, 0.85), 0.35), 0.10, 0.96);
                float metallic = clamp(pbr.g, 0.0, 0.92);
                float ao = mix(0.68, 1.0, pbr.b);

                // Subtle ground contact darkening near curbs/building bases
                float heightAo = mix(0.84, 1.0, smoothstep(0.0, 1.8, max(vWorldPos.y, 0.0)));
                ao *= mix(1.0, heightAo, 1.0 - abs(N.y));

                float hemi = N.y * 0.5 + 0.5;
                vec3 skyAmbient = vec3(0.28, 0.38, 0.62);
                vec3 groundAmbient = vec3(0.14, 0.11, 0.09);
                vec3 ambient = albedo * mix(groundAmbient, skyAmbient, hemi) * ao * 0.95;

                float NdotL = max(dot(N, L), 0.0);
                vec3 sunColor = vec3(1.88, 1.38, 0.92);
                float shadow = computeShadow(vLightSpacePos, N, L);

                vec3 lit = ambient + albedo * (1.0 - metallic * 0.55) * (1.0 / PI) * sunColor * NdotL * (1.0 - shadow) * 2.15;

                // GGX specular for reflective facades, asphalt sheen & metal trim
                if (vMat.y > 0.06 || rough < 0.65) {
                    vec3 H = normalize(L + V);
                    float NdotV = max(dot(N, V), 0.001);
                    float NdotH = max(dot(N, H), 0.0);
                    float HdotV = max(dot(H, V), 0.0);
                    float alpha = rough * rough;
                    float alpha2 = alpha * alpha;
                    vec3 F0 = mix(vec3(0.04), albedo, metallic);
                    vec3 F = F0 + (1.0 - F0) * pow(1.0 - HdotV, 5.0);
                    float denom = (NdotH * NdotH * (alpha2 - 1.0) + 1.0);
                    float D = alpha2 / max(PI * denom * denom, 0.001);
                    float specWeight = (uEnhancedSpecular == 1) ? 0.55 : 0.28;
                    vec3 spec = D * F * specWeight * (0.35 + vMat.y * 0.95);
                    lit += (1.0 - shadow) * sunColor * spec * NdotL;

                    if (uReflectionQuality >= 1 && (vMat.y > 0.32 || rough < 0.42)) {
                        vec3 R = reflect(-V, N);
                        float fres = pow(1.0 - NdotV, 4.0);
                        float envAmt = (1.0 - rough) * (0.14 + fres * 0.52) * (uReflectionQuality >= 2 ? 1.0 : 0.52);
                        lit += evalEnvReflection(R, rough) * mix(vec3(1.0), albedo, metallic) * envAmt * ao;
                    }
                }

                // Dynamic vehicle headlight cone illumination on roads & nearby buildings
                if (uHeadlightStrength > 0.05) {
                    vec3 toFrag = vWorldPos - uHeadlightPos;
                    float distH = length(toFrag);
                    if (distH < 36.0) {
                        vec3 dirToFrag = toFrag / max(distH, 0.001);
                        float spot = smoothstep(0.75, 0.94, dot(dirToFrag, normalize(uHeadlightDir)));
                        float atten = 1.0 / (1.0 + 0.055 * distH + 0.010 * distH * distH);
                        float hDiff = max(dot(N, -dirToFrag), 0.16);
                        lit += albedo * vec3(1.95, 1.78, 1.40) * spot * atten * hDiff * uHeadlightStrength * 1.55;
                    }
                }

                // Subtle warm urban streetlight pool near roadways
                if (uStreetlightStrength > 0.02) {
                    vec3 toLamp = uStreetlightPos - vWorldPos;
                    float dLamp = length(toLamp);
                    if (dLamp < 15.0) {
                        float atten = 1.0 - smoothstep(2.0, 15.0, dLamp);
                        float lDiff = max(dot(N, toLamp / max(dLamp, 0.001)), 0.12);
                        lit += albedo * vec3(1.25, 0.82, 0.44) * atten * atten * lDiff * uStreetlightStrength;
                    }
                }

                // Emissive signage, lit windows, streetlights & beacons
                if (vMat.x > 0.01) {
                    lit = mix(lit, albedo * 2.55, clamp(vMat.x, 0.0, 1.0));
                }

                // Atmospheric distance aerial haze with warm golden-hour sun scattering
                float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 0.86);
                float sunScatter = pow(max(dot(-V, L), 0.0), 6.0) * 0.35;
                vec3 fogColor = mix(vec3(0.46, 0.32, 0.28), vec3(0.95, 0.55, 0.30), sunScatter);
                lit = mix(lit, fogColor, fogFactor);

                if (uOutputLinear == 1) {
                    fragColor = vec4(lit, 1.0);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(lit)), 1.0);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 6. Upgraded Coastal Ocean & Marina Water Shader (highp uTime parity)
        // =========================================================================
        val WATER_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aTexCoord;

            uniform mat4 uModel;
            uniform mat4 uViewProj;
            uniform highp float uTime;

            out highp vec3 vWorldPos;
            out highp vec2 vUv;
            out mediump float vWaveHeight;

            void main() {
                vec4 wp = uModel * vec4(aPosition, 1.0);
                float w1 = sin(wp.x * 0.13 + uTime * 1.48) * 0.095;
                float w2 = cos(wp.z * 0.17 - uTime * 1.22 + wp.x * 0.06) * 0.072;
                float w3 = sin((wp.x - wp.z) * 0.24 + uTime * 2.05) * 0.032;
                wp.y += w1 + w2 + w3;
                vWorldPos = wp.xyz;
                vUv = aTexCoord;
                vWaveHeight = w1 + w2 + w3;
                gl_Position = uViewProj * wp;
            }
        """.trimIndent()

        val WATER_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in highp vec2 vUv;
            in mediump float vWaveHeight;

            uniform mediump vec3 uSunDir;
            uniform highp vec3 uCameraPos;
            uniform highp float uTime;
            uniform int uWaterQuality; // 0=Low, 1=Medium, 2=High, 3=Ultra
            uniform int uOutputLinear;
            uniform float uFogStart;
            uniform float uFogEnd;

            out vec4 fragColor;

            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }
            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            void main() {
                float dist = length(uCameraPos - vWorldPos);
                // Multi-layer procedural wave micro-normals, automatically simplified at long distance or Low preset
                float detailFade = 1.0 - smoothstep(45.0, 145.0, dist);
                float rx = cos(vWorldPos.x * 0.38 + uTime * 1.95 + sin(vWorldPos.z * 0.22)) * 0.13;
                float rz = sin(vWorldPos.z * 0.44 - uTime * 1.72 + cos(vWorldPos.x * 0.20)) * 0.13;
                if (uWaterQuality >= 1 && detailFade > 0.05) {
                    rx += cos(vWorldPos.x * 0.92 - vWorldPos.z * 0.55 + uTime * 2.8) * 0.075 * detailFade;
                    rz += sin(vWorldPos.z * 0.88 + vWorldPos.x * 0.62 - uTime * 2.5) * 0.075 * detailFade;
                }
                if (uWaterQuality >= 2 && detailFade > 0.15) {
                    rx += sin(vWorldPos.x * 2.1 + vWorldPos.z * 1.7 + uTime * 3.9) * 0.04 * detailFade;
                    rz += cos(vWorldPos.z * 2.3 - vWorldPos.x * 1.6 - uTime * 3.5) * 0.04 * detailFade;
                }

                vec3 N = normalize(vec3(rx, 1.0, rz));
                vec3 V = normalize(uCameraPos - vWorldPos);
                vec3 L = normalize(uSunDir);

                // Beer-Lambert shallow shoreline turquoise to deep coastal navy
                float shoreDepth = smoothstep(194.0, 260.0, vWorldPos.z);
                vec3 shallowCol = vec3(0.045, 0.32, 0.36);
                vec3 midCol     = vec3(0.022, 0.16, 0.26);
                vec3 deepCol    = vec3(0.010, 0.055, 0.135);
                vec3 waterBase  = mix(shallowCol, midCol, smoothstep(0.0, 0.45, shoreDepth));
                waterBase       = mix(waterBase, deepCol, smoothstep(0.35, 1.0, shoreDepth));

                // Subsurface wave-crest turquoise scatter when backlit by sun
                float backScatter = pow(max(dot(V, -L), 0.0), 3.0) * smoothstep(-0.02, 0.14, vWaveHeight);
                waterBase += vec3(0.04, 0.26, 0.24) * backScatter;

                // Physical Schlick Fresnel sky & golden-hour sunset reflection
                float NdotV = max(dot(N, V), 0.001);
                float fresnel = 0.02 + 0.98 * pow(1.0 - NdotV, 4.5);
                vec3 R = reflect(-V, N);
                float skyH = clamp(R.y, 0.0, 1.0);
                vec3 skyRefl = mix(vec3(0.86, 0.40, 0.20), vec3(0.08, 0.19, 0.42), smoothstep(0.0, 0.55, skyH));
                float reflStrength = (uWaterQuality >= 2) ? 0.90 : 0.68;
                vec3 col = mix(waterBase, skyRefl, clamp(0.08 + fresnel * reflStrength, 0.0, 0.92));

                // Crisp golden sun path glitter across ripples
                vec3 H = normalize(L + V);
                float specPow = (uWaterQuality >= 2) ? 140.0 : 64.0;
                float spec = pow(max(dot(N, H), 0.0), specPow) * (uWaterQuality >= 2 ? 2.6 : 1.5);
                col += vec3(1.85, 1.24, 0.68) * spec;

                // Animated shoreline foam & wind crest shimmer
                float shoreEdge = 1.0 - smoothstep(193.0, 206.0, vWorldPos.z);
                float foamRipple = sin(vWorldPos.x * 0.34 + uTime * 2.2) * 0.5 + 0.5;
                float foamTex = sin(vWorldPos.x * 1.4 - vWorldPos.z * 1.1 + uTime * 1.5) * 0.5 + 0.5;
                float foam = shoreEdge * smoothstep(0.20, 0.85, foamRipple * 0.7 + foamTex * 0.3) * 0.58;
                foam += smoothstep(0.11, 0.17, vWaveHeight) * 0.16 * (uWaterQuality >= 1 ? 1.0 : 0.4);
                col = mix(col, vec3(0.86, 0.90, 0.92), clamp(foam, 0.0, 0.78));

                float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 0.86);
                vec3 fogColor = vec3(0.46, 0.32, 0.28);
                col = mix(col, fogColor, fogFactor);

                float alpha = mix(0.76, 0.96, clamp(shoreDepth * 0.65 + fresnel * 0.45 + foam, 0.0, 1.0));
                if (uOutputLinear == 1) {
                    fragColor = vec4(col, alpha);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(col)), alpha);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 7. Fast Raw Blit Shader (Zero-overhead Low fallback)
        // =========================================================================
        val BLIT_VERTEX = """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            out highp vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val BLIT_FRAGMENT = """
            #version 300 es
            precision mediump float;
            in highp vec2 vUv;
            uniform sampler2D uSceneTexture;
            out vec4 fragColor;
            void main() {
                fragColor = texture(uSceneTexture, vUv);
            }
        """.trimIndent()

        // =========================================================================
        // 8. Scalable Post-Processing Pass (ACES, Bloom, FXAA, Contact AO, Motion Blur, DoF, CAS)
        // =========================================================================
        val POST_PROCESS_VERTEX = """
            #version 300 es
            layout(location = 0) in vec2 aPos;
            layout(location = 1) in vec2 aUv;
            out highp vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """.trimIndent()

        val POST_PROCESS_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec2 vUv;

            uniform sampler2D uSceneTexture;
            uniform highp vec2 uTexelSize;
            uniform int uFxaaEnabled;
            uniform int uBloomEnabled;
            uniform int uAoEnabled;
            uniform float uMotionBlurAmount;
            uniform vec2 uMotionBlurDir;
            uniform float uDofStrength;
            uniform float uSharpenAmount;

            out vec4 fragColor;

            float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            // Lightweight FXAA 3.11-style edge smoothing
            vec3 sampleFxaa(vec2 uv) {
                vec3 rgbM  = texture(uSceneTexture, uv).rgb;
                vec3 rgbNW = texture(uSceneTexture, uv + vec2(-uTexelSize.x, -uTexelSize.y)).rgb;
                vec3 rgbNE = texture(uSceneTexture, uv + vec2( uTexelSize.x, -uTexelSize.y)).rgb;
                vec3 rgbSW = texture(uSceneTexture, uv + vec2(-uTexelSize.x,  uTexelSize.y)).rgb;
                vec3 rgbSE = texture(uSceneTexture, uv + vec2( uTexelSize.x,  uTexelSize.y)).rgb;

                float lumaM  = luma(rgbM);
                float lumaNW = luma(rgbNW);
                float lumaNE = luma(rgbNE);
                float lumaSW = luma(rgbSW);
                float lumaSE = luma(rgbSE);

                float lumaMin = min(lumaM, min(min(lumaNW, lumaNE), min(lumaSW, lumaSE)));
                float lumaMax = max(lumaM, max(max(lumaNW, lumaNE), max(lumaSW, lumaSE)));
                float range = lumaMax - lumaMin;
                if (range < max(0.0312, lumaMax * 0.125)) return rgbM;

                vec2 dir;
                dir.x = -((lumaNW + lumaNE) - (lumaSW + lumaSE));
                dir.y =  ((lumaNW + lumaSW) - (lumaNE + lumaSE));
                float dirReduce = max((lumaNW + lumaNE + lumaSW + lumaSE) * 0.03125, 0.0078125);
                float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
                dir = clamp(dir * rcpDirMin, vec2(-4.0), vec2(4.0)) * uTexelSize;

                vec3 rgbA = 0.5 * (
                    texture(uSceneTexture, uv + dir * (1.0 / 3.0 - 0.5)).rgb +
                    texture(uSceneTexture, uv + dir * (2.0 / 3.0 - 0.5)).rgb
                );
                vec3 rgbB = rgbA * 0.5 + 0.25 * (
                    texture(uSceneTexture, uv + dir * -0.5).rgb +
                    texture(uSceneTexture, uv + dir *  0.5).rgb
                );
                float lumaB = luma(rgbB);
                return (lumaB < lumaMin || lumaB > lumaMax) ? rgbA : rgbB;
            }

            // Thresholded 8-tap radial bloom glow for headlights, signage, sun corona & reflections
            vec3 sampleBloom(vec2 uv) {
                vec2 s = uTexelSize * 3.2;
                vec3 acc = vec3(0.0);
                vec3 t0 = texture(uSceneTexture, uv + vec2( s.x,  0.0)).rgb;
                vec3 t1 = texture(uSceneTexture, uv + vec2(-s.x,  0.0)).rgb;
                vec3 t2 = texture(uSceneTexture, uv + vec2( 0.0,  s.y)).rgb;
                vec3 t3 = texture(uSceneTexture, uv + vec2( 0.0, -s.y)).rgb;
                vec3 t4 = texture(uSceneTexture, uv + vec2( s.x,  s.y) * 1.4).rgb;
                vec3 t5 = texture(uSceneTexture, uv + vec2(-s.x,  s.y) * 1.4).rgb;
                vec3 t6 = texture(uSceneTexture, uv + vec2( s.x, -s.y) * 1.4).rgb;
                vec3 t7 = texture(uSceneTexture, uv + vec2(-s.x, -s.y) * 1.4).rgb;
                acc += max(t0 - vec3(0.86), vec3(0.0));
                acc += max(t1 - vec3(0.86), vec3(0.0));
                acc += max(t2 - vec3(0.86), vec3(0.0));
                acc += max(t3 - vec3(0.86), vec3(0.0));
                acc += max(t4 - vec3(0.86), vec3(0.0)) * 0.7;
                acc += max(t5 - vec3(0.86), vec3(0.0)) * 0.7;
                acc += max(t6 - vec3(0.86), vec3(0.0)) * 0.7;
                acc += max(t7 - vec3(0.86), vec3(0.0)) * 0.7;
                return (acc / 6.8) * 0.42;
            }

            void main() {
                vec3 col = (uFxaaEnabled == 1) ? sampleFxaa(vUv) : texture(uSceneTexture, vUv).rgb;

                // Optional directional camera/speed motion blur (default OFF in settings)
                if (uMotionBlurAmount > 0.002) {
                    vec2 stepUv = uMotionBlurDir * uMotionBlurAmount;
                    vec3 mb = col * 0.40;
                    mb += texture(uSceneTexture, clamp(vUv + stepUv * 0.5, 0.002, 0.998)).rgb * 0.22;
                    mb += texture(uSceneTexture, clamp(vUv - stepUv * 0.5, 0.002, 0.998)).rgb * 0.22;
                    mb += texture(uSceneTexture, clamp(vUv + stepUv, 0.002, 0.998)).rgb * 0.08;
                    mb += texture(uSceneTexture, clamp(vUv - stepUv, 0.002, 0.998)).rgb * 0.08;
                    col = mb;
                }

                // Optional studio / menu peripheral Depth-of-Field softness
                if (uDofStrength > 0.01) {
                    float edgeDist = smoothstep(0.28, 0.68, length(vUv - vec2(0.5)));
                    float blurAmt = edgeDist * uDofStrength;
                    if (blurAmt > 0.01) {
                        vec2 o = uTexelSize * (2.5 * blurAmt);
                        vec3 blurCol = 0.25 * (
                            texture(uSceneTexture, vUv + vec2( o.x,  o.y)).rgb +
                            texture(uSceneTexture, vUv + vec2(-o.x,  o.y)).rgb +
                            texture(uSceneTexture, vUv + vec2( o.x, -o.y)).rgb +
                            texture(uSceneTexture, vUv + vec2(-o.x, -o.y)).rgb
                        );
                        col = mix(col, blurCol, clamp(blurAmt, 0.0, 0.75));
                    }
                }

                // Optional CAS-style contrast-adaptive sharpening after dynamic resolution scaling
                if (uSharpenAmount > 0.01) {
                    vec3 n = texture(uSceneTexture, vUv + vec2(0.0,  uTexelSize.y)).rgb;
                    vec3 s = texture(uSceneTexture, vUv + vec2(0.0, -uTexelSize.y)).rgb;
                    vec3 e = texture(uSceneTexture, vUv + vec2( uTexelSize.x, 0.0)).rgb;
                    vec3 w = texture(uSceneTexture, vUv + vec2(-uTexelSize.x, 0.0)).rgb;
                    vec3 avg = (n + s + e + w) * 0.25;
                    col = max(col + (col - avg) * uSharpenAmount, vec3(0.0));
                }

                // Lightweight screen-space local crevice contrast AO approximation
                if (uAoEnabled == 1) {
                    vec2 aoOff = uTexelSize * 2.2;
                    float lCenter = luma(col);
                    float lAvg = 0.25 * (
                        luma(texture(uSceneTexture, vUv + vec2( aoOff.x, 0.0)).rgb) +
                        luma(texture(uSceneTexture, vUv + vec2(-aoOff.x, 0.0)).rgb) +
                        luma(texture(uSceneTexture, vUv + vec2(0.0,  aoOff.y)).rgb) +
                        luma(texture(uSceneTexture, vUv + vec2(0.0, -aoOff.y)).rgb)
                    );
                    float crevice = clamp((lAvg - lCenter) * 1.45, 0.0, 0.18);
                    col *= (1.0 - crevice);
                }

                // Optional soft cinematic bloom
                if (uBloomEnabled == 1) {
                    col += sampleBloom(vUv);
                }

                // ACES Filmic tone mapping + warm golden-hour color grade + subtle vignette
                vec3 mapped = acesToneMap(col * 1.06);
                // Subtle cinematic shadow/highlight balance (warm highlights, rich slate shadows)
                mapped = mix(mapped, mapped * vec3(1.03, 1.00, 0.96), 0.35);

                vec2 vigUv = vUv - vec2(0.5);
                float vig = 1.0 - dot(vigUv, vigUv) * 0.26;
                mapped *= clamp(vig, 0.80, 1.0);

                fragColor = vec4(linearToSrgb(mapped), 1.0);
            }
        """.trimIndent()

        // =========================================================================
        // 9. Upgraded Vehicle Clearcoat PBR + Embedded GLB Textures + Cockpit Gauge Shader
        // =========================================================================
        val VEHICLE_VERTEX = """
            #version 300 es
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec2 aTexCoord;

            uniform mat4 uModel;
            uniform mat4 uViewProj;
            uniform mat4 uLightSpaceMatrix;

            out highp vec3 vWorldPos;
            out highp vec3 vNormal;
            out highp vec2 vTexCoord;
            out highp vec4 vLightSpacePos;

            void main() {
                vec4 worldPos = uModel * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vec3 wn = mat3(uModel) * aNormal;
                float wnLen = length(wn);
                vNormal = (wnLen > 0.0001) ? (wn / wnLen) : vec3(0.0, 1.0, 0.0);
                vTexCoord = aTexCoord;
                vLightSpacePos = uLightSpaceMatrix * worldPos;
                gl_Position = uViewProj * worldPos;
            }
        """.trimIndent()

        val VEHICLE_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec3 vWorldPos;
            in highp vec3 vNormal;
            in highp vec2 vTexCoord;
            in highp vec4 vLightSpacePos;

            uniform sampler2D uShadowMap;
            uniform sampler2D uBaseColorMap;

            uniform int uHasBaseColorMap;
            uniform vec3 uBaseColor;
            uniform float uMetallic;
            uniform float uRoughness;
            uniform float uEmissive;
            uniform float uClearcoat;
            uniform float uGlassMode;
            uniform int uReflectionQuality;
            uniform int uOutputLinear;
            uniform vec3 uSunDir;
            uniform vec3 uCameraPos;
            uniform int uShadowsEnabled;
            uniform int uPcfEnabled;
            uniform float uFogStart;
            uniform float uFogEnd;

            out vec4 fragColor;

            const float PI = 3.14159265;

            vec3 srgbToLinear(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }
            vec3 linearToSrgb(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }

            vec3 acesToneMap(vec3 x) {
                const float a = 2.51;
                const float b = 0.03;
                const float c = 2.43;
                const float d = 0.59;
                const float e = 0.14;
                return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
            }

            float computeVehShadow(vec4 lightSpacePos, vec3 normal, vec3 sunDir) {
                if (uShadowsEnabled == 0) return 0.0;
                vec3 projCoords = lightSpacePos.xyz / lightSpacePos.w;
                projCoords = projCoords * 0.5 + 0.5;
                if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
                    return 0.0;
                }
                float bias = max(0.0036 * (1.0 - dot(normal, sunDir)), 0.0010);
                float currentDepth = projCoords.z;
                if (uPcfEnabled == 0) {
                    float closest = texture(uShadowMap, projCoords.xy).r;
                    return currentDepth - bias > closest ? 0.54 : 0.0;
                }
                vec2 texel = 1.0 / vec2(textureSize(uShadowMap, 0));
                float s = 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(texel.x, 0.0)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy + vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                s += (currentDepth - bias > texture(uShadowMap, projCoords.xy - vec2(0.0, texel.y)).r) ? 1.0 : 0.0;
                return (s * 0.2) * 0.58;
            }

            // Analytical multi-band urban sunset environment probe (no fake ray tracing)
            vec3 sampleVehicleEnv(vec3 R, vec3 sunDir, float rough) {
                float h = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                vec3 roadRefl  = vec3(0.055, 0.055, 0.062);
                vec3 cityBand  = vec3(0.16, 0.13, 0.14);
                vec3 horizon   = vec3(1.12, 0.52, 0.28);
                vec3 zenith    = vec3(0.08, 0.19, 0.45);
                vec3 env = mix(roadRefl, cityBand, smoothstep(0.28, 0.46, h));
                env = mix(env, horizon, smoothstep(0.46, 0.54, h));
                env = mix(env, zenith, smoothstep(0.54, 0.90, h));
                // City skyline silhouette specular modulation along horizon band
                float skyline = smoothstep(0.45, 0.51, h) * (1.0 - smoothstep(0.51, 0.57, h));
                float buildingStripes = sin(R.x * 16.0) * cos(R.z * 14.0) * 0.5 + 0.5;
                env *= mix(1.0, 0.72 + buildingStripes * 0.45, skyline * (1.0 - rough));
                // Crisp sun reflection lobe in environment probe
                float sunRefl = pow(max(dot(R, sunDir), 0.0), mix(90.0, 12.0, rough)) * (1.4 - rough);
                env += vec3(2.2, 1.45, 0.85) * sunRefl;
                return env;
            }

            void main() {
                vec3 N = normalize(vNormal);
                vec3 L = normalize(uSunDir);
                vec3 V = normalize(uCameraPos - vWorldPos);
                vec3 H = normalize(L + V);

                vec3 texCol = (uHasBaseColorMap == 1) ? texture(uBaseColorMap, vTexCoord).rgb : vec3(1.0);
                vec3 baseLinear = srgbToLinear(uBaseColor * texCol);

                float NdotL = max(dot(N, L), 0.0);
                float NdotV = max(dot(N, V), 0.001);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);

                float rough = clamp(uRoughness, 0.06, 0.96);
                float alpha = rough * rough;
                float alpha2 = alpha * alpha;
                vec3 F0 = mix(vec3(0.04), baseLinear, uMetallic);
                vec3 F = F0 + (1.0 - F0) * pow(1.0 - HdotV, 5.0);
                float denom = (NdotH * NdotH * (alpha2 - 1.0) + 1.0);
                float D = alpha2 / max(PI * denom * denom, 0.001);
                float k = (rough + 1.0) * (rough + 1.0) * 0.125;
                float G = (NdotV / (NdotV * (1.0 - k) + k)) * (NdotL / (NdotL * (1.0 - k) + k));
                vec3 baseSpec = (D * G * F) / max(4.0 * NdotV * NdotL, 0.001);

                // Dual-lobe automotive clear-coat specular
                float ccAlpha = 0.045;
                float ccDenom = (NdotH * NdotH * (ccAlpha * ccAlpha - 1.0) + 1.0);
                float ccD = (ccAlpha * ccAlpha) / max(PI * ccDenom * ccDenom, 0.001);
                float fresnel = pow(1.0 - NdotV, 4.0);
                vec3 clearcoatSpec = vec3(ccD * (0.04 + 0.96 * fresnel) * uClearcoat * 0.35);

                float shadow = computeVehShadow(vLightSpacePos, N, L);
                float hemi = N.y * 0.5 + 0.5;
                vec3 ambient = baseLinear * mix(vec3(0.14, 0.11, 0.10), vec3(0.30, 0.40, 0.62), hemi) * 0.92;
                vec3 sunCol = vec3(1.92, 1.44, 0.96);
                vec3 diff = baseLinear * (1.0 - uMetallic * 0.65) * (1.0 / PI) * NdotL * sunCol * (1.0 - shadow) * 2.1;
                vec3 spec = (baseSpec + clearcoatSpec) * NdotL * sunCol * (1.0 - shadow);

                vec3 lit = ambient + diff + spec;

                // Environment reflection probe scaled by Reflection Quality setting
                if (uReflectionQuality >= 1) {
                    vec3 R = reflect(-V, N);
                    vec3 envCol = sampleVehicleEnv(R, L, rough);
                    float qualScale = (uReflectionQuality >= 3) ? 1.12 : ((uReflectionQuality == 2) ? 0.88 : 0.48);
                    float envBlend = clamp((uClearcoat * (0.14 + fresnel * 0.64) + uMetallic * (1.0 - rough) * 0.42) * qualScale, 0.0, 0.88);
                    lit = mix(lit, envCol * mix(vec3(1.0), baseLinear * 1.25, uMetallic * 0.55), envBlend);
                }

                // Tinted laminated windshield & cabin glass
                if (uGlassMode > 0.5) {
                    vec3 R = reflect(-V, N);
                    vec3 envCol = sampleVehicleEnv(R, L, 0.05);
                    float glassRefl = clamp(0.24 + fresnel * 0.68, 0.0, 0.94);
                    lit = mix(vec3(0.018, 0.032, 0.048), envCol * 1.05, glassRefl) + clearcoatSpec * sunCol * 0.9;
                }

                // Dynamic headlights / brake lights / turn indicators / illuminated cockpit gauges
                if (uEmissive > 0.02) {
                    lit = mix(lit, baseLinear * 3.1, clamp(uEmissive, 0.0, 1.0));
                }

                float dist = length(uCameraPos - vWorldPos);
                float fogFactor = clamp((dist - uFogStart) / max(1.0, (uFogEnd - uFogStart)), 0.0, 0.84);
                vec3 fogColor = vec3(0.46, 0.32, 0.28);
                lit = mix(lit, fogColor, fogFactor);

                if (uOutputLinear == 1) {
                    fragColor = vec4(lit, 1.0);
                } else {
                    fragColor = vec4(linearToSrgb(acesToneMap(lit)), 1.0);
                }
            }
        """.trimIndent()

        // =========================================================================
        // 10. Soft Radial Particle Billboard Shader (Exhaust, Tire Smoke, Dust, Damage)
        // =========================================================================
        val PARTICLE_VERTEX = """
            #version 300 es
            layout(location = 0) in vec2 aCorner;

            uniform mat4 uViewProj;
            uniform vec3 uWorldPos;
            uniform vec3 uCamRight;
            uniform vec3 uCamUp;
            uniform float uSize;

            out highp vec2 vUv;

            void main() {
                vUv = aCorner + 0.5;
                vec3 wp = uWorldPos + uCamRight * (aCorner.x * uSize) + uCamUp * (aCorner.y * uSize);
                gl_Position = uViewProj * vec4(wp, 1.0);
            }
        """.trimIndent()

        val PARTICLE_FRAGMENT = """
            #version 300 es
            precision highp float;

            in highp vec2 vUv;
            uniform vec4 uColor;
            out vec4 fragColor;

            void main() {
                vec2 d = vUv - vec2(0.5);
                float r2 = dot(d, d) * 4.0;
                if (r2 > 1.0) discard;
                float soft = (1.0 - r2) * (1.0 - r2);
                fragColor = vec4(uColor.rgb, uColor.a * soft);
            }
        """.trimIndent()
    }
}
