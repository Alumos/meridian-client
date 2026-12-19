package app.meridian.client.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class Session(val serverUrl: String, val token: String, val username: String)

private val Context.store by preferencesDataStore(name = "session")

/** The signed-in server and token, kept in app-private storage. */
class SessionStore(private val context: Context) {
    private val server = stringPreferencesKey("server_url")
    private val token = stringPreferencesKey("token")
    private val username = stringPreferencesKey("username")

    val session: Flow<Session?> = context.store.data.map { prefs ->
        val url = prefs[server]
        val tok = prefs[token]
        if (url != null && tok != null) Session(url, tok, prefs[username].orEmpty()) else null
    }

    /** The last server used, kept after signing out so it is filled in next time. */
    val lastServer: Flow<String?> = context.store.data.map { it[server] }

    suspend fun save(session: Session) {
        context.store.edit {
            it[server] = session.serverUrl
            it[token] = session.token
            it[username] = session.username
        }
    }

    suspend fun signOut() {
        context.store.edit {
            it.remove(token)
            it.remove(username)
        }
    }
}
