package io.github.letdown2491.satori.nostr

/**
 * Attestations (kind 31871): one person's verdict on another event or on a person (#81). Satori
 * shows what the issuer claims and never checks it. The only one it writes is the user's vouch for
 * a person ([vouchTags]).
 *
 * The rules mirror satori-core's `nip/attestation.rs` (satori-desktop D171), so the three apps
 * read the same event the same way. The format follows Attestr's Attestation NIP (a draft, not
 * merged) and Amethyst's Quartz model. Real events come in more shapes than the draft names:
 *
 * - Attestr and Quartz: `d`, one `e` (regular events) or `a` (addressable and replaceable ones),
 *   `s` = valid, invalid, revoked or verifying, optional `valid_from`, `valid_to`, `expiration`.
 * - WalletScrutiny: `validity` in place of `s`.
 * - Brainstorm's "Trust vouch": no `e` or `a`, a lone `p` (the person vouched for), `s` = vouched.
 * - Nevermore's key migration (the BitFest 2026 "Your Key Got Owned" design): `e` = the new key's
 *   claim note with `p` for both keys and `t` = key-migration; or, for a key compromised with no
 *   successor, `a` = `0:<key>:`, `s` = invalid and `t` = key-compromised.
 *
 * The draft's revocation example carries only `d` and `s`, so a version can name nothing:
 * [currentAbout] keeps it when an older version of the same attestation was about the person.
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

    /**
     * Attestr's relay: it keeps attestations and sweeps them from public relays, and Attestr
     * publishes there. Asked only when the user turns that on ([useAttestrRelay]), since it's a
     * relay they didn't choose and each profile panel tells it whose attestations they look at.
     */
    const val ATTESTR_RELAY = "wss://relay.attestr.xyz"

    /** Set from Settings at start and on change. Same switch as satori-core's. */
    @Volatile
    var useAttestrRelay: Boolean = false

    /** The `t` tag that marks a compromised key (Nevermore's). */
    private const val COMPROMISED_TOPIC = "key-compromised"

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

        /**
         * The person this is about, when it's about a person rather than a post: a lone `p`, or
         * their profile (`a` = `0:<key>:`, the draft's way to name someone).
         */
        val person: String?
            get() = when (this) {
                is Person -> pubkey
                is Address -> author.takeIf { kind == 0 }
                is Event -> null
            }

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
        val note: String,
        /** It says the key was compromised: `s` = invalid with `t` = key-compromised. */
        val compromised: Boolean = false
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
            note = event.content.trim(),
            compromised = status == Status.INVALID &&
                event.tags.any { it.size >= 2 && it[0] == "t" && it[1] == COMPROMISED_TOPIC }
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

    /** What the user says about a person (#81). */
    enum class Vouch {
        /** I vouch for them (`s` = valid). */
        VOUCH,
        /** I no longer vouch for them (`s` = revoked). */
        WITHDRAW,
        /** Their key was compromised (`s` = invalid, `t` = key-compromised). */
        COMPROMISED
    }

    /**
     * The tags of the user's vouch for [subject], in the draft's shape: `a` = their profile
     * (`0:<key>:`, the spec's required target) and `p` so clients can find it by person. `d` is
     * their hex key, so each person has one and every change replaces it. Withdrawing republishes
     * rather than deletes, and keeps the target, so the change reaches everyone who saw the vouch.
     * `alt` (NIP-31) tells apps that don't know the kind what it is. Same as satori-core.
     */
    fun vouchTags(subject: String, vouch: Vouch): List<List<String>> {
        val npub = runCatching { subject.toNpub() }.getOrDefault(subject)
        val (status, alt) = when (vouch) {
            Vouch.VOUCH -> "valid" to "Vouch for $npub"
            Vouch.WITHDRAW -> "revoked" to "Withdrawn vouch for $npub"
            Vouch.COMPROMISED -> "invalid" to "Says the key $npub was compromised"
        }
        return buildList {
            add(listOf("d", subject))
            add(listOf("a", "0:$subject:"))
            add(listOf("p", subject))
            add(listOf("s", status))
            if (vouch == Vouch.COMPROMISED) add(listOf("t", COMPROMISED_TOPIC))
            add(listOf("alt", alt))
        }
    }

    /**
     * The user's current word on [subject] among [events]: their newest attestation about that
     * person. Null = nothing, or something else (verifying, or invalid without a compromise).
     */
    fun vouchState(events: List<NostrEvent>, me: String, subject: String): Vouch? {
        val parsed = events.asSequence()
            .filter { it.pubkey == me }
            .mapNotNull { ev -> parse(ev)?.let { ev to it } }
            .filter { (_, a) -> a.target?.person == subject }
            .maxWithOrNull(compareBy<Pair<NostrEvent, Parsed>> { it.first.created_at }
                .thenByDescending { it.first.id })
            ?.second ?: return null
        return when {
            parsed.status == Status.VALID -> Vouch.VOUCH
            parsed.status == Status.REVOKED -> Vouch.WITHDRAW
            parsed.compromised -> Vouch.COMPROMISED
            else -> null
        }
    }

    /**
     * The attestations about [who], current versions only: the newest of each (author, `d`), kept
     * when any version of it was about them. A bare revocation still replaces what it withdraws.
     */
    fun currentAbout(events: List<NostrEvent>, who: String, notes: Set<String>): List<NostrEvent> {
        val about = events.filter { isAbout(it, who, notes) }.mapTo(HashSet()) { it.pubkey to dTag(it) }
        return newest(events).filter { (it.pubkey to dTag(it)) in about }
    }

    /** The (author, `d`) of an attestation, for asking relays for newer versions. */
    fun address(event: NostrEvent): Pair<String, String> = event.pubkey to dTag(event)

    /**
     * What a set of attestations says, for a panel's title: how many different people made them
     * (not counting withdrawals or compromise claims), whether every counted one is valid, and how
     * many people withdrew or said the key was compromised. Same as satori-core.
     */
    data class Summary(
        val people: Int,
        val attestations: Int,
        val allValid: Boolean,
        val withdrew: Int = 0,
        val compromised: Int = 0
    )

    fun summary(events: List<NostrEvent>): Summary {
        class Person { var counted = 0; var revoked = false; var compromised = false }
        val by = HashMap<String, Person>()
        var attestations = 0
        var allValid = true
        for (ev in events) {
            val a = parse(ev)
            val p = by.getOrPut(ev.pubkey) { Person() }
            when {
                a?.compromised == true -> p.compromised = true
                a?.status == Status.REVOKED -> p.revoked = true
                else -> {
                    p.counted++
                    attestations++
                    allValid = allValid && a?.status == Status.VALID
                }
            }
        }
        return Summary(
            people = by.values.count { it.counted > 0 },
            attestations = attestations,
            allValid = allValid,
            withdrew = by.values.count { it.counted == 0 && it.revoked && !it.compromised },
            compromised = by.values.count { it.compromised }
        )
    }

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
