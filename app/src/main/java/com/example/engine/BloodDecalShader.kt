package com.example.engine

import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * GPU-Instanced Wet Blood Pool & Directional Arterial Splatter Shader (MultiMeshInstance3D):
 * - Renders up to 128 persistent glossy wet blood pools & directional exit-spray splatters
 *   painted onto the wet asphalt in ONE SINGLE glDrawArraysInstanced draw call!
 * - Extracts razor-sharp organic alpha mask from Nano Banana's pure white-background blood texture
 *   with zero visible quad borders and per-instance UV variation (flip/rotate/stretch).
 * - Biologically realistic dark venous/oxygenated crimson shading + glossy wet liquid specular
 *   reflecting Sun/Moon, Sky Dome, and all 8 dynamic OmniLight3Ds (flashlight, muzzle flash, fires).
 */
class BloodDecalShader {
    private val programId: Int
    private val vaoId: Int
    private val quadVbo: Int
    private val instanceVbo: Int

    private val uVP: Int
    private val uCameraPos: Int
    private val uBloodMap: Int
    private val uSunDir: Int
    private val uSunColor: Int
    private val uSunEnergy: Int
    private val uSkyAmbient: Int
    private val uFogColor: Int
    private val uFogDensity: Int
    private val uExposure: Int
    private val uPointLightCount: Int
    private val uPointLightPosRange: Int
    private val uPointLightColorEnergy: Int

    // Pre-allocated native upload buffer (8 floats per instance: x, z, radX, radZ, rotY, alpha, wetness, variant)
    private val instanceFloats = FloatArray(MAX_BLOOD_DECALS * FLOATS_PER_INSTANCE)
    private val instanceBuf: FloatBuffer
    private val lightPosRange = FloatArray(MAX_POINT_LIGHTS * 4)
    private val lightColorEnergy = FloatArray(MAX_POINT_LIGHTS * 4)

    init {
        programId = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uVP = GLES30.glGetUniformLocation(programId, "uVP")
        uCameraPos = GLES30.glGetUniformLocation(programId, "uCameraPos")
        uBloodMap = GLES30.glGetUniformLocation(programId, "uBloodMap")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uSunEnergy = GLES30.glGetUniformLocation(programId, "uSunEnergy")
        uSkyAmbient = GLES30.glGetUniformLocation(programId, "uSkyAmbient")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uFogDensity = GLES30.glGetUniformLocation(programId, "uFogDensity")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uPointLightCount = GLES30.glGetUniformLocation(programId, "uPointLightCount")
        uPointLightPosRange = GLES30.glGetUniformLocation(programId, "uPointLightPosRange")
        uPointLightColorEnergy = GLES30.glGetUniformLocation(programId, "uPointLightColorEnergy")

        GLES30.glUseProgram(programId)
        GLES30.glUniform1i(uBloodMap, 0)

        instanceBuf = ByteBuffer.allocateDirect(instanceFloats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()

        // Unit horizontal decal quad at y = 0.017f (cleanly above asphalt y=0.0 and slightly below shadow y=0.025)
        val quad = floatArrayOf(
            -1f, 0.017f, -1f, 0f, 0f,
            -1f, 0.017f,  1f, 0f, 1f,
             1f, 0.017f, -1f, 1f, 0f,
             1f, 0.017f, -1f, 1f, 0f,
            -1f, 0.017f,  1f, 0f, 1f,
             1f, 0.017f,  1f, 1f, 1f
        )
        val quadBuf = ByteBuffer.allocateDirect(quad.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer().apply {
                put(quad); position(0)
            }

        val vaos = IntArray(1)
        val vbos = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, vbos, 0)
        vaoId = vaos[0]
        quadVbo = vbos[0]
        instanceVbo = vbos[1]

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, quadBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 5 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 5 * 4, 3 * 4)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, instanceFloats.size * 4, null, GLES30.GL_DYNAMIC_DRAW)
        val stride = FLOATS_PER_INSTANCE * 4
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 0)      // x, z, radX, radZ
        GLES30.glVertexAttribDivisor(2, 1)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 4 * 4)  // rotY, alpha, wetness, variant
        GLES30.glVertexAttribDivisor(3, 1)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun drawInstancedBloodDecals(
        bloodTexId: Int,
        vpMatrix: FloatArray,
        env: WorldEnvironment3D,
        cameraPos: Vec3,
        lights: List<OmniLight3D>,
        lightCount: Int,
        decals: Array<BloodDecal3D>,
        frustum: FrustumCuller3D
    ) {
        var count = 0
        for (i in decals.indices) {
            val d = decals[i]
            if (!d.active || d.alpha <= 0.02f) continue
            val maxR = maxOf(d.radiusX, d.radiusZ)
            if (!frustum.isSphereVisible(d.x, 0.05f, d.z, maxR + 0.5f)) continue
            if (count >= MAX_BLOOD_DECALS) break
            val o = count * FLOATS_PER_INSTANCE
            instanceFloats[o] = d.x
            instanceFloats[o + 1] = d.z
            instanceFloats[o + 2] = d.radiusX
            instanceFloats[o + 3] = d.radiusZ
            instanceFloats[o + 4] = d.rotY
            instanceFloats[o + 5] = d.alpha
            instanceFloats[o + 6] = d.wetness
            instanceFloats[o + 7] = d.variant
            count++
        }
        if (count == 0) return

        GLES30.glUseProgram(programId)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        GLES30.glUniformMatrix4fv(uVP, 1, false, vpMatrix, 0)
        GLES30.glUniform3f(uCameraPos, cameraPos.x, cameraPos.y, cameraPos.z)
        GLES30.glUniform3f(uSunDir, env.sunDirection.x, env.sunDirection.y, env.sunDirection.z)
        GLES30.glUniform3f(uSunColor, env.sunColor.r, env.sunColor.g, env.sunColor.b)
        GLES30.glUniform1f(uSunEnergy, env.sunEnergy)
        GLES30.glUniform3f(uSkyAmbient, env.skyAmbient.r, env.skyAmbient.g, env.skyAmbient.b)
        GLES30.glUniform3f(uFogColor, env.fogColor.r, env.fogColor.g, env.fogColor.b)
        GLES30.glUniform1f(uFogDensity, env.fogDensity)
        GLES30.glUniform1f(uExposure, env.exposure)

        val lCount = lightCount.coerceAtMost(MAX_POINT_LIGHTS)
        for (i in 0 until lCount) {
            val l = lights[i]
            val lo = i * 4
            lightPosRange[lo] = l.position.x
            lightPosRange[lo + 1] = l.position.y
            lightPosRange[lo + 2] = l.position.z
            lightPosRange[lo + 3] = l.range
            lightColorEnergy[lo] = l.r
            lightColorEnergy[lo + 1] = l.g
            lightColorEnergy[lo + 2] = l.b
            lightColorEnergy[lo + 3] = l.energy
        }
        GLES30.glUniform1i(uPointLightCount, lCount)
        if (lCount > 0) {
            GLES30.glUniform4fv(uPointLightPosRange, lCount, lightPosRange, 0)
            GLES30.glUniform4fv(uPointLightColorEnergy, lCount, lightColorEnergy, 0)
        }

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bloodTexId)

        instanceBuf.clear()
        instanceBuf.put(instanceFloats, 0, count * FLOATS_PER_INSTANCE)
        instanceBuf.position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceVbo)
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, count * FLOATS_PER_INSTANCE * 4, instanceBuf)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, 6, count)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
    }

    private fun buildProgram(vsSrc: String, fsSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSrc)
        val p = GLES30.glCreateProgram()
        GLES30.glAttachShader(p, vs)
        GLES30.glAttachShader(p, fs)
        GLES30.glLinkProgram(p)
        val status = IntArray(1)
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "BloodDecal link error: ${GLES30.glGetProgramInfoLog(p)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return p
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "BloodDecal compile error ($type): ${GLES30.glGetShaderInfoLog(id)}")
        }
        return id
    }

    companion object {
        private const val TAG = "BloodDecalShader"
        const val MAX_BLOOD_DECALS = 128
        private const val FLOATS_PER_INSTANCE = 8
        private const val MAX_POINT_LIGHTS = 8

        private const val VERTEX_SHADER = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec2 aUv;
            layout(location = 2) in vec4 aInstPosRad;    // x, z, radX, radZ
            layout(location = 3) in vec4 aInstStyle;     // rotY, alpha, wetness, variant

            uniform mat4 uVP;

            out vec3 vWorldPos;
            out vec2 vUv;
            out mediump float vAlpha;
            out mediump float vWetness;

            void main() {
                float c = cos(aInstStyle.x);
                float s = sin(aInstStyle.x);
                float lx = aPosition.x * aInstPosRad.z;
                float lz = aPosition.z * aInstPosRad.w;
                float rx = lx * c - lz * s;
                float rz = lx * s + lz * c;

                // Slight micro-height stagger by variant to prevent Z-fighting between overlapping pools!
                float yLift = aPosition.y + fract(aInstStyle.w * 7.13) * 0.0055;
                vec3 wp = vec3(aInstPosRad.x + rx, yLift, aInstPosRad.y + rz);
                vWorldPos = wp;

                // Organic UV flip/mirror per instance so neighboring splatters look distinct
                vec2 uv = aUv;
                if (aInstStyle.w > 0.5) uv.x = 1.0 - uv.x;
                if (fract(aInstStyle.w * 2.0) > 0.5) uv.y = 1.0 - uv.y;
                vUv = uv;

                vAlpha = aInstStyle.y;
                vWetness = aInstStyle.z;
                gl_Position = uVP * vec4(wp, 1.0);
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec2 vUv;
            in mediump float vAlpha;
            in mediump float vWetness;

            uniform sampler2D uBloodMap;
            uniform vec3 uCameraPos;
            uniform mediump vec3 uSunDir;
            uniform mediump vec3 uSunColor;
            uniform mediump float uSunEnergy;
            uniform mediump vec3 uSkyAmbient;
            uniform mediump vec3 uFogColor;
            uniform mediump float uFogDensity;
            uniform mediump float uExposure;

            uniform int uPointLightCount;
            uniform vec4 uPointLightPosRange[8];
            uniform mediump vec4 uPointLightColorEnergy[8];

            out mediump vec4 fragColor;

            mediump vec3 acesToneMap(mediump vec3 x) {
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            void main() {
                // Soft edge mask guarantees zero visible quad boundary ever!
                vec2 centered = abs(vUv - vec2(0.5));
                float edgeFade = smoothstep(0.495, 0.415, max(centered.x, centered.y));
                if (edgeFade < 0.01) discard;

                mediump vec3 tex = texture(uBloodMap, vUv).rgb;

                // White-background chroma/luma key extraction: pure white (G,B ~ 1.0) -> alpha 0, red blood (G,B low) -> alpha 1!
                float chroma = min(tex.g, tex.b);
                float mask = smoothstep(0.90, 0.24, chroma) * edgeFade;
                if (mask < 0.04) discard;

                // Thick pooled core vs. thin arterial splatter droplets
                float thickness = smoothstep(0.32, 0.88, mask) * (1.0 - smoothstep(0.18, 0.55, tex.r) * 0.45);
                // Biologically authentic dark crimson/burgundy linear albedo (never neon!)
                mediump vec3 thinCrimson = vec3(0.42, 0.014, 0.016);
                mediump vec3 thickVenous = vec3(0.13, 0.004, 0.006);
                mediump vec3 albedo = mix(thinCrimson, thickVenous, thickness);

                // Subtle asphalt micro-surface liquid meniscus normal perturbation
                vec3 N = normalize(vec3(
                    dFdx(mask) * 0.45 + sin(vWorldPos.x * 9.5) * 0.04,
                    1.0,
                    dFdy(mask) * 0.45 + cos(vWorldPos.z * 9.5) * 0.04
                ));

                vec3 toCam = uCameraPos - vWorldPos;
                float distToCam = length(toCam);
                vec3 V = toCam / max(distToCam, 0.001);
                float NdotV = max(dot(N, V), 0.01);

                // Wet glossy liquid Fresnel + tight Blinn specular highlight!
                float invN = 1.0 - NdotV;
                float fresnel = 0.04 + 0.42 * (invN * invN * invN) * vWetness;
                float shininess = mix(28.0, 140.0, vWetness * (0.45 + 0.55 * thickness));

                // Directional Sun / Moon lighting + glossy wet reflection
                vec3 sunL = normalize(uSunDir);
                float NdotL = max(dot(N, sunL), 0.0);
                vec3 sunH = normalize(V + sunL);
                float sunSpec = pow(max(dot(N, sunH), 0.0), shininess) * (0.55 + 0.75 * vWetness);
                mediump vec3 Lo = (albedo * NdotL + vec3(sunSpec * 0.34)) * (uSunColor * uSunEnergy);

                // Dynamic OmniLight3D specular glint (flashlight beam, muzzle flash, fires gleam off wet blood!)
                for (int i = 0; i < 8; i++) {
                    if (i >= uPointLightCount) break;
                    vec4 lp = uPointLightPosRange[i];
                    vec3 toLight = lp.xyz - vWorldPos;
                    float distSq = dot(toLight, toLight);
                    float rangeSq = lp.w * lp.w;
                    if (distSq < rangeSq) {
                        float dist = sqrt(distSq);
                        vec3 L = toLight / max(dist, 0.001);
                        float atten = clamp(1.0 - dist / lp.w, 0.0, 1.0);
                        atten *= atten;
                        float pNdotL = max(dot(N, L), 0.0);
                        vec3 H = normalize(V + L);
                        float pSpec = pow(max(dot(N, H), 0.0), shininess * 0.85) * (0.45 + 0.75 * vWetness);
                        mediump vec4 lc = uPointLightColorEnergy[i];
                        Lo += (albedo * pNdotL + vec3(pSpec * 0.36)) * (lc.rgb * (lc.a * atten));
                    }
                }

                // Sky reflection sheen across the glossy wet pool surface
                mediump vec3 ambient = albedo * (uSkyAmbient * 0.85 + vec3(0.05, 0.015, 0.015));
                ambient += uSkyAmbient * fresnel * (0.42 + 0.35 * thickness);

                mediump vec3 color = ambient + Lo;

                // Distance fog (matches PbrShaderProgram!)
                if (uFogDensity > 0.0001) {
                    float fogDist = max(distToCam - 12.0, 0.0) * uFogDensity;
                    mediump float fogFactor = 1.0 - exp(-fogDist * fogDist * 1.15 - fogDist * 0.45);
                    color = mix(color, uFogColor, clamp(fogFactor, 0.0, 0.86));
                }

                color = acesToneMap(color * uExposure);
                color = sqrt(color);

                float finalAlpha = clamp(mask * vAlpha * mix(0.84, 0.98, thickness), 0.0, 0.96);
                fragColor = vec4(color, finalAlpha);
            }
        """
    }
}
