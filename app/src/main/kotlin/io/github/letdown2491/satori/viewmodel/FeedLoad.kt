package io.github.letdown2491.satori.viewmodel

import io.github.letdown2491.satori.nostr.Filter
import io.github.letdown2491.satori.nostr.NostrEvent
import io.github.letdown2491.satori.relay.FeedPages
import io.github.letdown2491.satori.repo.FeedCoverage
import io.github.letdown2491.satori.util.Foreground

/**
 * One load of Home. It asks a relay that cut its answer short for the rest, and keeps how far each
 * relay got, so a load that is stopped or has had enough is carried on by the next one.
 *
 * It stops asking once the app is in the background (#87). Coming back starts a new load.
 */
class FeedLoad(
    val subId: String,
    /** The subscription the rest is asked for with. */
    val restSubId: String,
    private val coverage: FeedCoverage,
    private val foreground: Foreground,
    private val ask: (relay: String, filters: List<Filter>) -> Unit,
    private val close: (relay: String) -> Unit,
    /** There's something new to save in [coverage]. */
    private val onProgress: () -> Unit
) {
    private val pages = FeedPages()

    fun onAsked(relay: String, authors: Collection<String>, filters: List<Filter>) {
        coverage.onAsked(relay, authors)
        pages.onAsked(relay, subId, filters)
    }

    fun onEvent(relay: String, subId: String, event: NostrEvent) = pages.onEvent(relay, subId, event)

    /** [relay] finished answering [answered], one of this load's two subscriptions. */
    fun onAnswered(relay: String, answered: String) {
        val next = pages.next(relay, answered, restSubId) ?: return
        if (coverage.onAnswered(relay, subId, next.left)) onProgress()
        if (next is FeedPages.Next.Ask && foreground.inFront.value) {
            ask(relay, next.left)
            // The app can leave just before the request is sent, after the pool closed the others.
            if (!foreground.inFront.value) close(relay)
        } else {
            close(relay)
        }
    }
}
