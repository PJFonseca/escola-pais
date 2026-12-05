package pt.escolapais.app.widget

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealStatus
import java.io.File
import java.time.LocalDate

/** Dados mínimos para o widget (refeições e testes próximos), escritos pela sincronização. */
@Serializable
data class WidgetSnapshot(
    val updatedAtMillis: Long,
    val students: List<WidgetStudent> = emptyList(),
) {
    fun forStudent(id: String?): WidgetStudent? = students.firstOrNull { it.id == id } ?: students.firstOrNull()
}

@Serializable
data class WidgetStudent(
    val id: String,
    val name: String,
    val meals: List<Meal> = emptyList(),
    val tests: List<AgendaEvent> = emptyList(),
) {
    fun mealOn(day: LocalDate): Meal? =
        meals.filter { it.date == day }.let { l -> l.firstOrNull { it.status != MealStatus.UNAVAILABLE } ?: l.firstOrNull() }

    fun nextTest(day: LocalDate): AgendaEvent? = tests.filter { it.date >= day }.minByOrNull { it.start }
}

/** Ficheiro JSON privado com o último [WidgetSnapshot]. */
class WidgetStore(context: Context) {
    private val file = File(context.applicationContext.filesDir, "widget/snapshot.json")
    private val json = Json { ignoreUnknownKeys = true }

    fun read(): WidgetSnapshot? = runCatching { json.decodeFromString<WidgetSnapshot>(file.readText()) }.getOrNull()

    fun write(snapshot: WidgetSnapshot) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "snapshot.tmp")
        tmp.writeText(json.encodeToString(WidgetSnapshot.serializer(), snapshot))
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    fun clear() { file.delete() }
}
