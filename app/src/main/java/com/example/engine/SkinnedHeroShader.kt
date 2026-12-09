package com.example.engine

import android.opengl.GLES30
import android.util.Log

/**
 * Crown-Jewel OpenGL ES 3.0 GPU Linear Blend Skinning + AAA Multi-Submesh & Full 3-Map glTF PBR Shader.
 * Supports:
 * 1. Zero-Loss COD MW2 Velikan Multi-Submesh PBR (`drawVelikanHero`):
 *    - 113,560 vertices, 141,313 triangles, 56 original lossless textures + real Velikan FPS arms!
 *    - True Tangent-Space Ballistic Cordura & Gunmetal Micro-Normal Mapping (Nano Banana normal map)
 * 2. Full 3-Map glTF PBR Zombie Soldier Horde (`beginZombieSoldierPass` / `drawZombieSoldierInstance`):
 *    - Binds VAO, ALL 3 lossless original textures (Albedo + Tangent-Space Normal Map + MetallicRoughness),
 *      environment & 8 OmniLight3Ds ONCE per frame for the entire horde, then draws each 24-bone animated
 *      Zombie Soldier in 1 single `glDrawElements` call for effortless 60–120 FPS!
 */
class SkinnedHeroShader {
    val velikanProgramId: Int
    val zombieProgramId: Int

    // Velikan Multi-Submesh PBR uniform handles
    private val vModel: Int
    private val vVP: Int
    private val vBoneMatrices: Int
    private val vAlbedoTex: Int
    private val vNormalMap: Int
    private val vMetallic: Int
    private val vRoughness: Int
    private val vNormalStrength: Int
    private val vFabricSheen: Int
    private val vCameraPos: Int
    private val vHitFlash: Int
    private val vSunDir: Int
    private val vSunColor: Int
    private val vSunEnergy: Int
    private val vSkyAmbient: Int
    private val vGroundAmbient: Int
    private val vFogColor: Int
    private val vFogDensity: Int
    private val vExposure: Int
    private val vPointLightCount: Int
    private val vPointLightPosRange: Int
    private val vPointLightColorEnergy: Int
    private val vFlashPos: Int
    private val vFlashDir: Int
    private val vFlashIntensity: Int
    private val vWetness: Int

    // Zombie Soldier 3-Map PBR Horde uniform handles
    private val zModel: Int
    private val zVP: Int
    private val zBoneMatrices: Int
    private val zAlbedoTex: Int
    private val zNormalMap: Int
    private val zMetalRoughTex: Int
    private val zTintColor: Int
    private val zCameraPos: Int
    private val zHitFlash: Int
    private val zSunDir: Int
    private val zSunColor: Int
    private val zSunEnergy: Int
    private val zSkyAmbient: Int
    private val zGroundAmbient: Int
    private val zFogColor: Int
    private val zFogDensity: Int
    private val zExposure: Int
    private val zPointLightCount: Int
    private val zPointLightPosRange: Int
    private val zPointLightColorEnergy: Int
    private val zFlashPos: Int
    private val zFlashDir: Int
    private val zFlashIntensity: Int
    private val zWetness: Int

    private val lightPosRange = FloatArray(MAX_POINT_LIGHTS * 4)
    private val lightColorEnergy = FloatArray(MAX_POINT_LIGHTS * 4)
    private var flashPosX = 0f; private var flashPosY = 1.5f; private var flashPosZ = 0f
    private var flashDirX = 0f; private var flashDirY = 0f; private var flashDirZ = 1f
    private var flashIntensity = 0f

    init {
        velikanProgramId = buildProgram(SKINNED_VERTEX_SHADER, VELIKAN_FRAGMENT_SHADER)
        vModel = GLES30.glGetUniformLocation(velikanProgramId, "uModel")
        vVP = GLES30.glGetUniformLocation(velikanProgramId, "uVP")
        vBoneMatrices = GLES30.glGetUniformLocation(velikanProgramId, "uBoneMatrices")
        vAlbedoTex = GLES30.glGetUniformLocation(velikanProgramId, "uAlbedoTex")
        vNormalMap = GLES30.glGetUniformLocation(velikanProgramId, "uNormalMap")
        vMetallic = GLES30.glGetUniformLocation(velikanProgramId, "uMetallic")
        vRoughness = GLES30.glGetUniformLocation(velikanProgramId, "uRoughness")
        vNormalStrength = GLES30.glGetUniformLocation(velikanProgramId, "uNormalStrength")
        vFabricSheen = GLES30.glGetUniformLocation(velikanProgramId, "uFabricSheen")
        vCameraPos = GLES30.glGetUniformLocation(velikanProgramId, "uCameraPos")
        vHitFlash = GLES30.glGetUniformLocation(velikanProgramId, "uHitFlash")
        vSunDir = GLES30.glGetUniformLocation(velikanProgramId, "uSunDir")
        vSunColor = GLES30.glGetUniformLocation(velikanProgramId, "uSunColor")
        vSunEnergy = GLES30.glGetUniformLocation(velikanProgramId, "uSunEnergy")
        vSkyAmbient = GLES30.glGetUniformLocation(velikanProgramId, "uSkyAmbient")
        vGroundAmbient = GLES30.glGetUniformLocation(velikanProgramId, "uGroundAmbient")
        vFogColor = GLES30.glGetUniformLocation(velikanProgramId, "uFogColor")
        vFogDensity = GLES30.glGetUniformLocation(velikanProgramId, "uFogDensity")
        vExposure = GLES30.glGetUniformLocation(velikanProgramId, "uExposure")
        vPointLightCount = GLES30.glGetUniformLocation(velikanProgramId, "uPointLightCount")
        vPointLightPosRange = GLES30.glGetUniformLocation(velikanProgramId, "uPointLightPosRange")
        vPointLightColorEnergy = GLES30.glGetUniformLocation(velikanProgramId, "uPointLightColorEnergy")
        vFlashPos = GLES30.glGetUniformLocation(velikanProgramId, "uFlashPos")
        vFlashDir = GLES30.glGetUniformLocation(velikanProgramId, "uFlashDir")
        vFlashIntensity = GLES30.glGetUniformLocation(velikanProgramId, "uFlashIntensity")
        vWetness = GLES30.glGetUniformLocation(velikanProgramId, "uWetness")

        GLES30.glUseProgram(velikanProgramId)
        GLES30.glUniform1i(vAlbedoTex, 0)
        GLES30.glUniform1i(vNormalMap, 1)

        // Build Full 3-Map glTF PBR Program for 24-Bone Auto-Rigged Zombie Soldier Horde
        zombieProgramId = buildProgram(SKINNED_VERTEX_SHADER, ZOMBIE_PBR_FRAGMENT_SHADER)
        zModel = GLES30.glGetUniformLocation(zombieProgramId, "uModel")
        zVP = GLES30.glGetUniformLocation(zombieProgramId, "uVP")
        zBoneMatrices = GLES30.glGetUniformLocation(zombieProgramId, "uBoneMatrices")
        zAlbedoTex = GLES30.glGetUniformLocation(zombieProgramId, "uAlbedoTex")
        zNormalMap = GLES30.glGetUniformLocation(zombieProgramId, "uNormalMap")
        zMetalRoughTex = GLES30.glGetUniformLocation(zombieProgramId, "uMetalRoughTex")
        zTintColor = GLES30.glGetUniformLocation(zombieProgramId, "uTintColor")
        zCameraPos = GLES30.glGetUniformLocation(zombieProgramId, "uCameraPos")
        zHitFlash = GLES30.glGetUniformLocation(zombieProgramId, "uHitFlash")
        zSunDir = GLES30.glGetUniformLocation(zombieProgramId, "uSunDir")
        zSunColor = GLES30.glGetUniformLocation(zombieProgramId, "uSunColor")
        zSunEnergy = GLES30.glGetUniformLocation(zombieProgramId, "uSunEnergy")
        zSkyAmbient = GLES30.glGetUniformLocation(zombieProgramId, "uSkyAmbient")
        zGroundAmbient = GLES30.glGetUniformLocation(zombieProgramId, "uGroundAmbient")
        zFogColor = GLES30.glGetUniformLocation(zombieProgramId, "uFogColor")
        zFogDensity = GLES30.glGetUniformLocation(zombieProgramId, "uFogDensity")
        zExposure = GLES30.glGetUniformLocation(zombieProgramId, "uExposure")
        zPointLightCount = GLES30.glGetUniformLocation(zombieProgramId, "uPointLightCount")
        zPointLightPosRange = GLES30.glGetUniformLocation(zombieProgramId, "uPointLightPosRange")
        zPointLightColorEnergy = GLES30.glGetUniformLocation(zombieProgramId, "uPointLightColorEnergy")
        zFlashPos = GLES30.glGetUniformLocation(zombieProgramId, "uFlashPos")
        zFlashDir = GLES30.glGetUniformLocation(zombieProgramId, "uFlashDir")
        zFlashIntensity = GLES30.glGetUniformLocation(zombieProgramId, "uFlashIntensity")
        zWetness = GLES30.glGetUniformLocation(zombieProgramId, "uWetness")

        GLES30.glUseProgram(zombieProgramId)
        GLES30.glUniform1i(zAlbedoTex, 0)
        GLES30.glUniform1i(zNormalMap, 1)
        GLES30.glUniform1i(zMetalRoughTex, 2)
    }

    fun setFlashlight(px: Float, py: Float, pz: Float, dx: Float, dy: Float, dz: Float, intensity: Float) {
        flashPosX = px; flashPosY = py; flashPosZ = pz
        flashDirX = dx; flashDirY = dy; flashDirZ = dz
        flashIntensity = intensity
    }

    /**
     * Renders the 141,313-triangle COD MW2 Velikan protagonist (or 17,872-triangle real Velikan FPS arms)
     * with ZERO quality loss across all original GLB textures + PBR Metallic/Roughness + Nano Banana
     * Ballistic Micro-Normal Mapping. Zero heap allocations per frame!
     */
    fun drawVelikanHero(
        mesh: GpuSkinnedMesh,
        textures: TextureAtlasManager,
        normalMapId: Int,
        modelMatrix: FloatArray,
        vpMatrix: FloatArray,
        bonePalette24: FloatArray,
        env: WorldEnvironment3D,
        cameraPos: Vec3,
        lights: List<OmniLight3D>,
        lightCount: Int,
        hitFlash: Float
    ) {
        GLES30.glUseProgram(velikanProgramId)
        GLES30.glUniformMatrix4fv(vModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(vVP, 1, false, vpMatrix, 0)
        GLES30.glUniformMatrix4fv(vBoneMatrices, MAX_BONES, false, bonePalette24, 0)

        GLES30.glUniform3f(vCameraPos, cameraPos.x, cameraPos.y, cameraPos.z)
        GLES30.glUniform1f(vHitFlash, hitFlash)
        GLES30.glUniform3f(vSunDir, env.sunDirection.x, env.sunDirection.y, env.sunDirection.z)
        GLES30.glUniform3f(vSunColor, env.sunColor.r, env.sunColor.g, env.sunColor.b)
        GLES30.glUniform1f(vSunEnergy, env.sunEnergy)
        GLES30.glUniform3f(vSkyAmbient, env.skyAmbient.r, env.skyAmbient.g, env.skyAmbient.b)
        GLES30.glUniform3f(vGroundAmbient, env.groundAmbient.r, env.groundAmbient.g, env.groundAmbient.b)
        GLES30.glUniform3f(vFogColor, env.fogColor.r, env.fogColor.g, env.fogColor.b)
        GLES30.glUniform1f(vFogDensity, env.fogDensity)
        GLES30.glUniform1f(vExposure, env.exposure)
        GLES30.glUniform3f(vFlashPos, flashPosX, flashPosY, flashPosZ)
        GLES30.glUniform3f(vFlashDir, flashDirX, flashDirY, flashDirZ)
        GLES30.glUniform1f(vFlashIntensity, flashIntensity * 0.45f)
        GLES30.glUniform1f(vWetness, env.wetness)

        uploadLights(lights, lightCount, vPointLightCount, vPointLightPosRange, vPointLightColorEnergy)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalMapId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)

        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindVertexArray(mesh.vaoId)

        val subs = mesh.subMeshes
        var lastTexId = -1
        for (i in 0 until subs.size) {
            val sub = subs[i]
            val texId = textures.getVelikanTextureId(sub.texIndex)
            if (texId != lastTexId) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                lastTexId = texId
            }
            GLES30.glUniform1f(vMetallic, sub.metallic)
            GLES30.glUniform1f(vRoughness, sub.roughness)
            GLES30.glUniform1f(vNormalStrength, sub.normalStrength)
            GLES30.glUniform1f(vFabricSheen, sub.fabricSheen)
            GLES30.glDrawElements(
                GLES30.GL_TRIANGLES,
                sub.indexCount,
                GLES30.GL_UNSIGNED_INT,
                sub.indexOffsetBytes
            )
        }

        GLES30.glBindVertexArray(0)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    /**
     * Binds program, VAO, ALL 3 original lossless PBR textures (Albedo, Normal Map, Metallic/Roughness),
     * environment & 8 OmniLight3Ds ONCE for the entire Zombie Soldier horde (60–120 FPS!).
     */
    fun beginZombieSoldierPass(
        mesh: GpuSkinnedMesh,
        albedoTexId: Int,
        normalTexId: Int,
        metalRoughTexId: Int,
        vpMatrix: FloatArray,
        env: WorldEnvironment3D,
        cameraPos: Vec3,
        lights: List<OmniLight3D>,
        lightCount: Int
    ) {
        GLES30.glUseProgram(zombieProgramId)
        GLES30.glUniformMatrix4fv(zVP, 1, false, vpMatrix, 0)
        GLES30.glUniform3f(zCameraPos, cameraPos.x, cameraPos.y, cameraPos.z)
        GLES30.glUniform3f(zSunDir, env.sunDirection.x, env.sunDirection.y, env.sunDirection.z)
        GLES30.glUniform3f(zSunColor, env.sunColor.r, env.sunColor.g, env.sunColor.b)
        GLES30.glUniform1f(zSunEnergy, env.sunEnergy)
        GLES30.glUniform3f(zSkyAmbient, env.skyAmbient.r, env.skyAmbient.g, env.skyAmbient.b)
        GLES30.glUniform3f(zGroundAmbient, env.groundAmbient.r, env.groundAmbient.g, env.groundAmbient.b)
        GLES30.glUniform3f(zFogColor, env.fogColor.r, env.fogColor.g, env.fogColor.b)
        GLES30.glUniform1f(zFogDensity, env.fogDensity)
        GLES30.glUniform1f(zExposure, env.exposure)
        GLES30.glUniform3f(zFlashPos, flashPosX, flashPosY, flashPosZ)
        GLES30.glUniform3f(zFlashDir, flashDirX, flashDirY, flashDirZ)
        GLES30.glUniform1f(zFlashIntensity, flashIntensity)
        GLES30.glUniform1f(zWetness, env.wetness)

        uploadLights(lights, lightCount, zPointLightCount, zPointLightPosRange, zPointLightColorEnergy)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, albedoTexId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalTexId)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, metalRoughTexId)

        GLES30.glBindVertexArray(mesh.vaoId)
    }

    /** Draws one 24-bone GPU-skinned Zombie Soldier in 1 single glDrawElements call (zero GC!). */
    fun drawZombieSoldierInstance(
        mesh: GpuSkinnedMesh,
        modelMatrix: FloatArray,
        bonePalette24: FloatArray,
        tintR: Float,
        tintG: Float,
        tintB: Float,
        hitFlash: Float
    ) {
        GLES30.glUniformMatrix4fv(zModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(zBoneMatrices, MAX_BONES, false, bonePalette24, 0)
        GLES30.glUniform3f(zTintColor, tintR, tintG, tintB)
        GLES30.glUniform1f(zHitFlash, hitFlash)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun endZombieSoldierPass() {
        GLES30.glBindVertexArray(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun uploadLights(
        lights: List<OmniLight3D>,
        lightCount: Int,
        uCount: Int,
        uPosRange: Int,
        uColorEnergy: Int
    ) {
        val count = lightCount.coerceAtMost(MAX_POINT_LIGHTS)
        for (i in 0 until count) {
            val l = lights[i]
            val o = i * 4
            lightPosRange[o] = l.position.x
            lightPosRange[o + 1] = l.position.y
            lightPosRange[o + 2] = l.position.z
            lightPosRange[o + 3] = l.range
            lightColorEnergy[o] = l.r
            lightColorEnergy[o + 1] = l.g
            lightColorEnergy[o + 2] = l.b
            lightColorEnergy[o + 3] = l.energy
        }
        GLES30.glUniform1i(uCount, count)
        if (count > 0) {
            GLES30.glUniform4fv(uPosRange, count, lightPosRange, 0)
            GLES30.glUniform4fv(uColorEnergy, count, lightColorEnergy, 0)
        }
    }

    private fun buildProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "SkinnedHeroShader link error: ${GLES30.glGetProgramInfoLog(prog)}")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "SkinnedHeroShader compile error ($type): ${GLES30.glGetShaderInfoLog(id)}")
        }
        return id
    }

    companion object {
        private const val TAG = "SkinnedHeroShader"
        const val MAX_BONES = 24
        private const val MAX_POINT_LIGHTS = 8

        private const val SKINNED_VERTEX_SHADER = """#version 300 es
            precision highp float;

            layout(location = 0) in vec3 aPosition;
            layout(location = 1) in vec3 aNormal;
            layout(location = 2) in vec4 aTangent;
            layout(location = 3) in vec2 aTexCoord;
            layout(location = 4) in vec4 aBoneIndices;
            layout(location = 5) in vec4 aBoneWeights;

            uniform mat4 uModel;
            uniform mat4 uVP;
            uniform mat4 uBoneMatrices[24];

            out vec3 vWorldPos;
            out vec3 vWorldNormal;
            out vec3 vWorldTangent;
            out float vTangentSign;
            out vec2 vUv;

            void main() {
                int i0 = clamp(int(aBoneIndices.x + 0.5), 0, 23);
                int i1 = clamp(int(aBoneIndices.y + 0.5), 0, 23);
                int i2 = clamp(int(aBoneIndices.z + 0.5), 0, 23);
                int i3 = clamp(int(aBoneIndices.w + 0.5), 0, 23);

                mat4 skinMat =
                    uBoneMatrices[i0] * aBoneWeights.x +
                    uBoneMatrices[i1] * aBoneWeights.y +
                    uBoneMatrices[i2] * aBoneWeights.z +
                    uBoneMatrices[i3] * aBoneWeights.w;

                vec4 skinnedPos = skinMat * vec4(aPosition, 1.0);
                mat3 skinRot = mat3(skinMat);
                vec3 skinnedN = normalize(skinRot * aNormal);
                vec3 skinnedT = normalize(skinRot * aTangent.xyz);

                vec4 worldPos = uModel * skinnedPos;
                mat3 modelRot = mat3(uModel);
                vWorldPos = worldPos.xyz;
                vWorldNormal = normalize(modelRot * skinnedN);
                vWorldTangent = normalize(modelRot * skinnedT);
                vTangentSign = aTangent.w;
                vUv = aTexCoord;

                gl_Position = uVP * worldPos;
            }
        """

        private const val VELIKAN_FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vWorldNormal;
            in vec3 vWorldTangent;
            in float vTangentSign;
            in vec2 vUv;

            uniform sampler2D uAlbedoTex;
            uniform sampler2D uNormalMap;
            uniform mediump float uMetallic;
            uniform mediump float uRoughness;
            uniform mediump float uNormalStrength;
            uniform mediump float uFabricSheen;

            uniform vec3 uCameraPos;
            uniform mediump float uHitFlash;

            uniform mediump vec3 uSunDir;
            uniform mediump vec3 uSunColor;
            uniform mediump float uSunEnergy;
            uniform mediump vec3 uSkyAmbient;
            uniform mediump vec3 uGroundAmbient;
            uniform mediump vec3 uFogColor;
            uniform mediump float uFogDensity;
            uniform mediump float uExposure;
            uniform vec3 uFlashPos;
            uniform vec3 uFlashDir;
            uniform mediump float uFlashIntensity;
            uniform mediump float uWetness;

            uniform int uPointLightCount;
            uniform vec4 uPointLightPosRange[8];
            uniform mediump vec4 uPointLightColorEnergy[8];

            out mediump vec4 fragColor;

            const float INV_PI = 0.31830989;

            float distributionGGX(float NdotH, float a2) {
                float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
                return a2 / max(3.14159265 * denom * denom, 0.0002);
            }

            mediump vec3 fresnelSchlickFast(mediump float cosTheta, mediump vec3 F0) {
                mediump float t = clamp(1.0 - cosTheta, 0.0, 1.0);
                mediump float t2 = t * t;
                return F0 + (1.0 - F0) * (t2 * t2 * t);
            }

            mediump vec3 evaluatePbrLight(
                vec3 N, vec3 V, float NdotV, vec3 L,
                mediump vec3 radiance, mediump vec3 albedo,
                mediump float metallic, float a2, float kGeom, mediump vec3 F0
            ) {
                float NdotL = max(dot(N, L), 0.0);
                if (NdotL <= 0.001) return vec3(0.0);

                vec3 H = normalize(V + L);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);

                float NDF = distributionGGX(NdotH, a2);
                float gV = NdotV / max(NdotV * (1.0 - kGeom) + kGeom, 0.001);
                float gL = NdotL / max(NdotL * (1.0 - kGeom) + kGeom, 0.001);
                mediump vec3 F = fresnelSchlickFast(HdotV, F0);

                mediump vec3 specular = (NDF * gV * gL * F) / (4.0 * NdotV * NdotL + 0.001);
                mediump vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
                return (kD * albedo * INV_PI + specular) * radiance * NdotL;
            }

            mediump vec3 acesToneMap(mediump vec3 x) {
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            void main() {
                mediump vec3 baseRgb = texture(uAlbedoTex, vUv).rgb;

                vec3 N0 = normalize(vWorldNormal) * (gl_FrontFacing ? 1.0 : -1.0);
                vec3 T0 = normalize(vWorldTangent - N0 * dot(N0, vWorldTangent));
                vec3 B0 = cross(N0, T0) * vTangentSign;
                mat3 TBN = mat3(T0, B0, N0);

                vec3 mapN = texture(uNormalMap, vUv * 10.0).rgb * 2.0 - 1.0;
                mapN.xy *= uNormalStrength;
                vec3 N = normalize(TBN * normalize(mapN));

                mediump vec3 albedo = pow(max(baseRgb, vec3(0.002)), vec3(2.1)) * 1.12;
                mediump float luma = dot(baseRgb, vec3(0.299, 0.587, 0.114));

                // Subtle rain dampness on upward-facing shoulders, helmet & armor plates!
                mediump float rainMask = smoothstep(0.15, 0.85, N.y) * uWetness * 0.45;
                mediump float metallic = clamp(uMetallic + smoothstep(0.42, 0.85, luma) * 0.22 * uMetallic, 0.02, 0.92);
                mediump float roughness = clamp(uRoughness + (0.38 - luma) * 0.16 - rainMask * 0.24, 0.14, 0.90);

                vec3 toCam = uCameraPos - vWorldPos;
                float distToCam = length(toCam);
                vec3 V = toCam / max(distToCam, 0.001);
                float NdotV = max(dot(N, V), 0.001);
                mediump vec3 F0 = mix(vec3(0.045), albedo, metallic);

                float roughSq = roughness * roughness;
                float a2 = roughSq * roughSq;
                float rPlus = roughness + 1.0;
                float kGeom = (rPlus * rPlus) * 0.125;

                vec3 sunL = normalize(uSunDir);
                mediump vec3 Lo = evaluatePbrLight(
                    N, V, NdotV, sunL, uSunColor * uSunEnergy,
                    albedo, metallic, a2, kGeom, F0
                );

                // Rain-dampened ballistic clearcoat highlight on helmet & shoulder plates
                if (rainMask > 0.02) {
                    vec3 Hc = normalize(V + sunL);
                    Lo += uSunColor * pow(max(dot(N, Hc), 0.0), 64.0) * rainMask * uSunEnergy * 0.42;
                }

                for (int i = 0; i < 8; i++) {
                    if (i >= uPointLightCount) break;
                    vec4 lp = uPointLightPosRange[i];
                    vec3 toLight = lp.xyz - vWorldPos;
                    float distSq = dot(toLight, toLight);
                    float rangeSq = lp.w * lp.w;
                    if (distSq < rangeSq) {
                        float dist = sqrt(distSq);
                        vec3 L = toLight / max(dist, 0.001);
                        mediump float atten = clamp(1.0 - (dist / lp.w), 0.0, 1.0);
                        atten *= atten;
                        mediump vec4 lc = uPointLightColorEnergy[i];
                        Lo += evaluatePbrLight(
                            N, V, NdotV, L, lc.rgb * (lc.a * atten),
                            albedo, metallic, a2, kGeom, F0
                        );
                    }
                }

                mediump float hemi = N.y * 0.5 + 0.5;
                mediump vec3 ambient = mix(uGroundAmbient, uSkyAmbient, hemi) * albedo * 1.38;
                vec3 R = reflect(-V, N);
                mediump float skyRefl = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                ambient += (uSkyAmbient * 1.28 + uSunColor * 0.24) * mix(0.08, 0.78, (1.0 - roughness)) * skyRefl * F0;

                mediump float graz = clamp(1.0 - NdotV, 0.0, 1.0);
                mediump float rimFresnel = graz * graz * graz;
                ambient += (uSkyAmbient * 0.90 + uSunColor * 0.30) * rimFresnel * (0.16 + uFabricSheen * 0.95 + rainMask * 0.35) * (albedo + vec3(0.06));

                mediump vec3 emission = (uHitFlash > 0.02)
                    ? vec3(1.0, 0.24, 0.16) * (uHitFlash * 0.78)
                    : vec3(0.0);

                mediump vec3 color = ambient + Lo + emission;

                if (uFogDensity > 0.0001) {
                    float heightFactor = mix(1.0, 1.35, exp(-max(vWorldPos.y, 0.0) * 0.24));
                    float fogDist = max(distToCam - 10.0, 0.0) * uFogDensity * heightFactor;
                    mediump float fogFactor = 1.0 - exp(-fogDist * fogDist * 1.15 - fogDist * 0.42);
                    color = mix(color, uFogColor, clamp(fogFactor, 0.0, 0.86));
                }

                color = acesToneMap(color * uExposure);
                color = mix(color, color * vec3(0.96, 0.99, 1.02), 0.22);
                color = sqrt(clamp(color, 0.0, 1.0));

                fragColor = vec4(color, 1.0);
            }
        """

        /**
         * Full 3-Map glTF PBR Fragment Shader for the Auto-Rigged Zombie Soldier Horde:
         * Uses 100% lossless original Albedo + Tangent-Space Normal Map (1:1 UV) + MetallicRoughness!
         */
        private const val ZOMBIE_PBR_FRAGMENT_SHADER = """#version 300 es
            precision highp float;

            in vec3 vWorldPos;
            in vec3 vWorldNormal;
            in vec3 vWorldTangent;
            in float vTangentSign;
            in vec2 vUv;

            uniform sampler2D uAlbedoTex;
            uniform sampler2D uNormalMap;
            uniform sampler2D uMetalRoughTex;
            uniform mediump vec3 uTintColor;

            uniform vec3 uCameraPos;
            uniform mediump float uHitFlash;

            uniform mediump vec3 uSunDir;
            uniform mediump vec3 uSunColor;
            uniform mediump float uSunEnergy;
            uniform mediump vec3 uSkyAmbient;
            uniform mediump vec3 uGroundAmbient;
            uniform mediump vec3 uFogColor;
            uniform mediump float uFogDensity;
            uniform mediump float uExposure;
            uniform vec3 uFlashPos;
            uniform vec3 uFlashDir;
            uniform mediump float uFlashIntensity;
            uniform mediump float uWetness;

            uniform int uPointLightCount;
            uniform vec4 uPointLightPosRange[8];
            uniform mediump vec4 uPointLightColorEnergy[8];

            out mediump vec4 fragColor;

            const float INV_PI = 0.31830989;

            float distributionGGX(float NdotH, float a2) {
                float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
                return a2 / max(3.14159265 * denom * denom, 0.0002);
            }

            mediump vec3 fresnelSchlickFast(mediump float cosTheta, mediump vec3 F0) {
                mediump float t = clamp(1.0 - cosTheta, 0.0, 1.0);
                mediump float t2 = t * t;
                return F0 + (1.0 - F0) * (t2 * t2 * t);
            }

            mediump vec3 evaluatePbrLight(
                vec3 N, vec3 V, float NdotV, vec3 L,
                mediump vec3 radiance, mediump vec3 albedo,
                mediump float metallic, float a2, float kGeom, mediump vec3 F0
            ) {
                float NdotL = max(dot(N, L), 0.0);
                if (NdotL <= 0.001) return vec3(0.0);

                vec3 H = normalize(V + L);
                float NdotH = max(dot(N, H), 0.0);
                float HdotV = max(dot(H, V), 0.0);

                float NDF = distributionGGX(NdotH, a2);
                float gV = NdotV / max(NdotV * (1.0 - kGeom) + kGeom, 0.001);
                float gL = NdotL / max(NdotL * (1.0 - kGeom) + kGeom, 0.001);
                mediump vec3 F = fresnelSchlickFast(HdotV, F0);

                mediump vec3 specular = (NDF * gV * gL * F) / (4.0 * NdotV * NdotL + 0.001);
                mediump vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
                return (kD * albedo * INV_PI + specular) * radiance * NdotL;
            }

            mediump vec3 acesToneMap(mediump vec3 x) {
                return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
            }

            void main() {
                mediump vec3 baseRgb = texture(uAlbedoTex, vUv).rgb;
                mediump vec3 mrSample = texture(uMetalRoughTex, vUv).rgb;

                vec3 N0 = normalize(vWorldNormal);
                vec3 T0 = normalize(vWorldTangent - N0 * dot(N0, vWorldTangent));
                vec3 B0 = cross(N0, T0) * vTangentSign;
                mat3 TBN = mat3(T0, B0, N0);

                vec3 mapN = texture(uNormalMap, vUv).rgb * 2.0 - 1.0;
                vec3 N = normalize(TBN * normalize(mapN));

                mediump vec3 albedo = pow(max(baseRgb, vec3(0.002)), vec3(2.1)) * uTintColor * 1.15;
                mediump float rainMask = smoothstep(0.15, 0.85, N.y) * uWetness * 0.42;
                mediump float roughness = clamp(mrSample.g - rainMask * 0.22, 0.16, 0.92);
                mediump float metallic = clamp(mrSample.b, 0.02, 0.92);

                vec3 toCam = uCameraPos - vWorldPos;
                float distToCam = length(toCam);
                vec3 V = toCam / max(distToCam, 0.001);
                float NdotV = max(dot(N, V), 0.001);
                mediump vec3 F0 = mix(vec3(0.04), albedo, metallic);

                float roughSq = roughness * roughness;
                float a2 = roughSq * roughSq;
                float rPlus = roughness + 1.0;
                float kGeom = (rPlus * rPlus) * 0.125;

                mediump vec3 Lo = evaluatePbrLight(
                    N, V, NdotV, normalize(uSunDir), uSunColor * uSunEnergy,
                    albedo, metallic, a2, kGeom, F0
                );

                // Dynamic TLOU Tactical Flashlight Beam illuminating Zombies looming out of the fog!
                if (uFlashIntensity > 0.02) {
                    vec3 toFlash = uFlashPos - vWorldPos;
                    float fDistSq = dot(toFlash, toFlash);
                    if (fDistSq < 729.0) {
                        float fDist = sqrt(fDistSq);
                        vec3 fL = toFlash / max(fDist, 0.001);
                        float coneCos = dot(-fL, normalize(uFlashDir));
                        float spot = smoothstep(0.75, 0.94, coneCos);
                        if (spot > 0.002) {
                            float fAtten = clamp(1.0 - (fDist / 27.0), 0.0, 1.0);
                            fAtten *= fAtten;
                            mediump vec3 flashRad = vec3(1.0, 0.95, 0.84) * (uFlashIntensity * 3.8 * spot * fAtten);
                            Lo += evaluatePbrLight(N, V, NdotV, fL, flashRad, albedo, metallic, a2, kGeom, F0);
                        }
                    }
                }

                for (int i = 0; i < 8; i++) {
                    if (i >= uPointLightCount) break;
                    vec4 lp = uPointLightPosRange[i];
                    vec3 toLight = lp.xyz - vWorldPos;
                    float distSq = dot(toLight, toLight);
                    float rangeSq = lp.w * lp.w;
                    if (distSq < rangeSq) {
                        float dist = sqrt(distSq);
                        vec3 L = toLight / max(dist, 0.001);
                        mediump float atten = clamp(1.0 - (dist / lp.w), 0.0, 1.0);
                        atten *= atten;
                        mediump vec4 lc = uPointLightColorEnergy[i];
                        Lo += evaluatePbrLight(
                            N, V, NdotV, L, lc.rgb * (lc.a * atten),
                            albedo, metallic, a2, kGeom, F0
                        );
                    }
                }

                mediump float hemi = N.y * 0.5 + 0.5;
                mediump vec3 ambient = mix(uGroundAmbient, uSkyAmbient, hemi) * albedo * 1.32;
                vec3 R = reflect(-V, N);
                mediump float skyRefl = clamp(R.y * 0.5 + 0.5, 0.0, 1.0);
                ambient += uSkyAmbient * mix(0.06, 0.62, (1.0 - roughness)) * skyRefl * F0;

                mediump vec3 emission = (uHitFlash > 0.02)
                    ? vec3(1.0, 0.22, 0.14) * (uHitFlash * 0.82)
                    : vec3(0.0);

                mediump vec3 color = ambient + Lo + emission;

                if (uFogDensity > 0.0001) {
                    float heightFactor = mix(1.0, 1.35, exp(-max(vWorldPos.y, 0.0) * 0.24));
                    float fogDist = max(distToCam - 10.0, 0.0) * uFogDensity * heightFactor;
                    mediump float fogFactor = 1.0 - exp(-fogDist * fogDist * 1.15 - fogDist * 0.42);
                    color = mix(color, uFogColor, clamp(fogFactor, 0.0, 0.86));
                }

                color = acesToneMap(color * uExposure);
                color = mix(color, color * vec3(0.96, 0.99, 1.02), 0.22);
                color = sqrt(clamp(color, 0.0, 1.0));

                fragColor = vec4(color, 1.0);
            }
        """
    }
}
