package app.relay.ui

import org.json.JSONObject
import java.io.InputStream

private const val MAX_BYTES = 4_000_000

// Only these public preferences may cross the file boundary. A null range denotes a switch.
private val options = mapOf(
    "threshold1" to -30..-12, "threshold3" to -30..-12, "reduction" to 0..12,
    "gain0" to 25..100, "gain1" to 25..100, "gain3" to 25..100,
    "buffer" to 0..2, "speed" to 60..160,
    "mono" to null, "recover" to null, "systemVoice" to null,
)

internal fun encodeSettings(look: Appearance, preferences: Map<String, *>): ByteArray {
    val values = JSONObject()
    for (key in options.keys) preferences[key]?.let { values.put(key, it) }
    return JSONObject().put("relay", 1).put("options", values)
        .put("accent", look.accent.name).put("motion", look.motion).put("snow", look.snow)
        .put("fast", look.fast).put("scale", look.scale).put("lite", look.lite)
        .put("blur", look.blur).put("technical", look.technical).toString().toByteArray()
}

internal data class ImportedSettings(val look: Appearance, val values: Map<String, Any>)

internal fun readSettings(stream: InputStream): ImportedSettings {
    val bytes = ByteArray(MAX_BYTES + 1)
    var size = 0
    while (size < bytes.size) {
        val n = stream.read(bytes, size, bytes.size - size)
        if (n < 0) break
        require(n > 0)
        size += n
    }
    require(size <= MAX_BYTES)
    val obj = JSONObject(bytes.decodeToString(0, size, throwOnInvalidSequence = true))
    require(obj.getInt("relay") == 1)
    // Older v1 files also contain texts and phrases. Do not import them or require their presence.
    val look = Appearance(
        accent = AccentTone.valueOf(obj.getString("accent")),
        snow = obj.getBoolean("snow"), motion = obj.getBoolean("motion"),
        blur = obj.getBoolean("blur"), fast = obj.getBoolean("fast"),
        scale = obj.getDouble("scale").toFloat().also { require(it.isFinite()) }.coerceIn(.9f, 1.2f),
        lite = obj.getBoolean("lite"), technical = obj.getBoolean("technical"),
    )
    val data = obj.getJSONObject("options")
    val values = buildMap<String, Any> {
        for ((key, range) in options) {
            if (data.has(key)) put(key, if (range == null) data.getBoolean(key) else data.getInt(key).coerceIn(range))
        }
    }
    return ImportedSettings(look, values)
}
