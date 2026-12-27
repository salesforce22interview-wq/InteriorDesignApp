package com.vk.interiornotes.util

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Offline voice memo recorder and player (.m4a in app storage, works with zero internet). */
class AudioMemo(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var player: MediaPlayer? = null

    val isRecording: Boolean get() = recorder != null
    val isPlaying: Boolean get() = player?.isPlaying == true

    fun startRecording(itemId: Long): File? {
        stopPlayback()
        stopRecording()
        val dir = File(context.filesDir, "audio").apply { mkdirs() }
        val file = File(dir, "memo_${itemId}_${System.currentTimeMillis()}.m4a")
        return runCatching {
            val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(file.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            recordingFile = file
            file
        }.onFailure {
            file.delete()
            stopRecording()
        }.getOrNull()
    }

    fun stopRecording(): File? {
        val file = recordingFile
        val r = recorder
        recorder = null
        recordingFile = null
        if (r != null) {
            runCatching { r.stop() }.onFailure { file?.delete() }
            runCatching { r.release() }
        }
        return file?.takeIf { it.exists() && it.length() > 0 }
    }

    fun play(path: String, onDone: () -> Unit) {
        stopPlayback()
        runCatching {
            val p = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener {
                    stopPlayback()
                    onDone()
                }
                prepare()
                start()
            }
            player = p
        }.onFailure {
            stopPlayback()
            onDone()
        }
    }

    fun stopPlayback() {
        player?.let { p ->
            runCatching { if (p.isPlaying) p.stop() }
            runCatching { p.release() }
        }
        player = null
    }

    fun release() {
        stopRecording()
        stopPlayback()
    }
}
