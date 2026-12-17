package com.mosenro.one.lab.office

import android.content.Context
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService

internal val offlineDecoderFactory: ((Context) -> OfflineDecoder)? = { context ->
    LibVosk.setLogLevel(LogLevel.WARNINGS)
    // StorageService owns only this dedicated model cache. No workspace or audio lives here.
    val path = StorageService.sync(context, "vosk-model-small-cn-0.22", "astra-vosk")
    val model = Model(path)
    try {
        VoskDecoder(model, Recognizer(model, SPEECH_RATE.toFloat()))
    } catch (failure: Throwable) {
        model.close()
        throw failure
    }
}

private class VoskDecoder(private val model: Model, private val decoder: Recognizer) : OfflineDecoder {
    override fun accept(pcm: ByteArray, count: Int): String? =
        if (decoder.acceptWaveForm(pcm, count)) text(decoder.result).ifBlank { null } else null

    override fun finish() = text(decoder.finalResult)

    private fun text(json: String) = JSONObject(json).optString("text").filterNot(Char::isWhitespace)

    override fun close() {
        try {
            decoder.close()
        } finally {
            model.close()
        }
    }
}
