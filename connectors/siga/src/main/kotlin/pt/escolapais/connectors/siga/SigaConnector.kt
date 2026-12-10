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
import pt.escolapais.core.connector.CardBalanceProvider
import pt.escolapais.core.connector.CardTopupProvider
import pt.escolapais.core.connector.ConnectorEnvironment
import pt.escolapais.core.connector.Credentials
import pt.escolapais.core.connector.FinanceProvider
import pt.escolapais.core.connector.InvoiceDocumentProvider
import pt.escolapais.core.connector.MealAccountProvider
import pt.escolapais.core.connector.LoginInfo
import pt.escolapais.core.connector.MealBookingProvider
import pt.escolapais.core.connector.MenusProvider
import pt.escolapais.core.connector.MessagesProvider
import pt.escolapais.core.model.Balance
import pt.escolapais.core.model.CardAccount
import pt.escolapais.core.model.CardTopupReference
import pt.escolapais.core.model.DateRange
import pt.escolapais.core.model.Invoice
import pt.escolapais.core.model.InvoiceDocument
import pt.escolapais.core.model.InvoiceStatus
import pt.escolapais.core.model.Meal
import pt.escolapais.core.model.MealAccount
import pt.escolapais.core.model.MealLockReason
import pt.escolapais.core.model.MealPlate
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
 * Conector SIGA (Edubox). Leitura, mais marcar/desmarcar refeições ([setMeal]). Ver docs/siga-api.md.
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
) : MealBookingProvider, MenusProvider, MessagesProvider, FinanceProvider, CardBalanceProvider,
    MealAccountProvider, CardTopupProvider, InvoiceDocumentProvider {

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
        /** `IdUserEncrypted` do encarregado (para `GET_UserData`). */
        val parentEncryptedId: String? = null,
        /** `IdUserType` e `IdLanguage` do login (para `GET_ConsultaMovimentos`, a conta das refeições). */
        val idUserType: String = "",
        val idLanguage: String = "",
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
            parentEncryptedId = info.str("IdUserEncrypted") ?: info["UserExtra"].obj()?.str("IdUserEncrypted"),
            idUserType = info.str("IdUserType").orEmpty(),
            idLanguage = info.str("IdLanguage").orEmpty(),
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
            val days = calendar(student, month)?.get("UserPickDays").arr().orEmpty()
            if (days.isEmpty()) return@connectorCatching emptyList()
            val rules = pickRules(student, month)
            val now = now()
            val school = schoolOf(student)
            days.mapNotNull { it.obj() }.mapNotNull { mealOf(it, month, rules, now, school) }.sortedBy { it.date }
        }

    /** `GET requisitions/CalendarGeneric` → `UserPickerDaysCollection[0]` (o "serverUserPick" da webapp); `null` = sem dados. */
    private suspend fun calendar(student: PlatformStudent, month: YearMonth): JsonObject? {
        val enc = student.enc()
        val text = authed(Feature.MEALS) { s ->
            s.node.newBuilder().addPathSegments(CALENDAR_PATH)
                .addQueryParameter("IdUserEncrypted", enc)
                .addQueryParameter("IdSubUnit", SUBUNIT_LUNCH.toString())
                .addQueryParameter("Date", isoDate(month.atDay(1)))
                .addQueryParameter("UserToken", s.userToken)
                .addQueryParameter("IdSchool", schoolOf(student, s))
                .build().let { Request.Builder().url(it).header("Authorization", "Basic ${s.authToken}").get().build() }
        }
        return unwrapWs(text, allowNoData = true).obj()?.get("UserPickerDaysCollection").arr()?.firstOrNull().obj()
    }

    private fun schoolOf(student: PlatformStudent, s: Session? = session): String =
        student.attributes[PlatformStudent.Keys.SIGA_SCHOOL_ID] ?: s?.idSchool.orEmpty()

    private fun now(): LocalDateTime = LocalDateTime.now(env.clock.withZone(SCHOOL_ZONE))

    /** Regras de prazo e pratos (melhor esforço: se falhar, as refeições vêm sem [Meal.bookingDeadline] e não editáveis). */
    private suspend fun pickRules(student: PlatformStudent, month: YearMonth): SigaMealBooking.Rules? = try {
        val enc = student.enc()
        val text = authed(Feature.MEALS) { s ->
            wsRequest(s, "GET_ProjectAndUserPlates", buildJsonObject {
                put("IdUserEncrypted", enc); put("Date", isoDate(month.atDay(1)))
                put("ReturnUserPlates", true); put("UserToken", s.userToken); put("IdSubUnit", SUBUNIT_LUNCH)
            })
        }
        val schools = unwrapWs(text, allowNoData = true).obj()?.get("SchoolCollection").arr().orEmpty().mapNotNull { it.obj() }
        val wanted = schoolOf(student)
        val school = schools.firstOrNull { it.str("IdSchool") == wanted } ?: schools.firstOrNull()
        val limit = school?.str("LimitPickTime")?.let { runCatching { LocalTime.parse(it.take(5)) }.getOrNull() }
        val days = school?.get("SchoolPlates").arr()?.mapNotNull { it.obj()?.int("DaysInAdvance") }?.minOrNull()
        SigaMealBooking.Rules(
            limit, days, SigaMealBooking.parsePlates(school),
            schoolIds = schools.mapNotNull { it.str("IdSchool") }.toSet(),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun mealOf(o: JsonObject, month: YearMonth, rules: SigaMealBooking.Rules?, now: LocalDateTime, school: String): Meal? {
        val date = o.str("Date")?.let(::parseDate) ?: return null
        if (YearMonth.from(date) != month) return null
        val req = o.int("Requisition")
        val plate = o.str("Plate")?.takeIf { it.isNotBlank() }
        val weekend = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY
        val status = when {
            SigaMealBooking.isBooked(req) -> MealStatus.BOOKED
            weekend -> MealStatus.UNAVAILABLE
            // O SIGA só lista os dias com serviço de refeições (feriados e fins de semana não vêm): um dia útil
            // listado sem marcação (`Requisition` -1, sem prato) é um dia livre que se pode marcar.
            else -> MealStatus.NOT_BOOKED
        }
        val byInvoice = o.bool("IsRequisitionLockedByInvoice") == true
        val serverLocked = byInvoice || o.bool("IsRequisitionLocked") == true
        val info = SigaMealBooking.analyse(o, rules, school, now, serviceDay = status != MealStatus.UNAVAILABLE)
        val block = info?.block
        // Bloqueios calculados aqui (não pelo servidor) só contam para dias de hoje em diante.
        val ownReason = when (block) {
            SigaMealBooking.Block.DEADLINE_PASSED -> MealLockReason.DEADLINE_PASSED
            SigaMealBooking.Block.OTHER_SCHOOL -> MealLockReason.OTHER_SCHOOL
            SigaMealBooking.Block.FINE_LIMIT -> MealLockReason.FINE_LIMIT
            SigaMealBooking.Block.NO_PLATE, SigaMealBooking.Block.PLATE_UNAVAILABLE -> MealLockReason.PLATE_UNAVAILABLE
            else -> null
        }
        val locked = serverLocked || ownReason != null
        val reason = when {
            serverLocked && byInvoice -> MealLockReason.INVOICED
            serverLocked && o.bool("IsAttendanceLocked") == true -> MealLockReason.ATTENDANCE_RECORDED
            serverLocked -> MealLockReason.DEADLINE_PASSED
            else -> ownReason
        }
        val fine = o.dbl("FineValue")?.takeIf { it > 0 }?.let { Money.ofEuros(it) }
        val editable = info != null && block == null && status != MealStatus.UNAVAILABLE
        return Meal(
            source = Source.SIGA, date = date, status = status, mealType = "Almoço", plate = plate,
            price = o.dbl("FamilyValue")?.let { Money.ofEuros(it) },
            locked = locked, lockReason = reason, bookingDeadline = info?.deadline,
            attended = o.bool("Attendance"),
            fine = fine ?: info?.takeIf { it.withFine }?.fineValue?.let { Money.ofEuros(it) },
            editable = editable,
            bookingWithFine = editable && info?.withFine == true,
            plateOptions = if (editable && status == MealStatus.NOT_BOOKED) {
                info?.plates.orEmpty().map { MealPlate(it.id.toString(), it.name) }
            } else emptyList(),
        )
    }

    // ---------------------------------------------------------------- refeições: escrita

    /** Uma escrita de cada vez por conta (dois toques rápidos não geram dois pedidos em paralelo). */
    private val writeMutex = Mutex()

    override suspend fun setMeal(
        student: PlatformStudent, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean,
    ): ConnectorResult<Meal> = connectorCatching { writeMutex.withLock { doSetMeal(student, date, booked, plateId, acceptFine) } }

    private suspend fun doSetMeal(student: PlatformStudent, date: LocalDate, booked: Boolean, plateId: String?, acceptFine: Boolean): Meal {
        checkStudent(student)
        val month = YearMonth.from(date)
        val school = schoolOf(student)
        if (school.isBlank()) rejected("Não foi possível saber a escola do educando. Altere no portal da câmara.")
        // Estado atual do servidor (nunca a cache da app): é a base do pedido.
        val rules = pickRules(student, month)
        val collection = calendar(student, month) ?: rejected("O calendário deste mês não está disponível na câmara.")
        val now = now()
        val day = collection["UserPickDays"].arr().orEmpty().mapNotNull { it.obj() }
            .firstOrNull { it.str("Date")?.let(::parseDate) == date }
            ?: rejected("Este dia não aparece no calendário da câmara.")
        val current = mealOf(day, month, rules, now, school) ?: rejected("Este dia não aparece no calendário da câmara.")
        val info = SigaMealBooking.analyse(day, rules, school, now, serviceDay = current.status != MealStatus.UNAVAILABLE)
            ?: rejected("Este dia não aparece no calendário da câmara.")
        val change = when (val d = SigaMealBooking.decide(day, info, booked, plateId, school)) {
            SigaMealBooking.Decision.NoChange -> return current
            SigaMealBooking.Decision.PlateRequired -> rejected("Escolha o prato antes de marcar.")
            is SigaMealBooking.Decision.Blocked -> rejected(blockText(d.block))
            is SigaMealBooking.Decision.Change -> d.day
        }
        // Nunca marcar com multa sem o encarregado a ter visto (ex.: a multa começou entre abrir o ecrã e confirmar).
        if (booked && info.withFine && !acceptFine) {
            rejected("Esta marcação passou a ter multa. Reveja o valor e confirme de novo.")
        }
        val s = session ?: recoverSession()
        val body = SigaMealBooking.body(collection, school, s.userToken, listOf(SigaMealBooking.toUserPickDay(change)))
        val outcome = postOnce(s, body)
        if (outcome is PostOutcome.Refused) rejected(outcome.userMessage)

        // Releitura: o único resultado em que se confia.
        val after = try {
            calendar(student, month)?.get("UserPickDays").arr().orEmpty().mapNotNull { it.obj() }
                .firstOrNull { it.str("Date")?.let(::parseDate) == date }
                ?.let { mealOf(it, month, rules, now(), school) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: rejected(
            "O pedido foi enviado mas não foi possível confirmar o resultado. Atualize o calendário antes de tentar de novo.",
        )
        if (after.booked != booked) {
            rejected(
                if (outcome is PostOutcome.Ok) "A câmara não confirmou a alteração."
                else "A alteração não foi feita (a câmara não respondeu como esperado). Tente de novo mais tarde.",
            )
        }
        return after
    }

    private sealed interface PostOutcome {
        data object Ok : PostOutcome
        data class Refused(val userMessage: String) : PostOutcome
        /** Sem resposta clara (rede, HTTP != 2xx, JSON inválido): o estado real só se sabe relendo. */
        data object Unknown : PostOutcome
    }

    /** Envia o POST UMA vez. Nunca repete (nem após 401: renova a sessão para a releitura, mas não reenvia). */
    private suspend fun postOnce(s: Session, body: JsonArray): PostOutcome {
        val req = Request.Builder()
            .url(s.node.newBuilder().addPathSegments(CALENDAR_PATH).build())
            .header("Authorization", "Basic ${s.authToken}")
            .post(body.toString().toRequestBody(JSON))
            .build()
        val (code, text, _) = try {
            execute(req)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return PostOutcome.Unknown
        }
        if (code == 401) {
            runCatching { relogin(s) }
            return PostOutcome.Unknown
        }
        if (code == 403) return PostOutcome.Refused("A câmara não permite alterar refeições nesta conta.")
        if (code !in 200..299) return PostOutcome.Unknown
        val root = runCatching { Json.parseToJsonElement(text) }.getOrNull().obj() ?: return PostOutcome.Unknown
        if (root.int("ResponseCode") == SigaMealBooking.RESPONSE_SUCCESS) return PostOutcome.Ok
        val msg = root.str("ResponseMessage")?.trim()
        // Mensagens "MESSAGE_ERROR_OPERATION" são chaves de tradução da webapp: não se mostram tal e qual.
        val friendly = msg?.takeIf { it.isNotEmpty() && !Regex("^[A-Z0-9_]+$").matches(it) && it.length <= 300 }
        return PostOutcome.Refused(friendly?.let { "A câmara recusou a alteração: $it" } ?: "A câmara recusou a alteração.")
    }

    private fun blockText(b: SigaMealBooking.Block): String = when (b) {
        SigaMealBooking.Block.PAST -> "Este dia já passou."
        SigaMealBooking.Block.LOCKED -> "A câmara já não permite alterar este dia."
        SigaMealBooking.Block.INVOICED -> "Este almoço já foi faturado."
        SigaMealBooking.Block.DEADLINE_PASSED -> "Já passou a hora-limite para alterar este dia."
        SigaMealBooking.Block.DEADLINE_UNKNOWN -> "Não foi possível saber a hora-limite. Altere no portal da câmara."
        SigaMealBooking.Block.NO_SERVICE -> "Neste dia não há almoço."
        SigaMealBooking.Block.NO_PLATE, SigaMealBooking.Block.PLATE_UNAVAILABLE -> "Não há prato disponível para este dia."
        SigaMealBooking.Block.OTHER_SCHOOL -> "Este almoço está marcado noutra escola. Altere no portal da câmara."
        SigaMealBooking.Block.SCHOOL_MISMATCH -> "Não foi possível confirmar a escola do educando. Altere no portal da câmara."
        SigaMealBooking.Block.FINE_LIMIT -> "Já foi atingido o limite de marcações com multa."
    }

    private fun rejected(userMessage: String): Nothing = throw ConnectorException(ConnectorError.Rejected(userMessage))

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
            o?.dbl("TotalBalance")?.let {
                Balance(
                    Source.SIGA, Money.ofEuros(it), reserved = userDataChild(student)?.let(SigaCard::reserved),
                    hasWallet = o.bool("HasWallet") == true,
                )
            }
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

    /**
     * Saldos do cartão do educando: um por `BalanceTypes[]` de `GET_UserData` (saldo enriquecido) e, se existir, o
     * saldo da escola do `GET_MicroIO_Balance` (entradas/saídas; só devolve um valor, não eventos com hora).
     * Cada fonte é melhor esforço; só falha se nenhuma responder (e pelo menos uma deu erro).
     */
    override suspend fun cardAccounts(student: PlatformStudent): ConnectorResult<List<CardAccount>> = connectorCatching {
        checkStudent(student)
        val out = mutableListOf<CardAccount>()
        var failure: ConnectorException? = null
        suspend fun source(block: suspend () -> List<CardAccount>) {
            try {
                out += block()
            } catch (e: ConnectorException) {
                if (e.error is ConnectorError.SessionExpired) throw e
                failure = failure ?: e
            }
        }
        source { userDataChild(student, strict = true)?.let(SigaCard::typeAccounts).orEmpty() }
        source {
            val id = student.externalId.toLongOrNull() ?: return@source emptyList()
            val text = authed(Feature.CARD_BALANCE) { s -> wsRequest(s, "GET_MicroIO_Balance", SigaCard.microIoParams(id)) }
            listOfNotNull(SigaCard.microIoAccount(unwrapWs(text, allowNoData = true), student.externalId))
        }
        if (out.isEmpty()) failure?.let { throw it }
        out
    }

    /**
     * Carregamentos/carteira PayShop CTT: `GET apis/payshopctt/Wallet/GET_WalletAccountCollection?IdUser=<cifrado>`.
     * Devolve o `ResponseObject` tal como vem (formato ainda não confirmado: por isso não entra em [cardAccounts]).
     */
    suspend fun walletAccounts(student: PlatformStudent): ConnectorResult<JsonElement?> = walletGet(student, "GET_WalletAccountCollection")

    /**
     * `GET apis/payshopctt/Wallet/GET_UserWalletCreate?IdUser=<cifrado>` (dados da carteira do utilizador). O nome sugere
     * criação, mas é um GET (capturado da app oficial); nunca é chamado automaticamente. `ResponseObject` tal como vem.
     */
    suspend fun userWalletCreate(student: PlatformStudent): ConnectorResult<JsonElement?> = walletGet(student, "GET_UserWalletCreate")

    private suspend fun walletGet(student: PlatformStudent, method: String): ConnectorResult<JsonElement?> = connectorCatching {
        checkStudent(student)
        val enc = student.enc()
        val text = authed(Feature.CARD_BALANCE) { s ->
            s.node.newBuilder().addPathSegments("apis/payshopctt/Wallet/$method")
                .addQueryParameter("IdUser", enc).build().let { microGet(s, it) }
        }
        // ResponseCode 4 / NODATA = sem dados: sucesso vazio (não um erro).
        if (parse(text).obj()?.int("ResponseCode") == 4) null else unwrapMicro(text)
    }

    /**
     * `GET_UserData` (com o `IdUserEncrypted` do encarregado) → o educando de [student] em `ChildUsers[]`.
     * Com [strict] os erros propagam-se; senão (enriquecimento do saldo) qualquer falha dá `null`.
     */
    private suspend fun userDataChild(student: PlatformStudent, strict: Boolean = false): JsonObject? = try {
        val parentEnc = session?.parentEncryptedId ?: unexpected("GET_UserData: sem IdUserEncrypted do encarregado")
        val text = authed(Feature.BALANCE) { s -> wsRequest(s, "GET_UserData", buildJsonObject { put("IdUserEncrypted", parentEnc) }) }
        SigaCard.childOf(unwrapWs(text, allowNoData = true), student.externalId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (strict) throw e else null
    }

    // ---------------------------------------------------------------- movimentos, faturas e documentos

    /**
     * Conta das refeições (`GET_ConsultaMovimentos`; NÃO é um extrato do cartão): `SaldoTotal` e as `Unidade[]` (escalão,
     * preço, mensalidade, estimativa, saldo). `IdSchoolGrade` e `IdSchool` vêm do educando em `GET_UserData` (o login só tem os
     * do encarregado); `IdUserType`/`Language` do login. `NODATA` = conta vazia.
     * Fora de âmbito (existem; não implementados): `GET_Pagamentos {IdUser,IdSchoolYear,IdProject,IdSchoolGrade}` e
     * `GET_MapaConsumos {IdUserEncrypted,IdSchool,IdProject,IdUnidade,IdSchoolYear}`; `GET_Referencias` já é usado em [topupReferences].
     */
    override suspend fun mealAccount(student: PlatformStudent): ConnectorResult<MealAccount> = connectorCatching {
        checkStudent(student)
        val child = userDataChild(student, strict = true)
        val s0 = session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        val params = SigaCard.mealAccountParams(
            idUser = student.externalId,
            idSchoolYear = s0.idSchoolYear, idProject = s0.idProject, idUserType = s0.idUserType,
            idSchool = child?.str("IdSchool") ?: s0.idSchool,
            language = s0.idLanguage,
            idSchoolGrade = child?.str("IdSchoolGrade").orEmpty(),
        )
        val text = authed(Feature.MEAL_ACCOUNT) { s -> wsRequest(s, "GET_ConsultaMovimentos", params) }
        SigaCard.mealAccount(unwrapWs(text, allowNoData = true)) ?: MealAccount(Source.SIGA, 0L, emptyList())
    }

    /**
     * Referência(s) Multibanco/Payshop para carregar o cartão, SÓ LEITURA (o pagamento é feito fora da app).
     * Fonte principal: `GET_Referencias {IdUser, IdSchoolYear, IdProject}` (no dispositivo devolve NODATA = lista vazia);
     * secundária (melhor esforço): campos `PayShopReference`/`MinimumPayshopLoad` de [walletAccounts].
     * TODO(confirmar no dispositivo): parsing tolerante; cada resultado leva o JSON original em `raw`. Só falha se nenhuma
     * fonte responder e pelo menos uma deu erro.
     */
    override suspend fun topupReferences(student: PlatformStudent): ConnectorResult<List<CardTopupReference>> = connectorCatching {
        checkStudent(student)
        val s0 = session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        val out = mutableListOf<CardTopupReference>()
        var failure: ConnectorException? = null
        suspend fun source(block: suspend () -> List<CardTopupReference>) {
            try {
                out += block()
            } catch (e: ConnectorException) {
                if (e.error is ConnectorError.SessionExpired) throw e
                failure = failure ?: e
            }
        }
        source {
            val params = SigaCard.referencesParams(
                student.externalId, student.attributes[PlatformStudent.Keys.SIGA_SCHOOL_YEAR_ID] ?: s0.idSchoolYear,
                student.attributes[PlatformStudent.Keys.SIGA_PROJECT_ID] ?: s0.idProject,
            )
            val text = authed(Feature.CARD_TOPUP) { s -> wsRequest(s, "GET_Referencias", params) }
            SigaCard.topupReferences(unwrapWs(text, allowNoData = true))
        }
        source {
            val wallet = (walletAccounts(student) as? ConnectorResult.Success)?.value
            SigaCard.topupReferences(wallet, defaultMethod = "Payshop")
                .filter { it.reference != null } // da carteira só interessa o que traz referência Payshop
        }
        if (out.isEmpty()) failure?.let { throw it }
        out.distinctBy { it.entity to it.reference }
    }

    /**
     * Fatura/documento: `GET_Faturas` com `IdComprovativoHeader` = [receiptId] (`Invoice.receiptId`).
     * Mesmo `Documento[]` de [invoices], mas só o documento pedido. Campos por confirmar no dispositivo.
     */
    suspend fun invoiceDocuments(student: PlatformStudent, receiptId: String): ConnectorResult<List<Invoice>> = connectorCatching {
        checkStudent(student)
        val s0 = session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))
        val params = SigaCard.invoiceParams(
            student.externalId, student.attributes[PlatformStudent.Keys.SIGA_SCHOOL_YEAR_ID] ?: s0.idSchoolYear,
            student.attributes[PlatformStudent.Keys.SIGA_PROJECT_ID] ?: s0.idProject, receiptId,
        )
        val text = authed(Feature.INVOICES) { s -> wsRequest(s, "GET_Faturas", params) }
        val today = LocalDate.now(env.clock)
        unwrapWs(text, allowNoData = true).obj()?.get("Documento").arr().orEmpty()
            .mapNotNull { it.obj() }.mapNotNull { invoiceOf(it, today) }
    }

    /** [InvoiceDocumentProvider]: o PDF da fatura (o mesmo que o portal SIGA descarrega). */
    override suspend fun invoiceDocument(student: PlatformStudent, receiptId: String): ConnectorResult<InvoiceDocument> =
        connectorCatching {
            checkStudent(student)
            val pdf = invoicePdf(receiptId, Feature.DOCUMENTS)
            InvoiceDocument(java.util.Base64.getEncoder().encodeToString(pdf), "fatura-$receiptId.pdf", "application/pdf")
        }

    /**
     * PDF da fatura como o portal o obtém (confirmado por captura): `GET_Payments_ReportToken` com
     * `{IdReport: 403, ReportParameters: "IdComprovativoHeader=<id>"}` devolve um guid, e
     * `Services/SigaReportModule/RdlcToOutput.aspx?guid=…` devolve o PDF (o guid basta; sem cookies nem token).
     */
    private suspend fun invoicePdf(receiptId: String, feature: Feature): ByteArray {
        val id = receiptId.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: unexpected("SIGA: fatura inválida")
        val params = buildJsonObject { put("IdReport", INVOICE_REPORT_ID); put("ReportParameters", "IdComprovativoHeader=$id") }
        val text = authed(feature) { s -> wsRequest(s, "GET_Payments_ReportToken", params) }
        val guid = unwrapWs(text).prim()?.content?.trim()?.takeIf { GUID.matches(it) } ?: unexpected("SIGA: relatório sem guid")
        val node = (session ?: throw ConnectorException(ConnectorError.SessionExpired("Sem sessão SIGA"))).node
        val url = node.newBuilder().addPathSegments(REPORT_PATH)
            .addQueryParameter("guid", guid).addQueryParameter("toBackground", "false").addQueryParameter("termico", "0")
            .addQueryParameter("IsEmbedded", "true").addQueryParameter("ExportAsFile", "true").build()
        val (code, bytes) = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).get().build()).execute().use { it.code to (it.body?.bytes() ?: ByteArray(0)) }
        }
        if (code !in 200..299) throw ConnectorException(ConnectorError.Network("SIGA: HTTP $code", code))
        if (bytes.size < 5 || String(bytes, 0, 5, Charsets.ISO_8859_1) != "%PDF-") unexpected("SIGA: o relatório não é um PDF")
        return bytes
    }

    /** Referências MB já lidas do PDF, por `IdComprovativoHeader` (só desta instância; o PDF tem centenas de KB). */
    private val pdfReferences = ConcurrentHashMap<String, PaymentReference>()

    /** Referência MB de uma fatura em aberto, lida do PDF. Melhor esforço: `null` em qualquer falha. */
    private suspend fun pdfReference(inv: Invoice): PaymentReference? {
        val id = inv.receiptId ?: return null
        pdfReferences[id]?.let { return it.copy(dueDate = inv.dueDate) }
        return try {
            SigaInvoicePdf.paymentReference(invoicePdf(id, Feature.INVOICES), inv.dueDate)?.also { pdfReferences[id] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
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
        // Sem referência do WS: tirá-la do PDF da fatura (é lá que o portal a mostra).
        for (i in invoices.indices) {
            val inv = invoices[i]
            if (inv.references.isNotEmpty() || (inv.status != InvoiceStatus.PENDING && inv.status != InvoiceStatus.OVERDUE)) continue
            pdfReference(inv)?.let { invoices[i] = inv.copy(references = listOf(it)) }
        }
        invoices.sortedWith(compareByDescending<Invoice> { it.issueDate }.thenByDescending { it.number })
    }

    /**
     * `GET_Faturas` → `Documento[]` (formato confirmado no dispositivo): `Codigo`, `DataEmissao`, `DataLimitePagamento`,
     * `DataPagamento`, `Descricao`, `Estado` (int, significado por confirmar), `IdComprovativoHeader`, `TipoNumerario`,
     * `PeriodoFaturacaoInit/End`, `ValorTotal`/`ValorAPagar`/`ValorFinal`/`ValorMulta` (texto decimal em euros),
     * `Detalhes.Unidade[]` (`Descricao`, `Valor`, `ValorFinal`), `OutrosDocumentos[]`. Não há referência de pagamento no documento.
     */
    private fun invoiceOf(o: JsonObject, today: LocalDate): Invoice? {
        val code = o.str("Codigo") ?: return null
        val total = o.dbl("ValorFinal") ?: o.dbl("ValorTotal") ?: o.dbl("ValorAPagar") ?: return null
        val due = o.dbl("ValorAPagar")
        val paid = o.str("DataPagamento")?.let(::parseDate)
        val dueDate = o.str("DataLimitePagamento")?.let(::parseDate)
        // `Estado` é um inteiro (sem tabela conhecida): só serve de rótulo se vier como texto.
        val label = o.str("Estado")?.trim()?.takeIf { it.isNotEmpty() && it.toIntOrNull() == null }
        val status = when {
            label?.contains("anulad", true) == true -> InvoiceStatus.CANCELLED
            paid != null || (due != null && due <= 0.0) -> InvoiceStatus.PAID
            due != null && dueDate != null && dueDate.isBefore(today) -> InvoiceStatus.OVERDUE
            due != null -> InvoiceStatus.PENDING
            else -> InvoiceStatus.UNKNOWN
        }
        val start = o.str("PeriodoFaturacaoInit")?.let(::parseDate)
        val end = o.str("PeriodoFaturacaoEnd")?.let(::parseDate)
        val description = o.str("Descricao")?.trim()?.ifEmpty { null }
        val lines = o["Detalhes"].obj()?.get("Unidade").arr().orEmpty().mapNotNull { it.obj() }
            .mapNotNull { it.str("Descricao") ?: it.str("Unidade") ?: it.str("Nome") }
            .ifEmpty { listOfNotNull(description) }
        return Invoice(
            source = Source.SIGA, externalId = code, number = code,
            issueDate = o.str("DataEmissao")?.let(::parseDate), dueDate = dueDate, paidDate = paid,
            billingPeriod = if (start != null && end != null && !end.isBefore(start)) DateRange(start, end) else null,
            total = Money.ofEuros(total), amountDue = due?.let { Money.ofEuros(it) },
            status = status, statusLabel = label, paymentMethod = o.str("TipoNumerario"), lines = lines,
            description = description, receiptId = o.str("IdComprovativoHeader"),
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
            else -> if (allowNoData && root.str("ResponseMessage")?.trim().equals("NODATA", ignoreCase = true)) null
            else unexpected("SIGA: ResponseCode $code (${root.str("ResponseMessage")})")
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

    private fun parseDate(s: String): LocalDate? = SigaMealBooking.parseDate(s) ?: parsePtDate(s)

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
        private const val INVOICE_REPORT_ID = 403
        private const val REPORT_PATH = "Services/SigaReportModule/RdlcToOutput.aspx"
        private val GUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val PT_DATE = java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu")

        /** `GET_Faturas` usa datas portuguesas: `DataEmissao` "dd-MM-yyyy", `DataLimitePagamento` "dd/MM/yyyy HH:mm:ss". */
        internal fun parsePtDate(s: String): LocalDate? =
            runCatching { LocalDate.parse(s.trim().take(10).replace('/', '-'), PT_DATE) }.getOrNull()?.takeIf { it.year >= 2000 }

        const val DEFAULT_CENTRAL_URL = "https://siga.edubox.pt/"
        /** Chave pública embutida no frontend do SIGA (ENVIRONMENT.API.AppKey). Não é um segredo. */
        private const val API_KEY = "8bb8a6fa-2653-4099-a2cc-0805feb7b4a9"
        private const val WS_PATH = "Services/WSSiga2020/SIGAService2020.svc/"
        private const val SUBUNIT_LUNCH = 2
        private const val CALENDAR_PATH = "apis/requisitions/CalendarGeneric"
        private val JSON = "application/json; charset=utf-8".toMediaType()

        internal fun htmlToText(html: String): String = html
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>|</li>"), "\n")
            .replace(Regex("<[^>]*>"), "")
            .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}

// ---- helpers JSON tolerantes: ver SigaMealBooking.kt (obj, arr, prim, str, int, long, dbl, bool)

/** Lista de strings a partir de um array ou de "1,2,3". */
private fun JsonElement?.strings(): List<String> = when (this) {
    is JsonArray -> mapNotNull { it.prim()?.content }
    is JsonPrimitive -> if (this is JsonNull) emptyList() else content.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    else -> emptyList()
}
