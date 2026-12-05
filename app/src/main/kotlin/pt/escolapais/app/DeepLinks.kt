package pt.escolapais.app

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/** Abrir o ecrã Refeições num dia (ex.: a partir do lembrete "pode desmarcar até às 10:00"). */
data class MealDeepLink(val studentId: String?, val date: LocalDate)

/**
 * Pedidos de navegação vindos de avisos. Só abre ecrãs: nunca altera dados (marcar/desmarcar exige sempre confirmação na UI).
 * Os extras só têm o identificador interno do educando e a data (nada pessoal).
 */
object DeepLinks {
    private const val EXTRA_OPEN = "open"
    private const val OPEN_MEAL = "meal"
    private const val EXTRA_STUDENT = "student_id"
    private const val EXTRA_DATE = "date"

    private val _meal = MutableStateFlow<MealDeepLink?>(null)
    val meal: StateFlow<MealDeepLink?> = _meal.asStateFlow()

    fun mealIntent(context: Context, studentId: String?, date: LocalDate): Intent =
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_OPEN, OPEN_MEAL)
            .putExtra(EXTRA_STUDENT, studentId)
            .putExtra(EXTRA_DATE, date.toString())

    fun handle(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_OPEN) != OPEN_MEAL) return
        val date = intent.getStringExtra(EXTRA_DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        _meal.value = MealDeepLink(intent.getStringExtra(EXTRA_STUDENT), date)
        // Não voltar a abrir ao recriar a atividade (rotação) com o mesmo intent.
        intent.removeExtra(EXTRA_OPEN)
    }

    fun consumeMeal() {
        _meal.value = null
    }
}
