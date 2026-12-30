package com.calc.pvt.notes

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator

class NotesVaultTest {

    private fun testCrypto(): NotesCryptoManager {
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val key = keyGen.generateKey()
        return NotesCryptoManager { key }
    }

    @Test
    fun gzip_compressAndDecompressRoundTrip() {
        val sourceText = "Encrypted Calculator Vault • বাংলা + हिंदी + 123456\n".repeat(40)
        val sourceBytes = sourceText.toByteArray(Charsets.UTF_8)

        val compressed = NotesCryptoManager.compressGzip(sourceBytes)
        assertTrue(compressed.size < sourceBytes.size)

        val restored = NotesCryptoManager.decompressGzip(compressed)
        assertArrayEquals(sourceBytes, restored)
    }

    @Test
    fun pbkdf2_andConstantTimeComparisonVerifyCorrectly() {
        val crypto = testCrypto()
        val salt1 = crypto.generateSalt()
        val salt2 = crypto.generateSalt()
        assertEquals(NotesCryptoManager.PIN_SALT_BYTES, salt1.size)
        assertFalse(NotesCryptoManager.constantTimeEquals(salt1, salt2))

        val hash1 = crypto.hashPin("4829".toCharArray(), salt1)
        val hash2 = crypto.hashPin("4829".toCharArray(), salt2)
        assertEquals(32, hash1.size) // 256 bits
        assertFalse(NotesCryptoManager.constantTimeEquals(hash1, hash2))

        assertTrue(crypto.verifyPin("4829".toCharArray(), salt1, hash1))
        assertFalse(crypto.verifyPin("4828".toCharArray(), salt1, hash1))
        assertFalse(crypto.verifyPin("482".toCharArray(), salt1, hash1))

        assertTrue(NotesCryptoManager.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertFalse(NotesCryptoManager.constantTimeEquals(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(NotesCryptoManager.constantTimeEquals(byteArrayOf(1, 2), byteArrayOf(1, 2, 3)))
    }

    @Test
    fun aes256Gcm_randomIvAndTamperDetection() {
        val crypto = testCrypto()
        val plain = "{\"secret\":\"2732842\"}".toByteArray(Charsets.UTF_8)

        val cipher1 = crypto.encrypt(plain)
        val cipher2 = crypto.encrypt(plain)
        assertFalse(cipher1.contentEquals(cipher2)) // Random 12-byte IV every time

        assertArrayEquals(plain, crypto.decrypt(cipher1))
        assertArrayEquals(plain, crypto.decrypt(cipher2))

        // Flip a ciphertext bit and verify GCM authentication fails
        val tampered = cipher1.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        var authFailed = false
        try {
            crypto.decrypt(tampered)
        } catch (_: AEADBadTagException) {
            authFailed = true
        }
        assertTrue(authFailed)
    }

    @Test
    fun repository_crudSearchAndEncryptedReload() {
        val prefs = FakeSharedPreferences()
        val storage = InMemoryVaultStorage()
        val crypto = testCrypto()
        val repo = NotesRepository(prefs, crypto, storage, TestNotesCodec)

        assertTrue(repo.loadNotesBlocking().isEmpty())

        val n1 = repo.upsertNoteBlocking(null, "EMI Plan", "Monthly payment: 18,500", 1000L)
        val n2 = repo.upsertNoteBlocking(null, "Shopping GST", "Total 18% GST = 420.50", 2000L)

        // Encrypted storage bytes must NOT contain plaintext strings
        val rawEncrypted = storage.read()!!
        val rawStr = String(rawEncrypted, Charsets.ISO_8859_1)
        assertFalse(rawStr.contains("Monthly payment"))
        assertFalse(rawStr.contains("Shopping GST"))

        // Reload in a fresh repository instance using same encrypted storage + crypto key
        val reloaded = NotesRepository(prefs, crypto, storage, TestNotesCodec)
        val all = reloaded.loadNotesBlocking()
        assertEquals(2, all.size)
        assertEquals(n2.id, all[0].id) // Newest updatedAt first
        assertEquals(n1.id, all[1].id)

        // Update existing note preserves createdAt and moves it to top
        val updated = reloaded.upsertNoteBlocking(n1.id, "EMI Plan Updated", "Prepayment saved 1.2L", 3000L)
        assertEquals(1000L, updated.createdAt)
        assertEquals(3000L, updated.updatedAt)
        assertEquals(n1.id, reloaded.loadNotesBlocking()[0].id)

        // Case-insensitive search across title & body
        assertEquals(1, reloaded.search("prepayment").size)
        assertEquals(1, reloaded.search("shopping").size)
        assertEquals(2, reloaded.search("").size)

        // Delete persists cleanly
        assertTrue(reloaded.deleteNoteBlocking(n2.id))
        assertNull(reloaded.findById(n2.id))
        assertNotNull(reloaded.findById(n1.id))
        assertEquals(1, reloaded.search("").size)
    }

    @Test
    fun repository_lockAndStrictBiometricToggleLifecycle() {
        val prefs = FakeSharedPreferences()
        val repo = NotesRepository(prefs, testCrypto(), InMemoryVaultStorage(), TestNotesCodec)

        assertFalse(repo.isLockEnabled)
        assertFalse(repo.isBiometricEnabled)

        // Cannot turn on biometric unlock when lock itself is disabled
        repo.setBiometricEnabled(true)
        assertFalse(repo.isBiometricEnabled)

        // Reject too-short PIN
        assertFalse(repo.configurePinBlocking("123".toCharArray(), biometricEnabled = true))
        assertFalse(repo.isLockEnabled)

        // Configure 4-digit PIN with biometric ON
        assertTrue(repo.configurePinBlocking("2580".toCharArray(), biometricEnabled = true))
        assertTrue(repo.isLockEnabled)
        assertTrue(repo.isBiometricEnabled)
        assertTrue(repo.verifyPinBlocking("2580".toCharArray()))
        assertFalse(repo.verifyPinBlocking("0000".toCharArray()))

        // Toggle Biometric OFF while keeping PIN lock enabled
        repo.setBiometricEnabled(false)
        assertTrue(repo.isLockEnabled)
        assertFalse(repo.isBiometricEnabled)

        // Disable lock clears PIN & forces biometric OFF using non-blocking apply() only
        repo.disableLock()
        assertFalse(repo.isLockEnabled)
        assertFalse(repo.isBiometricEnabled)
        assertTrue(repo.isSessionUnlocked())
        assertFalse(repo.verifyPinBlocking("2580".toCharArray()))
        assertEquals(0, prefs.commitCallCount)
        assertTrue(prefs.applyCallCount > 0)
    }

    @Test
    fun repository_sessionUnlockRequiresExplicitUnlockAfterProcessRestart() {
        val prefs = FakeSharedPreferences()
        val storage = InMemoryVaultStorage()
        val crypto = testCrypto()
        val initialRepo = NotesRepository(prefs, crypto, storage, TestNotesCodec)
        assertTrue(initialRepo.configurePinBlocking("2580".toCharArray(), biometricEnabled = false))
        assertFalse(initialRepo.isSessionUnlocked())
        initialRepo.setSessionUnlocked(true)
        assertTrue(initialRepo.isSessionUnlocked())

        // Simulate fresh process restart with same persisted prefs: sessionUnlocked resets to false
        val restartedRepo = NotesRepository(prefs, crypto, storage, TestNotesCodec)
        assertTrue(restartedRepo.isLockEnabled)
        assertFalse(restartedRepo.isSessionUnlocked())
    }

    private class InMemoryVaultStorage : NotesRepository.VaultByteStorage {
        private var data: ByteArray? = null
        override fun read(): ByteArray? = data?.copyOf()
        override fun write(bytes: ByteArray) {
            data = bytes.copyOf()
        }
    }

    private object TestNotesCodec : NotesRepository.NotesCodec {
        private const val REC_SEP = "\u001E"
        private const val FIELD_SEP = "\u001F"

        override fun encode(notes: List<NoteItem>): String {
            return notes.joinToString(REC_SEP) { n ->
                listOf(n.id, n.title, n.body, n.createdAt.toString(), n.updatedAt.toString())
                    .joinToString(FIELD_SEP)
            }
        }

        override fun decode(rawJson: String): List<NoteItem> {
            if (rawJson.isEmpty()) return emptyList()
            return rawJson.split(REC_SEP).mapNotNull { rec ->
                val parts = rec.split(FIELD_SEP)
                if (parts.size != 5) null else NoteItem(
                    id = parts[0],
                    title = parts[1],
                    body = parts[2],
                    createdAt = parts[3].toLong(),
                    updatedAt = parts[4].toLong()
                )
            }
        }
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val map = HashMap<String, Any?>()
        var applyCallCount = 0
        var commitCallCount = 0

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                commitCallCount++
                flush()
                return true
            }

            override fun apply() {
                applyCallCount++
                flush()
            }

            private fun flush() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
