package com.salab.accounting.features.security

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class AccessRole(val id: String, val label: String) {
    OWNER("owner", "Owner"),
    STAFF("staff", "Staff");

    companion object {
        fun fromId(raw: String?): AccessRole =
            values().find { it.id == raw } ?: OWNER
    }
}

data class StaffPermissions(
    val hideProfit: Boolean = true,
    val hidePurchaseCost: Boolean = true,
    val hideBankBalances: Boolean = true,
    val lockSettingsAndBackup: Boolean = true,
    val lockDelete: Boolean = true
) {
    fun effectiveHideProfit(role: AccessRole): Boolean = role == AccessRole.STAFF && hideProfit
    fun effectiveHidePurchaseCost(role: AccessRole): Boolean = role == AccessRole.STAFF && hidePurchaseCost
    fun effectiveHideBankBalances(role: AccessRole): Boolean = role == AccessRole.STAFF && hideBankBalances
    fun effectiveLockSettingsAndBackup(role: AccessRole): Boolean = role == AccessRole.STAFF && lockSettingsAndBackup
    fun effectiveLockDelete(role: AccessRole): Boolean = role == AccessRole.STAFF && lockDelete
}

/**
 * Pure-JVM AES-256-GCM password-encrypted backup envelope codec (API 24+ & JDK 17 compatible).
 * Uses PBKDF2WithHmacSHA1 (100,000 iterations, 16-byte random salt) + AES/GCM/NoPadding (12-byte IV, 128-bit tag)
 * and a pure-Kotlin RFC-4648 Base64 codec (no API-26 java.util.Base64 or android.util.Base64 dependency).
 */
object BackupCrypto {

    const val FORMAT_TAG = "SALAB_ENC_V1"
    const val KDF_NAME = "PBKDF2WithHmacSHA1"
    const val CIPHER_NAME = "AES/GCM/NoPadding"
    const val DEFAULT_ITERATIONS = 100_000
    const val MIN_PASSWORD_LEN = 6
    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 1_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private val gson = Gson()
    private val mapType = object : TypeToken<Map<String, Any?>>() {}.type
    private val rng = SecureRandom()

    fun validatePassword(password: String): String? {
        if (password.isBlank()) return "Password khali nahi ho sakta."
        if (password.length < MIN_PASSWORD_LEN) return "Kam se kam $MIN_PASSWORD_LEN characters ka password rakhein."
        return null
    }

    private val HEADER_FORMAT_RE = Regex("\"format\"\\s*:\\s*\"$FORMAT_TAG\"")
    private val HEADER_CT_RE = Regex("\"ct\"\\s*:\\s*\"")

    fun isEncryptedBackup(rawText: String): Boolean {
        val trimmed = rawText.trimStart()
        if (!trimmed.startsWith("{")) return false
        val head = trimmed.take(1024)
        if (HEADER_FORMAT_RE.containsMatchIn(head) && (HEADER_CT_RE.containsMatchIn(head) || trimmed.contains("\"ct\":"))) {
            return true
        }
        if (trimmed.length > 512 * 1024) return false
        return try {
            val map: Map<String, Any?> = gson.fromJson(trimmed, mapType) ?: return false
            map["format"] == FORMAT_TAG
        } catch (_: Exception) {
            false
        }
    }

    fun buildEncryptedFileName(prefix: String = "Salab_Encrypted", timestampLabel: String): String {
        val safePrefix = prefix.trim()
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(30)
            .ifBlank { "Salab_Encrypted" }
        val safeTs = timestampLabel.trim()
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .take(20)
            .ifBlank { "backup" }
        return "${safePrefix}_${safeTs}.salabenc"
    }

    private fun deriveAesKey(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            val skf = SecretKeyFactory.getInstance(KDF_NAME)
            val keyBytes = skf.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun encryptJson(
        plainJson: String,
        password: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): String {
        val pwErr = validatePassword(password)
        if (pwErr != null) throw IllegalArgumentException(pwErr)
        val safeIter = iterations.coerceIn(MIN_ITERATIONS, MAX_ITERATIONS)
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveAesKey(password, salt, safeIter)
        val cipher = Cipher.getInstance(CIPHER_NAME)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val cipherBytes = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val envelope = linkedMapOf<String, Any>(
            "format" to FORMAT_TAG,
            "kdf" to KDF_NAME,
            "iter" to safeIter,
            "cipher" to CIPHER_NAME,
            "salt" to encodeBase64(salt),
            "iv" to encodeBase64(iv),
            "ct" to encodeBase64(cipherBytes)
        )
        return gson.toJson(envelope)
    }

    fun decryptJson(envelopeJson: String, password: String): String {
        if (password.isBlank()) throw SecurityException("Password enter karein.")
        val map: Map<String, Any?> = try {
            gson.fromJson(envelopeJson.trim(), mapType)
                ?: throw SecurityException("Invalid encrypted backup file.")
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            throw SecurityException("Encrypted backup JSON read nahi ho saka.")
        }
        val format = map["format"]?.toString().orEmpty()
        if (format != FORMAT_TAG) throw SecurityException("Unsupported backup format: $format")
        val kdf = map["kdf"]?.toString().orEmpty()
        if (kdf != KDF_NAME) throw SecurityException("Unsupported KDF: $kdf")
        val iterRaw = (map["iter"] as? Number)?.toInt() ?: DEFAULT_ITERATIONS
        if (iterRaw !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw SecurityException("Invalid KDF iterations: $iterRaw")
        }
        val saltB64 = map["salt"]?.toString().orEmpty()
        val ivB64 = map["iv"]?.toString().orEmpty()
        val ctB64 = map["ct"]?.toString().orEmpty()
        if (saltB64.isEmpty() || ivB64.isEmpty() || ctB64.isEmpty()) {
            throw SecurityException("Encrypted backup metadata incomplete hai.")
        }
        return try {
            val salt = decodeBase64(saltB64)
            val iv = decodeBase64(ivB64)
            val ct = decodeBase64(ctB64)
            if (salt.size < 8 || iv.size != IV_BYTES || ct.size < 16) {
                throw SecurityException("Encrypted backup file corrupted hai.")
            }
            val key = deriveAesKey(password, salt, iterRaw)
            val cipher = Cipher.getInstance(CIPHER_NAME)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            throw SecurityException("Galat password ya tampered/corrupted backup file.")
        }
    }

    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> "${(safe + 512L) / 1024L} KB"
            else -> "%.1f MB".format(Locale.US, safe.toDouble() / (1024.0 * 1024.0))
        }
    }

    fun encodeBase64(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
            sb.append(if (has1) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (has2) B64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun b64Value(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch.code - 'A'.code
        in 'a'..'z' -> ch.code - 'a'.code + 26
        in '0'..'9' -> ch.code - '0'.code + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }

    fun decodeBase64(encoded: String): ByteArray {
        val clean = encoded.filterNot { it == '\r' || it == '\n' || it == ' ' || it == '\t' }
        if (clean.isEmpty()) return ByteArray(0)
        if (clean.length % 4 != 0) throw IllegalArgumentException("Invalid Base64 length")
        val out = ArrayList<Byte>((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val v0 = b64Value(clean[i])
            val v1 = b64Value(clean[i + 1])
            val c2 = clean[i + 2]
            val c3 = clean[i + 3]
            val pad2 = c2 == '='
            val pad3 = c3 == '='
            val v2 = if (pad2) 0 else b64Value(c2)
            val v3 = if (pad3) 0 else b64Value(c3)
            if (v0 < 0 || v1 < 0 || v2 < 0 || v3 < 0 || (pad2 && !pad3)) {
                throw IllegalArgumentException("Invalid Base64 character")
            }
            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            out.add(((triple ushr 16) and 0xFF).toByte())
            if (!pad2) out.add(((triple ushr 8) and 0xFF).toByte())
            if (!pad3) out.add((triple and 0xFF).toByte())
            i += 4
        }
        return out.toByteArray()
    }
}
