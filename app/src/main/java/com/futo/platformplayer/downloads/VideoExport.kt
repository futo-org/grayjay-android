package com.futo.platformplayer.downloads

import android.content.Context
import android.graphics.Bitmap
import androidx.documentfile.provider.DocumentFile
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.LogCallback
import com.arthenica.ffmpegkit.ReturnCode
import com.arthenica.ffmpegkit.StatisticsCallback
import com.bumptech.glide.Glide
import com.futo.platformplayer.api.media.models.streams.sources.LocalAudioSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalSubtitleSource
import com.futo.platformplayer.api.media.models.streams.sources.LocalVideoSource
import com.futo.platformplayer.helpers.FileHelper.Companion.sanitizeFileName
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.StateApp
import com.futo.platformplayer.toHumanBitrate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

@kotlinx.serialization.Serializable
class VideoExport {
    var videoLocal: VideoLocal;
    var videoSource: LocalVideoSource?;
    var audioSource: LocalAudioSource?;
    var subtitleSource: LocalSubtitleSource?;

    var audioOnly: Boolean = false

    constructor(videoLocal: VideoLocal, videoSource: LocalVideoSource?, audioSource: LocalAudioSource?, subtitleSource: LocalSubtitleSource?) {
        this.videoLocal = videoLocal;
        this.videoSource = videoSource;
        this.audioSource = audioSource;
        this.subtitleSource = subtitleSource;
    }

    fun getFileName(baseName: String = videoLocal.name): String {
        val safeName = baseName.sanitizeFileName(true).ifBlank { "video" }
        val extension = when {
            audioOnly -> "m4a"
            listOfNotNull(videoSource, audioSource, subtitleSource).size > 1 -> "mp4"
            videoSource != null -> VideoDownload.videoContainerToExtension(videoSource!!.container)
            audioSource != null -> VideoDownload.audioContainerToExtension(audioSource!!.container)
            else -> throw IllegalStateException("No audio or video source to export")
        }
        return "$safeName.$extension"
    }

    suspend fun export(
        context: Context,
        onProgress: ((Double) -> Unit)? = null,
        documentRoot: DocumentFile? = null,
        baseName: String = videoLocal.name
    ): DocumentFile = coroutineScope {
        val v = videoSource
        val a = audioSource
        val s = subtitleSource
        val root = documentRoot ?: StateApp.instance.getExternalDownloadDirectory(context)
            ?: throw IOException("External download directory is not set")
        var temporaryFile: File? = null
        var outputFile: DocumentFile? = null
        try {
            val sourcePath: String
            val mimeType: String
            if (audioOnly) {
                val input = a?.absoluteFilePath ?: v?.absoluteFilePath
                    ?: throw IOException("No audio or video source to export")
                val temp = createAudioTemporaryFile(context)
                temporaryFile = temp
                exportAudio(context, input, temp, onProgress)
                sourcePath = temp.absolutePath
                mimeType = "audio/mp4"
            } else if (listOfNotNull(v, a, s).size > 1) {
                val temp = File.createTempFile("video-export-", ".mp4", context.cacheDir)
                temporaryFile = temp
                combine(a?.absoluteFilePath, v?.absoluteFilePath, s?.absoluteFilePath, temp.absolutePath,
                    videoLocal.duration.toDouble(), onProgress)
                sourcePath = temp.absolutePath
                mimeType = "video/mp4"
            } else if (v != null) {
                sourcePath = v.absoluteFilePath
                mimeType = if (v.container == "application/vnd.apple.mpegurl") "video/mp4" else v.container
            } else if (a != null) {
                sourcePath = a.absoluteFilePath
                mimeType = if (a.container == "application/vnd.apple.mpegurl") "audio/mp4" else a.container
            } else {
                throw IOException("No audio or video source to export")
            }
            currentCoroutineContext().ensureActive()
            val file = root.createFile(mimeType, getFileName(baseName))
                ?: throw IOException("Failed to create export file")
            outputFile = file
            val stream = context.contentResolver.openOutputStream(file.uri, "wt")
                ?: throw IOException("Failed to open export file")
            stream.use { copy(sourcePath, it, onProgress = onProgress) }
            file
        } catch (error: Throwable) {
            outputFile?.delete()
            throw error
        } finally {
            temporaryFile?.delete()
        }
    }

    private suspend fun exportAudio(context: Context, input: String, output: File, onProgress: ((Double) -> Unit)?) = withContext(Dispatchers.IO) {
        var artwork: File? = null
        suspend fun convert(cover: File?) {
            val streams = if (cover != null)
                " -i ${ffmpegArg(cover.absolutePath)} -map 0:a:0 -map 1:v:0 -c:v copy -disposition:v:0 attached_pic"
            else " -map 0:a:0 -vn"
            // The bundled FFmpeg has an AAC encoder, but no MP3 encoder.
            val command = "-y -i ${ffmpegArg(input)}$streams -c:a aac -b:a 192k" +
                " -metadata title=${ffmpegArg(videoLocal.name)}" +
                " -metadata artist=${ffmpegArg(videoLocal.author.name)}" +
                " ${ffmpegArg(output.absolutePath)}"
            executeFfmpeg(command, videoLocal.duration.toDouble(), onProgress)
        }
        try {
            try {
                videoLocal.thumbnails.getHQThumbnail()?.let { url ->
                    val glide = Glide.with(context.applicationContext)
                    val request = glide.asBitmap().load(url).disallowHardwareConfig()
                        .fitCenter().submit(1024, 1024)
                    try {
                        val bitmap = runInterruptible { request.get(10, TimeUnit.SECONDS) }
                        val file = File.createTempFile("playlist-audio-", ".jpg", context.cacheDir)
                        artwork = file
                        file.outputStream().use {
                            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it))
                                throw IOException("Could not prepare export artwork")
                        }
                    } finally {
                        glide.clear(request)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.w(TAG, "Could not load export artwork; exporting audio without it", error)
                artwork?.delete()
                artwork = null
            }
            if (artwork != null) {
                try {
                    convert(artwork)
                    return@withContext
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Logger.w(TAG, "Could not embed export artwork; retrying audio without it", error)
                }
            }
            convert(null)
        } finally {
            artwork?.delete()
        }
    }

    private fun ffmpegArg(value: String): String {
        return "\"" + value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"") + "\""
    }


    private fun resumeSuccessSafely(continuation: CancellableContinuation<Unit>) {
        if (!continuation.isActive) return
        try {
            continuation.resumeWith(Result.success(Unit))
        } catch (_: IllegalStateException) {
        }
    }

    private fun resumeFailureSafely(continuation: CancellableContinuation<Unit>, throwable: Throwable) {
        if (!continuation.isActive) return
        try {
            continuation.resumeWithException(throwable)
        } catch (_: IllegalStateException) {
        }
    }

    private suspend fun combine(inputPathAudio: String?, inputPathVideo: String?, inputPathSubtitles: String?, outputPath: String, duration: Double, onProgress: ((Double) -> Unit)? = null) = withContext(Dispatchers.IO) {
        val cmdBuilder = StringBuilder("-y")
        var counter = 0

        if (inputPathVideo != null) {
            cmdBuilder.append(" -i ${ffmpegArg(inputPathVideo)}")
        }
        if (inputPathAudio != null) {
            cmdBuilder.append(" -i ${ffmpegArg(inputPathAudio)}")
        }
        if (inputPathSubtitles != null) {
            val subtitleExtension = File(inputPathSubtitles).extension.lowercase()
            when (subtitleExtension) {
                "srt", "vtt" -> {}
                else -> throw Exception("Unsupported subtitle format: $subtitleExtension")
            }

            cmdBuilder.append(" -i ${ffmpegArg(inputPathSubtitles)}")
        }

        if (inputPathVideo != null) {
            cmdBuilder.append(" -map ${counter++}:v")
        }
        if (inputPathAudio != null) {
            cmdBuilder.append(" -map ${counter++}:a")
        }

        if (inputPathSubtitles != null) {
            cmdBuilder.append(" -map ${counter++}")
            cmdBuilder.append(" -c:s mov_text")
        }

        if (inputPathVideo != null) {
            cmdBuilder.append(" -c:v copy")
        }
        if (inputPathAudio != null) {
            cmdBuilder.append(" -c:a copy")
        }

        cmdBuilder.append(" ${ffmpegArg(outputPath)}")

        executeFfmpeg(cmdBuilder.toString(), duration, onProgress)
    }

    private suspend fun executeFfmpeg(cmd: String, duration: Double, onProgress: ((Double) -> Unit)?) = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine<Unit> { continuation ->
            Logger.i(TAG, "Starting media export conversion")

            val statisticsCallback = StatisticsCallback { statistics ->
                val time = statistics.time.toDouble() / 1000.0
                val progressPercentage = if (duration > 0.0) {
                    (time / duration).coerceIn(0.0, 1.0)
                } else {
                    0.0
                }

                onProgress?.let { callback ->
                    StateApp.instance.scopeOrNull?.launch(Dispatchers.Main) {
                        callback(progressPercentage)
                    }
                }
            }

            val executorService = Executors.newSingleThreadExecutor()
            val session = FFmpegKit.executeAsync(cmd,
                { session ->
                    try {
                        if (ReturnCode.isSuccess(session.returnCode)) {
                            resumeSuccessSafely(continuation)
                        } else {
                            val errorMessage = if (ReturnCode.isCancel(session.returnCode)) {
                                "Command cancelled"
                            } else {
                                "Command failed with state '${session.state}' and return code ${session.returnCode}, stack trace ${session.failStackTrace}"
                            }
                            resumeFailureSafely(continuation, RuntimeException(errorMessage))

                        }
                    } finally {
                        executorService.shutdown()
                    }
                },
                LogCallback { Logger.v(TAG, it.message) },
                statisticsCallback,
                executorService
            )

            continuation.invokeOnCancellation {
                session.cancel()
                executorService.shutdown()
            }
        }
    }

    private suspend fun copy(fromPath: String, outputStream: OutputStream, bufferSize: Int = 8192, onProgress: ((Double) -> Unit)? = null) {
        withContext(Dispatchers.IO) {
            var inputStream: FileInputStream? = null

            try {
                val srcFile = File(fromPath)
                if (!srcFile.exists()) {
                    throw IOException("Source file not found.")
                }

                inputStream = FileInputStream(srcFile)

                val buffer = ByteArray(bufferSize)
                val totalBytes = srcFile.length()
                var bytesCopied: Long = 0
                var lastProgressTime = 0L

                if (totalBytes == 0L) {
                    onProgress?.let {
                        withContext(Dispatchers.Main) {
                            it(1.0)
                        }
                    }
                    return@withContext
                }

                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    currentCoroutineContext().ensureActive()
                    outputStream.write(buffer, 0, bytesRead)
                    bytesCopied += bytesRead.toLong()

                    val now = System.currentTimeMillis()
                    if (onProgress != null && (now - lastProgressTime >= 100 || bytesCopied == totalBytes)) {
                        lastProgressTime = now
                        val progress = (bytesCopied / totalBytes.toDouble()).coerceIn(0.0, 1.0)
                        withContext(Dispatchers.Main) {
                            onProgress(progress)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Error occurred while copying file: ${e.message}", e)
            } finally {
                inputStream?.close()
            }
        }
    }

    fun getExportInfo() : String {
        val tokens = ArrayList<String>();
        val v = videoSource;
        if (v != null) {
            tokens.add("${v.width}x${v.height} (${v.container})");
        }

        val a = audioSource;
        if (a != null) {
            tokens.add(a.bitrate.toHumanBitrate());
        }

        return tokens.joinToString(" • ");
    }

    enum class State {
        QUEUED,
        EXPORTING,
        COMPLETED,
        ERROR;

        override fun toString(): String {
            val lowercase = super.toString().lowercase();
            if(lowercase.length == 0)
                return lowercase;
            return lowercase[0].uppercase() + lowercase.substring(1);
        }
    }

    companion object {
        private val audioTemporaryFileLock = Any()
        private var audioCacheCleaned = false
        private const val TAG = "VideoExport"

        private fun createAudioTemporaryFile(context: Context): File = synchronized(audioTemporaryFileLock) {
            // A killed process cannot run finally; remove its abandoned conversions once per process.
            if (!audioCacheCleaned) {
                context.cacheDir.listFiles { file ->
                    file.isFile && file.name.startsWith("playlist-audio-") && file.extension in setOf("m4a", "jpg")
                }?.forEach { it.delete() }
                audioCacheCleaned = true
            }
            File.createTempFile("playlist-audio-", ".m4a", context.cacheDir)
        }
    }
}
