package pt.escolapais.app.data

import java.io.File
import java.security.MessageDigest

/**
 * Entrada da cache: JSON dos dados e quando foram obtidos.
 * [notAvailable] = fontes/funcionalidades que a escola desativou (`SIGA:MEALS,INOVAR:EVALUATIONS`), para a resposta
 * vinda da cache continuar a explicar porque é que a secção está vazia.
 */
data class CacheEntry(val fetchedAtMillis: Long, val complete: Boolean, val json: String, val notAvailable: String = "")

/** Cache local de dados escolares (só leitura offline). Operações bloqueantes: chamar fora da thread principal. */
interface DataCache {
    fun get(key: String): CacheEntry?
    fun put(key: String, entry: CacheEntry)
    fun clear()
}

class InMemoryDataCache : DataCache {
    private val map = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()
    override fun get(key: String) = map[key]
    override fun put(key: String, entry: CacheEntry) { map[key] = entry }
    override fun clear() = map.clear()
}

/**
 * Um ficheiro por chave em [dir] (privado da app). Formato: primeira linha `millis;complete[;notAvailable]`, resto = JSON.
 * Nome do ficheiro = hash da chave (a chave tem ids de educandos).
 */
class FileDataCache(private val dir: File) : DataCache {
    override fun get(key: String): CacheEntry? = runCatching {
        val f = file(key)
        if (!f.exists()) return null
        val text = f.readText()
        val nl = text.indexOf('\n')
        val head = text.substring(0, nl).split(';')
        CacheEntry(head[0].toLong(), head[1].toBoolean(), text.substring(nl + 1), head.getOrElse(2) { "" })
    }.getOrNull()

    override fun put(key: String, entry: CacheEntry) {
        runCatching {
            dir.mkdirs()
            val f = file(key)
            // Ficheiro temporário único: dois put concorrentes da mesma chave não se misturam.
            val tmp = File.createTempFile("put", ".tmp", dir)
            tmp.writeText("${entry.fetchedAtMillis};${entry.complete};${entry.notAvailable}\n${entry.json}")
            if (!tmp.renameTo(f)) { f.delete(); if (!tmp.renameTo(f)) tmp.delete() }
        }
    }

    override fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun file(key: String) = File(dir, hash(key) + ".cache")

    private fun hash(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
}
