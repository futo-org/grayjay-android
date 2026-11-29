package com.futo.platformplayer.upscaler

import android.content.Context
import android.opengl.GLES31.*

internal class ComputeProgram(context: Context, asset: String) : AutoCloseable {
    private val program = glCreateProgram()
    private val uniforms = HashMap<String, Int>()

    init {
        val shader = glCreateShader(GL_COMPUTE_SHADER)
        try {
            glShaderSource(shader, context.assets.open(asset).bufferedReader().use { it.readText() })
            glCompileShader(shader)
            val status = IntArray(1)
            glGetShaderiv(shader, GL_COMPILE_STATUS, status, 0)
            check(status[0] == GL_TRUE) { glGetShaderInfoLog(shader) }
            glAttachShader(program, shader)
            glLinkProgram(program)
            glGetProgramiv(program, GL_LINK_STATUS, status, 0)
            check(status[0] == GL_TRUE) { glGetProgramInfoLog(program) }
        } catch (error: Throwable) {
            glDeleteProgram(program)
            throw error
        } finally {
            glDeleteShader(shader)
        }
    }

    fun use() = glUseProgram(program)
    fun setInt(name: String, value: Int) = glUniform1i(location(name), value)
    fun setInts(name: String, x: Int, y: Int) = glUniform2i(location(name), x, y)

    fun dispatch(width: Int, height: Int) {
        glDispatchCompute((width + 7) / 8, (height + 7) / 8, 1)
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT or GL_SHADER_IMAGE_ACCESS_BARRIER_BIT or GL_TEXTURE_FETCH_BARRIER_BIT)
    }

    override fun close() = glDeleteProgram(program)

    private fun location(name: String) = uniforms.getOrPut(name) {
        glGetUniformLocation(program, name).also { check(it >= 0) { "Missing shader uniform: $name" } }
    }
}
