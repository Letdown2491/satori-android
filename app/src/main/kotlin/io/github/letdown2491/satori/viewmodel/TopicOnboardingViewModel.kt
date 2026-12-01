package io.github.letdown2491.satori.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * UI state for the onboarding topics step. Suggests topics from a built-in list, lets the
 * user add their own, and tracks their selections. FeedViewModel.followHashtags publishes
 * them once the user continues.
 */
class TopicOnboardingViewModel(app: Application) : AndroidViewModel(app) {

    val popularTopics: List<String> = POPULAR_TOPICS

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions

    private val _selectedTopics = MutableStateFlow<Set<String>>(emptySet())
    val selectedTopics: StateFlow<Set<String>> = _selectedTopics

    fun updateQuery(q: String) {
        _query.value = q
        filterSuggestions(q)
    }

    private fun filterSuggestions(q: String) {
        val trimmed = q.trim().lowercase().removePrefix("#")
        if (trimmed.isEmpty()) {
            _suggestions.value = emptyList()
            return
        }
        val selected = _selectedTopics.value
        _suggestions.value = POPULAR_TOPICS.asSequence()
            .filter { it.contains(trimmed) && it !in selected }
            .sortedWith(compareBy({ !it.startsWith(trimmed) }, { it.length }, { it }))
            .take(20)
            .toList()
    }

    fun toggleTopic(topic: String) {
        val clean = topic.trim().lowercase().removePrefix("#")
        if (clean.isEmpty()) return
        val current = _selectedTopics.value
        _selectedTopics.value = if (clean in current) current - clean else current + clean
        filterSuggestions(_query.value)
    }

    fun addCustomTopic() {
        val clean = _query.value.trim().lowercase().removePrefix("#")
        if (clean.isEmpty()) return
        _selectedTopics.value = _selectedTopics.value + clean
        _query.value = ""
        _suggestions.value = emptyList()
    }

    fun reset() {
        _query.value = ""
        _suggestions.value = emptyList()
        _selectedTopics.value = emptySet()
    }

    companion object {
        private val POPULAR_TOPICS = listOf(
            "nostr", "bitcoin", "lightning", "privacy", "opensource", "technology",
            "programming", "linux", "android", "ai", "science", "space",
            "news", "economics", "philosophy", "history", "books", "writing",
            "art", "photography", "design", "music", "film", "gaming",
            "anime", "memes", "food", "coffee", "cooking", "gardening",
            "nature", "animals", "cats", "dogs", "travel", "hiking",
            "fitness", "cycling", "sports", "diy"
        )
    }
}
