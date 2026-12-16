package tieplate.app.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Who is signed in, where, and how this device identifies itself. */
@Serializable
data class Session(
    val mode: Mode,
    val serverUrl: String = "",
    val token: String = "",
    val userId: String,
    val username: String,
    val displayName: String,
    val qualification: String? = null,
    val role: String,
    val railroadId: String,
    val railroadName: String,
    val keyRegistered: Boolean = false,
) {
    @Serializable
    enum class Mode { SERVER, DEMO }
}

class Settings(
    private val prefs: SharedPreferences,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _session = MutableStateFlow(load())
    val session: StateFlow<Session?> = _session.asStateFlow()

    /** A random identifier for this installation; it names the device in its record chain. */
    val deviceId: String
        get() =
            prefs.getString("device_id", null) ?: ("android-" + UUID.randomUUID()).also {
                prefs.edit { putString("device_id", it) }
            }

    var lastPulledSeq: Long
        get() = prefs.getLong("last_pulled_seq", 0)
        set(v) = prefs.edit { putLong("last_pulled_seq", v) }

    var lastSyncAt: Long
        get() = prefs.getLong("last_sync_at", 0)
        set(v) = prefs.edit { putLong("last_sync_at", v) }

    var lastSyncError: String?
        get() = prefs.getString("last_sync_error", null)
        set(v) = prefs.edit { putString("last_sync_error", v) }

    fun save(s: Session?) {
        prefs.edit {
            if (s == null) remove("session") else putString("session", json.encodeToString(Session.serializer(), s))
        }
        _session.value = s
    }

    private fun load(): Session? =
        prefs.getString("session", null)?.let {
            runCatching { json.decodeFromString(Session.serializer(), it) }.getOrNull()
        }
}
