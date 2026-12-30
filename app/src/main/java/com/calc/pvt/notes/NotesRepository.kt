package com.calc.pvt.notes

import android.content.Context
import android.content.SharedPreferences
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.security.InternalVaultCodec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Arrays
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Encrypted Notes Vault repository managing:
 * - GZIP + AES-256-GCM note storage off the Main Thread
 * - PBKDF2WithHmacSHA256 PIN configuration/verification & strict Biometric ON/OFF toggle
 * - In-memory decrypted snapshot with CRUD & live search
 */
class NotesRepository internal constructor(
    private val prefs: SharedPreferences,
    private val crypto: NotesCryptoManager,
    private val vaultStorage: VaultByteStorage,
    private val codec: NotesCodec = OrgJsonNotesCodec
) {

    interface VaultByteStorage {
        fun read(): ByteArray?
        fun write(bytes: ByteArray)
    }

    interface NotesCodec {
        fun encode(notes: List<NoteItem>): String
        fun decode(rawJson: String): List<NoteItem>
    }

    private val lock = Any()
    private var cachedNotes: MutableList<NoteItem>? = null
    @Volatile
    private var sessionUnlocked: Boolean = false

    private val keyPinHash: String get() = InternalVaultCodec.notesKeyPinHash()
    private val keyPinSalt: String get() = InternalVaultCodec.notesKeyPinSalt()
    private val keyBiometricEnabled: String get() = InternalVaultCodec.notesKeyBioEnabled()

    val isLockEnabled: Boolean
        get() = !prefs.getString(keyPinHash, null).isNullOrEmpty() &&
            !prefs.getString(keyPinSalt, null).isNullOrEmpty()

    fun isSessionUnlocked(): Boolean = !isLockEnabled || sessionUnlocked

    fun setSessionUnlocked(unlocked: Boolean) {
        sessionUnlocked = unlocked
    }

    /**
     * Strictly enforced: biometric unlock can only be ON when vault lock itself is enabled
     * and the user explicitly enabled biometric unlock.
     */
    val isBiometricEnabled: Boolean
        get() = isLockEnabled && prefs.getBoolean(keyBiometricEnabled, false)

    fun setBiometricEnabled(enabled: Boolean) {
        val effective = enabled && isLockEnabled
        prefs.edit().putBoolean(keyBiometricEnabled, effective).apply()
    }

    fun disableLock() {
        sessionUnlocked = true
        prefs.edit()
            .remove(keyPinHash)
            .remove(keyPinSalt)
            .putBoolean(keyBiometricEnabled, false)
            .apply()
    }

    fun configurePinAsync(
        pinChars: CharArray,
        biometricEnabled: Boolean,
        cancelFlag: AtomicBoolean? = null,
        onComplete: (Boolean) -> Unit
    ) {
        val copy = pinChars.copyOf()
        Arrays.fill(pinChars, '\u0000')
        AppExecutors.runIo {
            val ok = try {
                if (cancelFlag?.get() == true) {
                    false
                } else {
                    configurePinBlocking(copy, biometricEnabled)
                }
            } finally {
                Arrays.fill(copy, '\u0000')
            }
            if (cancelFlag?.get() != true) {
                AppExecutors.postMain {
                    if (cancelFlag?.get() != true) {
                        onComplete(ok)
                    }
                }
            }
        }
    }

    internal fun configurePinBlocking(pinChars: CharArray, biometricEnabled: Boolean): Boolean {
        if (pinChars.size < MIN_PIN_LENGTH) return false
        val salt = crypto.generateSalt()
        val hash = crypto.hashPin(pinChars, salt)
        return try {
            prefs.edit()
                .putString(keyPinSalt, NotesCryptoManager.encodeBase64(salt))
                .putString(keyPinHash, NotesCryptoManager.encodeBase64(hash))
                .putBoolean(keyBiometricEnabled, biometricEnabled)
                .apply()
            true
        } finally {
            Arrays.fill(hash, 0.toByte())
        }
    }

    fun verifyPinAsync(
        pinChars: CharArray,
        cancelFlag: AtomicBoolean? = null,
        onResult: (Boolean) -> Unit
    ) {
        val copy = pinChars.copyOf()
        Arrays.fill(pinChars, '\u0000')
        AppExecutors.runIo {
            val verified = try {
                if (cancelFlag?.get() == true) {
                    false
                } else {
                    verifyPinBlocking(copy)
                }
            } finally {
                Arrays.fill(copy, '\u0000')
            }
            if (cancelFlag?.get() != true) {
                AppExecutors.postMain {
                    if (cancelFlag?.get() != true) {
                        onResult(verified)
                    }
                }
            }
        }
    }

    internal fun verifyPinBlocking(pinChars: CharArray): Boolean {
        val saltStr = prefs.getString(keyPinSalt, null) ?: return false
        val hashStr = prefs.getString(keyPinHash, null) ?: return false
        return try {
            val salt = NotesCryptoManager.decodeBase64(saltStr)
            val expectedHash = NotesCryptoManager.decodeBase64(hashStr)
            crypto.verifyPin(pinChars, salt, expectedHash)
        } catch (_: Exception) {
            false
        }
    }

    fun loadNotesAsync(
        cancelFlag: AtomicBoolean? = null,
        onLoaded: (Result<List<NoteItem>>) -> Unit
    ) {
        AppExecutors.runIo {
            if (cancelFlag?.get() == true) return@runIo
            val result = try {
                Result.success(loadNotesBlocking())
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (cancelFlag?.get() != true) {
                AppExecutors.postMain {
                    if (cancelFlag?.get() != true) {
                        onLoaded(result)
                    }
                }
            }
        }
    }

    internal fun loadNotesBlocking(): List<NoteItem> = synchronized(lock) {
        val existing = cachedNotes
        if (existing != null) {
            return existing.sortedByDescending { it.updatedAt }
        }
        val encrypted = vaultStorage.read()
        val loaded = if (encrypted == null || encrypted.isEmpty()) {
            mutableListOf()
        } else {
            val jsonBytes = crypto.decrypt(encrypted)
            codec.decode(String(jsonBytes, Charsets.UTF_8)).toMutableList()
        }
        loaded.sortByDescending { it.updatedAt }
        cachedNotes = loaded
        loaded.toList()
    }

    fun upsertNoteAsync(
        id: String?,
        title: String,
        body: String,
        timestampMillis: Long = System.currentTimeMillis(),
        onSaved: ((Result<NoteItem>) -> Unit)? = null
    ) {
        AppExecutors.runIo {
            val result = try {
                Result.success(upsertNoteBlocking(id, title, body, timestampMillis))
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (onSaved != null) {
                AppExecutors.postMain { onSaved(result) }
            }
        }
    }

    internal fun upsertNoteBlocking(
        id: String?,
        title: String,
        body: String,
        timestampMillis: Long = System.currentTimeMillis()
    ): NoteItem = synchronized(lock) {
        val list = ensureLoadedLocked()
        val existingIdx = if (id != null) list.indexOfFirst { it.id == id } else -1

        val note = if (existingIdx >= 0) {
            val prev = list[existingIdx]
            prev.copy(
                title = title,
                body = body,
                updatedAt = timestampMillis
            ).also { list[existingIdx] = it }
        } else {
            NoteItem(
                id = id ?: UUID.randomUUID().toString(),
                title = title,
                body = body,
                createdAt = timestampMillis,
                updatedAt = timestampMillis
            ).also { list.add(0, it) }
        }

        list.sortByDescending { it.updatedAt }
        persistEncryptedLocked(list)
        note
    }

    fun deleteNoteAsync(
        id: String,
        onDeleted: ((Result<Boolean>) -> Unit)? = null
    ) {
        AppExecutors.runIo {
            val result = try {
                Result.success(deleteNoteBlocking(id))
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (onDeleted != null) {
                AppExecutors.postMain { onDeleted(result) }
            }
        }
    }

    internal fun deleteNoteBlocking(id: String): Boolean = synchronized(lock) {
        val list = ensureLoadedLocked()
        val removed = list.removeAll { it.id == id }
        if (removed) {
            persistEncryptedLocked(list)
        }
        removed
    }

    fun findById(id: String): NoteItem? = synchronized(lock) {
        ensureLoadedLocked().firstOrNull { it.id == id }
    }

    fun findByIdAsync(
        id: String,
        cancelFlag: AtomicBoolean? = null,
        onLoaded: (NoteItem?) -> Unit
    ) {
        val fastCached = synchronized(lock) {
            cachedNotes?.firstOrNull { it.id == id }
        }
        val isAlreadyLoaded = synchronized(lock) { cachedNotes != null }
        if (isAlreadyLoaded) {
            onLoaded(fastCached)
            return
        }
        AppExecutors.runIo {
            if (cancelFlag?.get() == true) return@runIo
            val note = try {
                findById(id)
            } catch (_: Exception) {
                null
            }
            if (cancelFlag?.get() != true) {
                AppExecutors.postMain {
                    if (cancelFlag?.get() != true) {
                        onLoaded(note)
                    }
                }
            }
        }
    }

    fun search(query: String): List<NoteItem> = synchronized(lock) {
        val all = ensureLoadedLocked().sortedByDescending { it.updatedAt }
        val q = query.trim()
        if (q.isEmpty()) return all
        all.filter {
            it.title.contains(q, ignoreCase = true) || it.body.contains(q, ignoreCase = true)
        }
    }

    fun clearSessionCache() = synchronized(lock) {
        cachedNotes = null
    }

    private fun ensureLoadedLocked(): MutableList<NoteItem> {
        val existing = cachedNotes
        if (existing != null) return existing
        loadNotesBlocking()
        return cachedNotes ?: mutableListOf<NoteItem>().also { cachedNotes = it }
    }

    private fun persistEncryptedLocked(notes: List<NoteItem>) {
        val jsonStr = codec.encode(notes)
        val encrypted = crypto.encrypt(jsonStr.toByteArray(Charsets.UTF_8))
        vaultStorage.write(encrypted)
    }

    private class FileVaultByteStorage(private val vaultFile: File) : VaultByteStorage {
        override fun read(): ByteArray? {
            if (!vaultFile.exists()) return null
            return vaultFile.readBytes()
        }

        override fun write(bytes: ByteArray) {
            val parent = vaultFile.parentFile
            if (parent != null && !parent.exists()) {
                parent.mkdirs()
            }
            val tmpFile = File(parent, "${vaultFile.name}.tmp")
            tmpFile.writeBytes(bytes)
            if (!tmpFile.renameTo(vaultFile)) {
                vaultFile.writeBytes(bytes)
                tmpFile.delete()
            }
        }
    }

    private object OrgJsonNotesCodec : NotesCodec {
        override fun encode(notes: List<NoteItem>): String {
            val array = JSONArray()
            for (note in notes) {
                val obj = JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("body", note.body)
                    .put("createdAt", note.createdAt)
                    .put("updatedAt", note.updatedAt)
                array.put(obj)
            }
            return array.toString()
        }

        override fun decode(rawJson: String): List<NoteItem> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty()) return emptyList()
            val array = JSONArray(trimmed)
            val result = ArrayList<NoteItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                if (id.isEmpty()) continue
                result.add(
                    NoteItem(
                        id = id,
                        title = obj.optString("title", ""),
                        body = obj.optString("body", ""),
                        createdAt = obj.optLong("createdAt", 0L),
                        updatedAt = obj.optLong("updatedAt", 0L)
                    )
                )
            }
            return result
        }
    }

    companion object {
        const val MIN_PIN_LENGTH = 4
        const val MAX_PIN_LENGTH = 8

        @Volatile
        private var instance: NotesRepository? = null

        fun getInstance(context: Context): NotesRepository {
            return instance ?: synchronized(this) {
                val appCtx = context.applicationContext
                instance ?: NotesRepository(
                    prefs = appCtx.getSharedPreferences(
                        InternalVaultCodec.notesPrefsName(),
                        Context.MODE_PRIVATE
                    ),
                    crypto = NotesCryptoManager(),
                    vaultStorage = FileVaultByteStorage(
                        File(appCtx.filesDir, InternalVaultCodec.notesVaultFile())
                    )
                ).also { instance = it }
            }
        }
    }
}
