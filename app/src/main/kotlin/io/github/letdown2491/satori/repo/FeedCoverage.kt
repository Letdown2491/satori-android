package io.github.letdown2491.satori.repo

import android.util.Log
import io.github.letdown2491.satori.nostr.Filter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * How far Home is loaded on each relay, so the next load only asks for what's new there (#28).
 *
 * One time for every relay lost posts: it was saved once about a third of them had answered, and
 * the slow ones were then never asked about the time before it. Here a relay's time only moves
 * once that relay has answered, and only for the people it was asked about. Someone just
 * followed, or now read from another relay, is asked about from the start of the feed.
 *
 * A relay that cut its answer short still owes posts from before some time. Those periods are kept
 * as gaps, so the next load asks for them and not for what already came (#87).
 */
class FeedCoverage(private val file: File?) {
    /** [until] is in seconds. People are kept as the first 32 bits of their key, to stay small. */
    class Answer internal constructor(internal val until: Long, internal val authors: Set<Int>, internal val gaps: List<Gap>)
    internal class Gap(val since: Long, val until: Long, val authors: Set<Int>)

    /** A period to ask about, both ends included. No [until] means up to now, and what comes later. */
    data class Span(val since: Long, val until: Long? = null)

    private val answers = HashMap<String, Answer>()
    private var asked: Triple<String, Long, HashMap<String, Set<Int>>>? = null
    private var loaded = false

    /** What to ask [relay] about [author], at most back to [from]. */
    @Synchronized fun spans(relay: String, author: String, from: Long): List<Span> {
        load()
        val key = short(author)
        val answer = answers[relay]?.takeIf { key in it.authors } ?: return listOf(Span(from))
        val gaps = answer.gaps.filter { key in it.authors && it.until >= from }.map { Span(maxOf(it.since, from), it.until) }
        // Relays limit how many filters a request has, so many small gaps become one large one.
        val older = if (gaps.size <= MAX_GAPS) gaps else listOf(Span(gaps.minOf { it.since }, gaps.maxOf { it.until!! }))
        return listOf(Span(maxOf(answer.until - MARGIN_SECS, from))) + older
    }

    /** A new load starts at [now]. Answers to earlier ones no longer count. */
    @Synchronized fun startLoad(subId: String, now: Long) {
        load()
        // Loaded while the phone's clock was ahead, so it isn't known how far that really was.
        answers.values.removeAll { it.until > now }
        asked = Triple(subId, now, HashMap())
    }

    @Synchronized fun onAsked(relay: String, authors: Collection<String>) {
        asked?.third?.put(relay, authors.mapTo(HashSet(), ::short))
    }

    /** [relay] has answered, all but what's [left]. Returns whether there's something new to [save]. */
    @Synchronized fun onAnswered(relay: String, subId: String, left: List<Filter> = emptyList()): Boolean {
        val (current, at, authors) = asked ?: return false
        if (subId != current) return false
        load()
        val people = authors[relay] ?: return false
        answers[relay] = Answer(at, people, left.map { Gap(it.since ?: 0, it.until ?: at, it.authors.orEmpty().mapTo(HashSet(), ::short)) })
        return true
    }

    /** Forgets everything, so the next load goes back as far as Home does. */
    @Synchronized fun clear() {
        loaded = true
        answers.clear()
        asked = null
    }

    /** Reads the saved times. Call it off the main thread before the first load. */
    @Synchronized fun load() {
        if (loaded) return
        loaded = true
        if (file?.exists() != true) return
        try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val version = input.readInt()
                if (version !in 1..VERSION) return
                fun people() = HashSet<Int>().apply { repeat(input.readInt()) { add(input.readInt()) } }
                repeat(input.readInt()) {
                    val relay = input.readUTF()
                    val until = input.readLong()
                    val authors = people()
                    // Version 1 only kept relays that had sent everything.
                    val gaps = if (version == 1) emptyList() else List(input.readInt()) { Gap(input.readLong(), input.readLong(), people()) }
                    answers[relay] = Answer(until, authors, gaps)
                }
            }
        } catch (e: Exception) {
            // Asking for more than needed is fine; skipping posts isn't.
            Log.w("FeedCoverage", "Couldn't read the saved times, starting again", e)
            answers.clear()
        }
    }

    private val writing = Any()

    /** The times as they are now, for [save]. */
    @Synchronized fun copy(now: Long): Map<String, Answer> {
        load()
        // Past this the feed never asks back further anyway.
        answers.values.removeAll { now - it.until > KEPT_SECS }
        return HashMap(answers)
    }

    /** Writes [answers] to disk, so don't call it on the main thread. */
    fun save(answers: Map<String, Answer>): Unit = synchronized(writing) {
        val file = file ?: return
        val partial = File(file.path + ".new")
        try {
            DataOutputStream(partial.outputStream().buffered()).use { out ->
                out.writeInt(VERSION)
                out.writeInt(answers.size)
                for ((relay, answer) in answers) {
                    out.writeUTF(relay)
                    out.writeLong(answer.until)
                    fun people(authors: Set<Int>) { out.writeInt(authors.size); authors.forEach(out::writeInt) }
                    people(answer.authors)
                    out.writeInt(answer.gaps.size)
                    for (gap in answer.gaps) { out.writeLong(gap.since); out.writeLong(gap.until); people(gap.authors) }
                }
            }
            if (!partial.renameTo(file)) partial.delete()
        } catch (e: Exception) {
            Log.w("FeedCoverage", "Couldn't save the times", e)
            partial.delete()
        }
    }

    companion object {
        private const val VERSION = 2
        /** For one person on one relay. */
        private const val MAX_GAPS = 3
        /** Relays' clocks and ours differ a little. */
        const val MARGIN_SECS = 5 * 60L
        /** The longest Home goes back, for someone who follows few people. */
        private const val KEPT_SECS = 7 * 24 * 3600L

        private fun short(pubkey: String): Int = pubkey.take(8).toLongOrNull(16)?.toInt() ?: pubkey.hashCode()

        /** The account's file in [dir]. */
        fun fileFor(dir: File, pubkey: String) = File(dir, "feed_coverage_$pubkey")
    }
}
