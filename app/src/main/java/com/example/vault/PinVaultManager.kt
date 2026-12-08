package com.example.vault

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ghost_vault_prefs"
)

class PinVaultManager(context: Context) {

    private val appContext = context.applicationContext
    private val saltKey = stringPreferencesKey("vault_pin_salt")
    private val hashKey = stringPreferencesKey("vault_pin_hash")

    val hasPinSetFlow: Flow<Boolean> = appContext.vaultDataStore.data.map { prefs ->
        !prefs[saltKey].isNullOrBlank() && !prefs[hashKey].isNullOrBlank()
    }

    suspend fun setPin(pin: String) {
        require(pin.length == REQUIRED_PIN_LENGTH) {
            "Password must be exactly $REQUIRED_PIN_LENGTH characters."
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val digest = hashPin(pin, salt)
        appContext.vaultDataStore.edit { prefs ->
            prefs[saltKey] = Base64.encodeToString(salt, Base64.NO_WRAP)
            prefs[hashKey] = Base64.encodeToString(digest, Base64.NO_WRAP)
        }
    }

    suspend fun verifyPin(pin: String): Boolean {
        if (pin.length != REQUIRED_PIN_LENGTH) return false
        val prefs = appContext.vaultDataStore.data.first()
        val saltEncoded = prefs[saltKey] ?: return false
        val hashEncoded = prefs[hashKey] ?: return false

        val salt = runCatching { Base64.decode(saltEncoded, Base64.NO_WRAP) }.getOrNull() ?: return false
        val expectedHash = runCatching { Base64.decode(hashEncoded, Base64.NO_WRAP) }.getOrNull() ?: return false
        val candidateHash = hashPin(pin, salt)
        return MessageDigest.isEqual(expectedHash, candidateHash)
    }

    suspend fun changePin(currentPin: String, newPin: String): Boolean {
        if (!verifyPin(currentPin)) return false
        setPin(newPin)
        return true
    }

    private fun hashPin(pin: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(pin.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    companion object {
        const val REQUIRED_PIN_LENGTH = 6
    }
}
