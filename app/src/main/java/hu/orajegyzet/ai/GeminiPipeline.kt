package hu.orajegyzet.ai

import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class GeminiHttpException(
    val code: Int,
    message: String,
    val isInvalidKey: Boolean = false,
    val rawBody: String = ""
) : RuntimeException(message)

/**
 * Online mód: a hangfájl a Gemini Files API-ra kerül, megvárja az ACTIVE állapotot,
 * majd egyetlen generateContent hívás készíti el a leiratot + jegyzetet + összefoglalót.
 * A feldolgozás után a fájl törlődik a felhőből.
 */
class GeminiPipeline(
    private val apiKey: String,
    private val model: String = "gemini-3.1-flash-lite",
    private val baseUrl: String = BASE,
    private val readSec: Long = 600,
    private val mask: (() -> NameMask)? = null,
    private val onSend: (String) -> Unit = {}
) : NotePipeline {

    private val http = OkHttpClient.Builder()
        .addInterceptor { chain ->
            chain.proceed(
                chain.request().newBuilder()
                    .header("x-goog-api-key", apiKey.trim())
                    .build()
            )
        }
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(readSec, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.MINUTES)
        .build()

    override suspend fun process(audioPath: String, subject: String, dateLabel: String, isLesson: Boolean): NoteResult {
        validateApiKey()
        check(mask == null) { NO_SOUND }
        val file = File(audioPath)
        onSend("[Hangfelvétel, ${file.length() / 1024} KB]")
        val raw = if (file.length() in 1..INLINE_MAX_BYTES) {
            try {
                generateInlineWithFallback(file, isLesson)
            } catch (e: GeminiHttpException) {
                if (!isPayloadTooLarge(e)) throw e
                generateViaUpload(file, isLesson)
            }
        } else {
            generateViaUpload(file, isLesson)
        }
        return parseModelJson(raw)
    }

    private fun isPayloadTooLarge(e: GeminiHttpException): Boolean {
        if (e.isInvalidKey || e.code == 401 || e.code == 403) return false
        return e.code == 413 ||
            (e.code == 400 && e.rawBody.let {
                it.contains("size", ignoreCase = true) ||
                it.contains("too large", ignoreCase = true) ||
                it.contains("exceeds", ignoreCase = true)
            })
    }

    private fun generateViaUpload(file: File, isLesson: Boolean): String {
        val fileUri = uploadFile(file)
        return try {
            waitForFileActive(fileUri)
            generateWithFallback(fileUri, isLesson)
        } finally {
            runCatching { deleteRemote(fileUri) }
        }
    }

    private fun validateApiKey() {
        val trimmed = apiKey.trim()
        if (trimmed.isBlank()) {
            throw RuntimeException("Hiányzó Gemini API-kulcs! Add meg a Beállítások képernyőn.")
        }
    }

    private fun modelsToTry(): List<String> = (listOf(model) + SUPPORTED_MODELS).distinct()

    private fun encodeBase64(bytes: ByteArray): String {
        return try {
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Throwable) {
            java.util.Base64.getEncoder().encodeToString(bytes)
        }
    }

    private fun generateInlineWithFallback(file: File, isLesson: Boolean): String {
        val b64 = encodeBase64(file.readBytes())
        var lastError: Exception? = null

        for (m in modelsToTry()) {
            try {
                val parts = JSONArray()
                parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/mp4").put("data", b64)))
                parts.put(JSONObject().put("text", "Ez egy hangfelvétel. Készítsd el a JSON-választ a megadott séma szerint."))

                val userContent = JSONObject()
                userContent.put("role", "user")
                userContent.put("parts", parts)

                val sysInst = JSONObject()
                sysInst.put("parts", JSONArray().put(JSONObject().put("text", buildNotePrompt(isLesson))))

                val body = JSONObject()
                body.put("systemInstruction", sysInst)
                body.put("contents", JSONArray().put(userContent))
                body.put("generationConfig", JSONObject().put("responseMimeType", "application/json"))

                val req = Request.Builder()
                    .url("$baseUrl/v1beta/models/$m:generateContent")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                return http.newCall(req).execute().use { r ->
                    val text = r.body?.string() ?: ""
                    if (!r.isSuccessful) {
                        throw errorForHttpCode(r.code, text, "generateContent", m)
                    }
                    parseCandidateText(text)
                }
            } catch (e: GeminiHttpException) {
                lastError = e
                if (e.code == 404) continue
                throw e
            } catch (e: Exception) {
                lastError = e
                throw e
            }
        }
        throw lastError ?: RuntimeException("A Gemini modellek egyike sem érhető el.")
    }

    override suspend fun resummarize(transcript: String, subject: String, dateLabel: String, isLesson: Boolean): NoteResult {
        val m = mask?.invoke(); val sent = m?.hide(transcript) ?: transcript
        onSend(sent)
        val raw = generateFromTextWithFallback(sent, isLesson, if (m == null) "" else NameMask.RULE).let { m?.restore(it) ?: it }
        return parseModelJson(raw, fallbackTranscript = transcript).copy(transcript = transcript)
    }

    /**
     * Szabad formátumú szöveggenerálás (1.1.1): a megadott utasítást és szöveget KÖZVETLENÜL küldi,
     * a jegyzet-JSON séma nélkül. Ezt használják a stílusos összefoglalók és a projektjelentések,
     * hogy a kért szerkezet (vezetői, jegyzőkönyv, teendők, részletes) ténylegesen érvényesüljön.
     */
    fun generateFreeText(instruction: String, text: String = "", system: String = SummaryStyles.SYSTEM): String {
        // az utasítás állandó szöveg; ha nincs külön szöveg, akkor abban van az adat is
        val m = mask?.invoke()
        val sent = when { m == null -> if (text.isBlank()) instruction else "$instruction\n\nSzöveg:\n$text"
            text.isBlank() -> m.hide(instruction); else -> "$instruction\n\nSzöveg:\n${m.hide(text)}" }
        onSend(sent)
        val answer = generateParts(system + if (m == null) "" else NameMask.RULE, JSONArray().put(JSONObject().put("text", sent)))
        return m?.restore(answer) ?: answer
    }

    /** Rövid, diktált kérdés leírása (1.5.8). Üres, ha nincs benne beszéd. */
    fun transcribeShort(wav: ByteArray, glossary: String): String {
        check(mask == null) { NO_SOUND }
        onSend("[Diktált kérdés hangja, ${wav.size / 1024} KB]")
        val task = "Írd le szó szerint a magyar nyelvű hangfelvételt, helyes írásjelekkel. A benne lévő kérdésre ne válaszolj, csak a leírt szöveget add vissza. " +
            (if (glossary.isBlank()) "" else "Előforduló nevek, szakszavak: $glossary. ") + "Ha nincs benne érthető beszéd, csak ennyit írj: NINCS"
        val t = generateParts("Pontos magyar leiratot készítesz.", JSONArray()
            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", encodeBase64(wav))))
            .put(JSONObject().put("text", task)))
        return if (t.trim('.', ' ') == "NINCS") "" else t
    }

    private fun generateParts(system: String, parts: JSONArray): String {
        validateApiKey()
        var lastError: Exception? = null
        for (m in modelsToTry()) {
            try {
                val body = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray()
                        .put(JSONObject().put("text", system))))
                    .put("contents", JSONArray().put(JSONObject()
                        .put("role", "user")
                        .put("parts", parts)))
                    .put("generationConfig", JSONObject().put("temperature", 0.3))
                val req = Request.Builder()
                    .url("$baseUrl/v1beta/models/$m:generateContent")
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                return http.newCall(req).execute().use { r ->
                    val t = r.body?.string() ?: ""
                    if (!r.isSuccessful) throw errorForHttpCode(r.code, t, "generateContent", m)
                    parseCandidateText(t).trim()
                }
            } catch (e: GeminiHttpException) {
                lastError = e
                if (e.code == 404) continue
                throw e
            }
        }
        throw lastError ?: RuntimeException("A Gemini modellek egyike sem érhető el (404).")
    }

    /**
     * A kulccsal elérhető modellek lekérése (ListModels, lapozással), szűrve a jegyzetkészítésre
     * alkalmasakra (1.1.6). Hibánál érthető üzenettel dob.
     */
    fun listModels(): List<String> {
        validateApiKey()
        val entries = mutableListOf<GeminiModels.Entry>()
        var pageToken: String? = null
        var guard = 0
        do {
            val url = "$baseUrl/v1beta/models?pageSize=1000" + (pageToken?.let { "&pageToken=$it" } ?: "")
            val req = Request.Builder().url(url).get().build()
            val body = http.newCall(req).execute().use { r ->
                val t = r.body?.string() ?: ""
                if (!r.isSuccessful) throw errorForHttpCode(r.code, t, "Modellista")
                t
            }
            val json = JSONObject(body)
            val arr = json.optJSONArray("models") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val m = arr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods")?.let { a ->
                    (0 until a.length()).map { a.getString(it) }
                } ?: emptyList()
                entries += GeminiModels.Entry(
                    id = m.optString("name").removePrefix("models/"),
                    displayName = m.optString("displayName"),
                    methods = methods
                )
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (pageToken != null && ++guard < 10)
        return GeminiModels.usable(entries)
    }

    private fun generateWithFallback(fileUri: String, isLesson: Boolean): String {
        var lastError: Exception? = null
        for (m in modelsToTry()) {
            try {
                return generate(fileUri, isLesson, m)
            } catch (e: GeminiHttpException) {
                lastError = e
                if (e.code == 404) continue
                throw e
            } catch (e: Exception) {
                lastError = e
                throw e
            }
        }
        throw lastError ?: RuntimeException("A Gemini modellek egyike sem érhető el (404).")
    }

    private fun generateFromTextWithFallback(transcript: String, isLesson: Boolean, rule: String): String {
        var lastError: Exception? = null
        for (m in modelsToTry()) {
            try {
                return generateFromText(transcript, isLesson, m, rule)
            } catch (e: GeminiHttpException) {
                lastError = e
                if (e.code == 404) continue
                throw e
            } catch (e: Exception) {
                lastError = e
                throw e
            }
        }
        throw lastError ?: RuntimeException("A Gemini modellek egyike sem érhető el (404).")
    }

    private fun generateFromText(transcript: String, isLesson: Boolean, targetModel: String, rule: String): String {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", buildNotePrompt(isLesson) + rule))))
            .put("contents", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("parts", JSONArray()
                    .put(JSONObject().put("text",
                        "Ez egy meglévő leirat. Készíts belőle ÚJ, jobb összefoglalót és jegyzetet a megadott séma szerint. A \"transcript\" mezőbe másold vissza változatlanul a leiratot.\n\nLeirat:\n$transcript")))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))

        val req = Request.Builder()
            .url("$baseUrl/v1beta/models/$targetModel:generateContent")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                throw errorForHttpCode(r.code, text, "generateContent", targetModel)
            }
            parseCandidateText(text)
        }
    }

    /** Resumable feltöltés a Files API-ra; a file_uri-t adja vissza. */
    private fun uploadFile(file: File): String {
        val meta = JSONObject().put("file", JSONObject().put("display_name", file.name))
        val startReq = Request.Builder()
            .url("$baseUrl/upload/v1beta/files")
            .header("X-Goog-Upload-Protocol", "resumable")
            .header("X-Goog-Upload-Command", "start")
            .header("X-Goog-Upload-Header-Content-Length", file.length().toString())
            .header("X-Goog-Upload-Header-Content-Type", "audio/mp4")
            .post(meta.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val uploadUrl = http.newCall(startReq).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                throw errorForHttpCode(r.code, text, "Files API indítás")
            }
            r.header("X-Goog-Upload-URL") ?: error("Hiányzó upload URL a Google-től")
        }

        val upReq = Request.Builder()
            .url(uploadUrl)
            .header("X-Goog-Upload-Command", "upload, finalize")
            .header("X-Goog-Upload-Offset", "0")
            .post(file.asRequestBody("audio/mp4".toMediaType()))
            .build()

        return http.newCall(upReq).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                throw errorForHttpCode(r.code, text, "Files API feltöltés")
            }
            JSONObject(text).getJSONObject("file").getString("uri")
        }
    }

    /** Megvárja, amíg a feltöltött fájl állapota ACTIVE lesz a Google szerverén. */
    private fun waitForFileActive(fileUri: String) {
        val id = fileUri.substringAfter("/files/")
        val req = Request.Builder()
            .url("$baseUrl/v1beta/files/$id")
            .get()
            .build()

        var attempts = 0
        while (attempts < 30) {
            runCatching {
                http.newCall(req).execute().use { r ->
                    if (r.isSuccessful) {
                        val state = JSONObject(r.body?.string() ?: "").optString("state")
                        if (state == "ACTIVE") return
                        if (state == "FAILED") error("A fájl feldolgozása meghiúsult a Gemini szerverén.")
                    }
                }
            }
            Thread.sleep(1000)
            attempts++
        }
    }

    private fun generate(fileUri: String, isLesson: Boolean, targetModel: String = model): String {
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", buildNotePrompt(isLesson)))))
            .put("contents", JSONArray().put(JSONObject()
                .put("role", "user")
                .put("parts", JSONArray()
                    .put(JSONObject().put("fileData", JSONObject()
                        .put("mimeType", "audio/mp4").put("fileUri", fileUri)))
                    .put(JSONObject().put("text",
                        "Ez egy hangfelvétel. Készítsd el a JSON-választ a megadott séma szerint.")))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json"))

        val req = Request.Builder()
            .url("$baseUrl/v1beta/models/$targetModel:generateContent")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        return http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                throw errorForHttpCode(r.code, text, "generateContent", targetModel)
            }
            parseCandidateText(text)
        }
    }

    private fun parseCandidateText(text: String): String {
        val json = JSONObject(text)
        val candidates = json.optJSONArray("candidates")
            ?: error("A Gemini nem adott vissza választ (candidates hiányzik).")
        if (candidates.length() == 0) error("Üres válasz érkezett a Geminitől.")
        val cand = candidates.getJSONObject(0)
        val content = cand.optJSONObject("content")
            ?: error("A Gemini válasz nem tartalmaz tartalmat (lehet, hogy a biztonsági szűrő letiltotta).")
        val parts = content.optJSONArray("parts")
            ?: error("A Gemini válasz nem tartalmaz szöveges elemeket.")
        return parts.getJSONObject(0).getString("text")
    }

    private fun deleteRemote(fileUri: String) {
        val id = fileUri.substringAfter("/files/")
        val req = Request.Builder()
            .url("$baseUrl/v1beta/files/$id")
            .delete()
            .build()
        runCatching { http.newCall(req).execute().close() }
    }

    private fun errorForHttpCode(code: Int, bodyText: String, action: String, targetModel: String = model): GeminiHttpException {
        val invalidKey = isInvalidKey(code, bodyText)
        val shortBody = if (bodyText.length > 300) bodyText.take(300) + "…" else bodyText
        val msg = when {
            code == 401 || code == 403 || invalidKey -> "Gemini API-kulcs / engedély hiba ($code). " + keyAdvice(apiKey, bodyText)
            code == 400 -> "Gemini kérés hiba ($code): $shortBody"
            code == 404 -> "Gemini modell hiba ($code). A megadott modell ($targetModel) nem érhető el."
            code == 429 -> "Gemini API kvóta túllépés ($code). Próbáld újra kicsit később!"
            else        -> "$action hiba ($code): $shortBody"
        }
        return GeminiHttpException(code, msg, isInvalidKey = invalidKey, rawBody = bodyText)
    }

    private fun isInvalidKey(code: Int, body: String) =
        code == 400 && (body.contains("API_KEY_INVALID") ||
                        body.contains("API key not valid", ignoreCase = true))

    companion object {
        /** Beillesztéskor szóköz, sortörés vagy láthatatlan jel is jöhet a kulccsal. */
        fun cleanKey(raw: String): String = raw.filter { it in '!'..'~' }.trim('"', '\'')

        /** Mit tegyen a felhasználó, ha a Google visszautasítja a kulcsot (1.6.1). A kulcsot magát nem írja ki. */
        fun keyAdvice(key: String, body: String): String = when {
            "ACCESS_TOKEN_TYPE_UNSUPPORTED" in body -> "A Google ezt az új típusú (AQ.) kulcsot nem fogadta el. Ez ismert hiba náluk: készíts új kulcsot az AI Studióban, ha lehet, új projektben."
            key.startsWith("AIza") -> "A kulcs elgépelt, letiltott, vagy a régi (AIza…) típus, amelyet a Google kivezet. Készíts újat az AI Studióban."
            "SERVICE_DISABLED" in body -> "A kulcs projektjében nincs bekapcsolva a Gemini API. Az AI Studióban készített kulcsnál ez magától be van kapcsolva."
            else -> "Ellenőrizd az API-kulcsot a Beállításokban, vagy készíts újat az AI Studióban." + (Regex("\"reason\"\\s*:\\s*\"([A-Z_]+)\"").find(body)?.let { " (Google: ${it.groupValues[1]})" } ?: "")
        }

        private const val NO_SOUND = "A nevek elrejtése be van kapcsolva, ezért a hang nem mehet a Geminihez."
        private const val BASE = "https://generativelanguage.googleapis.com"
        private const val INLINE_MAX_BYTES = 10L * 1024 * 1024
        /** 404-nél kipróbált tartalék modellek (1.1.6: frissítve; a 3.5-flash és 3.7-flash kivezetve). */
        val SUPPORTED_MODELS = GeminiModels.FALLBACK
    }
}
