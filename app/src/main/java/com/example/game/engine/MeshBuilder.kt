package com.example.game.engine

import android.opengl.GLES30
import com.example.game.world.CpuSectorBatch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GpuMesh(
    val vaoId: Int,
    private val vboId: Int,
    private val eboId: Int,
    val indexCount: Int
) {
    val triangleCount: Int get() = indexCount / 3

    fun bind() {
        GLES30.glBindVertexArray(vaoId)
    }

    fun drawBound() {
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_SHORT, 0)
    }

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

    companion object {
        fun unbind() {
            GLES30.glBindVertexArray(0)
        }
    }
}

/**
 * Baked static sector batch mesh on GPU using 32-bit unsigned indices and 13-float interleaved vertices:
 *   loc 0: position (vec3)
 *   loc 1: normal (vec3)
 *   loc 2: texCoord (vec2)
 *   loc 3: colorTint (vec3)
 *   loc 4: materialParams (vec2 = emissive, specularStrength)
 */
class GpuBatchedMesh(
    val vaoId: Int,
    private val vboId: Int,
    private val eboId: Int,
    val indexCount: Int,
    val estimatedGpuBytes: Long
) {
    val triangleCount: Int get() = indexCount / 3

    fun draw() {
        GLES30.glBindVertexArray(vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
    }

    fun delete() {
        GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(vboId), 0)
        GLES30.glDeleteBuffers(1, intArrayOf(eboId), 0)
    }
}

/**
 * Generates indexed GPU VAO/VBO/EBO meshes for dynamic props, architectural roofs, canopies,
 * animated coastal water surface grids, baked static sector batches, sky dome, and blit quad.
 */
object MeshBuilder {
    private const val STRIDE_BYTES = 8 * 4

    fun createUnitBox(): GpuMesh {
        val h = 0.5f
        val vertices = floatArrayOf(
            // Front (+Z)
            -h, -h,  h,  0f, 0f, 1f,  0f, 1f,
             h, -h,  h,  0f, 0f, 1f,  1f, 1f,
             h,  h,  h,  0f, 0f, 1f,  1f, 0f,
            -h,  h,  h,  0f, 0f, 1f,  0f, 0f,
            // Back (-Z)
             h, -h, -h,  0f, 0f, -1f, 0f, 1f,
            -h, -h, -h,  0f, 0f, -1f, 1f, 1f,
            -h,  h, -h,  0f, 0f, -1f, 1f, 0f,
             h,  h, -h,  0f, 0f, -1f, 0f, 0f,
            // Left (-X)
            -h, -h, -h, -1f, 0f, 0f,  0f, 1f,
            -h, -h,  h, -1f, 0f, 0f,  1f, 1f,
            -h,  h,  h, -1f, 0f, 0f,  1f, 0f,
            -h,  h, -h, -1f, 0f, 0f,  0f, 0f,
            // Right (+X)
             h, -h,  h,  1f, 0f, 0f,  0f, 1f,
             h, -h, -h,  1f, 0f, 0f,  1f, 1f,
             h,  h, -h,  1f, 0f, 0f,  1f, 0f,
             h,  h,  h,  1f, 0f, 0f,  0f, 0f,
            // Top (+Y)
            -h,  h,  h,  0f, 1f, 0f,  0f, 1f,
             h,  h,  h,  0f, 1f, 0f,  1f, 1f,
             h,  h, -h,  0f, 1f, 0f,  1f, 0f,
            -h,  h, -h,  0f, 1f, 0f,  0f, 0f,
            // Bottom (-Y)
            -h, -h, -h,  0f, -1f, 0f, 0f, 1f,
             h, -h, -h,  0f, -1f, 0f, 1f, 1f,
             h, -h,  h,  0f, -1f, 0f, 1f, 0f,
            -h, -h,  h,  0f, -1f, 0f, 0f, 0f
        )
        val indices = ShortArray(36)
        for (face in 0 until 6) {
            val v = (face * 4).toShort()
            val i = face * 6
            indices[i] = v
            indices[i + 1] = (v + 1).toShort()
            indices[i + 2] = (v + 2).toShort()
            indices[i + 3] = v
            indices[i + 4] = (v + 2).toShort()
            indices[i + 5] = (v + 3).toShort()
        }
        return uploadIndexedMesh(vertices, indices)
    }

    fun createUnitCylinder(segments: Int = 12): GpuMesh {
        val verts = mutableListOf<Float>()
        val inds = mutableListOf<Short>()
        val r = 0.5f
        val halfH = 0.5f

        for (i in 0..segments) {
            val u = i.toFloat() / segments
            val angle = (u * 2.0 * PI).toFloat()
            val nx = cos(angle)
            val nz = sin(angle)
            val x = nx * r
            val z = nz * r

            verts.addAll(listOf(x, -halfH, z, nx, 0f, nz, u, 1f))
            verts.addAll(listOf(x, halfH, z, nx, 0f, nz, u, 0f))
        }
        for (i in 0 until segments) {
            val b0 = (i * 2).toShort()
            val t0 = (i * 2 + 1).toShort()
            val b1 = (i * 2 + 2).toShort()
            val t1 = (i * 2 + 3).toShort()
            inds.addAll(listOf(b0, t0, t1, b0, t1, b1))
        }

        val topCenterIdx = (verts.size / 8).toShort()
        verts.addAll(listOf(0f, halfH, 0f, 0f, 1f, 0f, 0.5f, 0.5f))
        val topRingStart = (verts.size / 8)
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments * 2.0 * PI).toFloat()
            val nx = cos(angle)
            val nz = sin(angle)
            verts.addAll(listOf(nx * r, halfH, nz * r, 0f, 1f, 0f, nx * 0.5f + 0.5f, nz * 0.5f + 0.5f))
        }
        for (i in 0 until segments) {
            inds.addAll(listOf(topCenterIdx, (topRingStart + i + 1).toShort(), (topRingStart + i).toShort()))
        }

        return uploadIndexedMesh(verts.toFloatArray(), inds.toShortArray())
    }

    fun createUnitCone(segments: Int = 10): GpuMesh {
        val verts = mutableListOf<Float>()
        val inds = mutableListOf<Short>()
        val r = 0.5f
        val halfH = 0.5f

        val apexIdx = 0.toShort()
        verts.addAll(listOf(0f, halfH, 0f, 0f, 1f, 0f, 0.5f, 0f))

        for (i in 0..segments) {
            val u = i.toFloat() / segments
            val angle = (u * 2.0 * PI).toFloat()
            val cx = cos(angle)
            val cz = sin(angle)
            val nx = cx * 0.894f
            val ny = 0.447f
            val nz = cz * 0.894f
            verts.addAll(listOf(cx * r, -halfH, cz * r, nx, ny, nz, u, 1f))
        }
        for (i in 0 until segments) {
            inds.addAll(listOf(apexIdx, (1 + i + 1).toShort(), (1 + i).toShort()))
        }

        val baseCenter = (verts.size / 8).toShort()
        verts.addAll(listOf(0f, -halfH, 0f, 0f, -1f, 0f, 0.5f, 0.5f))
        val baseStart = verts.size / 8
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments * 2.0 * PI).toFloat()
            val cx = cos(angle)
            val cz = sin(angle)
            verts.addAll(listOf(cx * r, -halfH, cz * r, 0f, -1f, 0f, cx * 0.5f + 0.5f, cz * 0.5f + 0.5f))
        }
        for (i in 0 until segments) {
            inds.addAll(listOf(baseCenter, (baseStart + i).toShort(), (baseStart + i + 1).toShort()))
        }

        return uploadIndexedMesh(verts.toFloatArray(), inds.toShortArray())
    }

    fun createWedgeRoof(): GpuMesh {
        val h = 0.5f
        val sn = 0.7071f
        val v = floatArrayOf(
            -h, -h,  h,  0f, sn, sn,  0f, 1f,
             h, -h,  h,  0f, sn, sn,  1f, 1f,
             h,  h, 0f,  0f, sn, sn,  1f, 0f,
            -h,  h, 0f,  0f, sn, sn,  0f, 0f,
             h, -h, -h,  0f, sn, -sn, 0f, 1f,
            -h, -h, -h,  0f, sn, -sn, 1f, 1f,
            -h,  h, 0f,  0f, sn, -sn, 1f, 0f,
             h,  h, 0f,  0f, sn, -sn, 0f, 0f,
            -h, -h, -h, -1f, 0f, 0f,  0f, 1f,
            -h, -h,  h, -1f, 0f, 0f,  1f, 1f,
            -h,  h, 0f, -1f, 0f, 0f,  0.5f, 0f,
             h, -h,  h,  1f, 0f, 0f,  0f, 1f,
             h, -h, -h,  1f, 0f, 0f,  1f, 1f,
             h,  h, 0f,  1f, 0f, 0f,  0.5f, 0f
        )
        val idx = shortArrayOf(0, 1, 2, 0, 2, 3, 4, 5, 6, 4, 6, 7, 8, 9, 10, 11, 12, 13)
        return uploadIndexedMesh(v, idx)
    }

    fun createSphereCanopy(lonSegs: Int = 8, latSegs: Int = 5): GpuMesh {
        val verts = mutableListOf<Float>()
        val inds = mutableListOf<Short>()
        val r = 0.5f
        for (lat in 0..latSegs) {
            val theta = (PI * lat / latSegs).toFloat()
            val sinT = sin(theta)
            val cosT = cos(theta)
            for (lon in 0..lonSegs) {
                val phi = (2.0 * PI * lon / lonSegs).toFloat()
                val nx = sinT * cos(phi)
                val ny = cosT
                val nz = sinT * sin(phi)
                verts.addAll(listOf(nx * r, ny * r, nz * r, nx, ny, nz, lon.toFloat() / lonSegs, lat.toFloat() / latSegs))
            }
        }
        val ring = lonSegs + 1
        for (lat in 0 until latSegs) {
            for (lon in 0 until lonSegs) {
                val a = (lat * ring + lon).toShort()
                val b = (a + ring).toShort()
                inds.addAll(listOf(a, b, (a + 1).toShort(), (a + 1).toShort(), b, (b + 1).toShort()))
            }
        }
        return uploadIndexedMesh(verts.toFloatArray(), inds.toShortArray())
    }

    /**
     * Subdivided unit water grid in XZ [-0.5..+0.5] so the animated water vertex shader
     * can displace gentle ocean waves smoothly across the coastal bay and marina basin.
     */
    fun createWaterGrid(divs: Int = 24): GpuMesh {
        val verts = mutableListOf<Float>()
        val inds = mutableListOf<Short>()
        val row = divs + 1
        for (iz in 0..divs) {
            val tz = iz.toFloat() / divs
            val z = tz - 0.5f
            for (ix in 0..divs) {
                val tx = ix.toFloat() / divs
                val x = tx - 0.5f
                verts.addAll(listOf(x, 0f, z, 0f, 1f, 0f, tx, tz))
            }
        }
        for (iz in 0 until divs) {
            for (ix in 0 until divs) {
                val i00 = (iz * row + ix).toShort()
                val i10 = (i00 + 1).toShort()
                val i01 = (i00 + row).toShort()
                val i11 = (i01 + 1).toShort()
                inds.addAll(listOf(i00, i01, i10, i10, i01, i11))
            }
        }
        return uploadIndexedMesh(verts.toFloatArray(), inds.toShortArray())
    }

    /**
     * Uploads a pre-baked static sector batch (13 floats/vert, 32-bit indices) into a single GPU VAO/VBO/EBO.
     */
    fun uploadBatchedSectorMesh(batch: CpuSectorBatch): GpuBatchedMesh {
        val vao = IntArray(1)
        val vbo = IntArray(1)
        val ebo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ebo, 0)

        GLES30.glBindVertexArray(vao[0])

        val vbBytes = batch.vertices.size * 4
        val vb = ByteBuffer.allocateDirect(vbBytes).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(batch.vertices); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vbBytes, vb, GLES30.GL_STATIC_DRAW)

        val ibBytes = batch.indices.size * 4
        val ib = ByteBuffer.allocateDirect(ibBytes).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(batch.indices); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibBytes, ib, GLES30.GL_STATIC_DRAW)

        val stride = CpuSectorBatch.STRIDE_BYTES
        // loc 0: pos3
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        // loc 1: norm3
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 12)
        // loc 2: uv2
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 24)
        // loc 3: color3
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 3, GLES30.GL_FLOAT, false, stride, 32)
        // loc 4: material2 (emissive, specular)
        GLES30.glEnableVertexAttribArray(4)
        GLES30.glVertexAttribPointer(4, 2, GLES30.GL_FLOAT, false, stride, 44)

        GLES30.glBindVertexArray(0)
        return GpuBatchedMesh(vao[0], vbo[0], ebo[0], batch.indices.size, batch.estimatedGpuBytes)
    }

    fun createSkyCube(): GpuMesh {
        val s = 1f
        val positions = floatArrayOf(
            -s, -s,  s,  0f, 0f, 0f,  0f, 0f,
             s, -s,  s,  0f, 0f, 0f,  0f, 0f,
             s,  s,  s,  0f, 0f, 0f,  0f, 0f,
            -s,  s,  s,  0f, 0f, 0f,  0f, 0f,
            -s, -s, -s,  0f, 0f, 0f,  0f, 0f,
             s, -s, -s,  0f, 0f, 0f,  0f, 0f,
             s,  s, -s,  0f, 0f, 0f,  0f, 0f,
            -s,  s, -s,  0f, 0f, 0f,  0f, 0f
        )
        val indices = shortArrayOf(
            0, 2, 1, 0, 3, 2,
            5, 7, 4, 5, 6, 7,
            4, 3, 0, 4, 7, 3,
            1, 6, 5, 1, 2, 6,
            3, 6, 2, 3, 7, 6,
            4, 1, 5, 4, 0, 1
        )
        return uploadIndexedMesh(positions, indices)
    }

    fun createFullscreenQuad(): GpuMesh {
        val verts = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
             1f,  1f, 1f, 1f,
            -1f,  1f, 0f, 1f
        )
        val indices = shortArrayOf(0, 1, 2, 0, 2, 3)

        val vao = IntArray(1)
        val vbo = IntArray(1)
        val ebo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ebo, 0)

        GLES30.glBindVertexArray(vao[0])
        val vb = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(verts); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, verts.size * 4, vb, GLES30.GL_STATIC_DRAW)

        val ib = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(indices); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, ib, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)

        GLES30.glBindVertexArray(0)
        return GpuMesh(vao[0], vbo[0], ebo[0], indices.size)
    }

    private fun uploadIndexedMesh(vertices: FloatArray, indices: ShortArray): GpuMesh {
        val vao = IntArray(1)
        val vbo = IntArray(1)
        val ebo = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        GLES30.glGenBuffers(1, vbo, 0)
        GLES30.glGenBuffers(1, ebo, 0)

        GLES30.glBindVertexArray(vao[0])

        val vb = ByteBuffer.allocateDirect(vertices.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(vertices); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo[0])
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)

        val ib = ByteBuffer.allocateDirect(indices.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().apply {
            put(indices); position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ebo[0])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 2, ib, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, STRIDE_BYTES, 12)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, STRIDE_BYTES, 24)

        GLES30.glBindVertexArray(0)
        return GpuMesh(vao[0], vbo[0], ebo[0], indices.size)
    }
}
