package app.meridian.client.ui.player

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The model that translates subtitles, and how; its key is kept apart in [ApiKey]. */
data class AiSettings(
    val baseUrl: String = "",
    val model: String = "",
    val language: String = LANGUAGES.first().first,
    val aheadMinutes: Int = 3,
    /** Keeps the original under the translation. */
    val bilingual: Boolean = true,
    /** Translates foreign subtitles without being asked. */
    val auto: Boolean = false,
) {
    val ready: Boolean get() = (baseUrl.startsWith("http://") || baseUrl.startsWith("https://")) && model.isNotBlank()

    /** Whether a track in [code] is already in the viewer's language. */
    fun speaks(code: String?): Boolean =
        code != null && code.substringBefore('-') == LANGUAGES.firstOrNull { it.first == language }?.second

    fun save(prefs: SharedPreferences) = prefs.edit {
        putString("ai_base_url", baseUrl)
        putString("ai_model", model)
        putString("ai_language", language)
        putInt("ai_ahead_minutes", aheadMinutes)
        putBoolean("ai_bilingual", bilingual)
        putBoolean("ai_auto", auto)
    }

    companion object {
        /** Target languages, as the model is told and shown, to the language code of tracks. */
        val LANGUAGES = listOf("简体中文" to "zh", "繁體中文" to "zh", "English" to "en", "日本語" to "ja")
        val AHEAD = listOf(1, 3, 5, 10)

        fun read(prefs: SharedPreferences): AiSettings {
            val d = AiSettings()
            return AiSettings(
                baseUrl = prefs.getString("ai_base_url", null) ?: d.baseUrl,
                model = prefs.getString("ai_model", null) ?: d.model,
                language = prefs.getString("ai_language", null)?.takeIf { l -> LANGUAGES.any { it.first == l } } ?: d.language,
                aheadMinutes = prefs.getInt("ai_ahead_minutes", d.aheadMinutes).takeIf { it in AHEAD } ?: d.aheadMinutes,
                bilingual = prefs.getBoolean("ai_bilingual", d.bilingual),
                auto = prefs.getBoolean("ai_auto", d.auto),
            )
        }
    }
}

/** The model service's key, encrypted with one that never leaves the device's key store. */
internal object ApiKey {
    private const val NAME = "ai_key"
    private const val STORE = "AndroidKeyStore"
    private const val ALIAS = "ai_key"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12

    /** Empty when there is none, or when the device can no longer decrypt it. */
    fun read(prefs: SharedPreferences): String {
        val stored = prefs.getString(NAME, null) ?: return ""
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
        } catch (_: GeneralSecurityException) {
            ""
        } catch (_: IllegalArgumentException) {
            ""
        }
    }

    fun save(prefs: SharedPreferences, key: String) {
        if (key.isBlank()) {
            prefs.edit { remove(NAME) }
            return
        }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val bytes = cipher.iv + cipher.doFinal(key.trim().toByteArray())
        prefs.edit { putString(NAME, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }
}
