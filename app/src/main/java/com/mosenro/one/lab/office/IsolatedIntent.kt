package com.mosenro.one.lab.office

import com.mosenro.one.lab.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal val officeAiAvailable get() = BuildConfig.ASTRA_LAB
internal const val LAB_ORIGIN = "https://127.0.0.1:19342"

// Compiled only as an enabled feature of the separate, locally trusted QA application.
// Nothing here accepts a business URL, authentication material, an arbitrary operation or a redirect.
internal suspend fun labExchange(route: String, input: JSONObject): JSONObject = withContext(Dispatchers.IO) {
    check(BuildConfig.ASTRA_LAB && route in setOf("intent", "request", "progress"))
    val connection = URL("$LAB_ORIGIN/lab/$route").openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 4000
        connection.readTimeout = if (route == "intent") 95000 else 8000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(input.toString().toByteArray()) }
        check(connection.responseCode == 200)
        check(connection.contentLengthLong in 1L..16384L)
        val bytes = connection.inputStream.use { it.readNBytes(16385) }
        check(bytes.size.toLong() == connection.contentLengthLong)
        JSONObject(bytes.toString(Charsets.UTF_8))
    } finally {
        connection.disconnect()
    }
}

internal suspend fun isolatedIntent(text: String, previousIntent: String): String {
    check(officeAiAvailable && AssistantRouter.canSendTest(text))
    val answer = labExchange("intent", JSONObject().put("text", text).put("previousIntent", previousIntent))
    require(answer.length() == 1)
    return OfficeIntent.valueOf(answer.getString("intent")).name
}
