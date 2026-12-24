package io.github.letdown2491.satori.repo

import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * How far Home is loaded on each relay, so the next load only asks for what's new there (#28).
 *
 * One time for every relay lost posts: it was saved once about a third of them had answered, and
 * the slow ones were then never asked about the time before it. Here a relay's time only moves
 * once that relay has answered in full, and only for the people it was asked about. Someone just
 * followed, or now read from another relay, is asked about from the start of the feed.
 */
class FeedCoverage(private val file: File?) {
    /** [until] is in seconds. People are kept as the first 32 bits of their key, to stay small. */
    private class Answer(val until: Long, val authors: Set<Int>)

    private val answers = HashMap<String, Answer>()
    private var asked: Triple<String, Long, HashMap<String, Set<Int>>>? = null
    private var loaded = false

    /** The time to ask [relay] from about [author], or null for as far back as Home goes. */
    @Synchronized fun since(relay: String, author: String): Long? {
        load()
        return answers[relay]?.takeIf { short(author) in it.authors }?.let { it.until - MARGIN_SECS }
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

    /** [relay] has sent everything it has. Returns whether there's something new to [save]. */
    @Synchronized fun onAnswered(relay: String, subId: String): Boolean {
        val (current, at, authors) = asked ?: return false
        if (subId != current) return false
        load()
        answers[relay] = Answer(at, authors.remove(relay) ?: return false)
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
                if (input.readInt() != VERSION) return
                repeat(input.readInt()) {
                    val relay = input.readUTF()
                    val until = input.readLong()
                    answers[relay] = Answer(until, HashSet<Int>().apply { repeat(input.readInt()) { add(input.readInt()) } })
                }
            }
        } catch (e: Exception) {
            // Asking for more than needed is fine; skipping posts isn't.
            Log.w("FeedCoverage", "Couldn't read the saved times, starting again", e)
            answers.clear()
        }
    }

    private val writing = Any()

    /** Writes to disk, so don't call it on the main thread. */
    fun save(now: Long): Unit = synchronized(writing) {
        val file = file ?: return
        // A copy, so nobody waits for the disk.
        val answers = synchronized(this) {
            load()
            // Past this the feed never asks back further anyway.
            answers.values.removeAll { now - it.until > KEPT_SECS }
            HashMap(answers)
        }
        val partial = File(file.path + ".new")
        try {
            DataOutputStream(partial.outputStream().buffered()).use { out ->
                out.writeInt(VERSION)
                out.writeInt(answers.size)
                for ((relay, answer) in answers) {
                    out.writeUTF(relay)
                    out.writeLong(answer.until)
                    out.writeInt(answer.authors.size)
                    answer.authors.forEach(out::writeInt)
                }
            }
            if (!partial.renameTo(file)) partial.delete()
        } catch (e: Exception) {
            Log.w("FeedCoverage", "Couldn't save the times", e)
            partial.delete()
        }
    }

    companion object {
        private const val VERSION = 1
        /** Relays' clocks and ours differ a little. */
        const val MARGIN_SECS = 5 * 60L
        /** The longest Home goes back, for someone who follows few people. */
        private const val KEPT_SECS = 7 * 24 * 3600L

        private fun short(pubkey: String): Int = pubkey.take(8).toLongOrNull(16)?.toInt() ?: pubkey.hashCode()

        /** The account's file in [dir]. */
        fun fileFor(dir: File, pubkey: String) = File(dir, "feed_coverage_$pubkey")
    }
}
