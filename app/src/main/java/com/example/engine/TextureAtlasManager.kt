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
    private var maxAniso = 1f

    fun preloadAll() {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS) ?: ""
        if (extensions.contains("GL_EXT_texture_filter_anisotropic")) {
            val out = FloatArray(1)
            GLES30.glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, out, 0)
            maxAniso = out[0].coerceIn(1f, 8f)
        }

        loadTexture(TextureId.ROAD_HD, R.drawable.img_tex_road_hd_1796795940878)
        loadTexture(TextureId.OPERATOR_TACTICAL, R.drawable.img_tex_operator_tactical_1796795941775)
        loadTexture(TextureId.TACTICAL_GEAR, R.drawable.tex_tactical_boots_gloves_1796797188904)
        loadTexture(TextureId.WEAPON_GUNMETAL, R.drawable.img_tex_weapon_gunmetal_1796795941454)
        loadTexture(TextureId.ZOMBIE_INFECTED, R.drawable.img_tex_zombie_infected_1796794652515)
        loadTexture(TextureId.FORTRESS_METAL, R.drawable.img_tex_fortress_metal_1796794652507)
    }

    fun getTextureId(id: TextureId): Int = textures[id.ordinal]

    private fun loadTexture(id: TextureId, resId: Int) {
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
                GLES30.GL_REPEAT
            )
            GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D,
                GLES30.GL_TEXTURE_WRAP_T,
                GLES30.GL_REPEAT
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
    }

    companion object {
        private const val GL_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FE
        private const val GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT = 0x84FF
    }
}
