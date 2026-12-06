package dev.maagent.history

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Only a person-confirmed UI action writes; nothing in the planner invokes this store. */
class ConversationVault(context: Context) {
    private val base = File(context.applicationContext.noBackupFilesDir, "selected-turns.vault")
    private val file = AtomicFile(base)

    internal suspend fun open(): List<ArchivedTurn> = withContext(Dispatchers.IO) {
        synchronized(lock) { read() }
    }

    internal suspend fun save(command: String, outcome: ArchiveOutcome) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            coroutineContext.ensureActive()
            val display = ArchivePolicy.commandForDisplay(command) ?: throw IllegalArgumentException("Invalid archive turn")
            val turn = ArchivedTurn(display, outcome, System.currentTimeMillis())
            val revised = ArchivePolicy.append(read(), turn)
            coroutineContext.ensureActive()
            write(revised)
            // AtomicFile reports some write/rename errors internally; never show a success
            // until the just-written encrypted state can be opened and compared in memory.
            if (read() != revised) throw IOException("Archive write could not be verified")
        }
    }

    suspend fun erase() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            // Cryptographic erasure first. The archive key is unrelated to the note store.
            val ks = keyStore()
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
            if (keyStore().containsAlias(KEY_ALIAS)) throw IOException("Archive key deletion could not be verified")
            file.delete()
            if (exists()) throw IOException("Archive file deletion could not be verified")
        }
    }

    private fun exists(): Boolean = base.exists() || File(base.path + ".new").exists() || File(base.path + ".bak").exists()

    private fun read(): List<ArchivedTurn> {
        val encrypted = try {
            file.openRead().use { input ->
                val bytes = ByteArray(MAX_FILE_BYTES + 1)
                var read = 0
                while (read < bytes.size) {
                    val count = input.read(bytes, read, bytes.size - read)
                    if (count == -1) break
                    if (count == 0) throw IOException("Unreadable archive file")
                    read += count
                }
                if (read !in MIN_FILE_BYTES..MAX_FILE_BYTES) throw IOException("Unsupported archive size")
                bytes.copyOf(read)
            }
        } catch (e: FileNotFoundException) {
            if (exists()) throw e
            return emptyList()
        }
        if (encrypted[0] != VERSION) throw IOException("Unsupported archive version")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = encrypted.copyOfRange(1, 1 + IV_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(TAG_BYTES * 8, iv))
        cipher.updateAAD(aad)
        val plain = cipher.doFinal(encrypted, 1 + IV_BYTES, encrypted.size - 1 - IV_BYTES)
        return try { ArchivePolicy.decode(plain) } finally { plain.fill(0) }
    }

    private fun write(entries: List<ArchivedTurn>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        // Android Keystore generates a fresh randomized IV for this encryption.
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        cipher.updateAAD(aad)
        val plaintext = ArchivePolicy.encode(entries)
        val encrypted = try { cipher.doFinal(plaintext) } finally { plaintext.fill(0) }
        val iv = cipher.iv
        if (iv.size != IV_BYTES || encrypted.size !in 1 + TAG_BYTES..ArchivePolicy.MAX_PLAINTEXT_BYTES + TAG_BYTES) {
            throw IOException("Unsupported archive encoding")
        }
        val output = file.startWrite()
        try {
            output.write(VERSION.toInt())
            output.write(iv)
            output.write(encrypted)
            file.finishWrite(output)
        } catch (e: Exception) {
            file.failWrite(output)
            throw e
        }
    }

    private fun key(create: Boolean): SecretKey {
        val ks = keyStore()
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) throw IOException("Archive key unavailable")
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build())
            generateKey()
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private companion object {
        val lock = Any()
        const val KEY_ALIAS = "ma-agent-manually-selected-turns-v1"
        const val VERSION: Byte = 1
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
        const val MIN_FILE_BYTES = 1 + IV_BYTES + TAG_BYTES + 1
        const val MAX_FILE_BYTES = 1 + IV_BYTES + TAG_BYTES + ArchivePolicy.MAX_PLAINTEXT_BYTES
        val aad = "dev.maagent/selected-turns/v1".toByteArray(Charsets.US_ASCII)
    }
}
