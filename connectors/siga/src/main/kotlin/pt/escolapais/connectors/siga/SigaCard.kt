package pt.escolapais.connectors.siga

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.MealAccountUnit
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.Source

/**
 * Saldos do cartão/carteira no SIGA, como funções puras (capturados na app oficial; corpos em JSON simples):
 * - `GET_MicroIO_Balance` (WS): `Parameters` = `[{"IdUser": <int>, "Balance": {"SchoolBalance": 0, "SchoolBalanceError": false}}]`;
 *   `ResponseObject` = `[{"Balance": {"SchoolBalance": "<texto>", "SchoolBalanceError": <bool>}, "IdUser": <int>}]`.
 *   Devolve só um saldo, NÃO uma lista de entradas/saídas com hora.
 * - `GET_UserData` (WS, com o `IdUserEncrypted` do encarregado): `ChildUsers[].Balance.BalanceTypes[]`
 *   (`BalanceType`, `BalanceTypeTotal`, `BalanceTargets[]` com `ReserveAmount`, ...).
 * Os valores são assumidos em euros (como `GET_UserBalance`); confirmar no dispositivo.
 */
internal object SigaCard {
    const val MICROIO_ACCOUNT_NAME = "Escola (MicroIO)"

    /** `Parameters` do `GET_MicroIO_Balance` para o educando [idUser] (id simples, não o cifrado). */
    fun microIoParams(idUser: Long): JsonElement = buildJsonArray {
        add(
            buildJsonObject {
                put("IdUser", JsonPrimitive(idUser))
                put(
                    "Balance",
                    buildJsonObject {
                        put("SchoolBalance", JsonPrimitive(0))
                        put("SchoolBalanceError", JsonPrimitive(false))
                    },
                )
            },
        )
    }

    /** Conta do `GET_MicroIO_Balance` para [childId]; `null` se não houver linha, houver erro ou o valor não for numérico. */
    fun microIoAccount(rows: JsonElement?, childId: String): CardAccount? {
        val list = rows.arr().orEmpty().mapNotNull { it.obj() }
        val row = list.firstOrNull { it.str("IdUser") == childId } ?: list.singleOrNull() ?: return null
        val bal = row["Balance"].obj() ?: return null
        if (bal.bool("SchoolBalanceError") == true) return null
        val value = bal.dbl("SchoolBalance") ?: return null
        return CardAccount(Source.SIGA, MICROIO_ACCOUNT_NAME, Money.ofEuros(value).cents)
    }

    /** O educando [childId] dentro de `GET_UserData` → `ChildUsers[]`. */
    fun childOf(userData: JsonElement?, childId: String): JsonObject? =
        userData.obj()?.get("ChildUsers").arr().orEmpty().mapNotNull { it.obj() }.firstOrNull { it.str("IdUser") == childId }

    /** Um [CardAccount] por `BalanceTypes[]` do educando (nome = `BalanceType`). */
    fun typeAccounts(child: JsonObject): List<CardAccount> =
        child["Balance"].obj()?.get("BalanceTypes").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { t ->
            val total = t.dbl("BalanceTypeTotal") ?: return@mapNotNull null
            CardAccount(Source.SIGA, t.str("BalanceType")?.trim()?.ifEmpty { null } ?: "SIGA", Money.ofEuros(total).cents)
        }

    /** Soma de `ReserveAmount` de todos os alvos do educando; `null` se não houver reservas (> 0). */
    fun reserved(child: JsonObject): Money? {
        val sum = child["Balance"].obj()?.get("BalanceTypes").arr().orEmpty().mapNotNull { it.obj() }
            .flatMap { it["BalanceTargets"].arr().orEmpty().mapNotNull { t -> t.obj() } }
            .sumOf { it.dbl("ReserveAmount") ?: 0.0 }
        return if (sum > 0.0) Money.ofEuros(sum) else null
    }

    // ---- GET_ConsultaMovimentos = conta das REFEIÇÕES (não um extrato do cartão; confirmado no dispositivo).

    /**
     * `Parameters` do `GET_ConsultaMovimentos`. Os ids numéricos vão como número (como na webapp); `SchoolYearDescription`
     * vai vazio e `Language` = `IdLanguage` do login.
     */
    fun mealAccountParams(
        idUser: String, idSchoolYear: String, idProject: String, idUserType: String, idSchool: String,
        language: String, idSchoolGrade: String,
    ): JsonObject = buildJsonObject {
        put("IdUser", idValue(idUser))
        put("IdSchoolYear", idValue(idSchoolYear))
        put("IdProject", idValue(idProject))
        put("IdUserType", idValue(idUserType))
        put("IdSchool", idValue(idSchool))
        put("SchoolYearDescription", JsonPrimitive(""))
        put("Language", idValue(language))
        put("IdSchoolGrade", idValue(idSchoolGrade))
    }

    /** `Parameters` do `GET_Faturas` para um só documento (`IdComprovativoHeader` = `Invoice.receiptId`). */
    fun invoiceParams(idUser: String, idSchoolYear: String, idProject: String, idComprovativoHeader: String): JsonObject =
        buildJsonObject {
            put("IdUser", idValue(idUser))
            put("IdSchoolYear", idValue(idSchoolYear))
            put("IdProject", idValue(idProject))
            put("IdComprovativoHeader", idValue(idComprovativoHeader))
        }

    /**
     * `Parameters` do `GET_MICROIO_Document`/`GET_MICROIO_DOC`. TODO(confirmar): palpite (o contrato do PDF não foi
     * capturado); se o servidor responder ERROR, ajustar os nomes.
     */
    fun documentParams(idUser: String, idSchoolYear: String, idProject: String, idComprovativo: String): JsonObject =
        buildJsonObject {
            put("IdUser", idValue(idUser))
            put("IdSchoolYear", idValue(idSchoolYear))
            put("IdProject", idValue(idProject))
            put("IdComprovativo", idValue(idComprovativo))
        }

    private fun idValue(id: String): JsonPrimitive = id.toLongOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(id)

    private fun JsonObject.firstStr(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k -> str(k)?.trim()?.ifEmpty { null } }

    /**
     * Conta de refeições de `GET_ConsultaMovimentos` (formato confirmado): `ResponseObject {IsFaturas, SaldoTotal,
     * SaldoTotalCreditoDebito, Unidade[]}`; cada `Unidade` tem `Id`, `Descricao`, `Escalao`, `ValorRefeicao`,
     * `Mensalidade`, `Estimativa`, `Saldo`, `IsInscrito`. Valores em euros (texto decimal). Tolerante: campos em falta
     * ficam `null`; `null` só se o `ResponseObject` não for um objeto. Sem `SaldoTotal` usa a soma dos `Saldo`.
     */
    fun mealAccount(responseObject: JsonElement?): MealAccount? {
        val o = responseObject.obj() ?: return null
        fun cents(u: JsonObject, k: String): Long? = u.dbl(k)?.let { Money.ofEuros(it).cents }
        val units = o["Unidade"].arr().orEmpty().mapNotNull { it.obj() }.map { u ->
            MealAccountUnit(
                id = u.int("Id"),
                description = u.firstStr("Descricao", "Description", "Nome") ?: "—",
                tier = u.firstStr("Escalao"),
                mealPriceCents = cents(u, "ValorRefeicao"),
                monthlyFeeCents = cents(u, "Mensalidade"),
                estimateCents = cents(u, "Estimativa"),
                balanceCents = cents(u, "Saldo"),
                enrolled = u.bool("IsInscrito") == true,
            )
        }
        val total = cents(o, "SaldoTotal") ?: units.sumOf { it.balanceCents ?: 0L }
        return MealAccount(Source.SIGA, total, units, raw = responseObject)
    }

    // ---- Referências de carregamento (GET_Referencias e GET_WalletAccountCollection). Só leitura.
    // TODO(confirmar no dispositivo): nenhuma destas respostas foi capturada; os nomes de campo são palpites tolerantes.

    /** `Parameters` do `GET_Referencias`. */
    fun referencesParams(idUser: String, idSchoolYear: String, idProject: String): JsonObject = buildJsonObject {
        put("IdUser", idValue(idUser))
        put("IdSchoolYear", idValue(idSchoolYear))
        put("IdProject", idValue(idProject))
    }

    /**
     * Linhas de referência de uma resposta: o próprio array, o primeiro array dentro do objeto, ou o objeto como linha única.
     * Linhas sem entidade, referência nem valor mínimo são ignoradas.
     */
    fun topupReferences(responseObject: JsonElement?, defaultMethod: String? = null): List<CardTopupReference> {
        val rows = responseObject.arr()
            ?: responseObject.obj()?.let { o -> o.values.firstNotNullOfOrNull { it as? kotlinx.serialization.json.JsonArray } ?: listOf(o) }
            ?: return emptyList()
        return rows.mapNotNull { it.obj() }.mapNotNull { topupOf(it, defaultMethod) }.distinctBy { it.entity to it.reference }
    }

    fun topupOf(o: JsonObject, defaultMethod: String? = null): CardTopupReference? {
        val entity = o.firstStr("Entidade", "Entity", "EntidadeMB", "PayShopEntity", "PayshopEntity")
        val reference = o.firstStr("Referencia", "Reference", "PayShopReference", "PayshopReference", "ReferenciaMB", "ReferenciaPayshop")
        val min = o.dbl("ValorMinimo") ?: o.dbl("MinimumPayshopLoad") ?: o.dbl("MinAmount") ?: o.dbl("MinimumAmount")
            ?: o.dbl("Valor") ?: o.dbl("ValorAPagar")
        if (entity == null && reference == null && min == null) return null
        return CardTopupReference(
            source = Source.SIGA, entity = entity, reference = reference,
            minAmountCents = min?.let { Money.ofEuros(it).cents },
            method = o.firstStr("TipoNumerario", "Metodo", "Method", "PaymentMethod") ?: defaultMethod,
            raw = o,
        )
    }

    /**
     * Extrai o documento de `GET_MICROIO_Document`: `ResponseObject` pode ser o próprio texto base64, um objeto ou ter
     * `Documento[0]`. TODO(confirmar): nomes dos campos; o base64 é o campo conhecido com maior probabilidade, senão a
     * maior string longa. `raw` leva sempre o `ResponseObject` original.
     */
    fun document(responseObject: JsonElement?): SigaDocument {
        val holder = responseObject.obj()?.let { it["Documento"].arr()?.firstOrNull().obj() ?: it }
        val base64 = when {
            responseObject.prim()?.isString == true -> responseObject.prim()?.content
            holder == null -> null
            else -> holder.firstStr("Documento", "Document", "Ficheiro", "File", "Bytes", "Base64", "Content", "Conteudo", "PDF", "Pdf")
                ?: holder.values.mapNotNull { it.prim()?.takeIf { p -> p.isString }?.content }
                    .filter { it.length > 200 }.maxByOrNull { it.length }
        }
        return SigaDocument(
            base64 = base64?.substringAfter("base64,"),
            fileName = holder?.firstStr("FileName", "Filename", "NomeFicheiro", "Nome", "Name"),
            mimeType = holder?.firstStr("MimeType", "ContentType", "Mime", "TipoFicheiro") ?: base64?.let { "application/pdf" },
            raw = responseObject,
        )
    }
}

/**
 * Documento (PDF da fatura/recibo) de `GET_MICROIO_Document`. Formato NÃO confirmado no dispositivo: [base64] é a melhor
 * estimativa do conteúdo do ficheiro e [mimeType] assume PDF quando há conteúdo; [raw] é o `ResponseObject` original.
 */
data class SigaDocument(
    val base64: String?,
    val fileName: String?,
    val mimeType: String?,
    val raw: JsonElement?,
)
