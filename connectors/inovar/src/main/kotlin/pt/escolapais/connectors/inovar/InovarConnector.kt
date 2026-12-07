package pt.escolapais.connectors.inovar

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.ConnectionSpec
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import pt.escolapais.core.connector.AbsencesProvider
import pt.escolapais.core.connector.CardBalanceProvider
import pt.escolapais.core.connector.CardStatementProvider
import pt.escolapais.core.connector.SchoolAccessProvider
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardStatementEntry
import pt.escolapais.core.model.CardStatementLine
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.SchoolAccessEvent
import pt.escolapais.core.connector.AgendaProvider
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.EvaluationsProvider
import pt.escolapais.core.connector.PeriodAssessmentsProvider
import pt.escolapais.core.model.AssessmentKind
import pt.escolapais.core.model.PeriodAssessment
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.MessagesProvider
import pt.escolapais.core.connector.SchoolInfoProvider
import pt.escolapais.core.model.AbsenceRecord
import pt.escolapais.core.model.AbsenceSummary
import pt.escolapais.core.model.AgendaEvent
import pt.escolapais.core.model.BehaviorRecord
import pt.escolapais.core.model.Evaluation
import pt.escolapais.core.model.ImportantDate
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorException
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import pt.escolapais.core.result.connectorCatching
import pt.escolapais.core.result.flatMap
import pt.escolapais.core.result.map
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/**
 * Conector Inovar Consulta (Inovar+). Ver docs/inovar-api.md. Só leitura.
 *
 * Uma instância = uma conta num agrupamento. Guarda o token (1 h) e as credenciais em memória para
 * refazer o login UMA vez quando o token expira. Nunca contorna reCAPTCHA (`BurnedUser` -> [ConnectorError.CaptchaRequired]).
 *
 * Construtor estável (a app depende dele — não mudar sem avisar o Tech Lead):
 * @param env versão/User-Agent/relógio.
 * @param baseUrl URL da API do agrupamento, ex.: `https://<agr>.inovarmais.com/consulta/api/`
 *   (testes: URL do MockWebServer). Use [baseUrlFor] para construir a partir do que o utilizador escreve.
 * @param client OkHttpClient partilhado pela app. Se null, cria-se um customizado para SIGE.
 */
class InovarConnector(
    private val env: ConnectorEnvironment,
    private val baseUrl: HttpUrl,
    client: OkHttpClient? = null,
    /** Backends do schoolapp/SIGE (entradas/saídas e saldo). Testes: URLs do MockWebServer. */
    identityUrl: HttpUrl = SigeSchoolAppClient.DEFAULT_IDENTITY_URL.toHttpUrl(),
    fallbackSchoolAppUrl: HttpUrl = SigeSchoolAppClient.DEFAULT_SCHOOLAPP_URL.toHttpUrl(),
) : AgendaProvider, AbsencesProvider, EvaluationsProvider, PeriodAssessmentsProvider, SchoolInfoProvider, MessagesProvider,
    SchoolAccessProvider, CardBalanceProvider, CardStatementProvider {

    // OkHttpClient customizado para o SIGE que imita a app oficial
    private val sigeClient = client ?: SigeSchoolAppClient.createOfficialClient()
    private val sige = SigeSchoolAppClient(env, sigeClient, identityUrl, fallbackSchoolAppUrl, baseUrl.host.substringBefore('.'))

    /** Entradas/saídas via SIGE (login Inovar -> schoolapp). Sem SIGE nesta escola = `NotAvailableAtSchool(SCHOOL_ACCESS)`. */
    override suspend fun schoolAccess(student: PlatformStudent): ConnectorResult<List<SchoolAccessEvent>> = io {
        requireOwn(student)
        sige.access(student, credentials ?: throw ConnectorException(ConnectorError.SessionExpired()))
    }

    override suspend fun cardAccounts(student: PlatformStudent): ConnectorResult<List<CardAccount>> = io {
        requireOwn(student)
        sige.accounts(student, credentials ?: throw ConnectorException(ConnectorError.SessionExpired()))
    }

    /** Extrato do cartão NORMAL (Unicard `Movimentos/ByUtilizadorID`), mais recentes primeiro. */
    override suspend fun cardStatement(student: PlatformStudent, page: Int): ConnectorResult<List<CardStatementEntry>> = io {
        requireOwn(student)
        sige.statement(student, credentials ?: throw ConnectorException(ConnectorError.SessionExpired()), page.coerceAtLeast(1))
    }

    override suspend fun cardStatementDetails(student: PlatformStudent, documentId: Int): ConnectorResult<List<CardStatementLine>> = io {
        requireOwn(student)
        sige.statementDetails(student, credentials ?: throw ConnectorException(ConnectorError.SessionExpired()), documentId)
    }

    override suspend fun cardStatementDocument(student: PlatformStudent, documentId: Int): ConnectorResult<InvoiceDocument> = io {
        requireOwn(student)
        sige.statementDocument(student, credentials ?: throw ConnectorException(ConnectorError.SessionExpired()), documentId)
    }

    override val source: Source = Source.INOVAR

    private class Reply(val code: Int, val body: String)

    private val sessionMutex = Mutex()
    private val sessionId: String = UUID.randomUUID().toString()
    @Volatile private var token: String? = null
    @Volatile private var credentials: Credentials? = null
    @Volatile private var loginBody: JsonObject? = null

    /** Instante (ms) do último re-login falhado por motivo transitório (rede/5xx); 0 = nenhum. Permite uma nova tentativa passado [RETRY_MILLIS]. */
    @Volatile private var transientFailureAt = 0L

    override val isLoggedIn: Boolean get() = token != null

    private val accountKey: String get() = "inovar:${baseUrl.host}"

    // ---------------------------------------------------------------- sessão

    override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> = io {
        sessionMutex.withLock { performLogin(credentials) }
        LoginInfo(accountKey, "Inovar · ${baseUrl.host.substringBefore('.')}")
    }

    override suspend fun logout() {
        // Endpoint de logout (`login/logoutMade/{a}/{n}`) com parâmetros por confirmar: só limpamos o estado local.
        sessionMutex.withLock { token = null; credentials = null; loginBody = null }
    }

    /** Fluxo do browser: isUserBurned -> loginFU. Chamar com [sessionMutex] tomado. */
    private fun performLogin(creds: Credentials) {
        val burned = send(
            post("login/isUserBurned", buildJsonObject { put("UserEmail", sessionId) }.toString(), auth = null),
        )
        if (burned.code !in 200..299) throw ConnectorException(failureFor(burned.code, null))
        if (parse(burned.body).obj()?.bool("BurnedUser") == true) {
            throw ConnectorException(ConnectorError.CaptchaRequired(webLoginUrl = webLoginUrl()))
        }
        val b64 = { s: String -> Base64.getEncoder().encodeToString(s.toByteArray()) }
        val payload = buildJsonObject {
            put("username", b64(creds.username)); put("password", b64(creds.password))
            put("sessionId", b64(sessionId)); put("ssoFlow", JsonNull)
        }.toString()
        val reply = send(post("loginFU/", payload, auth = "Basic " + b64("${creds.username}:${creds.password}")))
        if (reply.code == 401 || reply.code == 403) throw ConnectorException(ConnectorError.AuthFailed())
        if (reply.code !in 200..299) throw ConnectorException(failureFor(reply.code, null))
        val body = parse(reply.body).obj() ?: throw ConnectorException(ConnectorError.Unexpected("Inovar: resposta de login inesperada"))
        if (body.bool("IsValid") != true) {
            if (body.bool("BurnedUser") == true) throw ConnectorException(ConnectorError.CaptchaRequired(webLoginUrl = webLoginUrl()))
            throw ConnectorException(ConnectorError.AuthFailed())
        }
        val t = body.str("token", "Token") ?: throw ConnectorException(ConnectorError.Unexpected("Inovar: login sem token"))
        credentials = creds
        loginBody = body
        token = t
    }

    private fun webLoginUrl(): String = baseUrl.resolve("../app/")?.toString() ?: baseUrl.toString()

    /** Re-login único se o token ainda for o que falhou (evita várias renovações em paralelo). */
    private suspend fun refreshSession(usedToken: String) {
        sessionMutex.withLock {
            if (token != usedToken) return
            val creds = credentials ?: run { token = null; throw ConnectorException(ConnectorError.SessionExpired()) }
            token = null
            relogin(creds)
        }
    }

    /** performLogin que regista falhas transitórias; AuthFailed/CaptchaRequired nunca são repetidos sozinhos. Chamar com [sessionMutex] tomado. */
    private fun relogin(creds: Credentials) {
        try {
            performLogin(creds)
            transientFailureAt = 0L
        } catch (e: ConnectorException) {
            transientFailureAt = if (e.error.isTransientFailure()) env.clock.millis() else 0L
            throw e
        } catch (e: java.io.IOException) {
            transientFailureAt = env.clock.millis()
            throw e
        }
    }

    /** Devolve o token atual; se o último re-login falhou por motivo transitório há mais de [RETRY_MILLIS], tenta uma vez de novo. */
    private suspend fun currentToken(): String {
        token?.let { return it }
        sessionMutex.withLock {
            token?.let { return it }
            val creds = credentials
            val failedAt = transientFailureAt
            if (creds == null || failedAt == 0L || env.clock.millis() - failedAt < RETRY_MILLIS) {
                throw ConnectorException(ConnectorError.SessionExpired())
            }
            relogin(creds)
            return token ?: throw ConnectorException(ConnectorError.SessionExpired())
        }
    }

    private fun ConnectorError.isTransientFailure() = this is ConnectorError.Network

    // ---------------------------------------------------------------- educandos

    override suspend fun students(): ConnectorResult<List<PlatformStudent>> = io {
        if (token == null) throw ConnectorException(ConnectorError.SessionExpired())
        val login = loginBody
        // studentPicker só enriquece (nome/foto); se falhar, o studentPicked abaixo devolve o erro real.
        val picker = connectorCatching { authedGet("studentPicker/", null) }.getOrNull()
            ?.list("Alunos")?.mapNotNull { it.obj() }.orEmpty()
        val pickerById = picker.associateBy { it.str("idAluno", "IdAluno", "AlunoId") }

        val ids = (login?.get("Alunos").list().mapNotNull { it.obj()?.str("idAluno", "IdAluno") }
            .ifEmpty { picker.mapNotNull { it.str("idAluno", "IdAluno", "AlunoId") } }
            .ifEmpty { listOfNotNull(login?.obj("Aluno")?.str("AlunoId")?.takeIf { it != "0" }) })
            .distinct()
        val loginDirectId = login?.obj("Aluno")?.str("AlunoId")?.takeIf { it != "0" }

        val result = ids.mapNotNull { id ->
            val detail = if (id == loginDirectId && login?.get("Matriculas").list().isNotEmpty()) login
            else authedGet("studentPicked/$id", null).obj()
            val enrollment = detail?.get("Matriculas").list().mapNotNull { it.obj() }
                .maxByOrNull { it.int("AnoLectivo") ?: Int.MIN_VALUE } ?: return@mapNotNull null
            val enrollmentId = enrollment.str("MatriculaId") ?: return@mapNotNull null
            val picked = pickerById[id]
            PlatformStudent(
                source = Source.INOVAR, accountKey = accountKey, externalId = id,
                fullName = detail?.obj("Aluno")?.str("Nome") ?: picked?.str("nome", "Nome") ?: "Educando",
                schoolYear = enrollment.str("AnoLectivoDescricao") ?: enrollment.str("AnoLectivo"),
                className = enrollment.str("Turma"),
                photoBase64 = picked?.str("foto", "Foto") ?: detail?.obj("Aluno")?.str("Avatar"),
                attributes = buildMap {
                    put(PlatformStudent.Keys.INOVAR_ENROLLMENT_ID, enrollmentId)
                    put(PlatformStudent.Keys.INOVAR_TEACHING_TYPE, enrollment.str("TipoEnsino") ?: "1")
                    enrollment.str("TurmaId")?.let { put(PlatformStudent.Keys.INOVAR_CLASS_ID, it) }
                },
            )
        }
        if (ids.isNotEmpty() && result.isEmpty()) {
            throw ConnectorException(ConnectorError.Unexpected("Inovar: educandos sem matrícula"))
        }
        result
    }

    // ---------------------------------------------------------------- dados

    override suspend fun currentWeek(student: PlatformStudent): ConnectorResult<List<AgendaEvent>> =
        io { mapAgenda(forEnrollment(student, Feature.AGENDA) { m, t -> "agenda/semana/$m/$t" }) }

    /**
     * Agenda completa (`agenda/{M}/{T}`, "getAgendaAgrupada" do site). Formato ainda por confirmar: lê-se de forma
     * defensiva; se falhar ou vier vazia, usa-se a semana corrente.
     */
    override suspend fun schoolYear(student: PlatformStudent): ConnectorResult<List<AgendaEvent>> {
        val full = io { mapAgendaFull(forEnrollment(student, Feature.AGENDA) { m, t -> "agenda/$m/$t" }) }
        if (full is ConnectorResult.Success && full.value.isNotEmpty()) return full
        return currentWeek(student)
    }

    override suspend fun absenceSummary(student: PlatformStudent): ConnectorResult<List<AbsenceSummary>> =
        io { mapAbsenceSummary(forEnrollment(student, Feature.ABSENCES) { m, t -> "assiduidade/$m/$t" }) }

    override suspend fun absenceHistory(student: PlatformStudent): ConnectorResult<List<AbsenceRecord>> =
        io { mapAbsenceHistory(forEnrollment(student, Feature.ABSENCES) { m, t -> "faltas/historico/$m/$t" }) }

    override suspend fun evaluations(student: PlatformStudent): ConnectorResult<List<Evaluation>> =
        io { mapEvaluations(forEnrollment(student, Feature.EVALUATIONS) { m, t -> "avaliacao/global/$m/$t" }) }

    /**
     * Avaliações intercalares e de fim de período: lista os períodos de cada tipo (`turmas/config/periodosPrincipais`) e lê
     * a síntese de cada um. Se a escola desativar um dos tipos, devolve só o outro; se desativar ambos,
     * `NotAvailableAtSchool(PERIOD_ASSESSMENTS)`. Sem turma conhecida devolve lista vazia.
     */
    override suspend fun periodAssessments(student: PlatformStudent): ConnectorResult<List<PeriodAssessment>> = io {
        requireOwn(student)
        val m = student.attributes[PlatformStudent.Keys.INOVAR_ENROLLMENT_ID]
        val t = student.attributes[PlatformStudent.Keys.INOVAR_TEACHING_TYPE]
        val turma = student.attributes[PlatformStudent.Keys.INOVAR_CLASS_ID]
        if (m == null || t == null) throw ConnectorException(ConnectorError.Unexpected("Inovar: educando sem matrícula"))
        if (turma == null) return@io emptyList()
        val feature = Feature.PERIOD_ASSESSMENTS
        var unavailable = 0
        val out = mutableListOf<PeriodAssessment>()
        for (kind in AssessmentKind.entries) {
            val flag = kind == AssessmentKind.INTERCALAR
            try {
                val periods = mapPeriods(authedGet("turmas/config/periodosPrincipais/$turma/$flag/$t", feature))
                for (p in periods) {
                    val body = authedGet("sintese/$m/$turma/$t/${p.id}/$flag", feature)
                    out += mapPeriodAssessment(body, p, kind)
                }
            } catch (e: ConnectorException) {
                if (e.error is ConnectorError.NotAvailableAtSchool) unavailable++ else throw e
            }
        }
        if (unavailable == AssessmentKind.entries.size) throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
        out
    }

    override suspend fun behavior(student: PlatformStudent): ConnectorResult<List<BehaviorRecord>> =
        io { mapBehavior(forEnrollment(student, Feature.BEHAVIOR) { m, t -> "comportamento/$m/$t" }) }

    override suspend fun importantDates(student: PlatformStudent): ConnectorResult<List<ImportantDate>> =
        io { mapDates(forEnrollment(student, Feature.IMPORTANT_DATES) { m, t -> "infos/datas/$m/$t" }) }

    override suspend fun notices(student: PlatformStudent): ConnectorResult<List<Message>> =
        io { mapNotices(forEnrollment(student, Feature.NOTICES) { m, t -> "infos/avisos/$m/$t" }) }

    override suspend fun messages(student: PlatformStudent, since: LocalDate?): ConnectorResult<List<Message>> = io {
        requireOwn(student)
        val all = mapMessages(authedGet("Mensagens/", Feature.MESSAGES), MessageKind.MESSAGE)
        if (since == null) all else all.filter { m -> m.sentAt?.let { it.atZone(SCHOOL_ZONE).toLocalDate() >= since } ?: true }
    }

    override suspend fun unreadCount(student: PlatformStudent): ConnectorResult<Int> = io {
        requireOwn(student)
        when (val json = authedGet("MensagensPorLer/", Feature.MESSAGES)) {
            is JsonPrimitive -> json.content.trim().toDoubleOrNull()?.toInt() ?: 0
            is JsonObject -> json.int("Total", "Count", "total", "count") ?: 0
            else -> 0
        }
    }

    /**
     * Menus ativos neste agrupamento (`aluno/conf/menus/`): Id -> visível. A app pode usá-lo para esconder secções;
     * os Ids não estão mapeados a [Feature] (docs/inovar-api.md só dá a contagem), por isso é informativo.
     */
    suspend fun menuVisibility(): ConnectorResult<Map<Int, Boolean>> = io {
        authedGet("aluno/conf/menus/", null).list().mapNotNull { it.obj() }
            .mapNotNull { o -> o.int("Id")?.let { it to (o.bool("Visible") ?: false) } }.toMap()
    }

    // ---------------------------------------------------------------- HTTP

    private suspend fun <T> io(block: suspend () -> T): ConnectorResult<T> =
        withContext(Dispatchers.IO) { connectorCatching { block() } }

    private fun requireOwn(student: PlatformStudent) {
        if (student.source != Source.INOVAR) {
            throw ConnectorException(ConnectorError.Unexpected("Inovar: educando de outra plataforma"))
        }
    }

    private suspend fun forEnrollment(student: PlatformStudent, feature: Feature, path: (String, String) -> String): JsonElement {
        requireOwn(student)
        val m = student.attributes[PlatformStudent.Keys.INOVAR_ENROLLMENT_ID]
        val t = student.attributes[PlatformStudent.Keys.INOVAR_TEACHING_TYPE]
        if (m == null || t == null) throw ConnectorException(ConnectorError.Unexpected("Inovar: educando sem matrícula"))
        return authedGet(path(m, t), feature)
    }

    /** GET autenticado com re-login único em 401 (que não seja "Unauthorized by configuration"). */
    private suspend fun authedGet(path: String, feature: Feature?): JsonElement {
        val used = currentToken()
        var reply = send(get(path, used))
        if (reply.code == 401 && !isByConfiguration(reply)) {
            refreshSession(used)
            reply = send(get(path, token ?: throw ConnectorException(ConnectorError.SessionExpired())))
        }
        return when {
            reply.code in 200..299 -> parse(reply.body)
            isByConfiguration(reply) || reply.code == 403 ->
                throw ConnectorException(
                    if (feature != null) ConnectorError.NotAvailableAtSchool(feature)
                    else ConnectorError.Unexpected("Inovar: acesso recusado em $path"),
                )
            reply.code == 401 -> throw ConnectorException(ConnectorError.SessionExpired())
            else -> throw ConnectorException(failureFor(reply.code, feature))
        }
    }

    private fun isByConfiguration(r: Reply) =
        r.code == 401 && r.body.contains("by configuration", ignoreCase = true)

    private fun failureFor(code: Int, @Suppress("UNUSED_PARAMETER") feature: Feature?): ConnectorError =
        if (code == 408 || code == 429 || code >= 500) ConnectorError.Network("Inovar: HTTP $code", httpCode = code)
        else ConnectorError.Unexpected("Inovar: HTTP $code")

    private fun parse(body: String): JsonElement {
        if (body.isBlank()) return JsonNull
        return try {
            Json.parseToJsonElement(body)
        } catch (e: kotlinx.serialization.SerializationException) {
            // A mensagem da exceção inclui excerto do corpo (dados pessoais): não a propagar.
            throw ConnectorException(ConnectorError.Unexpected("Inovar: JSON inválido"))
        }
    }

    private fun base(path: String): Request.Builder = Request.Builder()
        .url(baseUrl.newBuilder().addEncodedPathSegments(path.trimStart('/')).build())
        .header("User-Agent", env.userAgent)
        .header("Accept", "application/json")
        .header("X-FESTMANI", inovarFestmani(env.clock.instant()))

    // Nota: "Bearer<token>" SEM espaço, como o frontend.
    private fun get(path: String, bearer: String): Request =
        base(path).header("Authorization", "Bearer$bearer").get().build()

    private fun post(path: String, json: String, auth: String?): Request =
        base(path).apply { if (auth != null) header("Authorization", auth) }
            .post(json.toRequestBody("application/json".toMediaType())).build()

    private fun send(request: Request): Reply =
        sigeClient.newCall(request).execute().use { Reply(it.code, it.body?.string().orEmpty()) }

    companion object {
        private const val RETRY_MILLIS = 60_000L

        /**
         * Aceita "agr-exemplo", "agr-exemplo.inovarmais.com" ou "https://agr-exemplo.inovarmais.com/consulta"
         * e devolve `https://agr-exemplo.inovarmais.com/consulta/api/`. `null` se inválido.
         */
        fun baseUrlFor(input: String): HttpUrl? {
            val host = input.trim().lowercase()
                .removePrefix("https://").removePrefix("http://")
                .substringBefore('/')
                .let { if (it.endsWith(".inovarmais.com")) it else "$it.inovarmais.com" }
            if (!Regex("^[a-z0-9-]+\\.inovarmais\\.com$").matches(host)) return null
            return "https://$host/consulta/api/".toHttpUrl()
        }
    }
}
