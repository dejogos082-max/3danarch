package com.example.engine

import android.opengl.GLES30
import android.opengl.Matrix
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Godot-Style WorldEnvironment Seamless 360° Atmospheric Sky Dome (SkyMaterial):
 * - High-density smooth indexed UV sphere (NO cube faces, NO sharp box corners, NO seam lines!)
 * - Samples Nano Banana photorealistic post-apocalyptic storm-cloud panoramic sky with seamless
 *   mirrored-blend equirectangular mapping + slow realistic wind drift + layered cloud depth.
 * - Mie forward-scattering sun glow behind storm breaks, atmospheric Day/Dusk/Night/Dawn tinting,
 *   pale moon halo & subtle starfield through thin night clouds.
 * - Melts imperceptibly into WorldEnvironment exponential horizon fog using identical ACES Filmic
 *   tone mapping so the sky feels truly infinite and natural rather than a painted box.
 * - Rendered at exact depth = 1.0 (gl_Position = clip.xyww, GL_LEQUAL) AFTER opaque geometry
 *   so Early-Z rejects all pixels behind buildings/road for virtually zero GPU cost at 120 FPS!
 */
class SkyDomeShader {
    private val programId: Int
    private val vaoId: Int
    private val vboId: Int
    private val eboId: Int
    private val indexCount: Int

    private val uVPNoTrans: Int
    private val uSkyMap: Int
    private val uTime: Int
    private val uSunDir: Int
    private val uSunColor: Int
    private val uSunEnergy: Int
    private val uSkyAmbient: Int
    private val uFogColor: Int
    private val uExposure: Int
    private val uNightFactor: Int

    // Pre-allocated zero-GC scratch matrices
    private val viewNoTrans = FloatArray(16)
    private val vpNoTrans = FloatArray(16)

    init {
        programId = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        uVPNoTrans = GLES30.glGetUniformLocation(programId, "uVPNoTrans")
        uSkyMap = GLES30.glGetUniformLocation(programId, "uSkyMap")
        uTime = GLES30.glGetUniformLocation(programId, "uTime")
        uSunDir = GLES30.glGetUniformLocation(programId, "uSunDir")
        uSunColor = GLES30.glGetUniformLocation(programId, "uSunColor")
        uSunEnergy = GLES30.glGetUniformLocation(programId, "uSunEnergy")
        uSkyAmbient = GLES30.glGetUniformLocation(programId, "uSkyAmbient")
        uFogColor = GLES30.glGetUniformLocation(programId, "uFogColor")
        uExposure = GLES30.glGetUniformLocation(programId, "uExposure")
        uNightFactor = GLES30.glGetUniformLocation(programId, "uNightFactor")

        GLES30.glUseProgram(programId)
        GLES30.glUniform1i(uSkyMap, 0)

        // Build smooth 40x22 unit sphere geometry (100% curved dome, zero cube corners!)
        val slices = 40
        val stacks = 22
        val vertList = FloatArray((stacks + 1) * (slices + 1) * 3)
        var vIdx = 0
        for (st in 0..stacks) {
            val phi = (st.toFloat() / stacks) * PI.toFloat() // 0 (top) to PI (bottom)
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)
            for (sl in 0..slices) {
                val theta = (sl.toFloat() / slices) * (2f * PI.toFloat())
                vertList[vIdx++] = sinPhi * cos(theta)
                vertList[vIdx++] = cosPhi
                vertList[vIdx++] = sinPhi * sin(theta)
            }
        }

        val indices = ShortArray(stacks * slices * 6)
        var iIdx = 0
        val stride = slices + 1
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = (st * stride + sl).toShort()
                val b = ((st + 1) * stride + sl).toShort()
                val c = ((st + 1) * stride + sl + 1).toShort()
                val d = (st * stride + sl + 1).toShort()
                indices[iIdx++] = a; indices[iIdx++] = b; indices[iIdx++] = c
                indices[iIdx++] = a; indices[iIdx++] = c; indices[iIdx++] = d
            }
        }
        indexCount = indices.size

        val vaos = IntArray(1)
        val bufs = IntArray(2)
        GLES30.glGenVertexArrays(1, vaos, 0)
        GLES30.glGenBuffers(2, bufs, 0)
        vaoId = vaos[0]
        vboId = bufs[0]
        eboId = bufs[1]

        val vBuf = ByteBuffer.allocateDirect(vertList.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(vertList); position(0)
        }
        val iBuf = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(indices); position(0)
        }

        GLES30.glBindVertexArray(vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertList.size * 4, vBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 3 * 4, 0)

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, eboId)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun draw(
        skyTextureId: Int,
        viewMatrix: FloatArray,
        projMatrix: FloatArray,
        env: WorldEnvironment3D,
        worldTimeSec: Float,
        nightFactor: Float
    ) {
        // Strip camera translation so the sky dome sits eternally at infinity around the viewer
        System.arraycopy(viewMatrix, 0, viewNoTrans, 0, 16)
        viewNoTrans[12] = 0f
        viewNoTrans[13] = 0f
        viewNoTrans[14] = 0f
        Matrix.multiplyMM(vpNoTrans, 0, projMatrix, 0, viewNoTrans, 0)

        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)

        GLES30.glUseProgram(programId)
        GLES30.glUniformMatrix4fv(uVPNoTrans, 1, false, vpNoTrans, 0)
        GLES30.glUniform1f(uTime, worldTimeSec)
        GLES30.glUniform3f(uSunDir, env.sunDirection.x, env.sunDirection.y, env.sunDirection.z)
        GLES30.glUniform3f(uSunColor, env.sunColor.r, env.sunColor.g, env.sunColor.b)
        GLES30.glUniform1f(uSunEnergy, env.sunEnergy)
        GLES30.glUniform3f(uSkyAmbient, env.skyAmbient.r, env.skyAmbient.g, env.skyAmbient.b)
        GLES30.glUniform3f(uFogColor, env.fogColor.r, env.fogColor.g, env.fogColor.b)
        GLES30.glUniform1f(uExposure, env.exposure)
        GLES30.glUniform1f(uNightFactor, nightFactor.coerceIn(0f, 1f))

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, skyTextureId)

        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)

        // Restore default pipeline state
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
        GLES30.glDepthFunc(GLES30.GL_LESS)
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
            Log.e(TAG, "SkyDome link error: ${GLES30.glGetProgramInfoLog(p)}")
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
            Log.e(TAG, "SkyDome compile error ($type): ${GLES30.glGetShaderInfoLog(id)}")
        }
        return id
    }

    companion object {
        private const val TAG = "SkyDomeShader"

        private const val VERTEX_SHADER = """#version 300 es
            precision highp float;
            layout(location = 0) in vec3 aPos;

            uniform mat4 uVPNoTrans;
            out vec3 vDir;

            void main() {
                vDir = aPos;
                vec4 clip = uVPNoTrans * vec4(aPos, 1.0);
                // Force depth = 1.0 (far plane) so dome renders infinitely far behind all world geometry!
                gl_Position = clip.xyww;
            }
        """

        private const val FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec3 vDir;

            uniform sampler2D uSkyMap;
            uniform float uTime;
            uniform vec3 uSunDir;
            uniform vec3 uSunColor;
            uniform float uSunEnergy;
            uniform vec3 uSkyAmbient;
            uniform vec3 uFogColor;
            uniform float uExposure;
            uniform float uNightFactor;

            out mediump vec4 fragColor;

            const float TWO_PI = 6.2831853;

            mediump vec3 acesToneMap(mediump vec3 x) {
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            // Seam-free horizontal sampling: blends two 180-deg phase-shifted UVs across the wrap seam
            // so even non-perfectly-tileable panoramic textures have ZERO vertical skybox seam!
            vec3 sampleSeamlessDome(vec2 uv) {
                float u1 = fract(uv.x);
                float u2 = fract(uv.x + 0.5);
                // Cosine bell weight peaks at center of each sample and hits 0 at its seam edge (0.0 / 1.0)
                float w = 0.5 - 0.5 * cos(u1 * TWO_PI);
                vec3 c1 = texture(uSkyMap, vec2(u1, uv.y)).rgb;
                vec3 c2 = texture(uSkyMap, vec2(u2, uv.y)).rgb;
                return mix(c2, c1, w);
            }

            // Fast hash for crisp twinkling stars at night
            float hash21(vec2 p) {
                p = fract(p * vec2(123.34, 456.21));
                p += dot(p, p + 45.32);
                return fract(p.x * p.y);
            }

            void main() {
                vec3 dir = normalize(vDir);
                float elev = clamp(dir.y, 0.0, 1.0);

                // Spherical equirectangular UV with gentle natural wind drift
                float azimuth = atan(dir.z, dir.x) / TWO_PI + 0.5;
                float drift1 = uTime * 0.0024;
                float drift2 = uTime * 0.0011;

                // Map horizon (elev=0) -> v=0.82, zenith (elev=1) -> v=0.03 (pure dramatic TLOU clouds & golden horizon rifts!)
                float vCoord = clamp(0.82 - pow(elev, 0.72) * 0.78, 0.03, 0.82);

                // Layer 1: Primary Nano Banana dramatic storm clouds
                vec3 cloudPrimary = sampleSeamlessDome(vec2(azimuth + drift1, vCoord));
                // Layer 2: Secondary higher-altitude slow-drifting cloud depth (breaks any visual repetition!)
                vec3 cloudHigh = sampleSeamlessDome(vec2(azimuth * 1.6 - drift2 + 0.27, clamp(vCoord * 0.86, 0.03, 0.76)));
                vec3 skyTexSrgb = mix(cloudPrimary, cloudPrimary * mix(vec3(0.84), vec3(1.22), cloudHigh), 0.36);

                // Convert sRGB -> Linear (matching PBR shader's algebraic square!)
                vec3 skyLinear = skyTexSrgb * skyTexSrgb;
                float cloudLuma = dot(skyTexSrgb, vec3(0.299, 0.587, 0.114));

                // Dynamic Day / Dusk / Night / Dawn atmospheric color grading tied to WorldEnvironment3D!
                vec3 dayGrade = mix(uSkyAmbient * 2.35, uSunColor * (0.95 + uSunEnergy * 0.48), clamp(cloudLuma * 1.15, 0.0, 1.0));
                vec3 nightGrade = mix(vec3(0.035, 0.055, 0.095), vec3(0.14, 0.21, 0.32), cloudLuma);
                vec3 grade = mix(dayGrade, nightGrade, uNightFactor);

                vec3 color = skyLinear * grade * 1.65;

                // Subtle silver-lining Mie forward scattering around Sun (or cool pale Moon halo at night)
                vec3 sunD = normalize(uSunDir);
                float sunCos = max(dot(dir, sunD), 0.0);
                float mieWide = pow(sunCos, 5.0) * 0.38;
                float mieTight = pow(sunCos, 42.0) * 0.95;
                float sunDisc = smoothstep(0.9978, 0.9994, sunCos);

                // Clouds partially occlude the sun disc while lighting up their thin edges (silver lining!)
                float cloudTransmittance = smoothstep(0.28, 0.78, cloudLuma);
                vec3 celestialCol = mix(uSunColor * (0.85 + uSunEnergy * 0.5), vec3(0.68, 0.80, 1.0), uNightFactor);
                color += celestialCol * (mieWide * (0.35 + 0.65 * cloudTransmittance) + mieTight * cloudTransmittance);
                color += celestialCol * sunDisc * mix(2.2, 1.4, uNightFactor) * (0.25 + 0.75 * cloudTransmittance);

                // Nighttime stars peeking through thinner breaks in the overcast clouds
                if (uNightFactor > 0.15 && elev > 0.12) {
                    vec2 starUv = vec2(azimuth * 140.0, elev * 75.0);
                    vec2 cell = floor(starUv);
                    vec2 f = fract(starUv) - 0.5;
                    float rnd = hash21(cell);
                    if (rnd > 0.968) {
                        float starDist = length(f);
                        float twinkle = 0.65 + 0.35 * sin(uTime * 2.8 + rnd * 90.0);
                        float starSpot = smoothstep(0.20, 0.02, starDist) * twinkle;
                        float breakMask = smoothstep(0.55, 0.18, cloudLuma) * smoothstep(0.12, 0.38, elev);
                        color += vec3(0.75, 0.85, 1.0) * starSpot * uNightFactor * breakMask * 0.95;
                    }
                }

                // Atmospheric zenith depth darkening & seamless exponential horizon mist merge into uFogColor!
                float zenithShade = mix(1.0, 0.74, pow(elev, 1.4));
                color *= zenithShade;

                // Horizon fog veil: 100% matches PbrShaderProgram's uFogColor so buildings melt invisibly into the sky!
                float horizonMist = pow(1.0 - smoothstep(0.0, 0.36, elev), 2.15);
                color = mix(color, uFogColor, clamp(horizonMist, 0.0, 0.98));

                // Below horizon (rarely visible beneath far road edges): pure fog color
                if (dir.y < 0.0) {
                    float belowT = smoothstep(0.0, -0.06, dir.y);
                    color = mix(color, uFogColor * 0.78, belowT);
                }

                // Identical ACES Filmic Tone Mapping + Fast sRGB gamma as PBR world shader!
                color = acesToneMap(color * uExposure);
                color = sqrt(color);

                fragColor = vec4(color, 1.0);
            }
        """
    }
}
