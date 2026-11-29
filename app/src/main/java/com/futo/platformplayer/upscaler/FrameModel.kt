package com.futo.platformplayer.upscaler

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

internal object FrameModel {
    fun load(context: Context, model: UpscaleModel, width: Int, height: Int): ByteArray {
        val bytes = context.assets.open(model.asset).use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(digest == model.sha256) { "Upscaler model checksum mismatch" }
        return resize(bytes, model.tileSize, model.scale, width, height, model.restoreBeforeFsr)
    }

    fun resize(bytes: ByteArray, tile: Int, scale: Int, width: Int, height: Int, downsampled: Boolean = false): ByteArray {
        require(width > 0 && height > 0)
        if (downsampled) require(width % 8 == 0 && height % 8 == 0)
        val buffer = ByteBuffer.wrap(bytes.copyOf()).order(ByteOrder.LITTLE_ENDIAN)
        val root = buffer.getInt(0)
        fun field(table: Int, index: Int): Int {
            val vtable = table - buffer.getInt(table)
            val entry = 4 + index * 2
            if (entry >= (buffer.getShort(vtable).toInt() and 65535)) return 0
            val offset = buffer.getShort(vtable + entry).toInt() and 65535
            return if (offset == 0) 0 else table + offset
        }
        fun vector(table: Int, index: Int): Int {
            val pointer = field(table, index)
            return if (pointer == 0) 0 else pointer + buffer.getInt(pointer)
        }
        fun tables(table: Int, index: Int): List<Int> {
            val start = vector(table, index)
            if (start == 0) return emptyList()
            return List(buffer.getInt(start)) {
                val pointer = start + 4 + it * 4
                pointer + buffer.getInt(pointer)
            }
        }
        fun ints(start: Int): IntArray = if (start == 0) intArrayOf() else
            IntArray(buffer.getInt(start)) { buffer.getInt(start + 4 + it * 4) }
        fun writeInts(start: Int, values: IntArray) {
            check(start != 0 && buffer.getInt(start) == values.size) { "Unexpected model vector size" }
            values.forEachIndexed { index, value -> buffer.putInt(start + 4 + index * 4, value) }
        }
        val graph = tables(root, 2).single()
        val tensors = tables(graph, 0)
        val buffers = tables(root, 4)
        fun tensorBuffer(tensor: Int): Int {
            val pointer = field(tensor, 2)
            return buffers[if (pointer == 0) 0 else buffer.getInt(pointer)]
        }
        for (tensor in tensors) {
            val data = vector(tensorBuffer(tensor), 0)
            if (data != 0 && buffer.getInt(data) > 0) continue
            val shapeVector = vector(tensor, 0)
            val shape = ints(shapeVector)
            if (downsampled && shape.size == 4 && shape[0] == 1 && shape[1] == shape[2] && shape[1] in 1..tile) {
                val size = shape[1]
                if (size != 1) {
                    check(tile % size == 0)
                    shape[1] = height / (tile / size)
                    shape[2] = width / (tile / size)
                }
            } else if (shape.size == 4 && shape[0] == 1 && shape[1] == shape[2] && shape[1] in intArrayOf(tile, tile * scale)) {
                val multiplier = shape[1] / tile
                shape[1] = height * multiplier
                shape[2] = width * multiplier
            } else if (shape.size == 4 && shape[0] == tile) {
                shape[0] = height
                for (index in 1..2) if (shape[index] in intArrayOf(tile, tile * scale)) shape[index] = width * (shape[index] / tile)
            } else error("Unexpected upscaler activation shape")
            writeInts(shapeVector, shape)
            val signature = vector(tensor, 7)
            if (signature != 0) writeInts(signature, shape)
        }
        val codes = tables(root, 1)
        for (operation in tables(graph, 3)) {
            val opcodeField = field(operation, 0)
            val code = codes[if (opcodeField == 0) 0 else buffer.getInt(opcodeField)]
            val builtin = field(code, 3)
            val deprecated = field(code, 0)
            val value = maxOf(if (builtin != 0) buffer.getInt(builtin) else 0,
                if (deprecated != 0) buffer.get(deprecated).toInt() and 255 else 0)
            if (value != 22 && value != 23) continue
            val inputs = ints(vector(operation, 1))
            val outputs = ints(vector(operation, 2))
            val values = if (value == 23) intArrayOf(height * scale, width * scale) else ints(vector(tensors[outputs.single()], 0))
            val data = vector(tensorBuffer(tensors[inputs[1]]), 0)
            check(data != 0 && buffer.getInt(data) == values.size * 4)
            values.forEachIndexed { index, element -> buffer.putInt(data + 4 + index * 4, element) }
        }
        return buffer.array()
    }
}
