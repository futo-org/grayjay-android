package com.futo.platformplayer.engine.internal

import com.caoccao.javet.interop.V8Runtime
import com.caoccao.javet.interop.converters.JavetObjectConverter
import com.caoccao.javet.values.V8Value
import com.caoccao.javet.values.reference.V8ValueTypedArray


class V8Converter : JavetObjectConverter() {


    override fun <T> toObject(v8Value: V8Value, depth: Int): T? {
        // Javet 4.1.5 converts one-byte typed arrays by copying their entire buffer,
        // including bytes outside a subarray. HTTP bodies must contain only the view.
        if (v8Value is V8ValueTypedArray && v8Value.sizeInBytes == 1)
            return v8Value.copyViewBytes() as T
        return super.toObject(v8Value, depth)
    }

    override fun <T : V8Value?> toV8Value(v8Runtime: V8Runtime, obj: Any?, depth: Int): T? {
        if (obj == null)
            return null;

        val value: V8Value? = super.toV8Value(v8Runtime, obj, depth)
        if (value != null && !value.isUndefined) {
            return value as T;
        }
        if (obj is IV8Convertable) {
            return obj.toV8(v8Runtime) as T
        }
        return null;
    }
}

internal fun V8ValueTypedArray.copyViewBytes(): ByteArray {
    val bytes = ByteArray(byteLength)
    val offset = byteOffset
    buffer.use { backing ->
        backing.byteBuffer.duplicate().apply { position(offset) }.get(bytes)
    }
    return bytes
}
