package com.deep.expense.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** K2/K4/K5: Keystore-wrapped secrets, at-rest encryption for receipts, passphrase encryption for backups. */
object Crypto {
    private const val ALIAS = "expense_master_v1"
    private const val PREFS = "secure_store"

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return gen.generateKey()
    }

    fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        return c.iv + c.doFinal(plain)
    }

    fun unwrap(blob: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
        return c.doFinal(blob.copyOfRange(12, blob.size))
    }

    fun putSecret(context: Context, name: String, value: String?) {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (value == null) p.remove(name) else p.putString(name, Base64.encodeToString(wrap(value.toByteArray()), Base64.NO_WRAP))
        p.apply()
    }

    fun getSecret(context: Context, name: String): String? {
        val s = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null) ?: return null
        return runCatching { String(unwrap(Base64.decode(s, Base64.NO_WRAP))) }.getOrNull()
    }

    fun databasePassphrase(context: Context): ByteArray {
        getSecret(context, "db_pass")?.let { return Base64.decode(it, Base64.NO_WRAP) }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        putSecret(context, "db_pass", Base64.encodeToString(raw, Base64.NO_WRAP))
        return raw
    }

    // ---- passphrase-based (backups must be restorable on a new phone, so not Keystore-bound)
    private val MAGIC = "EXPT1".toByteArray()

    private fun derive(pass: CharArray, salt: ByteArray): SecretKeySpec {
        val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val k = f.generateSecret(PBEKeySpec(pass, salt, 120_000, 256)).encoded
        return SecretKeySpec(k, "AES")
    }

    fun encryptWithPassphrase(plain: ByteArray, pass: String): ByteArray {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, derive(pass.toCharArray(), salt), GCMParameterSpec(128, iv))
        return MAGIC + salt + iv + c.doFinal(plain)
    }

    fun decryptWithPassphrase(blob: ByteArray, pass: String): ByteArray {
        require(blob.size > 33 && blob.copyOfRange(0, 5).contentEquals(MAGIC)) { "Not an Expense Tracker backup" }
        val salt = blob.copyOfRange(5, 21); val iv = blob.copyOfRange(21, 33)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, derive(pass.toCharArray(), salt), GCMParameterSpec(128, iv))
        return c.doFinal(blob.copyOfRange(33, blob.size))
    }
}
