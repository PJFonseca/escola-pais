package pt.escolapais.core.connector

import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.result.ConnectorResult
import java.time.LocalDate
import java.time.YearMonth

// Capacidades de dados. Todas só de leitura. Implementações previstas:
//   SIGA:   MealsProvider, MenusProvider, MessagesProvider (notificações), FinanceProvider
//   Inovar: AgendaProvider, AbsencesProvider, EvaluationsProvider, SchoolInfoProvider, MessagesProvider

/** Refeições marcadas (SIGA `requisitions/CalendarGeneric`). */
interface MealsProvider : SchoolConnector {
    /**
     * Refeições de todos os dias de [month] (dias sem serviço vêm como `UNAVAILABLE` ou são omitidos).
     * Ordenadas por data.
     */
    suspend fun meals(student: PlatformStudent, month: YearMonth): ConnectorResult<List<Meal>>

    // TODO(issue #7): escrita — marcar/desmarcar. NÃO implementar nesta iteração. Proposta futura:
    // suspend fun setMeals(student: PlatformStudent, changes: Map<LocalDate, Boolean>): ConnectorResult<List<Meal>>
}

/** Ementas (SIGA `GET_Year_UserFirmsMenus`). */
interface MenusProvider : SchoolConnector {
    /** Ementas publicadas do ano letivo atual, mais recentes primeiro. */
    suspend fun menus(student: PlatformStudent): ConnectorResult<List<MenuDocument>>
}

/** Horário/agenda com aulas, testes e faltas (Inovar `agenda/semana/{M}/{T}`). */
interface AgendaProvider : SchoolConnector {
    /** Eventos da semana corrente (segunda a domingo da data de [ConnectorEnvironment.clock]), ordenados por início. */
    suspend fun currentWeek(student: PlatformStudent): ConnectorResult<List<AgendaEvent>>

    /**
     * Eventos da semana que contém [date]. Implementação opcional: por omissão só suporta a semana corrente
     * e devolve `NotAvailableAtSchool(AGENDA)` para outras.
     */
    suspend fun week(student: PlatformStudent, date: LocalDate): ConnectorResult<List<AgendaEvent>> =
        ConnectorResult.failure(
            pt.escolapais.core.result.ConnectorError.NotAvailableAtSchool(
                pt.escolapais.core.result.Feature.AGENDA, "Só a semana corrente é suportada",
            ),
        )
}

/** Assiduidade (Inovar `assiduidade/{M}/{T}`, `faltas/historico/{M}/{T}`). */
interface AbsencesProvider : SchoolConnector {
    suspend fun absenceSummary(student: PlatformStudent): ConnectorResult<List<AbsenceSummary>>
    suspend fun absenceHistory(student: PlatformStudent): ConnectorResult<List<AbsenceRecord>>
    // TODO(issue #7): justificar faltas — NÃO implementar nesta iteração.
}

/** Avaliações e comportamento (Inovar `avaliacao/global`, `comportamento`). */
interface EvaluationsProvider : SchoolConnector {
    suspend fun evaluations(student: PlatformStudent): ConnectorResult<List<Evaluation>>
    suspend fun behavior(student: PlatformStudent): ConnectorResult<List<BehaviorRecord>>
}

/** Informação da escola: datas importantes e avisos (Inovar `infos/datas`, `infos/avisos`). */
interface SchoolInfoProvider : SchoolConnector {
    suspend fun importantDates(student: PlatformStudent): ConnectorResult<List<ImportantDate>>

    /** Avisos da escola (`Message.kind == NOTICE`). */
    suspend fun notices(student: PlatformStudent): ConnectorResult<List<Message>>
}

/** Mensagens/notificações (SIGA `UserNotifications`, Inovar `Mensagens/`). */
interface MessagesProvider : SchoolConnector {
    /** Mensagens/notificações em [since]..hoje (o conector escolhe um limite razoável se `null`), mais recentes primeiro. */
    suspend fun messages(student: PlatformStudent, since: LocalDate? = null): ConnectorResult<List<Message>>

    suspend fun unreadCount(student: PlatformStudent): ConnectorResult<Int>
}

/** Finanças (SIGA saldo, `GET_Faturas`, `GET_Referencias`). */
interface FinanceProvider : SchoolConnector {
    suspend fun balance(student: PlatformStudent): ConnectorResult<Balance>

    /** Faturas do ano letivo atual, mais recentes primeiro (com referências de pagamento em aberto quando houver). */
    suspend fun invoices(student: PlatformStudent): ConnectorResult<List<Invoice>>
}
