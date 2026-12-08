package app.echo

import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipException
internal fun readLegacySession(r: JsonReader): ParsedSession? {
    var id = ""
    var title = ""
    var updatedAt = 0L
    var expired = false
    var revived = false
    var contextMode = "full"
    var summary = ""
    var summaryCovered = 0
    var imported = false
    var pinned = false
    var costCny = 0.0
    var messages: List<Msg> = emptyList()
    r.beginObject()
    while (r.hasNext()) {
        when (r.nextName()) {
            "id" -> id = nextStringLoose(r)
            "title" -> title = nextStringLoose(r)
            "updatedAt" -> updatedAt = nextLongLoose(r)
            "expired" -> expired = nextBooleanLoose(r)
            "revived" -> revived = nextBooleanLoose(r)
            "contextMode" -> contextMode = nextStringLoose(r)
            "summary" -> summary = nextStringLoose(r)
            "summaryCovered" -> summaryCovered = nextIntLoose(r)
            "imported" -> imported = nextBooleanLoose(r)
            "pinned" -> pinned = nextBooleanLoose(r)
            "costCny" -> costCny = nextDoubleLoose(r)
            "messages" -> messages = readLegacyMessages(r)
            else -> r.skipValue()
        }
    }
    r.endObject()
    if (id.isBlank()) return null
    return ParsedSession(
        id = id,
        title = title,
        updatedAt = updatedAt,
        expired = expired,
        revived = revived,
        contextMode = contextMode,
        summary = summary,
        summaryCovered = summaryCovered,
        imported = imported,
        pinned = pinned,
        costCny = costCny,
        messages = messages,
    )
}

private fun readLegacyMessages(r: JsonReader): List<Msg> {
    val out = ArrayList<Msg>()
    r.beginArray()
    while (r.hasNext()) {
        var id = ""
        var role = ""
        var text = ""
        var thinking = ""
        var model = ""
        var time = 0L
        var inputTokens = 0
        var outputTokens = 0
        var cacheRead = 0
        var cacheCreate = 0
        var costCny = 0.0
        var thinkingMs = 0L
        var signature = ""
        var stopReason = ""
        r.beginObject()
        while (r.hasNext()) {
            when (r.nextName()) {
                "id" -> id = nextStringLoose(r)
                "role" -> role = nextStringLoose(r)
                "text" -> text = nextStringLoose(r)
                "thinking" -> thinking = nextStringLoose(r)
                "model" -> model = nextStringLoose(r)
                "time" -> time = nextLongLoose(r)
                "inputTokens" -> inputTokens = nextIntLoose(r)
                "outputTokens" -> outputTokens = nextIntLoose(r)
                "cacheReadTokens" -> cacheRead = nextIntLoose(r)
                "cacheCreateTokens" -> cacheCreate = nextIntLoose(r)
                "costCny" -> costCny = nextDoubleLoose(r)
                "thinkingMs" -> thinkingMs = nextLongLoose(r)
                "signature" -> signature = nextStringLoose(r)
                "stopReason" -> stopReason = nextStringLoose(r)
                else -> r.skipValue()
            }
        }
        r.endObject()
        if (text.isBlank() && thinking.isBlank()) continue
        out.add(
            Msg(
                id = id.ifBlank { UUID.randomUUID().toString() },
                role = role,
                text = text,
                thinking = thinking,
                model = model,
                time = time,
                inputTokens = inputTokens,
                outputTokens = outputTokens,
                cacheReadTokens = cacheRead,
                cacheCreateTokens = cacheCreate,
                thinkingMs = thinkingMs,
                signature = signature,
            ).also {
                it.costCny = costCny
                it.stopReason = stopReason
            },
        )
    }
    r.endArray()
    return out
}

private fun nextStringLoose(r: JsonReader): String {
    return when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.BOOLEAN -> r.nextBoolean().toString()
        JsonToken.NULL -> { r.nextNull(); "" }
        else -> { r.skipValue(); "" }
    }
}

private fun nextLongLoose(r: JsonReader): Long {
    return when (r.peek()) {
        JsonToken.NUMBER -> r.nextLong()
        JsonToken.STRING -> r.nextString().toLongOrNull() ?: 0L
        JsonToken.NULL -> { r.nextNull(); 0L }
        else -> { r.skipValue(); 0L }
    }
}

private fun nextIntLoose(r: JsonReader): Int {
    return when (r.peek()) {
        JsonToken.NUMBER -> r.nextLong().toInt()
        JsonToken.STRING -> r.nextString().toIntOrNull() ?: 0
        JsonToken.NULL -> { r.nextNull(); 0 }
        else -> { r.skipValue(); 0 }
    }
}

private fun nextBooleanLoose(r: JsonReader): Boolean {
    return when (r.peek()) {
        JsonToken.BOOLEAN -> r.nextBoolean()
        JsonToken.STRING -> r.nextString().toBooleanStrictOrNull() ?: false
        JsonToken.NUMBER -> r.nextLong() != 0L
        JsonToken.NULL -> { r.nextNull(); false }
        else -> { r.skipValue(); false }
    }
}

private fun nextDoubleLoose(r: JsonReader): Double {
    return when (r.peek()) {
        JsonToken.NUMBER -> r.nextDouble()
        JsonToken.STRING -> r.nextString().toDoubleOrNull() ?: 0.0
        JsonToken.NULL -> { r.nextNull(); 0.0 }
        else -> { r.skipValue(); 0.0 }
    }
}


internal fun readLimited(input: java.io.InputStream, limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(16 * 1024)
    var total = 0L
    while (total < limit) {
        val want = minOf(buf.size.toLong(), limit - total).toInt()
        val n = input.read(buf, 0, want)
        if (n <= 0) break
        out.write(buf, 0, n)
        total += n
    }
    if (total >= limit && input.read() >= 0) throw java.io.IOException("会话文件超过单文件大小上限")
    return out.toByteArray()
}

internal fun importErrorText(e: Exception): String = when (e) {
    is java.util.zip.ZipException -> "ZIP 无法读取或已损坏，请确认选择的是官方导出的 .zip 文件。"
    is java.io.EOFException -> "ZIP 内容不完整，可能下载时被截断，请重新导出后再试。"
    is SecurityException -> "没有读取该文件的权限，请重新选择文件。"
    else -> e.message ?: "ZIP 无法读取"
}

internal fun parseSession(bytes: ByteArray): Session? {
    return runCatching {
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        val id = o.optString("id")
        if (id.isBlank()) return@runCatching null
        val arr = o.optJSONArray("messages") ?: JSONArray()
        val byId = HashMap<Long, JSONObject>()
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            byId[m.optLong("id")] = m
        }
        val chain = ArrayList<JSONObject>()
        var cur = byId[o.optLong("current_message_id")]
        val seen = HashSet<Long>()
        while (cur != null && seen.add(cur.optLong("id"))) {
            chain.add(cur)
            val parent = cur.optLong("parent_id", -1L)
            cur = if (parent > 0L) byId[parent] else null
        }
        chain.reverse()
        val msgs = ArrayList<Msg>()
        for (m in chain) {
            val role = m.optString("role")
            val body = StringBuilder()
            val think = StringBuilder()
            val fileNames = ArrayList<String>()
            val frags = m.optJSONArray("fragments") ?: JSONArray()
            for (j in 0 until frags.length()) {
                val f = frags.optJSONObject(j) ?: continue
                when (f.optString("type")) {
                    "REQUEST" -> if (role == "USER") body.append(f.optString("content"))
                    "RESPONSE" -> if (role == "ASSISTANT") body.append(f.optString("content"))
                    "THINK" -> think.append(f.optString("content"))
                    "FILE" -> {
                        val files = f.optJSONArray("files") ?: JSONArray()
                        for (k in 0 until files.length()) {
                            val fn = files.optJSONObject(k)?.optString("file_name").orEmpty()
                            if (fn.isNotBlank()) fileNames.add(fn)
                        }
                    }
                }
            }
            if (body.isBlank() && fileNames.isNotEmpty()) {
                body.append("[附件：").append(fileNames.joinToString("、")).append("]")
            }
            if (body.isBlank() && think.isBlank()) continue
            msgs.add(
                Msg(
                    role = if (role == "USER") "user" else "assistant",
                    text = body.toString(),
                    thinking = think.toString(),
                    time = parseIso(m.optString("inserted_at")),
                ),
            )
        }
        if (msgs.isEmpty()) return@runCatching null
        val updated = parseIso(o.optString("updated_at"))
        val title = o.optString("title").ifBlank { "未命名会话" }
        val s = Session(
            id = id,
            title = title,
            updatedAt = updated,
            expired = System.currentTimeMillis() - updated > 604_800_000L,
            revived = false,
            contextMode = "full",
            summary = "",
            summaryCovered = 0,
            imported = true,
            pinned = o.optBoolean("pinned"),
            costCny = 0.0,
        )
        s.messages.markReady(msgs)
        s.charCount = msgs.sumOf { it.text.length.toLong() }
        s
    }.getOrNull()
}

internal fun parseIso(s: String): Long {
    return runCatching { Instant.parse(s).toEpochMilli() }.getOrElse { System.currentTimeMillis() }
}


internal class ParsedSession(
    val id: String,
    val title: String,
    val updatedAt: Long,
    val expired: Boolean,
    val revived: Boolean,
    val contextMode: String,
    val summary: String,
    val summaryCovered: Int,
    val imported: Boolean,
    val pinned: Boolean,
    val costCny: Double,
    val messages: List<Msg>,
) {
    fun toSession(): Session = Session(
        id = id,
        title = title.ifBlank { "未命名会话" },
        updatedAt = updatedAt,
        expired = expired,
        revived = revived,
        contextMode = contextMode,
        summary = summary,
        summaryCovered = summaryCovered,
        imported = imported,
        pinned = pinned,
        costCny = costCny,
    ).also { it.charCount = messages.sumOf { m -> m.text.length.toLong() } }
}

internal class CountingInputStream(private val inner: java.io.InputStream) : java.io.InputStream() {
var bytes: Long = 0L
    private set

override fun read(): Int {
    val b = inner.read()
    if (b >= 0) bytes++
    return b
}

override fun read(b: ByteArray, off: Int, len: Int): Int {
    val n = inner.read(b, off, len)
    if (n > 0) bytes += n
    return n
}

override fun close() = inner.close()
}

