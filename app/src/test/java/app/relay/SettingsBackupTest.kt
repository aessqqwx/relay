package app.relay

import app.relay.ui.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SettingsBackupTest {
    private val look = Appearance(AccentTone.Ice, snow = false, scale = 1.1f, technical = true)

    @Test fun settingsRoundTripExcludesPrivateDataAndMigrationFlags() {
        val bytes = encodeSettings(look, mapOf(
            "speed" to 130, "mono" to true, "phrases" to "private", "texts" to "private",
            "draftText" to "private", "address" to "private", "textsExported" to true,
        ))
        val json = JSONObject(bytes.decodeToString())
        assertFalse(json.has("texts"))
        assertFalse(json.has("phrases"))
        assertFalse(bytes.decodeToString().contains("private"))
        val restored = readSettings(bytes.inputStream())
        assertEquals(look, restored.look)
        assertEquals(mapOf("speed" to 130, "mono" to true), restored.values)
    }

    @Test fun oldBackupAppliesOnlyKnownSettings() {
        val old = """{
            "relay":1,"accent":"Ice","motion":true,"snow":false,"fast":true,"scale":1.1,
            "blur":true,"lite":false,"technical":true,
            "texts":[{"name":"Стих","text":"А\nБ"}],"phrases":"Повтори\nСтоп",
            "options":{"threshold1":-88,"speed":170,"recover":false,"draftText":"чужой","textsExported":true}
        }"""
        val restored = readSettings(old.byteInputStream())
        assertEquals(look, restored.look)
        assertEquals(mapOf("threshold1" to -30, "speed" to 160, "recover" to false), restored.values)
    }

    @Test fun rejectsUnknownVersionAndOversizedInput() {
        val json = JSONObject(encodeSettings(look, emptyMap<String, Any>()).decodeToString())
        assertThrows(IllegalArgumentException::class.java) {
            readSettings(json.put("relay", 2).toString().byteInputStream())
        }
        assertThrows(IllegalArgumentException::class.java) { readSettings(ByteArray(4_000_001).inputStream()) }
    }
}
