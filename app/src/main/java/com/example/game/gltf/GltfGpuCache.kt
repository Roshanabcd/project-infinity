package com.example.game.gltf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GpuGltfPrimitive(
    val slotName: String,
    val materialIndex: Int,
    val vaoId: Int,
    private val vboId: Int,
    private val eboId: Int,
    val indexCount: Int
) {
    fun draw() {
        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
        GLES30.glBindVertexArray(0)
    }

    fun delete() {
        GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(eboId), 0)
    }
}

class GpuGltfModel(
    val asset: GltfAsset,
    val primitives: List<GpuGltfPrimitive>,
    val textureIds: IntArray
) {
    fun delete() {
        primitives.forEach { it.delete() }
        if (textureIds.isNotEmpty()) {
            GLES30.glDeleteTextures(textureIds.size, textureIds, 0)
        }
    }
}

/**
 * Shared OpenGL ES 3.0 GPU model & texture cache for glTF 2.0 assets (Phase 2.1-R1).
 *
 * Compact interleaved vertex layout (52 bytes/vertex — 19% leaner than float joints):
 *   loc 0: POSITION   (vec3,  GL_FLOAT)          offset  0 (12 bytes)
 *   loc 1: NORMAL     (vec3,  GL_FLOAT)          offset 12 (12 bytes)
 *   loc 2: TEXCOORD_0 (vec2,  GL_FLOAT)          offset 24 ( 8 bytes)
 *   loc 3: JOINTS_0   (uvec4, GL_UNSIGNED_BYTE)  offset 32 ( 4 bytes via glVertexAttribIPointer)
 *   loc 4: WEIGHTS_0  (vec4,  GL_FLOAT)          offset 36 (16 bytes)
 *
 * Embedded PNG textures are decoded with `inPremultiplied = false` and uploaded directly
 * as straight RGBA8 bytes so face-skin alpha masks (eyes/sclera/irises/eyebrows at alpha=0)
 * retain full crisp RGB colors without premultiplication darkening.
 */
class GltfGpuCache {
    private val models = linkedMapOf<String, GpuGltfModel>()
    val cachedModelCount: Int get() = models.size

    fun getOrUpload(asset: GltfAsset): GpuGltfModel {
        models[asset.sourceId]?.let { return it }

        val texIds = IntArray(asset.images.size)
        for (i in asset.images.indices) {
            val img = asset.images[i]
            texIds[i] = uploadStraightRgbaPng(img.encodedBytes)
        }

        val gpuPrims = asset.primitives.map { prim -> uploadPrimitive(prim) }

        val model = GpuGltfModel(asset, gpuPrims, texIds)
        models[asset.sourceId] = model
        return model
    }

    fun evict(sourceId: String) {
        models.remove(sourceId)?.delete()
    }

    fun releaseAll() {
        models.values.forEach { it.delete() }
        models.clear()
    }

    private fun uploadPrimitive(prim: GltfPrimitiveData): GpuGltfPrimitive {
        val vCount = prim.vertexCount
        val strideBytes = VERTEX_STRIDE_BYTES
        val vb = ByteBuffer.allocateDirect(vCount * strideBytes).order(ByteOrder.nativeOrder())

        for (i in 0 until vCount) {
            val p3 = i * 3
            val u2 = i * 2
            val j4 = i * 4
            // POSITION (12 bytes)
            vb.putFloat(prim.positions[p3])
            vb.putFloat(prim.positions[p3 + 1])
            vb.putFloat(prim.positions[p3 + 2])
            // NORMAL (12 bytes)
            vb.putFloat(prim.normals[p3])
            vb.putFloat(prim.normals[p3 + 1])
            vb.putFloat(prim.normals[p3 + 2])
            // TEXCOORD_0 (8 bytes)
            vb.putFloat(prim.texCoords[u2])
            vb.putFloat(prim.texCoords[u2 + 1])
            // JOINTS_0 (4 unsigned bytes — exact integer bone indices)
            vb.put((prim.jointIndices[j4] and 0xFF).toByte())
            vb.put((prim.jointIndices[j4 + 1] and 0xFF).toByte())
            vb.put((prim.jointIndices[j4 + 2] and 0xFF).toByte())
            vb.put((prim.jointIndices[j4 + 3] and 0xFF).toByte())
            // WEIGHTS_0 (16 bytes)
            vb.putFloat(prim.jointWeights[j4])
            vb.putFloat(prim.jointWeights[j4 + 1])
            vb.putFloat(prim.jointWeights[j4 + 2])
            vb.putFloat(prim.jointWeights[j4 + 3])
        }
        vb.position(0)

        val vao = IntArray(1)
        val vbo = IntArray(1)
        val ebo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ebo, 0)

        GLES30.glBindVertexArray(vao[0])

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vCount * strideBytes, vb, GLES30.GL_STATIC_DRAW)

        val ib = ByteBuffer.allocateDirect(prim.indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(prim.indices)
            position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, prim.indices.size * 2, ib, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, strideBytes, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, strideBytes, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, strideBytes, 24)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribIPointer(3, 4, GLES30.GL_UNSIGNED_BYTE, strideBytes, 32)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 4, GLES30.GL_FLOAT, false, strideBytes, 36)

        GLES30.glBindVertexArray(0)
        return GpuGltfPrimitive(prim.slotName, prim.materialIndex, vao[0], vbo[0], ebo[0], prim.indices.size)
    }

    /**
     * Uploads embedded PNG textures with straight (non-premultiplied) RGBA bytes.
     * Essential for face skin-tint masks where alpha == 0 encodes crisp untinted sclera, iris & eyebrows.
     */
    private fun uploadStraightRgbaPng(encodedBytes: ByteArray): Int {
        if (encodedBytes.isEmpty()) return 0
        val opts = BitmapFactory.Options().apply {
            inPremultiplied = false
            inScaled = false
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = BitmapFactory.decodeByteArray(encodedBytes, 0, encodedBytes.size, opts) ?: return 0
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        bmp.recycle()

        val rgba = ByteBuffer.allocateDirect(w * h * 4)
        for (i in pixels.indices) {
            val argb = pixels[i]
            rgba.put(((argb ushr 16) and 0xFF).toByte()) // R
            rgba.put(((argb ushr 8) and 0xFF).toByte())  // G
            rgba.put((argb and 0xFF).toByte())           // B
            rgba.put(((argb ushr 24) and 0xFF).toByte()) // A (un-premultiplied)
        }
        rgba.position(0)

        val texId = IntArray(1)
        GLES30.glGenTextures(1, texId, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId[0])
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_RGBA8,
            w,
            h,
            0,
            GLES30.GL_RGBA,
            GLES30.GL_UNSIGNED_BYTE,
            rgba
        )
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return texId[0]
    }

    companion object {
        const val VERTEX_STRIDE_BYTES = 52
    }
}
