package io.github.letdown2491.satori.repo

/** A map that drops the least recently used entry past [size]. Guard it with `synchronized`, for reading too. */
internal fun <V> lru(size: Int): MutableMap<String, V> = object : LinkedHashMap<String, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, V>) = this.size > size
}
