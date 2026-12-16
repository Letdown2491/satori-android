package io.github.letdown2491.satori.repo

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where a person sits in your network, in desktop D41's words. [UNKNOWN] is the graph declining
 * to answer, never a judgment: only [OUTSIDE] says someone is outside your network.
 */
enum class Trust { SELF, FOLLOW, NETWORK, OUTSIDE, UNKNOWN }

/**
 * Who your network vouches for, worked out from your follows' follow lists, as desktop's wot.rs
 * does: someone followed by at least [THRESHOLD] of your follows is in your network. It's built
 * for everyone in the background, apart from the Extended network feed's own discovery, so
 * threads can fold replies from strangers (#63). Only the qualified set is kept, per account.
 */
class TrustGraph(private val context: Context, pubkeyHex: String?) {

    /** One build: who qualified, and how much of the graph was known when it was built. */
    @Serializable
    data class Built(
        val qualified: Set<String>,
        /** Your follows when it was built. */
        val follows: Set<String>,
        /** Follows whose follow list was found. */
        val listsFound: Int,
        val builtAt: Long,
        /** More follows than [MAX_FOLLOWS]: the graph says nothing, as on desktop. */
        val overCap: Boolean = false
    ) {
        /**
         * Whether "not in the qualified set" means outside (desktop D109): enough of your
         * follows' lists were found that someone none of them follow is a stranger.
         */
        val decisive: Boolean
            get() = !overCap && listsFound >= DECISIVE_MIN_LISTS && listsFound * 2 >= follows.size
    }

    private val json = Json { ignoreUnknownKeys = true }
    private var prefs: SharedPreferences = prefsFor(pubkeyHex)

    @Volatile var built: Built? = load()
        private set

    /** Where [pubkey] sits, for someone who isn't you or a follow (the caller checks those). */
    fun placeOf(pubkey: String): Trust {
        val graph = built ?: return Trust.UNKNOWN
        return when {
            graph.overCap -> Trust.UNKNOWN
            pubkey in graph.qualified -> Trust.NETWORK
            graph.decisive -> Trust.OUTSIDE
            else -> Trust.UNKNOWN
        }
    }

    /** Whether it's time to build again: never built, a week old, or your follows changed. */
    fun needsBuilding(follows: Set<String>, nowSecs: Long): Boolean {
        val graph = built ?: return follows.isNotEmpty()
        if (nowSecs - graph.builtAt >= REBUILD_AFTER_SECS) return true
        if (follows.isEmpty()) return false
        val changed = (follows - graph.follows).size + (graph.follows - follows).size
        return changed > graph.follows.size.coerceAtLeast(1) * FOLLOWS_CHANGED_RATIO
    }

    fun save(graph: Built) {
        built = graph
        try {
            prefs.edit { putString(KEY, json.encodeToString(Built.serializer(), graph)) }
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't save the trust graph", e)
        }
    }

    /** Point at another account's graph. */
    fun reload(pubkeyHex: String?) {
        prefs = prefsFor(pubkeyHex)
        built = load()
    }

    private fun load(): Built? = try {
        prefs.getString(KEY, null)?.let { json.decodeFromString(Built.serializer(), it) }
    } catch (e: Exception) {
        Log.e(TAG, "Couldn't read the trust graph", e)
        null
    }

    private fun prefsFor(pubkeyHex: String?): SharedPreferences =
        context.getSharedPreferences(
            if (pubkeyHex != null) "satori_trust_graph_$pubkeyHex" else "satori_trust_graph",
            Context.MODE_PRIVATE
        )

    companion object {
        private const val TAG = "TrustGraph"
        private const val KEY = "graph"

        /** Shared follows to be in your network (desktop QUALIFICATION_THRESHOLD, Dark Wisp's 10). */
        const val THRESHOLD = 10
        /** Past this many follows the graph says nothing (desktop MAX_FOLLOWS, Amethyst's). */
        const val MAX_FOLLOWS = 2000
        /** Most entries read from one follow list, against hostile lists (desktop's cap). */
        const val MAX_FOLLOWS_PER_LIST = 5000
        /** Lists needed before absence means outside (desktop DECISIVE_MIN_SOURCES). */
        const val DECISIVE_MIN_LISTS = THRESHOLD
        /** Build again after a week (desktop STALE_SECS). */
        const val REBUILD_AFTER_SECS = 7L * 24 * 60 * 60
        /** Or when more than this share of your follows changed. */
        const val FOLLOWS_CHANGED_RATIO = 0.10

        /**
         * Builds the graph from your follows' lists: [lists] maps a follow to who they follow.
         * Lists from anyone but your follows are ignored, you and your follows never count as
         * qualified (they have their own place), and muted people never qualify.
         */
        fun build(
            me: String,
            follows: Set<String>,
            lists: Map<String, List<String>>,
            isMuted: (String) -> Boolean,
            nowSecs: Long
        ): Built {
            if (follows.size > MAX_FOLLOWS) {
                return Built(emptySet(), follows, 0, nowSecs, overCap = true)
            }
            val counts = HashMap<String, Int>()
            var found = 0
            for ((follower, followed) in lists) {
                if (follower !in follows) continue
                found++
                for (target in followed.asSequence().take(MAX_FOLLOWS_PER_LIST).toSet()) {
                    if (target == me || target in follows) continue
                    counts[target] = (counts[target] ?: 0) + 1
                }
            }
            val qualified = counts.filter { (pk, n) -> n >= THRESHOLD && !isMuted(pk) }.keys
            return Built(qualified, follows, found, nowSecs)
        }
    }
}
