package com.example.habithack

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// AI-assisted example: Android Keystore AES-GCM encryption for the course's
// explicit password-prefill requirement. Use only on a trusted device.
class RememberedCredentials(context: Context) {
    private val alias = "habithack_remembered_credentials_v1"
    // Exclude the encrypted credentials from Android Auto Backup.
    private val file = AtomicFile(File(context.noBackupFilesDir, "hh_credentials.json"))

    private fun keyStore(): KeyStore {
        val store = KeyStore.getInstance("AndroidKeyStore")
        store.load(null)
        return store
    }

    private fun getKey(create: Boolean): SecretKey {
        val store = keyStore()
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) {
            return existing
        }
        if (!create) {
            throw IOException("Credential encryption key unavailable")
        }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    // Called only after successful Firebase login, and only if the switch is on.
    fun save(email: String, password: String) {
        val data = JSONObject()
            .put("email", email)
            .put("password", password)
            .toString()
            .toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getKey(create = true))
        val encrypted = cipher.doFinal(data)

        val stored = JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("data", Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .toString()
            .toByteArray(Charsets.UTF_8)

        val stream = file.startWrite()
        try {
            stream.write(stored)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    // Null means nothing has been remembered; other errors reach the login UI.
    fun read(): Pair<String, String>? {
        val bytes = try {
            file.readFully()
        } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return null
        }
        val stored = JSONObject(String(bytes, Charsets.UTF_8))
        val iv = Base64.decode(stored.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(stored.getString("data"), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getKey(create = false), GCMParameterSpec(128, iv))
        val data = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
        return Pair(data.getString("email"), data.getString("password"))
    }

    fun clear() {
        val store = keyStore()
        if (store.containsAlias(alias)) {
            store.deleteEntry(alias)
        }
        file.delete()
        if (file.baseFile.exists()) {
            throw IOException("Could not remove saved credentials")
        }
    }
}
