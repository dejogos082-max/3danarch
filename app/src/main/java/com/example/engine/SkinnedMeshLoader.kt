package com.example.engine

import android.content.Context
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Contiguous sub-mesh draw range inside a multi-material SKM2 skinned mesh (e.g. COD MW2 Velikan 56 textures).
 */
data class SkinnedSubMesh(
    val texIndex: Int,
    val indexOffsetBytes: Int,
    val indexCount: Int,
    val metallic: Float,
    val roughness: Float,
    val normalStrength: Float,
    val fabricSheen: Float
)

/**
 * Hardware VAO + Indexed EBO handle for a static 24-bone GPU-skinned mesh (.skm / .skm2).
 * Stores exact rest-pose bone positions read directly from the asset header so the
 * Skeleton3D / AnimationTree solver matches the sculpted geometry to the sub-millimeter.
 */
data class GpuSkinnedMesh(
    val vaoId: Int,
    val vboId: Int,
    val eboId: Int,
    val indexCount: Int,
    val boneCount: Int,
    val bindPositions: FloatArray, // length = boneCount * 3 (x, y, z)
    val subMeshes: List<SkinnedSubMesh> = emptyList()
)

/**
 * Loads pre-built binary SKM1 (single-zone) and SKM2 (multi-submesh zero-loss GLB, e.g. 141k-tri COD MW2 Velikan)
 * 24-bone GPU-skinned meshes from assets/models/ into OpenGL ES 3.0 Hardware VAOs:
 *   loc 0: aPosition    (vec3)
 *   loc 1: aNormal      (vec3)
 *   loc 2: aTangent     (vec4, w = bitangent handedness)
 *   loc 3: aTexCoord    (vec2)
 *   loc 4: aBoneIndices (vec4)
 *   loc 5: aBoneWeights (vec4)
 *   loc 6: aMatZone     (float, SKM1 only)
 */
class SkinnedMeshLoader(private val context: Context) {

    fun load(assetPath: String): GpuSkinnedMesh {
        val rawBytes = context.assets.open(assetPath).use { it.readBytes() }
        val buf = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)

        val m0 = buf.get().toInt().toChar()
        val m1 = buf.get().toInt().toChar()
        val m2 = buf.get().toInt().toChar()
        val m3 = buf.get().toInt().toChar()
        require(m0 == 'S' && m1 == 'K' && m2 == 'M' && (m3 == '1' || m3 == '2')) {
            "Invalid SKM header ($m0$m1$m2$m3) in $assetPath"
        }
        val isSkm2 = (m3 == '2')

        val boneCount = buf.int
        val vertexCount = buf.int
        val indexCount = buf.int
        val submeshCount = if (isSkm2) buf.int else 0

        val bindPositions = FloatArray(boneCount * 3)
        for (i in bindPositions.indices) {
            bindPositions[i] = buf.float
        }

        val subMeshes = ArrayList<SkinnedSubMesh>(submeshCount)
        if (isSkm2) {
            for (s in 0 until submeshCount) {
                val texIndex = buf.int
                val indexOffset = buf.int
                val subIndexCount = buf.int
                val metallic = buf.float
                val roughness = buf.float
                val normalStrength = buf.float
                val fabricSheen = buf.float
                subMeshes.add(
                    SkinnedSubMesh(
                        texIndex = texIndex,
                        indexOffsetBytes = indexOffset * 4,
                        indexCount = subIndexCount,
                        metallic = metallic,
                        roughness = roughness,
                        normalStrength = normalStrength,
                        fabricSheen = fabricSheen
                    )
                )
            }
        }

        val floatsPerVertex = if (isSkm2) SKM2_FLOATS_PER_VERTEX else SKM1_FLOATS_PER_VERTEX
        val vertexByteCount = vertexCount * floatsPerVertex * 4
        val indexByteCount = indexCount * 4

        val vStart = buf.position()
        val vDirect = ByteBuffer.allocateDirect(vertexByteCount).order(ByteOrder.nativeOrder())
        vDirect.put(rawBytes, vStart, vertexByteCount)
        vDirect.position(0)

        val iDirect = ByteBuffer.allocateDirect(indexByteCount).order(ByteOrder.nativeOrder())
        iDirect.put(rawBytes, vStart + vertexByteCount, indexByteCount)
        iDirect.position(0)

        val vaoArr = IntArray(1)
        val bufArr = IntArray(2)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(2, bufArr, 0)
        val vaoId = vaoArr[0]
        val vboId = bufArr[0]
        val eboId = bufArr[1]

        GLES30.glBindVertexArray(vaoId)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vboId)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertexByteCount, vDirect, GLES30.GL_STATIC_DRAW)

        val stride = floatsPerVertex * 4
        // loc 0: pos (3)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        // loc 1: normal (3)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        // loc 2: tangent (4)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 6 * 4)
        // loc 3: uv (2)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 2, GLES30.GL_FLOAT, false, stride, 10 * 4)
        // loc 4: boneIndices (4)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, stride, 12 * 4)
        // loc 5: boneWeights (4)
        GLES30.glEnableVertexAttribArray(5)
        GLES30.glVertexAttribPointer(5, 4, GLES30.GL_FLOAT, false, stride, 16 * 4)
        if (!isSkm2) {
            // loc 6: matZone (1)
            GLES30.glEnableVertexAttribArray(6)
            GLES30.glVertexAttribPointer(6, 1, GLES30.GL_FLOAT, false, stride, 20 * 4)
        }

        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, eboId)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indexByteCount, iDirect, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

        return GpuSkinnedMesh(
            vaoId = vaoId,
            vboId = vboId,
            eboId = eboId,
            indexCount = indexCount,
            boneCount = boneCount,
            bindPositions = bindPositions,
            subMeshes = subMeshes
        )
    }

    companion object {
        private const val SKM1_FLOATS_PER_VERTEX = 21 // 3+3+4+2+4+4+1
        private const val SKM2_FLOATS_PER_VERTEX = 20 // 3+3+4+2+4+4
    }
}
