package com.reelcap.app.smart

import android.content.Context
import android.os.SystemClock
import com.reelcap.app.update.Live
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Why a chat answer couldn't be made, in words for the person. */
class ChatException(message: String) : Exception(message)

/**
 * Sends the chat to Gemini through Edio's own endpoint on Vercel ([LiveConfig.Ai.endpoint]), which
 * holds the key, so no key ships in the app. Only the chat's text goes: the request, the numbered
 * transcript and a line describing the edit.
 */
@Singleton
class GeminiEngine @Inject constructor(@ApplicationContext private val context: Context, private val quota: AiQuota) {

    private val json = Json { ignoreUnknownKeys = true }

    /** A random id for this install, so the endpoint can cap requests per phone. Nothing personal. */
    private val install: String = context.getSharedPreferences("spark", Context.MODE_PRIVATE).let { p ->
        p.getString("install", null) ?: UUID.randomUUID().toString().also { p.edit().putString("install", it).apply() }
    }

    /** False until the endpoint is set in live.json. */
    val ready: Boolean get() = Live.current.ai.safeEndpoint != null

    /** The model's reply and, when it shares one, a short summary of what it thought through first. */
    data class Reply(val text: String, val thought: String)

    /** Sends [messages] after the chat's instructions and returns the model's reply. */
    suspend fun generate(messages: List<ChatPlanner.Message>, maxTokens: Int = 700, thinking: String? = null): String =
        reply(messages, maxTokens, thinking).text

    /** Like [generate], with the model's thought summary too. [video] is the project's random id, to count videos. */
    suspend fun reply(messages: List<ChatPlanner.Message>, maxTokens: Int = 700, thinking: String? = null, video: String? = null): Reply = withContext(Dispatchers.IO) {
        val ai = Live.current.ai
        val reply = post(buildJsonObject {
            put("model", ai.safeModel)
            put("system", ChatPlanner.system(ChatPlanner.designRule(com.reelcap.app.data.PopupDesigns.all) + ai.safeRules))
            put("maxTokens", maxTokens)
            video?.let { put("video", it) }
            // The model thinks the request through before it answers (set over the air).
            put("thinking", thinking ?: ai.safeThinking)
            put("messages", buildJsonArray { messages.forEach { m -> addJsonObject { put("user", m.fromUser); put("text", m.text) } } })
        })
        val answer = reply["text"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ChatException("${ai.safeName} had no answer for that. Try saying it another way.")
        Reply(answer, runCatching { reply["thought"]?.jsonPrimitive?.content?.trim() }.getOrNull().orEmpty())
    }

    /** Has a new full-screen scene drawn (the instructions for it are on the endpoint) and returns its markup. */
    suspend fun draw(d: ChatPlanner.Drawing): String = withContext(Dispatchers.IO) {
        val reply = post(buildJsonObject {
            put("draw", buildJsonObject {
                put("show", d.show); put("line", d.line); put("words", d.words); put("length", d.lengthMs)
                put("width", d.width); put("height", d.height); put("accent", d.accent)
                d.current?.let { put("current", it) }
            })
        })
        reply["svg"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: throw ChatException("${Live.current.ai.safeName} couldn't draw that. Try saying it another way.")
    }

    private var askedAt = 0L

    /** Asks what the subscription has used on all its phones. Says nothing when that can't be told now. */
    suspend fun refreshUsage(): Unit = withContext(Dispatchers.IO) {
        val now = SystemClock.elapsedRealtime()
        if (askedAt != 0L && now - askedAt < 60_000) return@withContext
        if (context.getSharedPreferences("ai_plan", Context.MODE_PRIVATE).getString("receipt", null) == null) return@withContext
        askedAt = now
        try {
            post(JsonObject(emptyMap()), "/usage")
        } catch (e: ChatException) {
            askedAt = 0L
        }
    }

    /** Sends [request] with this install's id and proof of the plan, and returns the answer. */
    private fun post(request: JsonObject, path: String = ""): JsonObject {
        val ai = Live.current.ai
        val endpoint = ai.safeEndpoint?.let { it.trimEnd('/') + path } ?: throw ChatException("${ai.safeName} isn't switched on yet.")
        val body = buildJsonObject {
            request.forEach { (k, v) -> put(k, v) }
            put("install", install)
            // Google's signed receipt for the AI plan, so the endpoint can turn away anyone who hasn't bought it.
            context.getSharedPreferences("ai_plan", Context.MODE_PRIVATE).let { p ->
                val receipt = p.getString("receipt", null)
                val signature = p.getString("signature", null)
                p.getString("review", null)?.let { put("review", it) } // Google's reviewers have no receipt
                if (receipt != null && signature != null) put("purchase", buildJsonObject { put("receipt", receipt); put("signature", signature) })
            }
        }.toString()
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 120_000 // thinking and the self-check take a while on long videos
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-edio-app", "com.reelcap.app")
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val reply = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull()
            if (code !in 200..299) {
                throw ChatException(reply?.get("error")?.jsonPrimitive?.content ?: "${ai.safeName} couldn't answer right now. Try again in a minute.")
            }
            (reply?.get("used") as? JsonObject)?.let { u ->
                runCatching { json.decodeFromJsonElement<AiUsage.Shared>(u) }.getOrNull()?.let(quota::share)
            }
            return reply ?: throw ChatException("${ai.safeName} couldn't answer right now. Try again in a minute.")
        } catch (e: java.io.IOException) {
            throw ChatException(if (e is java.net.SocketTimeoutException) "That took too long. Check your internet and try again." else "No internet. Connect and try again.")
        } finally {
            conn.disconnect()
        }
    }
}
