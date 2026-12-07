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

    private const val OPEN_MESSAGE = "message"
    private const val OPEN_TAB = "tab"
    private const val EXTRA_KEY = "key"
    private const val EXTRA_TAB = "tab"

    /** Mensagem a abrir (chave da caixa de entrada), ou `null` para só abrir o separador de mensagens. */
    data class MessageLink(val key: String?)

    private val _message = MutableStateFlow<MessageLink?>(null)
    val message: StateFlow<MessageLink?> = _message.asStateFlow()

    /** Separador a abrir ("finance", ...) vindo de um aviso, com o educando certo. */
    data class TabLink(val tab: String, val studentId: String?)

    private val _tab = MutableStateFlow<TabLink?>(null)
    val tab: StateFlow<TabLink?> = _tab.asStateFlow()

    fun messageIntent(context: Context, key: String?): Intent =
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, OPEN_MESSAGE).apply { key?.let { putExtra(EXTRA_KEY, it) } }

    fun tabIntent(context: Context, tab: String, studentId: String?): Intent =
        Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, OPEN_TAB).putExtra(EXTRA_TAB, tab).putExtra(EXTRA_STUDENT, studentId)

    /** Tab de [tabIntent] que abre Escola > Avaliações. */
    const val TAB_EVALUATIONS = "school/evaluations"

    /** Tab de [tabIntent] que abre Escola > Acessos. */
    const val TAB_ACCESS = "school/access"

    private val _access = MutableStateFlow(false)
    /** Pedido para o ecrã Escola abrir o separador Acessos. */
    val openAccess: StateFlow<Boolean> = _access.asStateFlow()
    fun requestAccess() { _access.value = true }
    fun consumeAccess() { _access.value = false }

    private val _evaluations = MutableStateFlow(false)
    /** Pedido para o ecrã Escola abrir o separador Avaliações. */
    val openEvaluations: StateFlow<Boolean> = _evaluations.asStateFlow()
    fun requestEvaluations() { _evaluations.value = true }
    fun consumeEvaluations() { _evaluations.value = false }

    private val _schoolTab = MutableStateFlow<String?>(null)
    /** Pedido para o ecrã Escola abrir um separador (nome de `SchoolTab`: ABSENCES, EVENTS, ...). */
    val openSchoolTab: StateFlow<String?> = _schoolTab.asStateFlow()
    fun requestSchoolTab(tab: String) { _schoolTab.value = tab }
    fun consumeSchoolTab() { _schoolTab.value = null }

    private val _financeTab = MutableStateFlow<String?>(null)
    /** Pedido para o ecrã Finanças abrir um separador (nome de `FinanceTab`: CARD, MEALS, INVOICES). */
    val openFinanceTab: StateFlow<String?> = _financeTab.asStateFlow()
    fun requestFinanceTab(tab: String) { _financeTab.value = tab }
    fun consumeFinanceTab() { _financeTab.value = null }

    fun consumeMessage() { _message.value = null }
    fun consumeTab() { _tab.value = null }

    private val _meal = MutableStateFlow<MealDeepLink?>(null)
    val meal: StateFlow<MealDeepLink?> = _meal.asStateFlow()

    fun mealIntent(context: Context, studentId: String?, date: LocalDate): Intent =
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_OPEN, OPEN_MEAL)
            .putExtra(EXTRA_STUDENT, studentId)
            .putExtra(EXTRA_DATE, date.toString())

    fun handle(intent: Intent?) {
        when (intent?.getStringExtra(EXTRA_OPEN)) {
            OPEN_MESSAGE -> {
                _message.value = MessageLink(intent.getStringExtra(EXTRA_KEY))
                intent.removeExtra(EXTRA_OPEN)
                return
            }
            OPEN_TAB -> {
                _tab.value = intent.getStringExtra(EXTRA_TAB)?.let { TabLink(it, intent.getStringExtra(EXTRA_STUDENT)) }
                intent.removeExtra(EXTRA_OPEN)
                return
            }
        }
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
