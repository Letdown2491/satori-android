package android.util

/** Replaces Android's version, which isn't available in unit tests. It never evicts by size. */
@Suppress("unused", "UNUSED_PARAMETER")
open class LruCache<K : Any, V : Any>(maxSize: Int) {
    private val map = LinkedHashMap<K, V>()

    fun get(key: K): V? = map[key]
    fun put(key: K, value: V): V? = map.put(key, value)?.also { entryRemoved(false, key, it, value) }
    fun remove(key: K): V? = map.remove(key)?.also { entryRemoved(false, key, it, null) }
    fun evictAll() {
        val old = map.toMap()
        map.clear()
        old.forEach { (key, value) -> entryRemoved(true, key, value, null) }
    }

    protected open fun entryRemoved(evicted: Boolean, key: K?, oldValue: V?, newValue: V?) {}
}
