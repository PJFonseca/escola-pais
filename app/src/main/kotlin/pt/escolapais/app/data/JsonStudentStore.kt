package pt.escolapais.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import pt.escolapais.core.model.Student
import pt.escolapais.core.repository.StudentStore
import java.io.File

/**
 * [StudentStore] num ficheiro JSON privado da app. Escrita atómica (ficheiro temporário + rename).
 * Contém nomes de educandos: fica em `filesDir` (sem backup, ver `allowBackup=false` e regras de extração).
 */
class JsonStudentStore(private val file: File) : StudentStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(Student.serializer())

    override suspend fun load(): List<Student> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        runCatching { json.decodeFromString(serializer, file.readText()) }.getOrDefault(emptyList())
    }

    override suspend fun save(students: List<Student>) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, students))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "Não foi possível gravar os educandos" }
        }
    }
}
