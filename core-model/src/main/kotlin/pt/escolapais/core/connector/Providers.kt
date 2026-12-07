package pt.escolapais.core.connector

import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.result.ConnectorResult
import java.time.LocalDate
import java.time.YearMonth

// Capacidades de dados. Todas só de leitura, exceto MealBookingProvider (escrita). Implementações:
//   SIGA:   MealsProvider + MealBookingProvider, MenusProvider, MessagesProvider (notificações), FinanceProvider
//   Inovar: AgendaProvider, AbsencesProvider, EvaluationsProvider, SchoolInfoProvider, MessagesProvider

/** Refeições marcadas (SIGA `requisitions/CalendarGeneric`). */
interface MealsProvider : SchoolConnector {
    /**
     * Refeições de todos os dias de [month] (dias sem serviço vêm como `UNAVAILABLE` ou são omitidos).
     * Ordenadas por data.
     */
    suspend fun meals(student: PlatformStudent, month: YearMonth): ConnectorResult<List<Meal>>
}

/**
 * Marcar/desmarcar refeições (SIGA `POST requisitions/CalendarGeneric`, issue #7). ESCRITA no sistema da câmara,
 * com custos reais: só deve ser chamado por ação explícita e confirmada do encarregado, nunca em segundo plano.
 */
interface MealBookingProvider : MealsProvider {
    /**
     * Marca ([booked] = true) ou desmarca o almoço de [date]. Envia um único pedido (nunca repete sozinho), volta a ler o
     * mês e devolve o estado VERIFICADO desse dia. Se o dia já estiver no estado pedido não envia nada.
     *
     * @param plateId prato a marcar ([Meal.plateOptions]); obrigatório se houver mais de um, ignorado ao desmarcar.
     * @param acceptFine o encarregado viu e aceitou a multa. Sem isto, uma marcação que (no momento do envio) teria multa
     *   é recusada sem enviar nada.
     * @return o dia relido do servidor, ou [pt.escolapais.core.result.ConnectorError.Rejected] (com texto para o utilizador)
     *   se a alteração não for permitida, for recusada ou não for confirmada pela releitura.
     */
    suspend fun setMeal(
        student: PlatformStudent, date: LocalDate, booked: Boolean, plateId: String? = null, acceptFine: Boolean = false,
    ): ConnectorResult<Meal>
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

    /**
     * Agenda do ano letivo inteiro (aulas e testes). Implementação opcional: por omissão devolve
     * `NotAvailableAtSchool(AGENDA)` e a app usa só a semana corrente.
     */
    suspend fun schoolYear(student: PlatformStudent): ConnectorResult<List<AgendaEvent>> =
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

/** Avaliações intercalares e de fim de período (Inovar `turmas/config/periodosPrincipais`, `sintese`). */
interface PeriodAssessmentsProvider : SchoolConnector {
    /** Todos os períodos (intercalares e finais), com as notas já publicadas; períodos sem notas vêm com lista vazia. */
    suspend fun periodAssessments(student: PlatformStudent): ConnectorResult<List<PeriodAssessment>>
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

/** Entradas e saídas da escola (Inovar -> SIGE `magic/Acessos/ByUtilizadorID`). */
interface SchoolAccessProvider : SchoolConnector {
    /** Acessos recentes (mais recentes primeiro). `NotAvailableAtSchool(SCHOOL_ACCESS)` se a escola não tiver o SIGE. */
    suspend fun schoolAccess(student: PlatformStudent): ConnectorResult<List<SchoolAccessEvent>>
}

/** Saldo do cartão de refeições (SIGE `magic/Utilizador/GetContasByUtilizadorID`). */
interface CardBalanceProvider : SchoolConnector {
    suspend fun cardAccounts(student: PlatformStudent): ConnectorResult<List<CardAccount>>
}

/** Conta das refeições: saldo e serviços (SIGA `GET_ConsultaMovimentos`). Não é o cartão escolar ([CardBalanceProvider]). */
interface MealAccountProvider : SchoolConnector {
    suspend fun mealAccount(student: PlatformStudent): ConnectorResult<MealAccount>
}

/** Referências para carregar o cartão (SIGA `GET_Referencias`). SÓ LEITURA: o pagamento é feito fora da app. */
interface CardTopupProvider : SchoolConnector {
    suspend fun topupReferences(student: PlatformStudent): ConnectorResult<List<CardTopupReference>>
}

/** PDF de uma fatura/recibo (SIGA `GET_MICROIO_Document`). Só leitura: descarregar/abrir. */
interface InvoiceDocumentProvider : SchoolConnector {
    /** [receiptId] = [pt.escolapais.core.model.Invoice.receiptId] . */
    suspend fun invoiceDocument(student: PlatformStudent, receiptId: String): ConnectorResult<InvoiceDocument>
}

/** Extrato do cartão NORMAL (Unicard, endpoints `Movimentos`): movimentos, linhas de cada um e o PDF. Só leitura. */
interface CardStatementProvider : SchoolConnector {
    /** Movimentos de [page] (1 = mais recentes), mais recentes primeiro. */
    suspend fun cardStatement(student: PlatformStudent, page: Int = 1): ConnectorResult<List<CardStatementEntry>>

    /** Linhas (produto, quantidade, valor) do movimento com [documentId] ([CardStatementEntry.documentId]). */
    suspend fun cardStatementDetails(student: PlatformStudent, documentId: Int): ConnectorResult<List<CardStatementLine>>

    /** PDF da fatura do movimento (Unicard `Movimentos/DocumentoToPDF`). */
    suspend fun cardStatementDocument(student: PlatformStudent, documentId: Int): ConnectorResult<InvoiceDocument>
}
