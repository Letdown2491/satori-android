package io.github.letdown2491.satori.nostr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three shapes seen on wss://relay.attestr.xyz (Dec 2026), and the same rules as
 * satori-core's `nip/attestation.rs` tests, so the apps agree.
 */
class AttestationTest {
    private val issuer = "c4f5e7a75a8ce3683d529cff06368439c529e5243c6b125ba68789198856cac7"
    private val subject = "b".repeat(64)
    private val note = "04890c496d17" + "0".repeat(52)

    private fun att(
        tags: List<List<String>>,
        id: String = "1".repeat(64),
        pubkey: String = issuer,
        at: Long = 1_789_000_000L,
        content: String = ""
    ) = NostrEvent(id = id, pubkey = pubkey, created_at = at, kind = Attestation.KIND, tags = tags, content = content, sig = "sig")

    @Test
    fun attestrShape() {
        val p = Attestation.parse(att(listOf(
            listOf("d", "6e479b7a:04890c496d17:1794863549"),
            listOf("e", note, "wss://relay.attestr.xyz"),
            listOf("s", "valid"),
            listOf("valid_from", "1789000000"),
            listOf("client", "attestr.xyz")
        ), content = "  Confirmed out of band.  "))!!
        assertEquals(Attestation.Status.VALID, p.status)
        assertEquals(Attestation.Target.Event(note, "wss://relay.attestr.xyz", null), p.target)
        assertEquals(1_789_000_000L, p.validFrom)
        assertNull(p.validTo)
        assertEquals("Confirmed out of band.", p.note)
    }

    @Test
    fun walletScrutinyValidity() {
        val p = Attestation.parse(att(listOf(listOf("d", "x"), listOf("e", note), listOf("validity", "Invalid"))))!!
        assertEquals(Attestation.Status.INVALID, p.status)
    }

    @Test
    fun brainstormVouchIsAPerson() {
        val p = Attestation.parse(att(listOf(listOf("d", subject), listOf("p", subject), listOf("s", "vouched"), listOf("t", "vouch"))))!!
        assertEquals(Attestation.Status.VALID, p.status)
        assertEquals(Attestation.Target.Person(subject), p.target)
    }

    @Test
    fun addressWinsOverEventAndNeedsAnAddressableKind() {
        val coord = "30023:$subject:essay"
        val p = Attestation.parse(att(listOf(listOf("e", note), listOf("a", coord))))!!
        assertEquals(Attestation.Target.Address(30023, subject, "essay", null), p.target)
        // A kind-1 coordinate names nothing; the e tag doesn't stand in for a bad a either.
        val bad = Attestation.parse(att(listOf(listOf("a", "1:$subject:x"))))!!
        assertNull(bad.target)
    }

    @Test
    fun unknownStatusShowsAndSelfReferenceDrops() {
        val id = "2".repeat(64)
        val p = Attestation.parse(att(listOf(listOf("e", id), listOf("s", "maybe")), id = id))!!
        assertEquals(Attestation.Status.UNKNOWN, p.status)
        assertNull(p.target)
        val own = Attestation.parse(att(listOf(listOf("d", "me"), listOf("a", "31871:$issuer:me"))))!!
        assertNull(own.target)
    }

    @Test
    fun severalPeopleAreAmbiguousAndBadDatesDrop() {
        val p = Attestation.parse(att(listOf(
            listOf("p", subject), listOf("p", "c".repeat(64)),
            listOf("valid_to", "253402300800"), listOf("valid_from", "soon")
        )))!!
        assertNull(p.target)
        assertNull(p.validTo)
        assertNull(p.validFrom)
    }

    @Test
    fun otherKindsAreNotAttestations() {
        assertNull(Attestation.parse(att(listOf(listOf("s", "valid"))).copy(kind = 1)))
    }

    @Test
    fun newestKeepsOneVersionPerAuthorAndD() {
        val old = att(listOf(listOf("d", "k"), listOf("s", "valid")), id = "3".repeat(64), at = 10)
        val new = att(listOf(listOf("d", "k"), listOf("s", "revoked")), id = "4".repeat(64), at = 20)
        val tieLow = att(listOf(listOf("d", "t")), id = "5".repeat(64), at = 5)
        val tieHigh = att(listOf(listOf("d", "t")), id = "6".repeat(64), at = 5)
        assertEquals(listOf(new.id, tieLow.id), Attestation.newest(listOf(old, new, tieHigh, tieLow)).map { it.id })
    }

    @Test
    fun summaryCountsPeopleNotAttestations() {
        val a = att(listOf(listOf("d", "1"), listOf("e", note), listOf("s", "valid")), id = "7".repeat(64))
        val b = att(listOf(listOf("d", "2"), listOf("p", subject), listOf("s", "vouched")), id = "8".repeat(64))
        assertEquals(Attestation.Summary(1, 2, true), Attestation.summary(listOf(a, b)))
        val c = att(listOf(listOf("d", "3"), listOf("e", note), listOf("s", "invalid")), id = "9".repeat(64), pubkey = subject)
        assertEquals(Attestation.Summary(2, 3, false), Attestation.summary(listOf(a, b, c)))
    }

    @Test
    fun isAboutByNoteAuthorOrTag() {
        val byNote = att(listOf(listOf("e", note), listOf("s", "valid")))
        assertTrue(Attestation.isAbout(byNote, subject, setOf(note)))
        assertFalse(Attestation.isAbout(byNote, subject, emptySet()))
        val tagged = att(listOf(listOf("e", note), listOf("p", subject)))
        assertTrue(Attestation.isAbout(tagged, subject, emptySet()))
    }

    @Test
    fun vouchTagsFollowTheDraftAndReplaceEachOther() {
        val vouch = att(Attestation.vouchTags(subject, Attestation.Vouch.VOUCH), id = "a".repeat(64), at = 10)
        val p = Attestation.parse(vouch)!!
        assertEquals(Attestation.Status.VALID, p.status)
        // The draft's required target: their profile's coordinate.
        assertEquals(Attestation.Target.Address(0, subject, "", null), p.target)
        assertEquals(subject, p.target?.person)
        assertTrue(vouch.tags.contains(listOf("p", subject)))
        assertTrue(vouch.tags.contains(listOf("d", subject)))
        val gone = att(Attestation.vouchTags(subject, Attestation.Vouch.WITHDRAW), id = "b".repeat(64), at = 20)
        assertEquals(Attestation.Status.REVOKED, Attestation.parse(gone)!!.status)
        val owned = att(Attestation.vouchTags(subject, Attestation.Vouch.COMPROMISED), id = "c".repeat(64), at = 30)
        assertTrue(Attestation.parse(owned)!!.compromised)
        assertEquals(Attestation.Vouch.VOUCH, Attestation.vouchState(listOf(vouch), issuer, subject))
        assertEquals(Attestation.Vouch.WITHDRAW, Attestation.vouchState(listOf(vouch, gone), issuer, subject))
        assertEquals(Attestation.Vouch.COMPROMISED, Attestation.vouchState(listOf(vouch, gone, owned), issuer, subject))
        assertNull(Attestation.vouchState(emptyList(), issuer, subject))
        val s = Attestation.summary(listOf(gone))
        assertEquals(Attestation.Summary(0, 0, true, withdrew = 1, compromised = 0), s)
        assertEquals(1, Attestation.summary(listOf(owned)).compromised)
    }

    @Test
    fun aBareRevocationReplacesTheClaimItWithdraws() {
        val vouch = att(listOf(listOf("d", "x"), listOf("p", subject), listOf("s", "valid")), id = "d".repeat(64), at = 10)
        // The draft's revocation example: d and s only.
        val bare = att(listOf(listOf("d", "x"), listOf("s", "revoked")), id = "e".repeat(64), at = 20)
        val unrelated = att(listOf(listOf("d", "y"), listOf("s", "revoked")), id = "f".repeat(64), at = 20)
        val kept = Attestation.currentAbout(listOf(bare, unrelated, vouch), subject, emptySet())
        assertEquals(listOf(bare.id), kept.map { it.id })
    }
}
