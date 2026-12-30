package com.futo.platformplayer.downloads

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFmpegSession
import com.arthenica.ffmpegkit.ReturnCode
import com.futo.platformplayer.logging.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Remuxes a byte stream into [targetFile] with FFmpeg while the stream is being written.
 * The bytes go through a named pipe, so only the remuxed output is stored on disk.
 *
 * Usage: [start], any number of [write]s, then [finish]. Call [abort] if any of them fails.
 */
class FFmpegPipeRemuxer(private val context: Context, private val targetFile: File) {
    private val result = CompletableDeferred<Throwable?>()
    private val recentLogs = ArrayDeque<String>()
    private var pipePath: String? = null
    private var session: FFmpegSession? = null
    private var input: FileDescriptor? = null

    /** Starts FFmpeg and waits until it has opened the pipe for reading. */
    suspend fun start() {
        val pipe = FFmpegKitConfig.registerNewFFmpegPipe(context) ?: throw IOException("Failed to create FFmpeg pipe")
        pipePath = pipe

        val executor = Executors.newSingleThreadExecutor()
        session = FFmpegKit.executeWithArgumentsAsync(
            arrayOf("-y", "-i", pipe, "-c", "copy", targetFile.absolutePath),
            { completedSession ->
                executor.shutdown()
                result.complete(toError(completedSession))
            },
            { log ->
                Logger.v(TAG, log.message)
                addRecentLog(log.message.trim())
            },
            { },
            executor
        )

        // A blocking open would hang if FFmpeg exits without opening the pipe. A non-blocking open
        // fails with ENXIO until FFmpeg is reading.
        val deadline = System.currentTimeMillis() + OPEN_TIMEOUT_MS
        while (input == null) {
            try {
                input = Os.open(pipe, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK, 0)
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.ENXIO)
                    throw IOException("Failed to open FFmpeg pipe", e)
                if (result.isCompleted)
                    throw result.await() ?: IOException("FFmpeg exited before reading its input")
                if (System.currentTimeMillis() > deadline)
                    throw IOException("FFmpeg did not open its input")
                delay(20)
            }
        }
        deletePipe()
    }

    /** Passes bytes to FFmpeg, waiting while it is behind. */
    suspend fun write(bytes: ByteArray) {
        val fd = input ?: throw IllegalStateException("Remuxer is not running")
        var offset = 0
        while (offset < bytes.size) {
            try {
                offset += Os.write(fd, bytes, offset, bytes.size - offset)
            } catch (e: ErrnoException) {
                when (e.errno) {
                    OsConstants.EAGAIN -> {
                        currentCoroutineContext().ensureActive()
                        waitUntilWritable(fd)
                    }
                    OsConstants.EINTR -> {}
                    else -> {
                        // EPIPE means FFmpeg stopped reading, so report why it stopped
                        val ffmpegError = withTimeoutOrNull(EXIT_TIMEOUT_MS) { result.await() }
                        throw ffmpegError ?: IOException("Failed to write to FFmpeg", e)
                    }
                }
            }
        }
    }

    /** Signals the end of the input and waits for FFmpeg to finish [targetFile]. */
    suspend fun finish() {
        closeInput()
        result.await()?.let { throw it }
    }

    /** Stops FFmpeg and waits for it to exit, so that [targetFile] can be deleted. */
    suspend fun abort() = withContext(NonCancellable) {
        val runningSession = session
        if (runningSession != null && !result.isCompleted)
            FFmpegKit.cancel(runningSession.sessionId)
        closeInput()
        deletePipe()
        if (runningSession != null)
            withTimeoutOrNull(EXIT_TIMEOUT_MS) { result.await() }
    }

    private fun waitUntilWritable(fd: FileDescriptor) {
        val poll = StructPollfd().apply {
            this.fd = fd
            events = OsConstants.POLLOUT.toShort()
        }
        try {
            Os.poll(arrayOf(poll), POLL_TIMEOUT_MS)
        } catch (e: ErrnoException) {
            if (e.errno != OsConstants.EINTR)
                throw IOException("Failed to wait for FFmpeg", e)
        }
    }

    private fun closeInput() {
        val fd = input ?: return
        input = null
        try {
            Os.close(fd)
        } catch (e: ErrnoException) {
            Logger.w(TAG, "Failed to close FFmpeg pipe", e)
        }
    }

    private fun deletePipe() {
        pipePath?.let { FFmpegKitConfig.closeFFmpegPipe(it) }
        pipePath = null
    }

    private fun addRecentLog(message: String) = synchronized(recentLogs) {
        if (message.isNotEmpty())
            recentLogs.addLast(message)
        if (recentLogs.size > 3)
            recentLogs.removeFirst()
    }

    private fun toError(completedSession: FFmpegSession): Throwable? {
        val returnCode = completedSession.returnCode
        return when {
            ReturnCode.isSuccess(returnCode) -> null
            ReturnCode.isCancel(returnCode) -> IOException("Command cancelled")
            returnCode?.value == -OsConstants.ENOSPC -> IOException("Not enough space on device")
            else -> IOException("Command failed with state '${completedSession.state}' and return code $returnCode: " +
                    synchronized(recentLogs) { recentLogs.joinToString(" | ") })
        }
    }

    companion object {
        private const val TAG = "FFmpegPipeRemuxer"
        private const val OPEN_TIMEOUT_MS = 30_000L
        private const val EXIT_TIMEOUT_MS = 5_000L
        private const val POLL_TIMEOUT_MS = 1_000
    }
}
