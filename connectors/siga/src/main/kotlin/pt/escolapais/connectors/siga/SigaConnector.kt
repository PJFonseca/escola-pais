package pt.escolapais.connectors.siga

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.FinanceProvider
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.MealsProvider
import pt.escolapais.core.connector.MenusProvider
import pt.escolapais.core.connector.MessagesProvider
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.DateRange
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealLockReason
import pt.escolapais.core.model.MealStatus
import pt.escolapais.core.model.MenuDocument
import pt.escolapais.core.model.Message
import pt.escolapais.core.model.MessageKind
import pt.escolapais.core.model.Money
import pt.escolapais.core.model.PaymentReference
import pt.escolapais.core.model.PlatformStudent
import pt.escolapais.core.model.SCHOOL_ZONE
import pt.escolapais.core.model.Source
import pt.escolapais.core.result.ConnectorError
import pt.escolapais.core.result.ConnectorException
import pt.escolapais.core.result.ConnectorResult
import pt.escolapais.core.result.Feature
import pt.escolapais.core.result.connectorCatching
import java.io.IOException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

/**
 * Conector SIGA (Edubox), só leitura. Ver docs/siga-api.md.
 *
 * Construtor estável (a app depende dele — não mudar sem avisar o Tech Lead):
 * @param env versão/User-Agent/relógio.
 * @param centralUrl login central (testes: URL do MockWebServer).
 * @param client OkHttpClient partilhado pela app (o conector acrescenta User-Agent e cookies próprios).
 * @param nodeUrlOverride testes: força o URL do node do município em vez do devolvido pelo login.
 */
class SigaConnector(
    private val env: ConnectorEnvironment,
    private val centralUrl: HttpUrl = DEFAULT_CENTRAL_URL.toHttpUrl(),
    client: OkHttpClient = OkHttpClient(),
    private val nodeUrlOverride: HttpUrl? = null,
) : MealsProvider, MenusProvider, MessagesProvider, FinanceProvider {

    override val source: Source = Source.SIGA

    private class Session(
        val node: HttpUrl,
        val accountKey: String,
        val authToken: String,
        val userToken: String,
        val idProject: String,
        val idSchool: String,
        val idSchoolYear: String,
        val schoolYearLabel: String?,
        val children: List<Child>,
    )

    private class Child(
        val id: String, val encryptedId: String, val name: String, val school: String? = null, val photo: String? = null,
        val grade: String? = null, val className: String? = null,
    )

    @Volatile private var session: Session? = null
    @Volatile private var credentials: Credentials? = null
    private val loginMutex = Mutex()

    override val isLoggedIn: Boolean get() = session != null

    /** Cliente próprio: cookies por instância (uma conta), User-Agent obrigatório, sem cache. */
    private val http: OkHttpClient = client.newBuilder()
        .cookieJar(MemoryCookieJar())
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", env.userAgent).build())
        }
        .build()

    // ---------------------------------------------------------------- login

    override suspend fun login(credentials: Credentials): ConnectorResult<LoginInfo> = try {
        val s = loginMutex.withLock { doLogin(credentials) }
        ConnectorResult.success(LoginInfo(s.accountKey, "SIGA · ${s.accountKey.removePrefix("siga:")}"))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ConnectorException) {
        ConnectorResult.failure(e.error)
    } catch (e: IOException) {
        ConnectorResult.failure(ConnectorError.Network(e.message ?: "IO", cause = e))
    } catch (e: Exception) {
        ConnectorResult.failure(ConnectorError.Unexpected(e.message ?: e.javaClass.simpleName, e))
    }

    private suspend fun doLogin(creds: Credentials): Session {
        val body = buildJsonObject {
            put("username", creds.username)
            put("password", creds.password)
            put("passwordIsPlaintext", true)
            put("recaptchaResponse", JsonNull)
        }
        val req = Request.Builder()
            .url(centralUrl.newBuilder().addPathSegments("api/Login").build())
            .header("X-API-Key", API_KEY)
            .post(body.toString().toRequestBody(JSON))
            .build()
        val (code, text, _) = execute(req)
        if (code == 401 || code == 403) throw ConnectorException(ConnectorError.AuthFailed())
        if (code !in 200..299) throw ConnectorException(ConnectorError.Network("SIGA: HTTP $code no login", code))
        val root = parse(text).obj() ?: unexpected("login: resposta inesperada")
        val result = root["resultObject"].obj()
        if (result?.bool("requiresAndIsMissingCaptcha") == true) {
            throw ConnectorException(ConnectorError.CaptchaRequired(webLoginUrl = centralUrl.toString()))
        }
        if (root.int("resultOperation") != 2 || result == null) throw ConnectorException(ConnectorError.AuthFailed())
        if (result.bool("firstLogin") == true) {
            throw ConnectorException(ConnectorError.ActionRequiredOnWebsite(centralUrl.toString()))
        }
        val redirect = (result.str("redirect") ?: unexpected("login: sem redirect")).toHttpUrlOrNull()
            ?: unexpected("login: redirect inválido")
        val node = nodeUrlOverride ?: run {
            if (redirect.scheme != "https" || !(redirect.host.endsWith(".siga.edubox.pt"))) {
                unexpected("login: redirect para host não esperado")
            }
            HttpUrl.Builder().scheme("https").host(redirect.host).build()
        }
        // 1) seguir o redirect (cookies de sessão) e obter o guid
        val target = if (nodeUrlOverride != null) {
            redirect.newBuilder().scheme(node.scheme).host(node.host).port(node.port).build()
        } else redirect
        val (rc, _, finalUrl) = execute(Request.Builder().url(target).get().build())
        if (rc !in 200..299) throw ConnectorException(ConnectorError.Network("SIGA: HTTP $rc no redirect", rc))
        val guid = finalUrl.queryParameter("guid") ?: unexpected("login: sem guid")

        // 2) AutoLogin
        val params = buildJsonObject { put("Login", ""); put("AccessCode", ""); put("GUID", guid) }
        val auto = Request.Builder()
            .url(node.newBuilder().addPathSegments(WS_PATH + "AutoLogin").build())
            .post(wsBody("", params).toRequestBody(JSON))
            .build()
        val (ac, atext, _) = execute(auto)
        if (ac == 401 || ac == 403) throw ConnectorException(ConnectorError.AuthFailed())
        if (ac !in 200..299) throw ConnectorException(ConnectorError.Network("SIGA: HTTP $ac no AutoLogin", ac))
        val info = unwrapWs(atext).obj() ?: throw ConnectorException(ConnectorError.AuthFailed())
        val token = info.str("AuthToken") ?: unexpected("AutoLogin: sem AuthToken")
        val ids = info["IdUserChilds"].strings()
        val enc = info["IdUserChildsEncrypted"].strings()
        val named = fetchChildUsers(node, token, info)
        val children = ids.mapIndexed { i, id ->
            val d = named[id]
            Child(
                id, enc.getOrNull(i) ?: id,
                d?.name ?: "Educando ${i + 1}",
                school = d?.school,
                photo = d?.photoRef?.let { loadPhoto(node, token, it) },
                grade = d?.grade,
                className = d?.className,
            )
        }
        val nodeLabel = redirect.host.substringBefore('.')
        val s = Session(
            node = node,
            accountKey = "siga:$nodeLabel",
            authToken = token,
            userToken = info["UserExtra"].obj()?.str("UserToken").orEmpty(),
            idProject = info.str("IdProject").orEmpty(),
            idSchool = info.str("IdSchool").orEmpty(),
            idSchoolYear = info.str("IdSchoolYear").orEmpty(),
            schoolYearLabel = info.str("SchoolYearDescription"),
            children = children,
        )
        credentials = creds
        session = s
        return s
    }

    private class ChildData(
        val name: String?, val school: String?, val photoRef: String?, val grade: String?, val className: String?,
    )

    /**
     * `GET_UserData` com o `IdUserEncrypted` do encarregado: `ResponseObject.ChildUsers[]` (campos confirmados pelo frontend:
     * `UserName` = nome completo, `ShortUserName`, `School`, `SchoolGrade`/`Grade`, `Class`; nunca se usa o `NIF`). Qualquer falha devolve vazio: o login não depende disto (ficam os nomes provisórios).
     */
    private suspend fun fetchChildUsers(node: HttpUrl, token: String, info: JsonObject): Map<String, ChildData> = try {
        val parentEnc = info.str("IdUserEncrypted") ?: info["UserExtra"].obj()?.str("IdUserEncrypted")
        if (parentEnc == null) emptyMap() else {
            val req = Request.Builder()
                .url(node.newBuilder().addPathSegments(WS_PATH + "GET_UserData").build())
                .post(wsBody(token, buildJsonObject { put("IdUserEncrypted", parentEnc) }).toRequestBody(JSON))
                .build()
            val (code, text, _) = execute(req)
            if (code !in 200..299) emptyMap() else {
                val obj = unwrapWs(text).obj()
                obj?.get("ChildUsers").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { o ->
                    val id = o.str("IdUser") ?: return@mapNotNull null
                    id to ChildData(
                        name = listOf(o.str("UserName"), o.str("ShortUserName"), o.str("Name"), o.str("ShortName"))
                            .firstNotNullOfOrNull { it?.trim()?.ifEmpty { null } },
                        school = o.str("School")?.trim()?.ifEmpty { null },
                        photoRef = o.str("Photo")?.trim()?.ifEmpty { null },
                        grade = listOf(o.str("SchoolGrade"), o.str("Grade")).firstNotNullOfOrNull { it?.trim()?.ifEmpty { null } },
                        className = o.str("Class")?.trim()?.ifEmpty { null },
                    )
                }.toMap()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyMap()
    }

    /** Fotografia em base64 (JPEG/PNG): aceita data-URI, base64 simples, ou URL http(s) do mesmo host SIGA. */
    private suspend fun loadPhoto(node: HttpUrl, token: String, ref: String): String? = try {
        when {
            ref.startsWith("data:") -> ref.substringAfter("base64,", "").ifEmpty { null }
            ref.startsWith("http://") || ref.startsWith("https://") -> {
                val url = ref.toHttpUrlOrNull()
                if (url == null || url.host != node.host) null else {
                    withContext(Dispatchers.IO) {
                        http.newCall(Request.Builder().url(url).header("Authorization", "Basic $token").get().build())
                            .execute().use { r ->
                                val bytes = if (r.isSuccessful) r.body?.bytes() else null
                                if (bytes == null || bytes.isEmpty() || bytes.size > MAX_PHOTO_BYTES) null
                                else java.util.Base64.getEncoder().encodeToString(bytes)
                            }
                    }
                }
            }
            ref.length > MAX_PHOTO_BYTES * 2 -> null
            Regex("^[A-Za-z0-9+/=\\s]+$").matches(ref) -> ref.filterNot { it.isWhitespace() }
            else -> null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    override suspend fun students(): ConnectorResult<List<PlatformStudent>> = connectorCatching {
        val s = session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        s.children.map { c ->
            PlatformStudent(
                source = Source.SIGA,
                accountKey = s.accountKey,
                externalId = c.id,
                fullName = c.name,
                schoolName = c.school,
                photoBase64 = c.photo,
                schoolYear = s.schoolYearLabel,
                gradeLabel = c.grade,
                className = c.className,
                attributes = mapOf(
                    PlatformStudent.Keys.SIGA_ENCRYPTED_ID to c.encryptedId,
                    PlatformStudent.Keys.SIGA_SCHOOL_ID to s.idSchool,
                    PlatformStudent.Keys.SIGA_SCHOOL_YEAR_ID to s.idSchoolYear,
                    PlatformStudent.Keys.SIGA_PROJECT_ID to s.idProject,
                ),
            )
        }
    }

    override suspend fun logout() {
        val s = session
        session = null
        credentials = null
        if (s != null) {
            try {
                val req = Request.Builder()
                    .url(s.node.newBuilder().addPathSegments(WS_PATH + "SIGA2020_Logout").build())
                    .post(wsBody(s.authToken, buildJsonObject {}).toRequestBody(JSON))
                    .build()
                execute(req)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    // ---------------------------------------------------------------- refeições

    override suspend fun meals(student: PlatformStudent, month: YearMonth): ConnectorResult<List<Meal>> =
        connectorCatching {
            checkStudent(student)
            val enc = student.enc()
            val text = authed(Feature.MEALS) { s ->
                s.node.newBuilder().addPathSegments("apis/requisitions/CalendarGeneric")
                    .addQueryParameter("IdUserEncrypted", enc)
                    .addQueryParameter("IdSubUnit", SUBUNIT_LUNCH.toString())
                    .addQueryParameter("Date", isoDate(month.atDay(1)))
                    .addQueryParameter("UserToken", s.userToken)
                    .addQueryParameter("IdSchool", student.attributes[PlatformStudent.Keys.SIGA_SCHOOL_ID] ?: s.idSchool)
                    .build().let { Request.Builder().url(it).header("Authorization", "Basic ${s.authToken}").get().build() }
            }
            val days = unwrapWs(text, allowNoData = true).obj()
                ?.get("UserPickerDaysCollection").arr()?.firstOrNull().obj()
                ?.get("UserPickDays").arr().orEmpty()
            if (days.isEmpty()) return@connectorCatching emptyList()
            val rules = pickRules(student, month)
            days.mapNotNull { it.obj() }.mapNotNull { mealOf(it, month, rules) }.sortedBy { it.date }
        }

    private class PickRules(val limit: LocalTime?, val daysInAdvance: Int?)

    /** Regras de prazo (melhor esforço: se falhar, as refeições vêm sem [Meal.bookingDeadline]). */
    private suspend fun pickRules(student: PlatformStudent, month: YearMonth): PickRules? = try {
        val enc = student.enc()
        val text = authed(Feature.MEALS) { s ->
            wsRequest(s, "GET_ProjectAndUserPlates", buildJsonObject {
                put("IdUserEncrypted", enc); put("Date", isoDate(month.atDay(1)))
                put("ReturnUserPlates", true); put("UserToken", s.userToken); put("IdSubUnit", SUBUNIT_LUNCH)
            })
        }
        val school = unwrapWs(text, allowNoData = true).obj()?.get("SchoolCollection").arr()?.firstOrNull().obj()
        val limit = school?.str("LimitPickTime")?.let { runCatching { LocalTime.parse(it.take(5)) }.getOrNull() }
        val days = school?.get("SchoolPlates").arr()?.mapNotNull { it.obj()?.int("DaysInAdvance") }?.minOrNull()
        PickRules(limit, days)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun mealOf(o: JsonObject, month: YearMonth, rules: PickRules?): Meal? {
        val date = o.str("Date")?.let(::parseDate) ?: return null
        if (YearMonth.from(date) != month) return null
        val req = o.int("Requisition")
        val plate = o.str("Plate")?.takeIf { it.isNotBlank() }
        val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
        val status = when {
            req == 4 -> MealStatus.BOOKED
            weekend -> MealStatus.UNAVAILABLE
            plate != null || (o.int("IdPlate") ?: 0) > 0 || (req != null && req != -1) -> MealStatus.NOT_BOOKED
            else -> MealStatus.UNAVAILABLE
        }
        val byInvoice = o.bool("IsRequisitionLockedByInvoice") == true
        val locked = byInvoice || o.bool("IsRequisitionLocked") == true
        val reason = when {
            !locked -> null
            byInvoice -> MealLockReason.INVOICED
            o.bool("IsAttendanceLocked") == true -> MealLockReason.ATTENDANCE_RECORDED
            else -> MealLockReason.DEADLINE_PASSED
        }
        val deadline = if (rules?.limit != null && rules.daysInAdvance != null)
            LocalDateTime.of(date.minusDays(rules.daysInAdvance.toLong()), rules.limit) else null
        val fine = o.dbl("FineValue")?.takeIf { it > 0 }?.let { Money.ofEuros(it) }
        return Meal(
            source = Source.SIGA, date = date, status = status, mealType = "Almoço", plate = plate,
            price = o.dbl("FamilyValue")?.let { Money.ofEuros(it) },
            locked = locked, lockReason = reason, bookingDeadline = deadline,
            attended = o.bool("Attendance"), fine = fine,
        )
    }

    // ---------------------------------------------------------------- ementas

    override suspend fun menus(student: PlatformStudent): ConnectorResult<List<MenuDocument>> = connectorCatching {
        checkStudent(student)
        val text = authed(Feature.MENUS) { s ->
            wsRequest(s, "GET_Year_UserFirmsMenus", buildJsonObject { put("IdUser", student.externalId); put("IdSubUnit", -1) })
        }
        unwrapWs(text, allowNoData = true).obj()?.get("MenuList").arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { m ->
            val url = m.str("FileUrl")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val start = m.str("StartDate")?.let(::parseDate) ?: return@mapNotNull null
            val end = m.str("EndDate")?.let(::parseDate)?.takeIf { !it.isBefore(start) } ?: start
            MenuDocument(
                source = Source.SIGA, period = DateRange(start, end), url = url,
                provider = m.str("Firm"), schoolName = m.str("School"), mealType = m.str("SubUnit"),
                current = m.bool("IsActual") == true,
            )
        }.sortedByDescending { it.period.start }
    }

    // ---------------------------------------------------------------- notificações

    override suspend fun messages(student: PlatformStudent, since: LocalDate?): ConnectorResult<List<Message>> =
        connectorCatching {
            checkStudent(student)
            val today = LocalDate.now(env.clock)
            val from = since ?: today.minusDays(90)
            val text = authed(Feature.MESSAGES) { s ->
                s.node.newBuilder().addPathSegments("apis/communications/UserNotifications/GetNotificationsByIdsUser")
                    .addQueryParameter("idUser", student.externalId)
                    .addQueryParameter("startDate", from.toString())
                    .addQueryParameter("endDate", today.toString())
                    .build().let { microGet(s, it) }
            }
            unwrapMicro(text).arr().orEmpty().mapNotNull { it.obj() }.mapNotNull { n ->
                val id = n.str("IdNotificationUser") ?: return@mapNotNull null
                val plain = htmlToText(n.str("Name").orEmpty())
                Message(
                    source = Source.SIGA, kind = MessageKind.NOTIFICATION, externalId = id,
                    title = plain.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: "Notificação",
                    body = plain.ifBlank { null },
                    sentAt = n.str("SendDate")?.let(::parseInstant),
                    read = n.bool("WasRead") == true,
                )
            }.sortedByDescending { it.sentAt }
        }

    override suspend fun unreadCount(student: PlatformStudent): ConnectorResult<Int> = connectorCatching {
        checkStudent(student)
        val text = authed(Feature.MESSAGES) { s ->
            s.node.newBuilder().addPathSegments("apis/communications/UserNotifications/GetNotificationsUnreadCount")
                .addQueryParameter("idUser", student.externalId)
                .build().let { microGet(s, it) }
        }
        val arr = unwrapMicro(text).arr().orEmpty().mapNotNull { it.obj() }
        (arr.firstOrNull { it.str("IdUser") == student.externalId } ?: arr.firstOrNull())?.int("Total") ?: 0
    }

    // ---------------------------------------------------------------- finanças

    override suspend fun balance(student: PlatformStudent): ConnectorResult<Balance> = connectorCatching {
        checkStudent(student)
        val enc = student.enc()
        val primary = try {
            val text = authed(Feature.BALANCE) { s ->
                s.node.newBuilder().addPathSegments("apis/common/Balance/GET_UserBalance")
                    .addQueryParameter("IdUser", enc).build().let { microGet(s, it) }
            }
            val o = unwrapMicro(text).obj()
            o?.dbl("TotalBalance")?.let { Balance(Source.SIGA, Money.ofEuros(it), hasWallet = o.bool("HasWallet") == true) }
        } catch (e: ConnectorException) {
            if (e.error is ConnectorError.NotAvailableAtSchool || e.error is ConnectorError.SessionExpired) throw e
            null
        }
        primary ?: run {
            val text = authed(Feature.BALANCE) { s ->
                wsRequest(s, "GET_DASHBOARD_Saldo", buildJsonArray { add(JsonPrimitive(student.externalId.toLongOrNull() ?: 0L)) })
            }
            val row = unwrapWs(text, allowNoData = true).arr().orEmpty().mapNotNull { it.obj() }
                .firstOrNull { it.str("IdUser") == student.externalId }
                ?: unexpected("Saldo: sem dados")
            Balance(Source.SIGA, Money.ofEuros(row.dbl("Saldo") ?: unexpected("Saldo: sem valor")), hasWallet = true)
        }
    }

    override suspend fun invoices(student: PlatformStudent): ConnectorResult<List<Invoice>> = connectorCatching {
        checkStudent(student)
        val year = student.attributes[PlatformStudent.Keys.SIGA_SCHOOL_YEAR_ID]
        val project = student.attributes[PlatformStudent.Keys.SIGA_PROJECT_ID]
        fun params() = buildJsonObject {
            put("IdUser", student.externalId)
            put("IdSchoolYear", year?.toLongOrNull() ?: 0L)
            put("IdProject", project?.toLongOrNull() ?: 0L)
            put("IdComprovativoHeader", JsonNull)
        }
        val text = authed(Feature.INVOICES) { s -> wsRequest(s, "GET_Faturas", params()) }
        val today = LocalDate.now(env.clock)
        val invoices = unwrapWs(text, allowNoData = true).obj()?.get("Documento").arr().orEmpty()
            .mapNotNull { it.obj() }.mapNotNull { invoiceOf(it, today) }.toMutableList()
        // Referências em aberto (melhor esforço). NODATA = nada a pagar.
        val refs = try {
            val rt = authed(Feature.INVOICES) { s -> wsRequest(s, "GET_Referencias", params()) }
            val node = unwrapWs(rt, allowNoData = true)
            (node.arr() ?: node.obj()?.values?.firstNotNullOfOrNull { it as? JsonArray }).orEmpty()
                .mapNotNull { it.obj() }.mapNotNull(::referenceOf)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (refs.isNotEmpty()) {
            val openIdx = invoices.indexOfFirst { it.status == InvoiceStatus.PENDING || it.status == InvoiceStatus.OVERDUE }
            if (openIdx >= 0) invoices[openIdx] = invoices[openIdx].copy(references = refs)
        }
        invoices.sortedWith(compareByDescending<Invoice> { it.issueDate }.thenByDescending { it.number })
    }

    private fun invoiceOf(o: JsonObject, today: LocalDate): Invoice? {
        val code = o.str("Codigo") ?: return null
        val total = o.dbl("ValorTotal") ?: return null
        val due = o.dbl("ValorAPagar")
        val paid = o.str("DataPagamento")?.let(::parseDate)
        val dueDate = o.str("DataLimitePagamento")?.let(::parseDate)
        val label = o.str("Estado")
        val status = when {
            label?.contains("anulad", true) == true -> InvoiceStatus.CANCELLED
            paid != null || (due != null && due <= 0.0) -> InvoiceStatus.PAID
            due != null && dueDate != null && dueDate.isBefore(today) -> InvoiceStatus.OVERDUE
            due != null -> InvoiceStatus.PENDING
            else -> InvoiceStatus.UNKNOWN
        }
        val start = o.str("PeriodoFaturacaoInit")?.let(::parseDate)
        val end = o.str("PeriodoFaturacaoEnd")?.let(::parseDate)
        val lines = o["Detalhes"].obj()?.get("Unidade").arr().orEmpty().mapNotNull { it.obj() }
            .mapNotNull { it.str("Descricao") ?: it.str("Unidade") ?: it.str("Nome") }
        return Invoice(
            source = Source.SIGA, externalId = code, number = code,
            issueDate = o.str("DataEmissao")?.let(::parseDate), dueDate = dueDate, paidDate = paid,
            billingPeriod = if (start != null && end != null && !end.isBefore(start)) DateRange(start, end) else null,
            total = Money.ofEuros(total), amountDue = due?.let { Money.ofEuros(it) },
            status = status, statusLabel = label, paymentMethod = o.str("TipoNumerario"), lines = lines,
        )
    }

    private fun referenceOf(o: JsonObject): PaymentReference? {
        val ref = o.str("Referencia") ?: o.str("Reference") ?: return null
        return PaymentReference(
            method = o.str("TipoNumerario") ?: "Multibanco",
            entity = o.str("Entidade") ?: o.str("Entity"),
            reference = ref,
            amount = (o.dbl("Valor") ?: o.dbl("ValorAPagar"))?.let { Money.ofEuros(it) },
            dueDate = (o.str("DataLimite") ?: o.str("DataLimitePagamento"))?.let(::parseDate),
        )
    }

    // ---------------------------------------------------------------- infraestrutura HTTP

    private fun checkStudent(student: PlatformStudent) {
        val s = session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        if (student.source != Source.SIGA || student.accountKey != s.accountKey) {
            unexpected("Educando não pertence a esta conta SIGA")
        }
    }

    private fun PlatformStudent.enc(): String = attributes[PlatformStudent.Keys.SIGA_ENCRYPTED_ID] ?: externalId

    private fun wsRequest(s: Session, method: String, params: JsonElement): Request =
        Request.Builder()
            .url(s.node.newBuilder().addPathSegments(WS_PATH + method).build())
            .post(wsBody(s.authToken, params).toRequestBody(JSON)).build()

    private fun microGet(s: Session, url: HttpUrl): Request =
        Request.Builder().url(url).header("Authorization", "Basic ${s.authToken}").get().build()

    /**
     * Executa um pedido autenticado. Em 401 refaz o login UMA vez e repete; 403 = funcionalidade desativada.
     * Devolve o corpo. O [build] recebe a sessão atual (o token muda após re-login).
     */
    private suspend fun authed(feature: Feature, build: (Session) -> Request): String {
        var relogged = false
        while (true) {
            val s = session ?: recoverSession()
            val (code, text, _) = execute(build(s))
            when {
                code in 200..299 -> return text
                code == 401 && !relogged -> {
                    relogged = true
                    relogin(s)
                }
                code == 401 -> throw ConnectorException(ConnectorError.SessionExpired())
                code == 403 -> throw ConnectorException(ConnectorError.NotAvailableAtSchool(feature))
                else -> throw ConnectorException(ConnectorError.Network("SIGA: HTTP $code", code))
            }
        }
    }

    private suspend fun relogin(stale: Session) {
        val creds = credentials ?: throw ConnectorException(ConnectorError.SessionExpired())
        loginMutex.withLock {
            if (session !== stale) return // outro pedido já renovou a sessão
            reloginLocked(creds)
        }
    }

    /** Instante (ms) do último re-login falhado por motivo transitório (rede/5xx); 0 = nenhum. */
    @Volatile private var transientFailureAt = 0L

    /**
     * Sem sessão: se o último re-login falhou por motivo transitório há mais de [RETRY_MILLIS], tenta uma vez de novo.
     * AuthFailed e captcha nunca se repetem sozinhos.
     */
    private suspend fun recoverSession(): Session {
        val creds = credentials
        val failedAt = transientFailureAt
        if (creds == null || failedAt == 0L || env.clock.millis() - failedAt < RETRY_MILLIS) {
            throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        }
        loginMutex.withLock {
            session?.let { return it }
            reloginLocked(creds)
        }
        return session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
    }

    /** Chamar com [loginMutex] tomado. */
    private suspend fun reloginLocked(creds: Credentials) {
        try {
            doLogin(creds)
            transientFailureAt = 0L
        } catch (e: ConnectorException) {
            session = null
            transientFailureAt = if (e.error is ConnectorError.Network) env.clock.millis() else 0L
            throw if (e.error is ConnectorError.AuthFailed) ConnectorException(ConnectorError.AuthFailed()) else e
        } catch (e: java.io.IOException) {
            session = null
            transientFailureAt = env.clock.millis()
            throw e
        }
    }

    private data class Response(val code: Int, val body: String, val url: HttpUrl)

    private suspend fun execute(req: Request): Response = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { Response(it.code, it.body?.string().orEmpty(), it.request.url) }
    }

    private fun wsBody(token: String, params: JsonElement): String =
        buildJsonObject { put("Token", token); put("Parameters", params.toString()) }.toString()

    /** Envelope `{ResponseCode, ResponseMessage, ResponseObject}`: 1 = ok, 4 = NODATA, resto = erro. */
    private fun unwrapWs(text: String, allowNoData: Boolean = false): JsonElement? {
        val root = parse(text).obj() ?: unexpected("SIGA: resposta inesperada")
        return when (val code = root.int("ResponseCode")) {
            1 -> root["ResponseObject"]?.let(::decodeNested)
            4 -> if (allowNoData) null else unexpected("SIGA: sem dados")
            else -> unexpected("SIGA: ResponseCode $code (${root.str("ResponseMessage")})")
        }
    }

    /** Alguns métodos devolvem o objeto como string JSON. */
    private fun decodeNested(e: JsonElement): JsonElement =
        if (e is JsonPrimitive && e.isString && (e.content.startsWith("{") || e.content.startsWith("["))) {
            runCatching { Json.parseToJsonElement(e.content) }.getOrDefault(e)
        } else e

    private fun unwrapMicro(text: String): JsonElement? {
        val root = parse(text)
        return (root.obj()?.get("ResponseObject")?.let(::decodeNested)) ?: root
    }

    private fun parse(text: String): JsonElement =
        try { Json.parseToJsonElement(text) } catch (e: Exception) {
            throw ConnectorException(ConnectorError.Unexpected("SIGA: JSON inválido", e))
        }

    private fun unexpected(msg: String): Nothing = throw ConnectorException(ConnectorError.Unexpected(msg))

    private fun String.toHttpUrlOrNull(): HttpUrl? = runCatching { toHttpUrl() }.getOrNull()

    private fun isoDate(d: LocalDate) = "${d}T00:00:00"

    private fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()

    private fun parseInstant(s: String) = runCatching {
        runCatching { java.time.OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: LocalDateTime.parse(s).atZone(SCHOOL_ZONE).toInstant()
    }.getOrNull()

    /** Memória só da instância; não persiste cookies de sessão. */
    private class MemoryCookieJar : okhttp3.CookieJar {
        private val store = ConcurrentHashMap<String, MutableList<okhttp3.Cookie>>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<okhttp3.Cookie>) {
            val l = store.getOrPut(url.host) { java.util.concurrent.CopyOnWriteArrayList() }
            cookies.forEach { c -> l.removeAll { it.name == c.name && it.path == c.path }; l.add(c) }
        }
        override fun loadForRequest(url: HttpUrl): List<okhttp3.Cookie> =
            store[url.host].orEmpty().filter { it.matches(url) }
    }

    companion object {
        private const val MAX_PHOTO_BYTES = 1_000_000
        private const val RETRY_MILLIS = 60_000L

        const val DEFAULT_CENTRAL_URL = "https://siga.edubox.pt/"
        /** Chave pública embutida no frontend do SIGA (ENVIRONMENT.API.AppKey). Não é um segredo. */
        private const val API_KEY = "8bb8a6fa-2653-4099-a2cc-0805feb7b4a9"
        private const val WS_PATH = "Services/WSSiga2020/SIGAService2020.svc/"
        private const val SUBUNIT_LUNCH = 2
        private val JSON = "application/json; charset=utf-8".toMediaType()

        internal fun htmlToText(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}

// ---- helpers JSON tolerantes (a API é não documentada: campos podem faltar ou mudar de tipo)

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.arr(): JsonArray? = this as? JsonArray
private fun JsonElement?.prim(): JsonPrimitive? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }
private fun JsonObject.str(k: String): String? = this[k].prim()?.content
private fun JsonObject.int(k: String): Int? = this[k].prim()?.content?.toDoubleOrNull()?.toInt()
private fun JsonObject.dbl(k: String): Double? = this[k].prim()?.content?.replace(',', '.')?.toDoubleOrNull()
private fun JsonObject.bool(k: String): Boolean? = this[k].prim()?.content?.lowercase()?.let {
    when (it) { "true" -> true; "false" -> false; else -> null }
}

/** Lista de strings a partir de um array ou de "1,2,3". */
private fun JsonElement?.strings(): List<String> = when (this) {
    is JsonArray -> mapNotNull { it.prim()?.content }
    is JsonPrimitive -> if (this is JsonNull) emptyList() else content.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    else -> emptyList()
}
