package io.github.letdown2491.satori.nostr

/**
 * Attestations (kind 31871): one person's verdict on another event or on a person. Read-only
 * (#81): Satori shows what the issuer claims and never checks or publishes one.
 *
 * The rules mirror satori-core's `nip/attestation.rs` (satori-desktop D171), so the three apps
 * read the same event the same way. The format follows Attestr's Attestation NIP (a draft, not
 * merged) and Amethyst's Quartz model. Real events come in more shapes than the draft names:
 *
 * - Attestr and Quartz: `d`, one `e` (regular events) or `a` (addressable and replaceable ones),
 *   `s` = valid, invalid, revoked or verifying, optional `valid_from`, `valid_to`, `expiration`.
 * - WalletScrutiny: `validity` in place of `s`.
 * - Brainstorm's "Trust vouch": no `e` or `a`, a lone `p` (the person vouched for), `s` = vouched.
 *
 * So the parse is forgiving: the status reads `s`, then `validity`; the target is a well-formed
 * `a`, then a 64-hex `e`, then a lone `p`. An unrecognized status is [Status.UNKNOWN]: shown,
 * never dropped.
 */
object Attestation {
    const val KIND = 31871

    /** The latest time a validity date may carry (9999-12-31). Past it is garbage, not a date. */
    private const val MAX_TIME = 253_402_300_799L

    private val HEX64 = Regex("^[0-9a-f]{64}$")

    /** The issuer's stated status. A claim, never Satori's finding. */
    enum class Status {
        VALID, INVALID, REVOKED, VERIFYING, UNKNOWN;

        companion object {
            fun parse(raw: String): Status = when (raw.trim().lowercase()) {
                // Brainstorm's person vouch says "vouched": the same claim.
                "valid", "vouched" -> VALID
                "invalid" -> INVALID
                "revoked" -> REVOKED
                "verifying" -> VERIFYING
                else -> UNKNOWN
            }
        }
    }

    /** What the attestation is about. */
    sealed interface Target {
        /** The author of what was attested, when the tags say. */
        val author: String?

        /** A regular event (`e`), with its relay hint and author when given. */
        data class Event(val id: String, val relay: String?, override val author: String?) : Target

        /** An addressable or replaceable event (`a` = kind:author:d). */
        data class Address(val kind: Int, override val author: String, val d: String, val relay: String?) : Target

        /** A person, when the event names no event at all (a lone `p`). */
        data class Person(val pubkey: String) : Target {
            override val author: String get() = pubkey
        }
    }

    data class Parsed(
        val status: Status,
        /** Null when the event names nothing usable, or only itself. */
        val target: Target?,
        val validFrom: Long?,
        val validTo: Long?,
        /** The issuer's explanation: the event content, trimmed. */
        val note: String
    )

    private fun dTag(event: NostrEvent): String = tagValue(event, "d") ?: ""

    private fun tagValue(event: NostrEvent, name: String): String? =
        event.tags.firstOrNull { it.size >= 2 && it[0] == name }?.get(1)

    private fun timeValue(event: NostrEvent, name: String): Long? =
        tagValue(event, name)?.trim()?.toLongOrNull()?.takeIf { it in 0..MAX_TIME }

    /** A relay hint, if it looks like one. Anything else stays away from the fetch path. */
    private fun hint(raw: String?): String? =
        raw?.takeIf { it.startsWith("wss://") || it.startsWith("ws://") }

    private fun isHexKey(s: String) = HEX64.matches(s)

    private fun addressTarget(raw: String, relay: String?): Target.Address? {
        val parts = raw.split(":", limit = 3)
        if (parts.size != 3) return null
        val kind = parts[0].toIntOrNull() ?: return null
        if (!isHexKey(parts[1])) return null
        // Addressable (30000s) or replaceable (10000s, kinds 0 and 3): the only kinds a
        // coordinate can name.
        val named = kind in 30000..39999 || kind in 10000..19999 || kind == 0 || kind == 3
        return if (named) Target.Address(kind, parts[1], parts[2], relay) else null
    }

    /** NIP-40: an attestation past its `expiration` no longer shows. */
    fun isExpired(event: NostrEvent, nowSecs: Long = System.currentTimeMillis() / 1000): Boolean =
        event.tags.firstOrNull { it.size >= 2 && it[0] == "expiration" }?.get(1)?.trim()?.toLongOrNull()
            ?.let { it <= nowSecs } ?: false

    /** Parse a kind 31871 event. Null for any other kind. */
    fun parse(event: NostrEvent): Parsed? {
        if (event.kind != KIND) return null
        val status = (tagValue(event, "s") ?: tagValue(event, "validity"))
            ?.let(Status::parse) ?: Status.UNKNOWN
        var address: Target.Address? = null
        var addressSeen = false
        var regular: Target.Event? = null
        val people = mutableListOf<String>()
        for (tag in event.tags) {
            if (tag.size < 2) continue
            val v = tag[1]
            when (tag[0]) {
                "a" -> if (!addressSeen) {
                    addressSeen = true
                    address = addressTarget(v, hint(tag.getOrNull(2)))
                }
                "e" -> if (regular == null && isHexKey(v)) {
                    regular = Target.Event(v, hint(tag.getOrNull(2)), tag.getOrNull(3)?.takeIf(::isHexKey))
                }
                "p" -> if (isHexKey(v) && v !in people) people.add(v)
            }
        }
        // A lone p is a person attestation; several are ambiguous, so none.
        val person = people.singleOrNull()?.let { Target.Person(it) }
        val ownAddress = "${event.kind}:${event.pubkey}:${dTag(event)}"
        val target = (address ?: regular ?: person)?.takeIf {
            when (it) {
                is Target.Event -> it.id != event.id
                is Target.Address -> "${it.kind}:${it.author}:${it.d}" != ownAddress
                is Target.Person -> true
            }
        }
        return Parsed(
            status = status,
            target = target,
            validFrom = timeValue(event, "valid_from"),
            validTo = timeValue(event, "valid_to"),
            note = event.content.trim()
        )
    }

    /**
     * The newest version of each attestation: one per (author, `d`), newest `created_at`, lowest
     * id on a tie (Feather's rule), so an update or a revocation never shows beside the version it
     * replaced. Order follows the input.
     */
    fun newest(events: List<NostrEvent>): List<NostrEvent> {
        val best = HashMap<Pair<String, String>, NostrEvent>()
        for (ev in events) {
            val key = ev.pubkey to dTag(ev)
            val cur = best[key]
            if (cur == null || ev.created_at > cur.created_at ||
                (ev.created_at == cur.created_at && ev.id < cur.id)
            ) best[key] = ev
        }
        val keep = best.values.mapTo(HashSet()) { it.id }
        val seen = HashSet<String>()
        return events.filter { it.id in keep && seen.add(it.id) }
    }

    /**
     * What a set of attestations says, for a panel's title: how many different people made them,
     * and whether every one is valid. One person attesting a profile and a post is one voucher.
     */
    data class Summary(val people: Int, val attestations: Int, val allValid: Boolean)

    fun summary(events: List<NostrEvent>): Summary = Summary(
        people = events.mapTo(HashSet()) { it.pubkey }.size,
        attestations = events.size,
        allValid = events.all { parse(it)?.status == Status.VALID }
    )

    /**
     * Whether an attestation is about [who]: it names them, an event of theirs, or one of
     * [notes] (their notes the profile has loaded).
     */
    fun isAbout(event: NostrEvent, who: String, notes: Set<String>): Boolean {
        val parsed = parse(event) ?: return false
        val byTarget = when (val t = parsed.target) {
            is Target.Event -> t.id in notes || t.author == who
            null -> false
            else -> t.author == who
        }
        return byTarget || event.tags.any { it.size >= 2 && it[0] == "p" && it[1] == who }
    }
}
