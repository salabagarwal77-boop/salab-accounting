package com.salab.accounting

import com.salab.accounting.features.security.AccessRole
import com.salab.accounting.features.security.BackupCrypto
import com.salab.accounting.features.security.StaffPermissions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SecurityAndBackupCryptoTest {

    @Test
    fun base64Roundtrip_handlesEmptyAndUtf8AndBinary() {
        assertEquals("", BackupCrypto.encodeBase64(ByteArray(0)))
        assertArrayEquals(ByteArray(0), BackupCrypto.decodeBase64(""))
        val samples = listOf(
            "a".toByteArray(),
            "ab".toByteArray(),
            "abc".toByteArray(),
            "Salab ₹ बकाया OM HOSIERY".toByteArray(Charsets.UTF_8),
            ByteArray(256) { it.toByte() }
        )
        for (raw in samples) {
            val enc = BackupCrypto.encodeBase64(raw)
            assertArrayEquals(raw, BackupCrypto.decodeBase64(enc))
        }
    }

    @Test
    fun aesGcmEncryptDecrypt_roundTripsUtf8Json() {
        val plain = """{"app":"Salab Accounting","firm":"OM HOSIERY ₹","note":"बकाया क्लियर"}"""
        val env = BackupCrypto.encryptJson(plain, "Secret#123", iterations = 10_000)
        assertTrue(BackupCrypto.isEncryptedBackup(env))
        assertFalse(BackupCrypto.isEncryptedBackup(plain))
        val out = BackupCrypto.decryptJson(env, "Secret#123")
        assertEquals(plain, out)
    }

    @Test(expected = SecurityException::class)
    fun aesGcmDecrypt_rejectsWrongPassword() {
        val env = BackupCrypto.encryptJson("""{"firms":[]}""", "CorrectPass1", iterations = 10_000)
        BackupCrypto.decryptJson(env, "WrongPass2")
    }

    @Test(expected = SecurityException::class)
    fun aesGcmDecrypt_rejectsTamperedCiphertext() {
        val env = BackupCrypto.encryptJson("""{"firms":[{"name":"Om"}]}""", "MyStrongPw1", iterations = 10_000)
        val marker = "\"ct\":\""
        val idx = env.indexOf(marker) + marker.length
        val flippedChar = if (env[idx] == 'A') 'B' else 'A'
        val tampered = env.substring(0, idx) + flippedChar + env.substring(idx + 1)
        BackupCrypto.decryptJson(tampered, "MyStrongPw1")
    }

    @Test
    fun passwordValidationAndFileName_workProperly() {
        assertNotNull(BackupCrypto.validatePassword(""))
        assertNotNull(BackupCrypto.validatePassword("12345"))
        assertNull(BackupCrypto.validatePassword("123456"))
        val name = BackupCrypto.buildEncryptedFileName("Om Hosiery", "20261231_0900")
        assertEquals("Om_Hosiery_20261231_0900.salabenc", name)
    }

    @Test
    fun staffPermissions_enforceRestrictionsOnlyForStaffRole() {
        val perms = StaffPermissions(
            hideProfit = true,
            hidePurchaseCost = true,
            hideBankBalances = false,
            lockSettingsAndBackup = true,
            lockDelete = true
        )
        assertFalse(perms.effectiveHideProfit(AccessRole.OWNER))
        assertFalse(perms.effectiveHidePurchaseCost(AccessRole.OWNER))
        assertFalse(perms.effectiveLockDelete(AccessRole.OWNER))
        assertFalse(perms.effectiveLockSettingsAndBackup(AccessRole.OWNER))

        assertTrue(perms.effectiveHideProfit(AccessRole.STAFF))
        assertTrue(perms.effectiveHidePurchaseCost(AccessRole.STAFF))
        assertFalse(perms.effectiveHideBankBalances(AccessRole.STAFF))
        assertTrue(perms.effectiveLockDelete(AccessRole.STAFF))
        assertTrue(perms.effectiveLockSettingsAndBackup(AccessRole.STAFF))
    }

    @Test
    fun isEncryptedBackup_detectsEnvelopeViaHeaderFastPath() {
        val largePlain = "{" + "\"firms\":[],\"pad\":\"" + "x".repeat(600_000) + "\"}"
        assertFalse(BackupCrypto.isEncryptedBackup(largePlain))
        val largeEnc = "{" + "\"format\":\"SALAB_ENC_V1\",\"kdf\":\"PBKDF2WithHmacSHA1\",\"ct\":\"" + "A".repeat(600_000) + "\"}"
        assertTrue(BackupCrypto.isEncryptedBackup(largeEnc))
    }
}
