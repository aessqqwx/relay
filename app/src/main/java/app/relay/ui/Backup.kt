package app.relay.ui

import android.content.Context
import app.relay.practice.Library
import app.relay.practice.LibraryItem
import app.relay.practice.MAX_TEXT
import app.relay.practice.userLines
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.UUID

private const val MAX_BYTES = 4_000_000
private const val MAX_DOCS = 300
private val ranges = mapOf(
    "threshold1" to -30..-12, "threshold3" to -30..-12, "reduction" to 0..12,
    "gain0" to 25..100, "gain1" to 25..100, "gain3" to 25..100,
    "buffer" to 0..2, "speed" to 60..160,
)
private val switches = setOf("mono", "recover", "systemVoice")

internal class BackupLimit : IllegalArgumentException()

private fun withinLimit(ok: Boolean) {
    if (!ok) throw BackupLimit()
}

// Reject an oversized document even when the provider supplies no length.
internal fun readBackup(input: InputStream): ByteArray {
    val bytes = ByteArray(MAX_BYTES + 1)
    var used = 0
    while (used < bytes.size) {
        val n = input.read(bytes, used, bytes.size - used)
        if (n < 0) break
        require(n > 0)
        used += n
    }
    withinLimit(used <= MAX_BYTES)
    return bytes.copyOf(used)
}

// Do not write an export that this version cannot import. Audio and URI grants never leave Relay.
internal fun backup(ctx: Context, look: Appearance): ByteArray {
    val prefs = ctx.getSharedPreferences("public",0)
    val library = Library(ctx)
    val texts = JSONArray()
    var total = 0
    for (item in library.list()) {
        val lines = library.read(item).filter { it.text.isNotBlank() }
        if (lines.isEmpty()) continue
        val text = lines.joinToString("\n") { if (it.newStanza) "\n" + it.text else it.text }
        withinLimit(text.length <= MAX_TEXT && texts.length() < MAX_DOCS)
        val entry = JSONObject().put("name", item.name).put("text", text)
        total += entry.toString().toByteArray().size
        withinLimit(total <= MAX_BYTES)
        texts.put(entry)
    }
    val options = JSONObject()
    val values = prefs.all
    for (key in ranges.keys + switches) values[key]?.let { options.put(key, it) }
    val result = JSONObject().put("relay", 1).put("texts", texts).put("options", options)
        .put("phrases", prefs.getString("phrases", defaultPhrases)).put("accent", look.accent.name)
        .put("motion", look.motion).put("snow", look.snow).put("fast", look.fast).put("scale", look.scale)
        .put("lite", look.lite).put("blur", look.blur).put("technical", look.technical)
        .toString().toByteArray()
    withinLimit(result.size <= MAX_BYTES)
    return result
}

private fun JSONObject.string(key: String) = (get(key) as String).also { require('\u0000' !in it) }

internal fun restore(ctx: Context, bytes: ByteArray): Appearance {
    withinLimit(bytes.size <= MAX_BYTES)
    val obj = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
    require(obj.getInt("relay") == 1)
    val list = obj.getJSONArray("texts")
    val phrases = obj.string("phrases")
    withinLimit(phrases.length <= 1000 && list.length() <= MAX_DOCS)
    val look = Appearance(
        AccentTone.valueOf(obj.string("accent")), obj.getBoolean("snow"), obj.getBoolean("motion"),
        obj.getBoolean("blur"), obj.getBoolean("fast"),
        obj.getDouble("scale").also { require(it.isFinite()) }.toFloat().coerceIn(.9f,1.2f),
        obj.getBoolean("lite"), obj.getBoolean("technical")
    )
    val editor = ctx.getSharedPreferences("public",0).edit().putString("phrases",phrases)
    val options = obj.getJSONObject("options")
    for ((key, range) in ranges) if (options.has(key)) editor.putInt(key, options.getInt(key).coerceIn(range))
    for (key in switches) if (options.has(key)) editor.putBoolean(key, options.getBoolean(key))

    // Validate the entire input before adding the first entry. Never modify previous items.
    val docs = List(list.length()) { i ->
        val doc = list.getJSONObject(i)
        val name = doc.string("name")
        val text = doc.string("text")
        require(name.isNotBlank() && name.length <= 100 && text.isNotBlank())
        withinLimit(text.length <= MAX_TEXT)
        name to text
    }
    val library = Library(ctx)
    val added = mutableListOf<LibraryItem>()
    try {
        for ((name, text) in docs) {
            val lines = userLines(text)
            val item = LibraryItem(UUID.randomUUID().toString(), name, null, 0, lines.size, 0)
            library.save(item,lines)
            added += item
        }
    } catch (e: Exception) {
        for (item in added) runCatching { library.remove(item) }
        throw e
    }
    editor.apply()
    return look
}
