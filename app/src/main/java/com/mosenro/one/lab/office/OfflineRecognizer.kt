package com.mosenro.one.lab.office

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

internal const val SPEECH_RATE = 16_000
internal const val SPEECH_LIMIT_MS = 7_000L

internal interface OfflineDecoder : Closeable {
    /** One UTF-8 utterance when an endpoint is detected, null while listening. */
    fun accept(pcm: ByteArray, count: Int): String?
    fun finish(): String
}

/** Single use. The caller owns the foreground lifetime and posts callbacks to the UI. */
internal class OfflineRecognizer(private val context: Context) {
    private companion object {
        // A second window must not start a delayed recording after the first window releases it.
        val busy = AtomicBoolean()
    }

    @Volatile private var cancelled = false
    private var recorder: AudioRecord? = null

    fun start(
        open: (Context) -> OfflineDecoder,
        ready: () -> Unit,
        result: (String) -> Unit,
        error: (String) -> Unit,
    ) {
        if (!busy.compareAndSet(false, true)) {
            error("上一句仍在结束，请稍后再试。")
            return
        }
        thread(name = "AstraOfflineSpeech") {
            try {
                if (cancelled) return@thread
                val text = open(context).use { decoder ->
                    if (cancelled) return@thread
                    record(decoder, ready)
                }
                if (!cancelled) result(text)
            } catch (_: SecurityException) {
                error("麦克风未授权，可输入文字指令。")
            } catch (_: LinkageError) {
                error("本机无法加载离线识别组件，可输入文字指令。")
            } catch (_: Exception) {
                error("离线识别或麦克风暂不可用，可输入文字指令。")
            } finally {
                busy.set(false)
            }
        }
    }

    @Synchronized fun cancel() {
        cancelled = true
        closeInput()
    }

    @Synchronized fun closeInput() {
        val mic = recorder ?: return
        recorder = null
        runCatching { mic.stop() }
        mic.release()
    }

    private fun record(decoder: OfflineDecoder, ready: () -> Unit): String {
        val block = ByteArray(SPEECH_RATE / 5) // 100 ms, mono PCM16
        try {
            val channels = AudioFormat.CHANNEL_IN_MONO
            val format = AudioFormat.ENCODING_PCM_16BIT
            val minimum = AudioRecord.getMinBufferSize(SPEECH_RATE, channels, format)
            check(minimum > 0)
            synchronized(this) {
                if (cancelled) return ""
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED) throw SecurityException()
                val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SPEECH_RATE,
                    channels, format, maxOf(minimum, block.size * 4))
                recorder = mic
                check(mic.state == AudioRecord.STATE_INITIALIZED)
                mic.startRecording()
                check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            }
            val until = SystemClock.elapsedRealtime() + SPEECH_LIMIT_MS
            ready()
            while (!cancelled && SystemClock.elapsedRealtime() < until) {
                // Nonblocking reads let cancel() stop and release even during native decoding.
                val count = synchronized(this) {
                    recorder?.read(block, 0, block.size, AudioRecord.READ_NON_BLOCKING)
                } ?: break
                check(count >= 0)
                if (count == 0) {
                    SystemClock.sleep(20)
                } else {
                    decoder.accept(block, count)?.let { return it }
                }
            }
        } finally {
            closeInput()
            block.fill(0)
        }
        return if (cancelled) "" else decoder.finish()
    }
}
