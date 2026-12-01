package io.davoice.caragent.agent

import android.util.Log
import io.davoice.caragent.util.Obj
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

// The car agent's models (as the React Native and Flutter example_car_agent): DaVoice Automotive Agent 0.6B (Qwen3-0.6B fine-tuned for the
// car, q4_0, 382 MB), downloaded on first use, sha256-checked; and its pre-warmed KV states (the system prompt already processed, per
// language), so the first start does not spend ~40 s processing the prompt on the phone. The app uses one of them: [CarModels.default].

data class PrebuiltState(val url: String, val sha256: String, val sizeBytes: Long)

/** One model and its agent settings (the same as the other apps' model registry entry). */
class CarModelConfig(
    val id: String,
    val displayName: String,
    val filename: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    /** Same decisions as 8192 on the phone, 0.23 GB less. */
    val contextSize: Int = 6144,
    val chatTemplate: Obj,
    /** The car tools' descriptions the model was trained with (CarTools wording). */
    val toolWording: String = "h3d",
    /** Car tools on top of the vw_demo profile, in the catalog's order (g12w was trained with the 24-tool list = vw_demo + set_trunk +
     *  set_steering_wheel_heater). Empty = the profile only (g3c's 22). */
    val carToolsExtra: List<String> = emptyList(),
    /** Agent configure "featuresTool" (core round 23): describe_features, the model answers "what can you do?" itself. Only for a model
     *  trained with it (g12w); it changes the prompt. */
    val featuresTool: Boolean = false,
    val callGuards: String = "correct",
    val historyAsRun: Boolean = true,
    val guidedToolCalls: Boolean = true,
    val promptOrder: String = "cache",
    val guardRetry: Boolean = true,
    val maxOperations: Int = 2,
    val historyTurns: Int = 6,
    val compactToolResults: Boolean = true,
    /** Agent configure "replyReserve" (core r23c): tokens kept free for the reply when the history is fitted into the context. null = the
     *  core's 1536. */
    val replyReserve: Int? = null,
    val scope: Obj,
    val undo: Boolean = true,
    val prebuiltStates: Map<String, PrebuiltState> = emptyMap(),
)

object CarModels {
    private const val R2 = "https://pub-27f94b1602c647ab95a601086cf52820.r2.dev/agent-llm"

    /** Qwen3's chat format, thinking off. */
    val qwen3Template: Obj = mapOf(
        "systemPrefix" to "<|im_start|>system\n",
        "userPrefix" to "<|im_start|>user\n",
        "assistantPrefix" to "<|im_start|>assistant\n",
        "turnSuffix" to "<|im_end|>\n",
        "systemMode" to "role",
        "stopSequences" to listOf("<|im_end|>"),
        "generationPrefix" to "<think>\n\n</think>\n\n",
        "spacedToolJson" to true,
    )

    /** The command scope's extra car words for the trunk and the steering wheel heater (the same as the other apps'; core std::regex,
     *  ECMAScript + icase). Raw strings: the text reaching the core is exactly the regex. */
    val carTrunkDomainWords = listOf(
        """\b(porta[ -]?malas?|portamalas?|bagageiro|frunk|trunk|tailgate|liftgate|tampa (traseira|dianteira|da mala|do porta[ -]?malas?)|mala (do carro|da frente|dianteira|traseira|aberta|fechada))\b""",
        """\b(abr\w*|fech\w*|fex\w*|destrav\w*|trav\w*|levant\w*|abaix\w*|solt\w*|liber\w*|desc\w*) (a |minha |essa )?(mala|traseira)\b""",
        """\b(open|close|shut|pop|unlock|lock)( up)? (the |my )?(front )?(boot|hatch)\b""",
        """\bvolante (quent\w*|aquecid\w*|gelad\w*|fri[oa])\b""",
    )

    /** Automotive Agent g3c_it3639: the car demo's model from 2026-11-17 to 2026-12-01 (kept for a rollback). */
    val g3c = CarModelConfig(
        id = "davoice-automotive-agent-0.6b-g3c-it3639",
        displayName = "DaVoice Automotive Agent 0.6B",
        filename = "davoice-automotive-qwen3-0.6b-g3c-it3639-q4_0.gguf",
        url = "$R2/auto16_g3c_it3639-q4_0.gguf",
        sizeBytes = 381565920L,
        sha256 = "c39fbd65b259573d67dfb7da1935f1d0087156d7eefd97e131536a436c4d0ba8",
        chatTemplate = qwen3Template,
        scope = mapOf("enabled" to true, "localMaxWords" to 10, "strictMaxWords" to 15, "hardMaxWords" to 22),
        prebuiltStates = mapOf(
            "en" to PrebuiltState("$R2/prewarm/g3c_it3639_prewarm_en.kvstate", "75a35e15c774b9b63223b4b71e3283f6abffbf3b52e6343f16b04d9f26cd325f", 426699589),
            "pt-BR" to PrebuiltState("$R2/prewarm/g3c_it3639_prewarm_pt-BR.kvstate", "f794a202844afdcb754678ce092da729dbdc66377c5e39c78d81300c683f11a0", 429681893),
        ),
    )

    /** Automotive Agent g12w_it1 (round 23, as the other apps): the g3c settings plus the 24-tool list, the trunk / steering wheel scope
     *  words it was evaluated with, describe_features and a 768-token reply reserve. Needs the round-23 core. */
    val g12w = CarModelConfig(
        id = "davoice-automotive-agent-0.6b-g12w-it1",
        displayName = "DaVoice Automotive Agent 0.6B (g12w)",
        filename = "davoice-automotive-qwen3-0.6b-g12w-it1-q4_0.gguf",
        url = "$R2/auto23_g12w_it1-q4_0.gguf",
        sizeBytes = 381565920L,
        sha256 = "c120a24042d1255f7189e3a1b1e6b2beb72de3e675a22182145e8ad553e4dfea",
        chatTemplate = qwen3Template,
        carToolsExtra = listOf("set_trunk", "set_steering_wheel_heater"),
        featuresTool = true,
        // 768 tokens for the reply (a tool call or a short sentence) instead of 1536, so the 6-turn history fits in 6144
        replyReserve = 768,
        scope = mapOf("enabled" to true, "localMaxWords" to 10, "strictMaxWords" to 15, "hardMaxWords" to 22, "domainWords" to carTrunkDomainWords),
        // made by the React Native example on the phone: valid only while this app sends the core the same prompt
        prebuiltStates = mapOf(
            "en" to PrebuiltState("$R2/prewarm/g12w_it1_prewarm_en.kvstate", "db086b7906a7bad2cd91c3fa89033066bac7845aaf23d9e7a03c7c9a37af0969", 457440261),
            "pt-BR" to PrebuiltState("$R2/prewarm/g12w_it1_prewarm_pt-BR.kvstate", "c538d5a768695e3ec503c0aaefeb0f86e63458dbd041070410b49de486746df8", 460422565),
        ),
    )

    val all = listOf(g3c, g12w)

    /** The car demo's model: g12w since 2026-12-01 (was g3c; as the other apps). This app has no model picker and stores no pick, so
     *  every install switches with the update. Rollback = g3c here. */
    val default: CarModelConfig = g12w
}

class ModelStore(baseDir: File, private val model: CarModelConfig = CarModels.default) {
    private val dir = File(baseDir, "local_llm/models")
    private val http = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    val modelFile get() = File(dir, model.filename)
    fun isDownloaded() = modelFile.exists()

    private val kvPrefix = "${model.filename}.${model.sha256.take(12)}.ctx${model.contextSize}."

    /** A saved KV state for the prompt's system part ([promptKey], see [stablePromptKey]). */
    fun kvStatePath(promptKey: String) = File(dir, "$kvPrefix$promptKey.kvstate").path
    private fun prebuiltStatePath(language: String) = File(dir, "${kvPrefix}prebuilt-$language.kvstate")

    /** Downloads the model (sha256 checked; a temporary file renamed when complete). */
    suspend fun download(onProgress: (Double) -> Unit) = withContext(Dispatchers.IO) {
        if (modelFile.exists()) return@withContext
        fetch(model.url, modelFile, model.sha256, model.sizeBytes, onProgress)
    }

    /** The pre-warmed state of [language], downloaded if there is one and the phone has not saved its own; null when none. A failure
     *  only logs: the phone then warms up itself. */
    suspend fun downloadPrebuiltState(language: String, onProgress: (Double) -> Unit): String? = withContext(Dispatchers.IO) {
        val entry = model.prebuiltStates[language] ?: return@withContext null
        val dest = prebuiltStatePath(language)
        if (dest.exists()) return@withContext dest.path
        // the phone already saved its own state for this language (states are named "<language>-<prompt hash>")
        if (dir.listFiles()?.any { it.name.startsWith("$kvPrefix$language-") && it.name.endsWith(".kvstate") } == true) return@withContext null
        try {
            fetch(entry.url, dest, entry.sha256, entry.sizeBytes, onProgress)
            dest.path
        } catch (t: Throwable) {
            Log.w("LocalLLM", "pre-warmed state not downloaded (the phone warms up itself): $t")
            null
        }
    }

    private fun fetch(url: String, dest: File, sha256: String, size: Long, onProgress: (Double) -> Unit) {
        dir.mkdirs()
        val temp = File(dest.path + ".download")
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("download failed: HTTP ${response.code}")
                val body = response.body ?: throw IllegalStateException("download failed: no body")
                val total = if (body.contentLength() > 0) body.contentLength() else size
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                var lastReport = 0L
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            received += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 100) {
                                lastReport = now
                                onProgress(received.toDouble() / total)
                            }
                        }
                    }
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (hex != sha256.lowercase()) throw IllegalStateException("download failed: checksum mismatch")
            }
            if (!temp.renameTo(dest)) throw IllegalStateException("could not save ${dest.name}")
            onProgress(1.0)
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /** Saved states: the newest [KV_STATES_KEPT] are kept, the others deleted (each is ~430 MB). */
    fun deleteOldStates() {
        val states = dir.listFiles()?.filter { it.name.endsWith(".kvstate") || it.name.endsWith(".kvstate.tmp") }?.sortedByDescending { it.lastModified() } ?: return
        var kept = 0
        for (f in states) {
            if (f.name.startsWith(kvPrefix) && !f.name.endsWith(".tmp") && kept < KV_STATES_KEPT) {
                kept++
                continue
            }
            f.delete()
        }
    }

    companion object {
        const val KV_STATES_KEPT = 2
    }
}

/** Which saved state fits this prompt: a hash of its system part WITHOUT the date line (which changes every day). FNV-1a, 32 bits,
 *  the same value as the other apps' stablePromptKey. */
fun stablePromptKey(prompt: String, dateText: String): String {
    val userAt = prompt.indexOf("<|im_start|>user")
    val system = (if (userAt >= 0) prompt.substring(0, userAt) else prompt).split(dateText).joinToString("")
    var h = 0x811c9dc5L
    for (unit in system) {
        h = h xor unit.code.toLong()
        h = (h * 0x01000193L) and 0xffffffffL
    }
    return h.toString(16).padStart(8, '0')
}
