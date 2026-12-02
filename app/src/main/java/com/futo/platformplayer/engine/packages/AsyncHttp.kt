package com.futo.platformplayer.engine.packages

import com.caoccao.javet.interop.V8Runtime
import com.caoccao.javet.utils.JavetResourceUtils
import com.caoccao.javet.values.V8Value
import com.caoccao.javet.values.reference.V8ValuePromise
import com.futo.platformplayer.engine.V8Plugin
import com.futo.platformplayer.logging.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Runs only managed HTTP work off-thread; all V8 conversion and settlement hold the plugin lock. */
internal class AsyncHttp(private val plugin: V8Plugin) {
    private var runtime: V8Runtime? = null
    private var scope: CoroutineScope? = null

    fun run(work: () -> Any?): V8ValuePromise {
        val currentRuntime = plugin._runtime
            ?: throw IllegalStateException("Plugin [${plugin.config.name}] runtime not available")
        // A stopped V8Plugin can be started again with the same package instances.
        if (runtime !== currentRuntime) {
            scope?.cancel()
            runtime = currentRuntime
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        }
        val currentScope = checkNotNull(scope)
        check(currentScope.isActive) { "Async HTTP package is stopped" }
        val resolver = currentRuntime.createV8ValuePromise()
        val promise = resolver.promise
        val job = currentScope.launch {
            val result = runCatching { work() }
            try {
                plugin.busy {
                    try {
                        if (!isActive || plugin.isStopped || plugin._runtime !== currentRuntime || currentRuntime.isClosed || resolver.isClosed)
                            return@busy
                        try {
                            val value = result.getOrThrow()
                            currentRuntime.toV8Value<Any?, V8Value>(value).use { resolver.resolve(it) }
                        } catch (ex: Throwable) {
                            val message = ex.message ?: ex.javaClass.simpleName
                            currentRuntime.getExecutor("new Error(${Json.encodeToString(message)})")
                                .execute<V8Value>().use { resolver.reject(it) }
                        }
                        currentRuntime.await()
                    } finally {
                        closeResolver(currentRuntime, resolver)
                    }
                }
            } catch (ex: Throwable) {
                Logger.e("AsyncHttp", "Failed to settle HTTP promise for [${plugin.config.name}]", ex)
            } finally {
                // Busy-lock recovery interrupts a holder that ran too long; the flag is stale once the lock is released.
                Thread.interrupted()
            }
        }
        // Only a job cancelled before its settle block finished still owns the resolver here.
        job.invokeOnCompletion { cause ->
            if (cause == null)
                return@invokeOnCompletion
            try {
                plugin.busy { closeResolver(currentRuntime, resolver) }
            } catch (ex: Throwable) {
                Logger.e("AsyncHttp", "Failed to release HTTP promise for [${plugin.config.name}]", ex)
            }
        }
        return promise
    }

    private fun closeResolver(runtime: V8Runtime, resolver: V8ValuePromise) {
        if (!runtime.isClosed && !resolver.isClosed)
            JavetResourceUtils.safeClose(resolver)
    }

    fun cleanup() {
        scope?.cancel()
    }
}
