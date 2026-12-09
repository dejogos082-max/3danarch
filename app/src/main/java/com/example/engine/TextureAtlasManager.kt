package com.example.engine

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.R

/**
 * Loads Nano Banana pre-generated photorealistic PBR textures into OpenGL ES 3.0 texture units
 * with trilinear mipmap filtering, cached anisotropic filtering, and O(1) ordinal lookup.
 */
class TextureAtlasManager(private val context: Context) {
    private val textures = IntArray(TextureId.entries.size)
    private var velikanTextures = IntArray(0)
    private val zombieSoldierTextures = IntArray(3)
    private val turretTextures = IntArray(2)
    private var maxAniso = 1f

    val zombieAlbedoTexId: Int get() = zombieSoldierTextures[0]
    val zombieNormalTexId: Int get() = zombieSoldierTextures[1]
    val zombieMetalRoughTexId: Int get() = zombieSoldierTextures[2]
    val turretAlbedoTexId: Int get() = turretTextures[0]
    val turretNormalTexId: Int get() = turretTextures[1]

    fun preloadAll() {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        if (extensions.contains("GL_EXT_texture_filter_anisotropic")) {
            val out = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, out, 0)
            maxAniso = out[0].coerceIn(1f, 8f)
        }

        loadTexture(TextureId.ROAD_HD, R.drawable.img_tlou_wet_asphalt_1796821373028)
        loadTexture(TextureId.ROAD_NORMAL, R.drawable.img_tlou_asphalt_normal_1796821374184)
        loadTexture(TextureId.TERRAIN_GRASS_ALBEDO, R.drawable.img_terrain_grass_albedo_1796842392720)
        loadTexture(TextureId.TERRAIN_GRASS_NORMAL, R.drawable.img_terrain_grass_normal_1796842393059)
        loadTexture(TextureId.TERRAIN_TRAIL_DIRT, R.drawable.img_terrain_trail_dirt_1796842394495)
        loadTexture(TextureId.FOLIAGE_GRASS_PINE, R.drawable.img_foliage_grass_pine_1796842394139)
        loadTexture(TextureId.OPERATOR_TACTICAL, R.drawable.img_tex_operator_tactical_1796795941775)
        loadTexture(TextureId.TACTICAL_GEAR, R.drawable.tex_tactical_boots_gloves_1796797188904)
        loadTexture(TextureId.WEAPON_GUNMETAL, R.drawable.img_tex_weapon_gunmetal_1796795941454)
        loadTexture(TextureId.ZOMBIE_INFECTED, R.drawable.img_tex_zombie_infected_1796794652515)
        loadTexture(TextureId.FORTRESS_METAL, R.drawable.img_tex_fortress_metal_1796794652507)
        loadTexture(TextureId.HERO_SKIN_BEARD, R.drawable.img_hero_survivor_skin_beard_1796798291758)
        loadTexture(TextureId.HERO_JACKET_CANVAS, R.drawable.img_hero_survivor_jacket_canvas_1796798291754)
        loadTexture(TextureId.HERO_MICRO_NORMAL, R.drawable.img_hero_fabric_micro_normal_1796798292794)
        loadTexture(
            id = TextureId.SKY_DOME,
            resId = R.drawable.img_tlou_valley_sky_1796842395064,
            wrapS = GLES30.GL_REPEAT,
            wrapT = GLES30.GL_CLAMP_TO_EDGE
        )
        loadTexture(
            id = TextureId.BLOOD_DECAL,
            resId = R.drawable.img_blood_splatter_wet_1796800102907,
            wrapS = GLES30.GL_CLAMP_TO_EDGE,
            wrapT = GLES30.GL_CLAMP_TO_EDGE
        )
        loadTexture(
            id = TextureId.VELIKAN_BALLISTIC_NORMAL,
            resId = R.drawable.img_velikan_ballistic_normal_1796803737436
        )
        loadTexture(
            id = TextureId.TURRET_PBR_DETAIL,
            resId = R.drawable.img_turret_pbr_detail_1796815502231
        )
    }

    /**
     * Loads all 56 original lossless full-resolution COD MW2 Velikan textures from assets/velikan/
     * with trilinear mipmaps and 8x anisotropic filtering, recycling each Bitmap immediately after upload.
     */
    fun preloadVelikanTextures(count: Int = 56) {
        if (velikanTextures.isNotEmpty()) {
            GLES30.glDeleteTextures(velikanTextures.size, velikanTextures, 0)
        }
        val handles = IntArray(count)
        GLES30.glGenTextures(count, handles, 0)
        val opts = BitmapFactory.Options().apply {
            inScaled = false
        }
        for (i in 0 until count) {
            val texId = handles[i]
            val assetName = if (i < 10) "velikan/tex_0$i.jpg" else "velikan/tex_$i.jpg"
            val bitmap = try {
                context.assets.open(assetName).use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D,
                    GLES30.GL_TEXTURE_MIN_FILTER,
                    GLES30.GL_LINEAR_MIPMAP_LINEAR
                )
                GLES30.glTexParameteri(
                    GLES30.GL_TEXTURE_2D,
                    GLES30.GL_TEXTURE_MAG_FILTER,
                    GLES30.GL_LINEAR
                )
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                if (maxAniso > 1.01f) {
                    GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAniso)
                }
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                bitmap.recycle()
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        velikanTextures = handles
    }

    /**
     * Loads all 3 lossless original PBR maps from zombie_soldier_01.glb:
     *   [0] albedo.jpg (BaseColor)
     *   [1] normal.jpg (Tangent-Space Normal Map)
     *   [2] metal_rough.png (glTF Green=Roughness, Blue=Metallic)
     */
    fun preloadZombieSoldierTextures() {
        val paths = arrayOf(
            "zombie_soldier/albedo.jpg",
            "zombie_soldier/normal.jpg",
            "zombie_soldier/metal_rough.png"
        )
        GLES30.glGenTextures(3, zombieSoldierTextures, 0)
        val opts = BitmapFactory.Options().apply { inScaled = false }
        for (i in 0 until 3) {
            val texId = zombieSoldierTextures[i]
            val bitmap = try {
                context.assets.open(paths[i]).use { BitmapFactory.decodeStream(it, null, opts) }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                if (maxAniso > 1.01f) {
                    GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAniso)
                }
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                bitmap.recycle()
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    /**
     * Loads the 2 original lossless PNG maps extracted from torreta.glb:
     *   [0] torreta/albedo.png (BaseColor)
     *   [1] torreta/normal.png (Tangent-Space Normal Map)
     */
    fun preloadTurretTextures() {
        val paths = arrayOf("torreta/albedo.png", "torreta/normal.png")
        GLES30.glGenTextures(2, turretTextures, 0)
        val opts = BitmapFactory.Options().apply { inScaled = false }
        for (i in 0 until 2) {
            val texId = turretTextures[i]
            val bitmap = try {
                context.assets.open(paths[i]).use { BitmapFactory.decodeStream(it, null, opts) }
            } catch (_: Exception) {
                null
            }
            if (bitmap != null) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
                if (maxAniso > 1.01f) {
                    GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAniso)
                }
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
                GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
                bitmap.recycle()
            }
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    }

    fun getVelikanTextureId(index: Int): Int {
        if (velikanTextures.isEmpty()) return textures[TextureId.OPERATOR_TACTICAL.ordinal]
        return velikanTextures[index.coerceIn(0, velikanTextures.lastIndex)]
    }

    fun getTextureId(id: TextureId): Int = textures[id.ordinal]

    private fun loadTexture(
        id: TextureId,
        resId: Int,
        wrapS: Int = GLES30.GL_REPEAT,
        wrapT: Int = GLES30.GL_REPEAT
    ) {
        val handle = IntArray(1)
        GLES30.glGenTextures(1, handle, 0)
        val texId = handle[0]

        val opts = BitmapFactory.Options().apply {
            inScaled = false
        }
        val bitmap = BitmapFactory.decodeResource(context.resources, resId, opts)
        if (bitmap != null) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_MIN_FILTER,
                GLES30.GL_LINEAR_MIPMAP_LINEAR
            )
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_MAG_FILTER,
                GLES30.GL_LINEAR
            )
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_WRAP_S,
                wrapS
            )
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_WRAP_T,
                wrapT
            )
            if (maxAniso > 1.01f) {
                GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, maxAniso)
            }

            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            bitmap.recycle()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        }
        textures[id.ordinal] = texId
    }

    fun release() {
        GLES30.glDeleteTextures(textures.size, textures, 0)
        textures.fill(0)
        if (velikanTextures.isNotEmpty()) {
            GLES30.glDeleteTextures(velikanTextures.size, velikanTextures, 0)
            velikanTextures = IntArray(0)
        }
        GLES30.glDeleteTextures(zombieSoldierTextures.size, zombieSoldierTextures, 0)
        zombieSoldierTextures.fill(0)
        GLES30.glDeleteTextures(turretTextures.size, turretTextures, 0)
        turretTextures.fill(0)
    }

    companion object {
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF
    }
}
