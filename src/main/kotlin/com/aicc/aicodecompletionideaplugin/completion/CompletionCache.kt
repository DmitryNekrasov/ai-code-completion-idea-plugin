package com.aicc.aicodecompletionideaplugin.completion

/** Completions for exactly the same context, so retyping or reopening a spot doesn't ask the model again. */
class CompletionCache(private val capacity: Int = 256) {
    data class Key(val endpoint: ModelEndpoint, val context: CompletionContext)

    private val entries = object : LinkedHashMap<Key, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Key, String>) = size > capacity
    }

    @Synchronized
    operator fun get(key: Key): String? = entries[key]

    @Synchronized
    operator fun set(key: Key, completion: String) {
        entries[key] = completion
    }

    @Synchronized
    fun clear() = entries.clear()
}
