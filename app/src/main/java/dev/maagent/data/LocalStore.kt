package dev.maagent.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.*
import dev.maagent.domain.Kind
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Entity(tableName = "events")
data class Event(@PrimaryKey(autoGenerate = true) val id: Long = 0, val time: Long,
                 val kind: String, val outcome: String)
@Entity(tableName = "note")
data class VaultNote(@PrimaryKey val slot: Int = 1, val iv: ByteArray, val ciphertext: ByteArray)

@Dao
abstract class Ledger {
    @Insert protected abstract suspend fun add(event: Event)
    @Query("DELETE FROM events WHERE id NOT IN (SELECT id FROM events ORDER BY id DESC LIMIT 100)")
    protected abstract suspend fun trim()
    @Transaction open suspend fun record(event: Event) { add(event); trim() }
    @Query("SELECT * FROM events ORDER BY id DESC LIMIT 20")
    abstract fun recent(): Flow<List<Event>>
    @Insert(onConflict = OnConflictStrategy.REPLACE) protected abstract suspend fun put(note: VaultNote)
    @Transaction open suspend fun saveNote(note: VaultNote, event: Event) { put(note); record(event) }
    @Query("SELECT * FROM note WHERE slot=1") abstract suspend fun read(): VaultNote?
    @Query("DELETE FROM events") protected abstract suspend fun clearEvents()
    @Query("DELETE FROM note") protected abstract suspend fun clearNote()
    @Transaction open suspend fun clear() { clearEvents(); clearNote() }
}

@Database(entities = [Event::class, VaultNote::class], version = 1, exportSchema = true)
abstract class AgentDatabase : RoomDatabase() {
    abstract fun ledger(): Ledger
    companion object {
        @Volatile private var singleton: AgentDatabase? = null
        fun get(context: Context): AgentDatabase = singleton ?: synchronized(this) {
            singleton ?: Room.databaseBuilder(context.applicationContext, AgentDatabase::class.java, "local-agent.db")
                .build().also { singleton = it }
        }
    }
}
enum class Outcome { APPROVED, COMMITTED, DONE, STOPPED, FAILED }
class LocalStore(private val ledger: Ledger, private val alias: String = "dev.maagent.note.v1") {
    val recent = ledger.recent()
    private fun event(kind: Kind, result: Outcome) = Event(time = System.currentTimeMillis(), kind = kind.name, outcome = result.name)
    suspend fun log(kind: Kind, result: Outcome) = ledger.record(event(kind, result))
    suspend fun save(text: String, savedOutcome: Outcome = Outcome.DONE) = withContext(Dispatchers.IO) {
        vaultLock.withLock {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
            val plain = text.toByteArray(Charsets.UTF_8)
            try {
                val encrypted = VaultNote(iv = cipher.iv, ciphertext = cipher.doFinal(plain))
                ledger.saveNote(encrypted, event(Kind.NOTE, savedOutcome))
            } finally { plain.fill(0) }
        }
    }
    suspend fun read(): String? = withContext(Dispatchers.IO) {
        vaultLock.withLock {
            ledger.read()?.let {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, it.iv))
                val plain = cipher.doFinal(it.ciphertext)
                try { String(plain, Charsets.UTF_8) } finally { plain.fill(0) }
            }
        }
    }
    suspend fun clear() = withContext(Dispatchers.IO) {
        vaultLock.withLock {
            val store = openKeys()
            if (store.containsAlias(alias)) store.deleteEntry(alias)
            check(!openKeys().containsAlias(alias)) { "Note key deletion could not be verified" }
            ledger.clear()
        }
    }
    private fun openKeys(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(create: Boolean): SecretKey {
        val store = openKeys()
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        check(create) { "Key unavailable" }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }
    private companion object {
        val vaultLock = Mutex()
    }
}
