package com.mosenro.one.lab.office

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Uses only a fixed synthetic fixture packaged into the test APK. No microphone or dispatch. */
@RunWith(AndroidJUnit4::class)
class OfflineSpeechTest {
    @Test fun syntheticMandarinOpensTaskConfirmation() {
        val test = InstrumentationRegistry.getInstrumentation()
        val pcm = test.context.assets.open("zh-tasks.pcm").use { it.readBytes() }
        val text = checkNotNull(offlineDecoderFactory)(test.targetContext).use { decoder ->
            val block = ByteArray(SPEECH_RATE / 5)
            for (start in pcm.indices step block.size) {
                val end = minOf(start + block.size, pcm.size)
                pcm.copyInto(block, 0, start, end)
                decoder.accept(block, end - start)?.let { return@use it }
            }
            decoder.finish()
        }
        assertEquals("打开今日任务", text)
        assertEquals(OfficeAction.Open(OfficePage.TASKS), VoiceCommand.parse(text)?.action)
    }
}
