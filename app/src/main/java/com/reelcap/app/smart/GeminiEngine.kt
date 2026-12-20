package com.reelcap.app.smart

import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.reelcap.app.update.Live
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton

/** Why a chat answer couldn't be made, in words for the person. */
class ChatException(message: String) : Exception(message)

/**
 * Sends the chat to Gemini through Firebase AI Logic. The key never ships in the app: Firebase holds
 * it, and App Check lets only the real app from Play through.
 */
@Singleton
class GeminiEngine @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) {

    /** False until the app is connected to its Firebase project (google-services.json at build time). */
    val ready: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()

    /** Sends [messages] after the chat's instructions and returns the model's reply. */
    suspend fun generate(messages: List<ChatPlanner.Message>, maxTokens: Int = 400): String {
        if (!ready) throw ChatException("${Live.current.ai.safeName} isn't switched on in this build yet.")
        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = Live.current.ai.safeModel,
            generationConfig = generationConfig {
                temperature = 0.3f
                maxOutputTokens = maxTokens
            },
            systemInstruction = content { text(ChatPlanner.system) },
        )
        val prompt = messages.map { m -> content(role = if (m.fromUser) "user" else "model") { text(m.text) } }
        val reply = try {
            withTimeout(45_000) { model.generateContent(*prompt.toTypedArray()) }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw ChatException("That took too long. Check your internet and try again.")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("EdioChat", "Gemini call failed", e)
            throw ChatException(
                if (e is java.io.IOException || e.cause is java.io.IOException) "No internet. Connect and try again."
                else "${Live.current.ai.safeName} couldn't answer right now. Try again in a minute.",
            )
        }
        return reply.text?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ChatException("${Live.current.ai.safeName} had no answer for that. Try saying it another way.")
    }
}
