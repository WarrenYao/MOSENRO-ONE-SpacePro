package com.mosenro.one.lab.office

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One foreground utterance at a time. No cloud fallback, wake word, logs or saved transcripts. */
internal class LocalSpeech(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var embedded: OfflineRecognizer? = null
    private var systemChineseMissing = false
    private var speaker: TextToSpeech? = null
    private var generation = 0
    var listening by mutableStateOf(false)
        private set
    var canFinish by mutableStateOf(false)
        private set
    var speaking by mutableStateOf(false)
        private set
    var notice by mutableStateOf("")
        private set

    fun stop(message: String = "") {
        generation++
        main.removeCallbacksAndMessages(null)
        embedded?.cancel()
        embedded = null
        val previous = recognizer
        recognizer = null
        runCatching { previous?.cancel() }
        runCatching { previous?.destroy() }
        val output = speaker
        speaker = null
        runCatching { output?.stop() }
        runCatching { output?.shutdown() }
        canFinish = false
        listening = false
        speaking = false
        notice = message
    }

    fun finish() {
        if (!listening || !canFinish) return
        canFinish = false
        notice = "正在本机识别…"
        try {
            embedded?.closeInput()
            recognizer?.stopListening()
        } catch (_: RuntimeException) {
            stop("本次识别没有完成，请重试或输入文字。")
        }
    }

    fun listen(requestPermission: (() -> Unit)?, onRecognized: (String) -> Unit) {
        stop()
        val available = !systemChineseMissing && runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }
            .getOrDefault(false)
        val openDecoder = offlineDecoderFactory
        if (!available && openDecoder == null) {
            notice = "设备未提供离线识别，可输入文字指令。"
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            notice = "麦克风未授权，可输入文字指令。"
            requestPermission?.let {
                runCatching(it).onFailure { notice = "无法请求麦克风权限，请检查系统设置。" }
            }
            return
        }
        val session = generation
        listening = true
        fun recognized(text: String?) {
            if (session != generation) return
            if (text.isNullOrBlank()) stop("没有识别到指令，请重试或输入文字。")
            else {
                stop("已识别，请核对指令。")
                onRecognized(text)
            }
        }
        fun missingSystem() {
            systemChineseMissing = true
            stop(if (openDecoder != null) "系统中文识别不可用，再点「开始说话」使用内置离线识别。"
                else "设备缺少本地中文识别，可输入文字指令。")
        }
        main.postDelayed({
            if (session == generation) stop("本次识别超时，请重试或输入文字。")
        }, 15_000)
        if (!available && openDecoder != null) {
            notice = "正在准备离线中文识别，请稍候…"
            val input = OfflineRecognizer(context)
            embedded = input
            input.start(openDecoder,
                ready = { main.post {
                    if (session == generation) {
                        canFinish = true
                        notice = "正在离线收音，请说一句指令…"
                        main.postDelayed({ if (session == generation) finish() }, SPEECH_LIMIT_MS)
                    }
                } },
                result = { text -> main.post { recognized(text) } },
                error = { message -> main.post { if (session == generation) stop(message) } },
            )
            return
        }
        notice = "正在启动本机识别…"
        try {
            val input = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer = input
            input.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (session == generation) {
                        canFinish = true
                        notice = "请说一句指令…"
                    }
                }
                override fun onBeginningOfSpeech() {
                    if (session == generation) notice = "正在收音…"
                }
                override fun onEndOfSpeech() {
                    if (session == generation) {
                        canFinish = false
                        notice = "正在本机识别…"
                    }
                }
                override fun onResults(results: Bundle?) {
                    if (session != generation) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()?.trim()
                    recognized(text)
                }
                override fun onError(error: Int) {
                    if (session != generation) return
                    stop(when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "麦克风未授权，可输入文字指令。"
                        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> return missingSystem()
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                        SpeechRecognizer.ERROR_NO_MATCH -> "没有听清，请重试或输入文字。"
                        SpeechRecognizer.ERROR_AUDIO -> "麦克风不可用，请检查设备设置。"
                        else -> "本机语音识别暂不可用（$error），可输入文字指令。"
                    })
                }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            input.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            })
        } catch (_: RuntimeException) {
            missingSystem()
        }
    }

    /** Speak sanitized showcase text locally via on-device Chinese TTS (zero network dependency). */
    fun speakShowcase(text: String) {
        val clean = text.trim().take(240)
        if (clean.isEmpty()) return
        stop()
        val session = generation
        val unavailable = ""
        speaking = true
        try {
            main.postDelayed({ if (session == generation) stop() }, 18_000)
            speaker = TextToSpeech(context) { status ->
                main.post {
                    if (session != generation) return@post
                    val engine = speaker
                    if (status != TextToSpeech.SUCCESS || engine == null) {
                        stop(unavailable)
                        return@post
                    }
                    try {
                        val voice = engine.voices.orEmpty().filter {
                            it.locale.language == "zh" && !it.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.maxByOrNull { it.locale.country == "CN" }
                        if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS) {
                            stop(unavailable)
                            return@post
                        }
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                main.post { if (session == generation) notice = "正在语音播报…" }
                            }
                            override fun onDone(utteranceId: String?) {
                                main.post { if (session == generation) stop() }
                            }
                            @Deprecated("Required for the system TTS callback")
                            override fun onError(utteranceId: String?) {
                                main.post { if (session == generation) stop(unavailable) }
                            }
                        })
                        if (engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "showcase") != TextToSpeech.SUCCESS) {
                            stop(unavailable)
                        }
                    } catch (_: RuntimeException) {
                        stop(unavailable)
                    }
                }
            }
        } catch (_: RuntimeException) {
            stop(unavailable)
        }
    }

    // Only app-owned navigation labels are spoken. Never forward free text or enterprise data to TTS.
    fun readPrompt(command: VoiceCommand?, topic: OfficeIntent = OfficeIntent.UNKNOWN) {
        stop()
        val session = generation
        val prompt = when {
            command != null -> "请确认是否${command.label}。"
            topic == OfficeIntent.UNKNOWN -> "你好。你可以说，打开今日任务，或者查看科研报告。"
            topic == OfficeIntent.CANCEL -> "已取消。"
            else -> "当前话题是${topic.label}。请查看文字答复，核对后再操作。"
        }
        val unavailable = "本机中文朗读不可用，请查看文字提示。"
        speaking = true
        notice = "正在准备朗读…"
        try {
            main.postDelayed({ if (session == generation) stop(unavailable) }, 15_000)
            speaker = TextToSpeech(context) { status ->
                main.post {
                    if (session != generation) return@post
                    val engine = speaker
                    if (status != TextToSpeech.SUCCESS || engine == null) {
                        stop(unavailable)
                        return@post
                    }
                    try {
                        val voice = engine.voices.orEmpty().filter {
                            it.locale.language == "zh" && !it.isNetworkConnectionRequired &&
                                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                        }.maxByOrNull { it.locale.country == "CN" }
                        if (voice == null || engine.setVoice(voice) != TextToSpeech.SUCCESS) {
                            stop(unavailable)
                            return@post
                        }
                        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                main.post { if (session == generation) notice = "正在本机朗读…" }
                            }
                            override fun onDone(utteranceId: String?) {
                                main.post { if (session == generation) stop() }
                            }
                            @Deprecated("Required for the system TTS callback")
                            override fun onError(utteranceId: String?) {
                                main.post { if (session == generation) stop(unavailable) }
                            }
                        })
                        if (engine.speak(prompt, TextToSpeech.QUEUE_FLUSH, null, "office") != TextToSpeech.SUCCESS) {
                            stop(unavailable)
                        }
                    } catch (_: RuntimeException) {
                        stop(unavailable)
                    }
                }
            }
        } catch (_: RuntimeException) {
            stop(unavailable)
        }
    }
}
