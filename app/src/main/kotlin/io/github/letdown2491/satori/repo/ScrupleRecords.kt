package io.github.letdown2491.satori.repo

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import io.github.letdown2491.satori.nostr.NipScruple
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Money that went in or out of the Scruple wallet, or is on its way. The SDK keeps no history. */
@Serializable
data class ScrupleRecord(
    val id: String,
    val kind: Kind,
    val amount: Long,
    val createdAt: Long,
    val status: Status = Status.PENDING,
    val fee: Long = 0,
    /** Who sent or got the zap. Null when they're unknown, or the zap was anonymous. */
    val person: String? = null,
    val message: String = "",
    val zap: OutgoingZap? = null,
    /** The eCash itself, for as long as it hasn't reached anyone. */
    val token: String? = null,
    val quoteId: String? = null,
    val address: String? = null,
    /** Identifies the money in a claimed zap, so the same token sent again doesn't count twice. */
    val note: String? = null,
    /** Where a deposit or withdrawal is under way. */
    val mintId: String? = null
) {
    @Serializable
    enum class Kind { ZAP_SENT, ZAP_RECEIVED, TOKEN_SENT, TOKEN_RECEIVED, DEPOSIT, WITHDRAWAL }

    @Serializable
    enum class Status { PENDING, DONE, FAILED }

    /** Money has left the wallet for this zap, but none of the recipient's relays has it yet. */
    val isUndelivered: Boolean get() = kind == Kind.ZAP_SENT && status == Status.PENDING && token != null

    /** Waiting for the mint or the network. A token nobody has yet waits for the user instead. */
    val isWaitingForMint: Boolean get() = status == Status.PENDING && token == null
}

/** Everything needed to finish a zap later, from any point where it stopped. */
@Serializable
data class OutgoingZap(
    val target: NipScruple.Target,
    val mint: NipScruple.Mint,
    val sender: String,
    val salt: String,
    val relays: List<String> = emptyList(),
    val relayHint: String? = null,
    /** The one-time key an anonymous zap is signed with. Forgotten once it's delivered. */
    val anonymousKey: String? = null,
    /** The signed event as JSON. */
    val signed: String? = null,
    /** Only relays other than the recipient's have it, so they may not see it. We keep trying theirs. */
    val isElsewhere: Boolean = false
)

/** Small secrets kept encrypted on the phone. [put] returns true once the value is on disk. */
interface SecretStore {
    fun get(name: String): String?
    fun put(name: String, value: String): Boolean
    fun clear()
}

@SuppressLint("ApplySharedPref", "UseKtx") // The result of commit() matters here.
class PrefsSecretStore(private val prefs: SharedPreferences) : SecretStore {
    override fun get(name: String): String? = prefs.getString(name, null)
    // commit(), not apply(): money moves right after, and a crash must not lose this.
    override fun put(name: String, value: String): Boolean = prefs.edit().putString(name, value).commit()
    override fun clear() { prefs.edit().clear().commit() }

    companion object {
        fun forAccount(context: Context, pubkey: String) = PrefsSecretStore(
            EncryptedSharedPreferences.create(
                context,
                "satori_scruple_$pubkey",
                MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        )
    }
}

/** One wallet's records, newest first. Finished ones are dropped after [MAX_FINISHED]; open ones and tokens never are. */
class ScrupleRecordBook(private val store: SecretStore) {
    var all: List<ScrupleRecord> = read()
        private set

    operator fun get(id: String): ScrupleRecord? = all.firstOrNull { it.id == id }

    /** Adds or replaces a record. Throws if it can't be saved, so no money moves without one. */
    fun put(record: ScrupleRecord) {
        val rest = all.filter { it.id != record.id }
        save((rest + record).sortedByDescending { it.createdAt })
    }

    fun remove(id: String) = save(all.filter { it.id != id })

    private fun save(records: List<ScrupleRecord>) {
        var finished = 0
        val kept = records.filter { it.status == ScrupleRecord.Status.PENDING || it.token != null || ++finished <= MAX_FINISHED }
        if (!store.put(KEY, json.encodeToString(kept))) throw ScrupleException(ScrupleProblem.STORAGE)
        all = kept
    }

    private fun read(): List<ScrupleRecord> = store.get(KEY)?.let { json.decodeFromString(it) } ?: emptyList()

    companion object {
        private const val KEY = "records"
        const val MAX_FINISHED = 500
        private val json = Json { ignoreUnknownKeys = true }
    }
}
