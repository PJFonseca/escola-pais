package pt.escolapais.app

import android.content.SharedPreferences
import kotlinx.coroutines.test.runTest
import pt.escolapais.app.data.CacheEntry
import pt.escolapais.app.data.FileDataCache
import pt.escolapais.app.data.JsonStudentStore
import pt.escolapais.app.demo.FakeSchoolRepository
import pt.escolapais.app.di.Block
import pt.escolapais.app.security.PrefsCredentialVault
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.model.Source
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoresTest {
    private val dir: File = createTempDirectory("escolapais-test").toFile()

    @Test
    fun `educandos guardados em JSON voltam iguais, incluindo atributos opacos`() = runTest {
        val store = JsonStudentStore(File(dir, "s/students.json"))
        assertTrue(store.load().isEmpty())
        val students = FakeSchoolRepository.demoStudents()
        store.save(students)
        assertEquals(students, JsonStudentStore(File(dir, "s/students.json")).load())
    }

    @Test
    fun `ficheiro de educandos corrompido não rebenta a app`() = runTest {
        val f = File(dir, "students.json").apply { writeText("{ não é json") }
        assertTrue(JsonStudentStore(f).load().isEmpty())
    }

    @Test
    fun `cache em ficheiro guarda e lê, e limpa`() {
        val cache = FileDataCache(File(dir, "cache"))
        assertNull(cache.get("k"))
        cache.put("k", CacheEntry(123L, true, "[1,2]\nlinha"))
        assertEquals(CacheEntry(123L, true, "[1,2]\nlinha"), cache.get("k"))
        cache.clear()
        assertNull(cache.get("k"))
    }

    @Test
    fun `cofre guarda, lista, bloqueia, apaga e o login novo limpa o bloqueio`() = runTest {
        val vault = PrefsCredentialVault(FakePrefs())
        vault.save("siga:node1", Source.SIGA, null, Credentials("u1", "p1"))
        vault.save("inovar:agr", Source.INOVAR, "agr-exemplo", Credentials("u2", "p2"))
        val all = vault.loadAll()
        assertEquals(listOf("inovar:agr", "siga:node1"), all.map { it.accountKey })
        assertEquals("agr-exemplo", all[0].portal)
        assertEquals(Credentials("u1", "p1"), all[1].credentials)

        vault.setBlocked("siga:node1", Block(Block.Kind.CAPTCHA, "https://x"))
        assertEquals(Block(Block.Kind.CAPTCHA, "https://x"), vault.loadAll().first { it.accountKey == "siga:node1" }.blocked)
        vault.save("siga:node1", Source.SIGA, null, Credentials("u1", "nova"))
        assertNull(vault.loadAll().first { it.accountKey == "siga:node1" }.blocked)

        vault.delete("siga:node1")
        assertEquals(listOf("inovar:agr"), vault.loadAll().map { it.accountKey })
    }

    @Test
    fun `conta guardada não revela a palavra-passe no toString`() = runTest {
        val vault = PrefsCredentialVault(FakePrefs())
        vault.save("siga:node1", Source.SIGA, null, Credentials("utilizador", "segredo"))
        val text = vault.loadAll().single().toString()
        assertFalse("segredo" in text)
        assertFalse("utilizador" in text)
        assertNotNull(text)
    }

    /** SharedPreferences mínimo em memória (os testes unitários não têm Keystore). */
    private class FakePrefs : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = LinkedHashMap(map)
        override fun getString(key: String, defValue: String?) = map[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = defValue
        override fun getLong(key: String, defValue: Long) = defValue
        override fun getFloat(key: String, defValue: Float) = defValue
        override fun getBoolean(key: String, defValue: Boolean) = defValue
        override fun contains(key: String) = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            val pending = linkedMapOf<String, Any?>()
            val removed = mutableSetOf<String>()
            override fun putString(key: String, value: String?) = apply { pending[key] = value }
            override fun remove(key: String) = apply { removed += key }
            override fun commit(): Boolean { removed.forEach { map.remove(it) }; map.putAll(pending); return true }
            override fun apply() { commit() }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun clear() = apply { map.clear() }
        }
    }
}
