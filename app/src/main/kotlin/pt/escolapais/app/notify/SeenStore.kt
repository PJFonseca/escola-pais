package pt.escolapais.app.notify

import android.content.Context

/** Chaves dos avisos já emitidos (sem texto de mensagens, só ids), para não repetir. Ficheiro privado da app. */
interface SeenStore {
    fun load(): Set<String>
    fun save(seen: Set<String>)
    fun clear()
}

class PrefsSeenStore(context: Context) : SeenStore {
    private val prefs = context.applicationContext.getSharedPreferences("notified", Context.MODE_PRIVATE)
    override fun load(): Set<String> = prefs.getString(KEY, null)?.split('\n')?.filter { it.isNotEmpty() }?.toCollection(LinkedHashSet()).orEmpty()
    override fun save(seen: Set<String>) { prefs.edit().putString(KEY, seen.joinToString("\n") { it.replace('\n', ' ') }).apply() }
    override fun clear() { prefs.edit().clear().apply() }
    private companion object { const val KEY = "seen" }
}

class InMemorySeenStore(private var data: Set<String> = emptySet()) : SeenStore {
    override fun load() = data
    override fun save(seen: Set<String>) { data = seen }
    override fun clear() { data = emptySet() }
}
